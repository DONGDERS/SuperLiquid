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
import android.view.Choreographer
import android.view.PixelCopy
import android.view.View
import android.view.Window
import kotlin.math.roundToInt

internal class WindowPixelBackdrop(
    private val window: Window,
    private val onFrame: () -> Unit,
) : Backdrop.PixelSource {
    private companion object {
        const val FRAME_MAX_AGE_MS = 1000L
    }

    private data class Geometry(val screen: Rect, val windowX: Int, val windowY: Int)
    private data class Frame(val bitmap: Bitmap, val screen: Rect, val capturedAt: Long)

    private val decor = window.decorView
    private val handler = Handler(Looper.getMainLooper())
    private val choreographer = Choreographer.getInstance()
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
    private var captureScheduled = false
    private var active = false
    private var closed = false
    private var lastError: String? = null
    private var reported = false
    private val captureTask = Choreographer.FrameCallback {
        captureScheduled = false
        copyFrame()
    }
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
        needed.union(requested)
        enqueue()
        val sample = frame?.takeIf {
            it.screen.contains(requested) && SystemClock.uptimeMillis() - it.capturedAt < FRAME_MAX_AGE_MS
        } ?: return false
        destination.set((sample.screen.left - left).toFloat(), (sample.screen.top - top).toFloat(),
            (sample.screen.right - left).toFloat(), (sample.screen.bottom - top).toFloat())
        val save = canvas.save()
        try {
            canvas.clipRect(0, 0, width, height)
            canvas.drawBitmap(sample.bitmap, null, destination, paint)
        } finally {
            canvas.restoreToCount(save)
        }
        return true
    }

    fun setActive(enabled: Boolean) {
        if (closed || active == enabled) return
        active = enabled
        geometry = if (active) currentGeometry() else null
        reset()
    }

    fun reset() {
        generation++
        frame = null
        needed.setEmpty()
        choreographer.removeFrameCallback(captureTask)
        handler.removeCallbacks(expire)
        captureScheduled = false
        if (!closed) onFrame()
    }

    fun onHostFrame() {
        if (!active || closed) return
        val latest = currentGeometry()
        if (geometry != latest) {
            geometry = latest
            reset()
        }
        enqueue()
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

    private fun enqueue() {
        if (!active || closed || copying || needed.isEmpty || geometry == null || captureScheduled) return
        captureScheduled = true
        choreographer.postFrameCallback(captureTask)
    }

    private fun copyFrame() {
        if (!active || closed || copying || needed.isEmpty) return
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
                copying = false
                if (closed || !active || token != generation || source != currentGeometry()) {
                    bitmap.recycle()
                    onHostFrame()
                } else if (status != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    failure("status=" + status)
                } else if (SystemClock.uptimeMillis() - startedAt >= FRAME_MAX_AGE_MS) {
                    bitmap.recycle()
                    failure("stale frame")
                } else {
                    frame = Frame(bitmap, screen, startedAt)
                    handler.removeCallbacks(expire)
                    handler.postAtTime(expire, startedAt + FRAME_MAX_AGE_MS)
                    if (!reported || lastError != null) {
                        reported = true
                        LiquidGlassModule.log(Log.INFO, "X window pixels ready: " + bitmap.width + "x" + bitmap.height + " pacing=vsync")
                    }
                    lastError = null
                    onFrame()
                    enqueue()
                }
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
        enqueue()
    }

    fun close() {
        closed = true
        active = false
        geometry = null
        reset()
    }
}
