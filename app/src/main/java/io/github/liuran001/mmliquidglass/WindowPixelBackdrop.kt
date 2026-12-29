package io.github.liuran001.mmliquidglass

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RecordingCanvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import kotlin.math.roundToInt

internal class WindowPixelBackdrop(
    private val window: Window,
    private val onFrame: () -> Unit,
) : Backdrop.PixelSource {
    private companion object {
        const val FRAME_MAX_AGE_MS = 1000L
        const val TIMING_LOG_INTERVAL_MS = 5000L
    }

    private data class Geometry(val screen: Rect, val windowX: Int, val windowY: Int)
    private class Frame(val bitmap: Bitmap, val screen: Rect, val requestedAt: Long, val readyAt: Long) {
        var drawn = false
    }

    private val decor = window.decorView
    private val handler = Handler.createAsync(Looper.getMainLooper())
    private val screenPosition = IntArray(2)
    private val windowPosition = IntArray(2)
    private val needed = Rect()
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
    private var lastTimingLog = 0L
    private var timingSamples = 0
    private var copyTotal = 0L
    private var copyPeak = 0L
    private var drawWaitTotal = 0L
    private var drawWaitPeak = 0L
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
        if (!needed.contains(requested)) {
            needed.union(requested)
            requestFrame()
        }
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
            logTiming(sample)
        }
        return true
    }

    override fun requestFrame() {
        if (!active || closed || needed.isEmpty) return
        captureDue = true
        if (!copying && !handler.hasCallbacks(captureTask)) handler.post(captureTask)
    }

    fun setActive(enabled: Boolean) {
        if (closed || active == enabled) return
        active = enabled
        lastTimingLog = 0L
        resetTimingTotals()
        geometry = if (active) currentGeometry() else null
        reset()
    }

    fun reset() {
        generation++
        frame = null
        needed.setEmpty()
        pendingCommit?.let { (observer, callback) ->
            if (observer.isAlive) observer.unregisterFrameCommitCallback(callback)
        }
        pendingCommit = null
        handler.removeCallbacks(captureTask)
        handler.removeCallbacks(expire)
        captureDue = false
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
        val callback = Runnable {
            if (token == generation && active && !closed) {
                pendingCommit = null
                captureDue = true
                capturePending()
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
        val scale = minOf(1f, 640f / region.width(), 320f / region.height())
        val bitmap = try {
            Bitmap.createBitmap((region.width() * scale).roundToInt().coerceAtLeast(1),
                (region.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        } catch (_: OutOfMemoryError) {
            failure("bitmap allocation")
            return
        }
        val token = generation
        val startedAt = SystemClock.uptimeMillis()
        copying = true
        try {
            PixelCopy.request(window, region, bitmap, { status ->
                val readyAt = SystemClock.uptimeMillis()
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
                    frame = Frame(bitmap, screen, startedAt, readyAt)
                    handler.removeCallbacks(expire)
                    if (!reported || lastError != null) {
                        reported = true
                        LiquidGlassModule.log(Log.INFO, "X window pixels ready: " + bitmap.width + "x" + bitmap.height + " pacing=host_commit")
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
        if (lastError != reason) {
            lastError = reason
            LiquidGlassModule.log(Log.WARN, "X window PixelCopy failed: " + reason)
        }
    }

    private fun logTiming(sample: Frame) {
        val now = SystemClock.uptimeMillis()
        if (lastTimingLog == 0L) {
            lastTimingLog = now
            return
        }
        val copyMs = sample.readyAt - sample.requestedAt
        val drawWaitMs = now - sample.readyAt
        timingSamples++
        copyTotal += copyMs
        copyPeak = maxOf(copyPeak, copyMs)
        drawWaitTotal += drawWaitMs
        drawWaitPeak = maxOf(drawWaitPeak, drawWaitMs)
        val period = now - lastTimingLog
        if (period < TIMING_LOG_INTERVAL_MS) return
        LiquidGlassModule.log(Log.INFO, "X window PixelCopy timing samples=" + timingSamples +
            " windowMs=" + period + " copyAvgMs=" + copyTotal.toFloat() / timingSamples +
            " copyPeakMs=" + copyPeak + " drawWaitAvgMs=" + drawWaitTotal.toFloat() / timingSamples +
            " drawWaitPeakMs=" + drawWaitPeak + " displayHz=" + decor.display?.refreshRate)
        lastTimingLog = now
        resetTimingTotals()
    }

    private fun resetTimingTotals() {
        timingSamples = 0
        copyTotal = 0L
        copyPeak = 0L
        drawWaitTotal = 0L
        drawWaitPeak = 0L
    }

    fun close() {
        closed = true
        active = false
        geometry = null
        reset()
    }
}
