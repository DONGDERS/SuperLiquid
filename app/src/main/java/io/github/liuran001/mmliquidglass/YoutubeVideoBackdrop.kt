package io.github.liuran001.mmliquidglass

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RecordingCanvas
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.roundToInt

internal class YoutubeVideoBackdrop(
    private val root: ViewGroup,
    private val onFrame: () -> Unit,
) : Backdrop.PixelSource, SurfaceHolder.Callback {
    private companion object {
        const val FRAME_MAX_AGE_MS = 750L
    }

    private data class SourceGeometry(
        val screen: VideoCaptureRegion.Bounds,
        val visible: VideoCaptureRegion.Bounds,
        val buffer: VideoCaptureRegion.Bounds,
    )
    private data class Frame(val bitmap: Bitmap, val region: VideoCaptureRegion, val geometry: SourceGeometry,
        val capturedAt: Long)
    private val handler = Handler(Looper.getMainLooper())
    private val choreographer = Choreographer.getInstance()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val requested = Rect()
    private val destination = RectF()
    private val drawnSources = mutableSetOf<BackdropCaptureSource>()
    private var source: SurfaceView? = null
    private var content: View? = null
    private var active = false
    private var disposed = false
    private var copying = false
    private var generation = 0
    private var frame: Frame? = null
    private var captureScheduled = false
    private var captureDue = false
    private var lastTraceAt = 0L
    private var lastTraceFrames = 0
    private var frames = 0
    private var lastError: String? = null
    private val captureTask = Choreographer.FrameCallback {
        captureScheduled = false
        if (canCapture()) {
            enqueue()
            captureDue = true
            capturePending()
        } else {
            captureDue = false
        }
    }

    fun update(enabled: Boolean, surface: SurfaceView?, item: View?) {
        if (disposed) return
        val next = surface.takeIf { enabled }
        val nextContent = item.takeIf { enabled }
        if (active == enabled && source === next && content === nextContent) {
            enqueue()
            return
        }
        source?.holder?.removeCallback(this)
        active = enabled
        source = next
        content = nextContent
        reset()
        next?.holder?.addCallback(this)
        trace("source active=$active surface=${next?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "-"}")
    }

    private fun reset(keepFrame: Boolean = false) {
        generation++
        if (!keepFrame) frame = null
        requested.setEmpty()
        drawnSources.clear()
        choreographer.removeFrameCallback(captureTask)
        captureScheduled = false
        captureDue = false
    }

    override fun draw(canvas: RecordingCanvas, left: Int, top: Int, width: Int, height: Int,
        source: BackdropCaptureSource): Boolean {
        if (!active || disposed) return false
        canvas.drawColor(Color.BLACK)
        requested.union(left, top, left + width, top + height)
        enqueue()
        val current = frame ?: return true
        val surface = this.source ?: return true
        val latest = geometry(surface) ?: return true
        if (SystemClock.uptimeMillis() - current.capturedAt > FRAME_MAX_AGE_MS ||
            latest.buffer != current.geometry.buffer) return true
        val bounds = VideoCaptureRegion.project(current.region.buffer(), latest.screen, latest.buffer)
            ?: return true
        destination.set(bounds.left().toFloat() - left, bounds.top().toFloat() - top,
            bounds.right().toFloat() - left, bounds.bottom().toFloat() - top)
        val saved = canvas.save()
        val visible = latest.visible
        canvas.clipRect(visible.left() - left, visible.top() - top, visible.right() - left, visible.bottom() - top)
        canvas.drawBitmap(current.bitmap, null, destination, paint)
        canvas.restoreToCount(saved)
        if (drawnSources.add(source)) trace("frame_drawn source=$source frames=$frames screen=$bounds")
        return true
    }

    private fun canCapture() = !disposed && active && !requested.isEmpty &&
        root.isAttachedToWindow && root.isShown && root.hasWindowFocus() &&
        source?.let { it.isShown && it.holder.surface.isValid } == true

    private fun enqueue() {
        if (captureScheduled || !canCapture()) return
        captureScheduled = true
        choreographer.postFrameCallback(captureTask)
    }

    private fun capturePending() {
        if (!captureDue || copying) return
        captureDue = false
        if (canCapture()) capture()
    }

    private fun geometry(surface: SurfaceView): SourceGeometry? {
        if (!root.isAttachedToWindow || !root.hasWindowFocus() || !surface.isShown ||
            surface.alpha <= 0f || !surface.holder.surface.isValid ||
            surface.width <= 0 || surface.height <= 0) return null
        val buffer = Rect(surface.holder.surfaceFrame)
        if (buffer.isEmpty) return null
        val location = IntArray(2)
        val offset = Point()
        val visible = Rect()
        if (!surface.getGlobalVisibleRect(visible, offset)) return null
        surface.getLocationOnScreen(location)
        visible.offset(location[0] - offset.x, location[1] - offset.y)
        val scale = ViewGeom.cumulativeScale(surface)
        if (!scale.isFinite() || scale <= 0f) return null
        val screen = Rect(location[0], location[1],
            location[0] + (surface.width * scale).roundToInt(),
            location[1] + (surface.height * scale).roundToInt())
        return SourceGeometry(screen.bounds(), visible.bounds(), buffer.bounds())
    }

    private fun capture() {
        if (disposed || !active || copying || requested.isEmpty) return
        val surface = source ?: return
        val sampleGeometry = geometry(surface) ?: return
        val region = VideoCaptureRegion.map(sampleGeometry.screen, sampleGeometry.visible,
            sampleGeometry.buffer, requested.bounds())
            ?: return
        val screen = region.screen()
        val scale = minOf(1f, 512f / screen.width(), 256f / screen.height())
        val bitmap = try {
            Bitmap.createBitmap((screen.width() * scale).roundToInt().coerceAtLeast(1),
                (screen.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        } catch (error: OutOfMemoryError) {
            failed("allocation")
            return
        }
        val token = generation
        val startedAt = SystemClock.uptimeMillis()
        copying = true
        try {
            val buffer = region.buffer()
            PixelCopy.request(surface, Rect(buffer.left(), buffer.top(), buffer.right(), buffer.bottom()),
                bitmap, { status ->
                    copying = false
                    val latest = geometry(surface)
                    val compatible = !disposed && token == generation && source === surface && latest != null &&
                        latest.buffer == sampleGeometry.buffer
                    if (!compatible) {
                        bitmap.recycle()
                    } else if (status != PixelCopy.SUCCESS) {
                        bitmap.recycle()
                        failed("status=$status")
                    } else if (SystemClock.uptimeMillis() - startedAt > FRAME_MAX_AGE_MS) {
                        bitmap.recycle()
                        failed("stale frame")
                    } else {
                        frame = Frame(bitmap, region, sampleGeometry, startedAt)
                        frames++
                        lastError = null
                        val now = SystemClock.uptimeMillis()
                        if (frames == 1 || now - lastTraceAt >= 5000L) {
                            val sampleFps = if (lastTraceAt == 0L || now == lastTraceAt) 0f else
                                (frames - lastTraceFrames) * 1000f / (now - lastTraceAt)
                            lastTraceAt = now
                            lastTraceFrames = frames
                            val colors = (0..7).map { column ->
                                bitmap.getPixel(column * (bitmap.width - 1) / 7, bitmap.height / 2)
                            }.distinct().size
                            trace("frame_ready frames=$frames bitmap=${bitmap.width}x${bitmap.height} " +
                                "colors=$colors screen=$screen buffer=$buffer elapsedMs=${now - startedAt} " +
                                "sampleFps=$sampleFps displayHz=${root.display?.refreshRate} pacing=vsync")
                        }
                        if (frames == 1 && Log.isLoggable("SuperLiquidYtPixels", Log.DEBUG)) {
                            val output = File(root.context.cacheDir, "superliquid-youtube-backdrop.png")
                            thread(name = "yt-backdrop-preview") {
                                try {
                                    output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                                    trace("preview=$output")
                                } catch (error: Exception) {
                                    trace("preview_failed exception=${error.javaClass.simpleName}")
                                }
                            }
                        }
                        onFrame()
                    }
                    capturePending()
                }, handler)
        } catch (error: RuntimeException) {
            copying = false
            bitmap.recycle()
            failed("exception=${error.javaClass.simpleName}")
        }
    }

    private fun failed(reason: String) {
        if (lastError != reason) {
            lastError = reason
            trace("copy_failed $reason")
        }
        onFrame()
    }

    fun close() {
        if (disposed) return
        disposed = true
        source?.holder?.removeCallback(this)
        source = null
        content = null
        active = false
        reset()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (disposed || holder !== source?.holder) return
        reset()
        onFrame()
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (disposed || holder !== source?.holder) return
        val latest = source?.let(::geometry)
        val compatible = latest != null && frame?.geometry?.buffer == latest.buffer
        reset(keepFrame = compatible)
        trace("surface_changed generation=" + generation + " buffer=" + width + "x" + height +
            " keepFrame=" + compatible)
        onFrame()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (disposed || holder !== source?.holder) return
        reset()
        onFrame()
    }

    private fun Rect.bounds() = VideoCaptureRegion.Bounds(left, top, right, bottom)
    private fun trace(event: String) = LiquidGlassModule.log(Log.INFO,
        "YT_PIXELS uptimeMs=${SystemClock.uptimeMillis()} $event")
}
