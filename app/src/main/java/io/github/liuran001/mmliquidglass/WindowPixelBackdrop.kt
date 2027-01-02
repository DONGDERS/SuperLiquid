package io.github.liuran001.mmliquidglass

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RecordingCanvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import kotlin.math.roundToInt

internal class WindowPixelBackdrop(
    private val window: Window,
    private val extreme: Boolean,
    private val onFrame: () -> Unit,
    private val hostLabel: String = "X",
) : Backdrop.PixelSource {
    private companion object {
        const val FRAME_MAX_AGE_MS = 1000L
        const val REGION_OBSERVATION_MS = 500L
        const val TIMING_LOG_INTERVAL_MS = 5000L
        const val COPY_MAX_WIDTH = 640f
        const val COPY_MAX_HEIGHT = 320f
    }

    private data class Geometry(val screen: Rect, val windowX: Int, val windowY: Int)
    private class Frame(val bitmap: Bitmap, val screen: Rect, val sequence: Int, val readyAt: Long) {
        var drawn = false
    }

    private class StageTiming {
        private var count = 0
        private var total = 0L
        private var peak = 0L

        fun add(duration: Long) {
            count++
            total += duration
            peak = maxOf(peak, duration)
        }

        fun describe(stage: String): String = if (count == 0) " " + stage + "Samples=0"
            else " " + stage + "Samples=" + count + " " + stage + "AvgMs=" + total.toFloat() / count +
                " " + stage + "PeakMs=" + peak
    }

    private class Timing(val startedAt: Long) {
        val host = StageTiming()
        val queue = StageTiming()
        val copy = StageTiming()
        val record = StageTiming()
        var requests = 0
        var geometryRequests = 0
        var regionShrinks = 0
        var sourcePixels = 0L
        var outputPixels = 0L
        var mergedHostCommits = 0
        var failed = 0
        var replacedBeforeRecord = 0
    }

    private val decor = window.decorView
    private val handler = Handler.createAsync(Looper.getMainLooper())
    private val screenPosition = IntArray(2)
    private val windowPosition = IntArray(2)
    private val needed = Rect()
    private val recent = Rect()
    private val preceding = Rect()
    private val requested = Rect()
    private val destination = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var geometry: Geometry? = null
    private var frame: Frame? = null
    private var generation = 0
    private var copying = false
    private var captureDue = false
    private var pendingCommit: Pair<ViewTreeObserver, Runnable>? = null
    private var active = false
    private var closed = false
    private var lastError: String? = null
    private var reported = false
    private var timing: Timing? = null
    private var lastHostCommitAt: Long? = null
    private var observedSince = 0L
    private var sequence = 0
    private val captureTask = Runnable { capturePending() }
    private val expire = Runnable {
        frame = null
        onFrame()
    }

    override fun draw(canvas: RecordingCanvas, left: Int, top: Int, width: Int, height: Int,
        source: BackdropCaptureSource): Boolean {
        if (!active || closed || width <= 0 || height <= 0) return false
        val bounds = geometry?.screen ?: return false
        requested.set(left, top, left + width, top + height)
        if (!requested.intersect(bounds)) return false
        observeRegion()
        val sample = frame?.takeIf { Rect.intersects(it.screen, requested) } ?: return false
        destination.set((sample.screen.left - left).toFloat(), (sample.screen.top - top).toFloat(),
            (sample.screen.right - left).toFloat(), (sample.screen.bottom - top).toFloat())
        val save = canvas.save()
        try {
            canvas.clipRect(0, 0, width, height)
            canvas.drawBitmap(sample.bitmap, null, destination, paint)
        } finally {
            canvas.restoreToCount(save)
        }
        if (!sample.drawn) {
            sample.drawn = true
            val now = SystemClock.uptimeMillis()
            timingAt(now).record.add(now - sample.readyAt)
            tracePoint("record", sample.sequence)
            logTiming(now)
        }
        return true
    }

    private fun observeRegion() {
        val now = SystemClock.uptimeMillis()
        val grew = !needed.contains(requested)
        if (recent.isEmpty) {
            observedSince = now
        } else if (now - observedSince >= REGION_OBSERVATION_MS) {
            if (now - observedSince >= 2 * REGION_OBSERVATION_MS) preceding.setEmpty()
            else preceding.set(recent)
            recent.setEmpty()
            observedSince = now
        }
        recent.union(requested)
        val oldArea = needed.width().toLong() * needed.height()
        needed.set(preceding)
        needed.union(recent)
        if (needed.width().toLong() * needed.height() < oldArea) timingAt(now).regionShrinks++
        if (grew) requestFrame()
    }

    override fun requestFrame() {
        if (!active || closed || needed.isEmpty) return
        captureDue = true
        if (!copying && !handler.hasCallbacks(captureTask)) handler.post(captureTask)
    }

    fun setActive(enabled: Boolean) {
        if (closed || active == enabled) return
        if (!enabled) logTiming(SystemClock.uptimeMillis(), flush = true)
        active = enabled
        timing = null
        geometry = if (active) currentGeometry() else null
        reset()
    }

    fun reset() {
        generation++
        frame = null
        needed.setEmpty()
        recent.setEmpty()
        preceding.setEmpty()
        observedSince = 0L
        pendingCommit?.let { (observer, callback) ->
            if (observer.isAlive) observer.unregisterFrameCommitCallback(callback)
        }
        pendingCommit = null
        handler.removeCallbacks(captureTask)
        handler.removeCallbacks(expire)
        captureDue = false
        lastHostCommitAt = null
        if (!closed) onFrame()
    }

    fun onHostFrame() {
        if (!active || closed) return
        val latest = currentGeometry()
        if (geometry != latest) {
            geometry = latest
            reset()
        }
        if (latest == null || needed.isEmpty || !decor.isHardwareAccelerated) return
        val observer = decor.viewTreeObserver
        if (!observer.isAlive || pendingCommit != null) return
        val token = generation
        val preDrawAt = SystemClock.uptimeMillis()
        val callback = Runnable {
            if (token == generation && active && !closed) {
                pendingCommit = null
                val now = SystemClock.uptimeMillis()
                val metrics = timingAt(now)
                metrics.host.add(now - preDrawAt)
                if (lastHostCommitAt != null) metrics.mergedHostCommits++
                lastHostCommitAt = now
                tracePoint("host commit")
                captureDue = true
                capturePending()
                logTiming(SystemClock.uptimeMillis())
            }
        }
        pendingCommit = observer to callback
        observer.registerFrameCommitCallback(callback)
    }

    private fun currentGeometry(): Geometry? {
        if (!decor.isAttachedToWindow || decor.windowVisibility != View.VISIBLE ||
            decor.width <= 0 || decor.height <= 0) return null
        decor.getLocationOnScreen(screenPosition)
        decor.getLocationInWindow(windowPosition)
        val left = screenPosition[0]
        val top = screenPosition[1]
        return Geometry(Rect(left, top, left + decor.width, top + decor.height),
            left - windowPosition[0], top - windowPosition[1])
    }

    private fun capturePending() {
        if (!captureDue || !active || closed || copying || needed.isEmpty) return
        captureDue = false
        val hostCommitAt = lastHostCommitAt
        lastHostCommitAt = null
        if (frame != null && !handler.hasCallbacks(expire)) {
            handler.postDelayed(expire, FRAME_MAX_AGE_MS)
        }
        val source = currentGeometry()
        if (source == null || source != geometry) {
            geometry = source
            reset()
            return
        }
        val screen = Rect(needed)
        val region = Rect(screen).apply { offset(-source.windowX, -source.windowY) }
        val scale = minOf(1f, COPY_MAX_WIDTH / source.screen.width(), COPY_MAX_HEIGHT / region.height())
        val bitmap = try {
            Bitmap.createBitmap((region.width() * scale).roundToInt().coerceAtLeast(1),
                (region.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            failure("bitmap allocation")
            return
        }
        val token = generation
        val startedAt = SystemClock.uptimeMillis()
        val sampleSequence = ++sequence
        val metrics = timingAt(startedAt)
        metrics.requests++
        metrics.sourcePixels += screen.width().toLong() * screen.height()
        metrics.outputPixels += bitmap.width.toLong() * bitmap.height
        if (hostCommitAt == null) metrics.geometryRequests++ else metrics.queue.add(startedAt - hostCommitAt)
        copying = true
        try {
            tracePoint("copy request", sampleSequence)
            PixelCopy.request(window, region, bitmap, { status ->
                val readyAt = SystemClock.uptimeMillis()
                tracePoint("copy callback", sampleSequence)
                copying = false
                if (closed || !active || token != generation || source != currentGeometry()) {
                    bitmap.recycle()
                    if (active && !closed && token == generation) {
                        geometry = currentGeometry()
                        reset()
                    }
                } else if (status != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    failure("status=" + status)
                } else if (readyAt - startedAt >= FRAME_MAX_AGE_MS) {
                    bitmap.recycle()
                    failure("stale frame")
                } else {
                    val current = timingAt(readyAt)
                    current.copy.add(readyAt - startedAt)
                    if (frame?.drawn == false) current.replacedBeforeRecord++
                    frame = Frame(bitmap, screen, sampleSequence, readyAt)
                    handler.removeCallbacks(expire)
                    if (!reported || lastError != null) {
                        reported = true
                        LiquidGlassModule.log(Log.INFO, "$hostLabel window pixels ready: " + bitmap.width + "x" + bitmap.height +
                            " source=" + screen.width() + "x" + screen.height() + " pacing=host_commit")
                    }
                    lastError = null
                    onFrame()
                }
                capturePending()
            }, handler)
        } catch (error: RuntimeException) {
            copying = false
            bitmap.recycle()
            failure("exception=" + error.javaClass.simpleName)
        }
    }

    private fun failure(reason: String) {
        timingAt(SystemClock.uptimeMillis()).failed++
        if (lastError != reason) {
            lastError = reason
            LiquidGlassModule.log(Log.WARN, "$hostLabel window PixelCopy failed: " + reason)
        }
    }

    private fun timingAt(now: Long): Timing = timing ?: Timing(now).also { timing = it }

    private fun logTiming(now: Long, flush: Boolean = false) {
        val metrics = timing ?: return
        val period = now - metrics.startedAt
        val interval = if (flush) FRAME_MAX_AGE_MS else TIMING_LOG_INTERVAL_MS
        if (period < interval) return
        LiquidGlassModule.log(Log.INFO, "$hostLabel window PixelCopy timing mode=" + (if (extreme) "extreme" else "standard") +
            " windowMs=" + period + " displayHz=" + decor.display?.refreshRate +
            " requests=" + metrics.requests + " geometryRequests=" + metrics.geometryRequests +
            " regionShrinks=" + metrics.regionShrinks +
            " sourceAvgPixels=" + metrics.sourcePixels / metrics.requests.coerceAtLeast(1) +
            " outputAvgPixels=" + metrics.outputPixels / metrics.requests.coerceAtLeast(1) +
            " mergedHostCommits=" + metrics.mergedHostCommits + " failed=" + metrics.failed +
            " replacedBeforeRecord=" + metrics.replacedBeforeRecord + metrics.host.describe("preDrawToCommit") +
            metrics.queue.describe("commitToRequest") + metrics.copy.describe("copy") +
            metrics.record.describe("readyToRecord"))
        timing = null
    }

    private fun tracePoint(stage: String, sample: Int? = null) {
        if (!Trace.isEnabled()) return
        Trace.beginSection(if (sample == null) "SuperLiquid $hostLabel " + stage else "SuperLiquid $hostLabel " + stage + " #" + sample)
        Trace.endSection()
    }

    fun close() {
        logTiming(SystemClock.uptimeMillis(), flush = true)
        closed = true
        active = false
        geometry = null
        reset()
    }
}
