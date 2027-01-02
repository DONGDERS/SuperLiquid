package io.github.liuran001.mmliquidglass

import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Process
import android.view.SurfaceControl
import android.view.SurfaceView

/** Captures the app-owned descendants of a SurfaceView without reading the display. */
internal object VideoLayerCapture {
    private class Api {
        val getLayer = SurfaceView::class.java.getMethod("getSurfaceControl")
        private val screenCapture = Class.forName("android.window.ScreenCapture")
        private val args = Class.forName("android.window.ScreenCapture\$LayerCaptureArgs")
        private val builder = Class.forName("android.window.ScreenCapture\$LayerCaptureArgs\$Builder")
        private val result = Class.forName("android.window.ScreenCapture\$ScreenshotHardwareBuffer")
        val newBuilder = builder.getConstructor(SurfaceControl::class.java)
        val setUid = builder.getMethod("setUid", Long::class.javaPrimitiveType)
        val setChildrenOnly = builder.getMethod("setChildrenOnly", Boolean::class.javaPrimitiveType)
        val setSourceCrop = builder.getMethod("setSourceCrop", Rect::class.java)
        val setFrameScale = builder.getMethod("setFrameScale", Float::class.javaPrimitiveType)
        val setCaptureSecureLayers = builder.getMethod("setCaptureSecureLayers", Boolean::class.javaPrimitiveType)
        val setAllowProtected = builder.getMethod("setAllowProtected", Boolean::class.javaPrimitiveType)
        val build = builder.getMethod("build")
        val capture = screenCapture.getMethod("captureLayers", args)
        val getBuffer = result.getMethod("getHardwareBuffer")
        val containsSecure = result.getMethod("containsSecureLayers")
        val asBitmap = result.getMethod("asBitmap")
    }

    private val api by lazy {
        try {
            Api()
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    fun layerFor(view: SurfaceView): SurfaceControl? =
        (api?.getLayer?.invoke(view) as? SurfaceControl)?.takeIf { it.isValid }

    fun capture(layer: SurfaceControl, crop: Rect, scale: Float): Bitmap? {
        val methods = api ?: return null
        if (!layer.isValid) return null
        val builder = methods.newBuilder.newInstance(layer)
        methods.setUid.invoke(builder, Process.myUid().toLong())
        methods.setChildrenOnly.invoke(builder, true)
        methods.setSourceCrop.invoke(builder, crop)
        methods.setFrameScale.invoke(builder, scale)
        methods.setCaptureSecureLayers.invoke(builder, false)
        methods.setAllowProtected.invoke(builder, false)
        val result = methods.capture.invoke(null, methods.build.invoke(builder)) ?: return null
        val buffer = methods.getBuffer.invoke(result) as? HardwareBuffer ?: return null
        return buffer.use {
            if (methods.containsSecure.invoke(result) == true ||
                (buffer.usage and HardwareBuffer.USAGE_PROTECTED_CONTENT) != 0L) null
            else methods.asBitmap.invoke(result) as? Bitmap
        }
    }
}
