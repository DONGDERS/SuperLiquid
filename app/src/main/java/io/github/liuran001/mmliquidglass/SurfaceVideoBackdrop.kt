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
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.roundToInt

internal class SurfaceVideoBackdrop(
    private val root: ViewGroup,
    private val fillBlack: Boolean = true,
    private val traceTag: String = "YT_PIXELS",
    private val onFrame: () -> Unit,
) : Backdrop.PixelSource, SurfaceHolder.Callback {
    private companion object {
        const val FRAME_MAX_AGE_MS = 750L
        val layerWorker = Executors.newSingleThreadExecutor()
    }

    private data class SourceGeometry(
        val screen: VideoCaptureRegion.Bounds,
        val visible: VideoCaptureRegion.Bounds,
        val buffer: VideoCaptureRegion.Bounds,
    ) {
        fun sameMapping(other: SourceGeometry) = buffer == other.buffer &&
            screen.width() == other.screen.width() && screen.height() == other.screen.height()
    }
    private data class Frame(val bitmap: Bitmap, val region: VideoCaptureRegion, val geometry: SourceGeometry,
        val capturedAt: Long, val method: String)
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
    private var nextLayerCaptureAt = 0L
    private var preferLayerCapture = false
    private val douyin get() = traceTag == "DOUYIN_PIXELS"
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
        val pendingRegion = if (douyin && enabled) Rect(requested) else null
        source?.holder?.removeCallback(this)
        active = enabled
        source = next
        content = nextContent
        reset()
        next?.holder?.addCallback(this)
        if (pendingRegion != null) {
            requested.set(pendingRegion)
            enqueue()
        }
        trace("source active=$active surface=${next?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "-"}")
        if (!fillBlack) onFrame()
    }

    private fun reset(keepFrame: Boolean = false) {
        generation++
        nextLayerCaptureAt = 0L
        lastTraceAt = 0L
        lastTraceFrames = frames
        preferLayerCapture = keepFrame && frame?.method == "player_layer"
        if (!keepFrame) frame = null
        requested.setEmpty()
        drawnSources.clear()
        choreographer.removeFrameCallback(captureTask)
        captureScheduled = false
        captureDue = false
    }

    override fun draw(canvas: RecordingCanvas, left: Int, top: Int, width: Int, height: Int,
        source: BackdropCaptureSource): Boolean {
        if (!active || disposed || width <= 0 || height <= 0) return false
        if (fillBlack) canvas.drawColor(Color.BLACK)
        requested.union(left, top, left + width, top + height)
        enqueue()
        val current = frame ?: return fillBlack
        val surface = this.source ?: return fillBlack
        val latest = geometry(surface) ?: return fillBlack
        if (SystemClock.uptimeMillis() - current.capturedAt > FRAME_MAX_AGE_MS ||
            latest.buffer != current.geometry.buffer ||
            (douyin && !latest.sameMapping(current.geometry))) return fillBlack
        val bounds = VideoCaptureRegion.project(current.region.buffer(), latest.screen, latest.buffer)
            ?: return fillBlack
        destination.set(bounds.left().toFloat() - left, bounds.top().toFloat() - top,
            bounds.right().toFloat() - left, bounds.bottom().toFloat() - top)
        val saved = canvas.save()
        val visible = latest.visible
        val draws = try {
            if (canvas.clipRect(0, 0, width, height) &&
                canvas.clipRect(maxOf(visible.left(), bounds.left()) - left, maxOf(visible.top(), bounds.top()) - top,
                    minOf(visible.right(), bounds.right()) - left, minOf(visible.bottom(), bounds.bottom()) - top)) {
                canvas.drawBitmap(current.bitmap, null, destination, paint)
                true
            } else false
        } finally {
            canvas.restoreToCount(saved)
        }
        if (draws && drawnSources.add(source)) {
            trace("frame_drawn source=$source method=${current.method} frames=$frames screen=$bounds")
        }
        return draws || fillBlack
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
        val scaleY = if (douyin) BottomClearance.scaleY(surface) else scale
        if (!scaleY.isFinite() || scaleY <= 0f) return null
        val screen = Rect(location[0], location[1],
            location[0] + (surface.width * scale).roundToInt(),
            location[1] + (surface.height * scaleY).roundToInt())
        return SourceGeometry(screen.bounds(), visible.bounds(), buffer.bounds())
    }

    private fun capture() {
        if (disposed || !active || copying || requested.isEmpty) return
        val surface = source ?: return
        val sampleGeometry = geometry(surface) ?: run {
            traceSkip("geometry unavailable")
            return
        }
        val region = VideoCaptureRegion.map(sampleGeometry.screen, sampleGeometry.visible,
            sampleGeometry.buffer, requested.bounds()) ?: run {
            traceSkip("no overlap: requested=$requested geometry=$sampleGeometry")
            return
        }
        val token = generation
        if (preferLayerCapture) {
            if (SystemClock.uptimeMillis() < nextLayerCaptureAt) return
            if (captureLayers(surface, region, sampleGeometry, token)) return
            preferLayerCapture = false
        }
        val screen = region.screen()
        val scale = minOf(1f, 512f / screen.width(), 256f / screen.height())
        val bitmap = try {
            Bitmap.createBitmap((screen.width() * scale).roundToInt().coerceAtLeast(1),
                (screen.height() * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        } catch (error: OutOfMemoryError) {
            failed("allocation")
            return
        }
        val startedAt = SystemClock.uptimeMillis()
        copying = true
        try {
            val buffer = region.buffer()
            PixelCopy.request(surface, Rect(buffer.left(), buffer.top(), buffer.right(), buffer.bottom()),
                bitmap, { status ->
                    copying = false
                    val latest = geometry(surface)
                    val compatible = !disposed && token == generation && source === surface && latest != null &&
                        latest.buffer == sampleGeometry.buffer && (!douyin || latest.sameMapping(sampleGeometry))
                    if (!compatible) {
                        traceSkip("copy discarded: status=$status generation=$token/$generation sameSurface=${source === surface}")
                        bitmap.recycle()
                    } else if (status != PixelCopy.SUCCESS) {
                        bitmap.recycle()
                        if ((status == PixelCopy.ERROR_SOURCE_NO_DATA || status == PixelCopy.ERROR_UNKNOWN) &&
                            captureLayers(surface, region, sampleGeometry, token)) return@request
                        failed("status=$status")
                    } else {
                        acceptFrame(bitmap, region, sampleGeometry, startedAt, "pixel_copy")
                    }
                    capturePending()
                }, handler)
        } catch (error: RuntimeException) {
            copying = false
            bitmap.recycle()
            failed("exception=${error.javaClass.simpleName}")
        }
    }

    private fun captureLayers(surface: SurfaceView, region: VideoCaptureRegion,
        sampleGeometry: SourceGeometry, token: Int): Boolean {
        if (traceTag != "DOUYIN_PIXELS") return false
        val startedAt = SystemClock.uptimeMillis()
        if (startedAt < nextLayerCaptureAt) return false
        val layer = try {
            VideoLayerCapture.layerFor(surface)
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }
        if (layer == null) {
            nextLayerCaptureAt = startedAt + 1000L
            traceSkip("player layer unavailable")
            return false
        }
        val buffer = region.buffer()
        val crop = Rect(buffer.left(), buffer.top(), buffer.right(), buffer.bottom())
        val scale = minOf(1f, 512f / crop.width(), 256f / crop.height())
        copying = true
        layerWorker.execute {
            var error = "no buffer or secure content"
            val bitmap = try {
                VideoLayerCapture.capture(layer, crop, scale)
            } catch (e: ReflectiveOperationException) {
                error = (e.cause ?: e).javaClass.simpleName
                null
            } catch (e: RuntimeException) {
                error = e.javaClass.simpleName
                null
            } catch (_: OutOfMemoryError) {
                error = "allocation"
                null
            }
            handler.post {
                copying = false
                val latest = geometry(surface)
                // The crop is in buffer coordinates. A scroll or visibility clip can change while
                // the copy is in flight without changing which pixels the crop refers to.
                if (!disposed && token == generation && source === surface && layer.isValid &&
                    latest != null && latest.sameMapping(sampleGeometry)) {
                    val now = SystemClock.uptimeMillis()
                    preferLayerCapture = bitmap != null
                    nextLayerCaptureAt = if (bitmap != null) startedAt + 16L else now + 500L
                    if (bitmap != null) acceptFrame(bitmap, region, sampleGeometry, startedAt, "player_layer")
                    else traceSkip("player layer capture failed: $error")
                } else {
                    bitmap?.recycle()
                    traceSkip("layer discarded: generation=$token/$generation sameSurface=${source === surface} " +
                        "layerValid=${layer.isValid} mappingMatches=${latest?.sameMapping(sampleGeometry)}")
                }
                capturePending()
            }
        }
        return true
    }

    private fun acceptFrame(bitmap: Bitmap, region: VideoCaptureRegion, geometry: SourceGeometry,
        startedAt: Long, method: String) {
        val now = SystemClock.uptimeMillis()
        if (now - startedAt > FRAME_MAX_AGE_MS) {
            bitmap.recycle()
            failed("stale frame method=$method")
            return
        }
        val methodChanged = frame?.method != method
        if (methodChanged) drawnSources.clear()
        frame = Frame(bitmap, region, geometry, startedAt, method)
        frames++
        lastError = null
        if (methodChanged || now - lastTraceAt >= 5000L) {
            val sampleFps = if (lastTraceAt == 0L || now == lastTraceAt) 0f else
                (frames - lastTraceFrames) * 1000f / (now - lastTraceAt)
            lastTraceAt = now
            lastTraceFrames = frames
            val colors = if (bitmap.config == Bitmap.Config.HARDWARE) "hardware" else (0..7).map { column ->
                bitmap.getPixel(column * (bitmap.width - 1) / 7, bitmap.height / 2)
            }.distinct().size.toString()
            trace("frame_ready method=$method frames=$frames bitmap=${bitmap.width}x${bitmap.height} " +
                "colors=$colors screen=${region.screen()} buffer=${region.buffer()} elapsedMs=${now - startedAt} " +
                "sampleFps=$sampleFps displayHz=${root.display?.refreshRate} pacing=vsync")
        }
        if (traceTag == "YT_PIXELS" && frames == 1 && Log.isLoggable("SuperLiquidYtPixels", Log.DEBUG)) {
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

    private var nextSkipTraceAt = 0L

    private fun traceSkip(reason: String) {
        if (traceTag != "DOUYIN_PIXELS") return
        val now = SystemClock.uptimeMillis()
        if (now < nextSkipTraceAt) return
        nextSkipTraceAt = now + 2000L
        trace("capture_skipped $reason")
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
        // The buffer changed, but the glass still needs the same screen region.
        val pendingRegion = if (traceTag == "DOUYIN_PIXELS") Rect(requested) else null
        reset(keepFrame = compatible)
        if (pendingRegion != null) {
            requested.set(pendingRegion)
            enqueue()
        }
        trace("surface_changed generation=" + generation + " buffer=" + width + "x" + height +
            " keepFrame=" + compatible + if (pendingRegion != null) " requested=$pendingRegion" else "")
        onFrame()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (disposed || holder !== source?.holder) return
        reset()
        onFrame()
    }

    private fun Rect.bounds() = VideoCaptureRegion.Bounds(left, top, right, bottom)
    private fun trace(event: String) = LiquidGlassModule.log(Log.INFO,
        "$traceTag uptimeMs=${SystemClock.uptimeMillis()} $event")
}
