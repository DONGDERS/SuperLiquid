package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.graphics.PixelFormat
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout

internal class TwitterGlassOverlay(
    activity: Activity,
    private val host: FrameLayout,
    private val interactive: () -> Boolean,
) {
    private val windows = activity.windowManager
    private val hostPosition = IntArray(2)
    private val contentPosition = IntArray(2)
    private val bridge = object : View(host.context) {
        override fun dispatchTouchEvent(event: MotionEvent) = forward(event, false)
        override fun dispatchHoverEvent(event: MotionEvent) = forward(event, true)
    }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private inner class Scene : FrameLayout(host.context) {
        fun forwardHover(event: MotionEvent) = dispatchHoverEvent(event)

        override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
            super.requestDisallowInterceptTouchEvent(disallow)
            bridge.parent?.requestDisallowInterceptTouchEvent(disallow)
        }
    }
    private val scene = Scene().apply { clipChildren = false; clipToPadding = false }
    val content: FrameLayout get() = scene
    private val params = WindowManager.LayoutParams(1, 1,
        WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        token = host.windowToken
        setFitInsetsTypes(0)
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        setTitle("SuperLiquid X glass")
    }
    private var attached = false

    fun sync(): Boolean {
        if (!host.isAttachedToWindow || host.width <= 0 || host.height <= 0) return false
        host.getLocationOnScreen(hostPosition)
        if (attached && params.x == hostPosition[0] && params.y == hostPosition[1] &&
            params.width == host.width && params.height == host.height) return false
        params.x = hostPosition[0]
        params.y = hostPosition[1]
        params.width = host.width
        params.height = host.height
        if (attached) {
            windows.updateViewLayout(content, params)
        } else {
            windows.addView(content, params)
            attached = true
            host.addView(bridge, FrameLayout.LayoutParams(-1, -1))
        }
        return true
    }

    fun toHostWindowY(value: Float): Float {
        host.getLocationOnScreen(hostPosition)
        host.getLocationInWindow(contentPosition)
        val hostWindowOrigin = hostPosition[1] - contentPosition[1]
        content.getLocationOnScreen(hostPosition)
        content.getLocationInWindow(contentPosition)
        return value + hostPosition[1] - contentPosition[1] - hostWindowOrigin
    }

    fun isAligned(): Boolean {
        if (!content.isAttachedToWindow || content.width != host.width || content.height != host.height) return false
        host.getLocationOnScreen(hostPosition)
        content.getLocationOnScreen(contentPosition)
        return hostPosition.contentEquals(contentPosition)
    }

    private fun forward(event: MotionEvent, hover: Boolean): Boolean {
        if (!content.isAttachedToWindow || (event.actionMasked != MotionEvent.ACTION_CANCEL &&
                (!interactive() || !isAligned()))) return false
        bridge.getLocationOnScreen(hostPosition)
        content.getLocationOnScreen(contentPosition)
        val copy = MotionEvent.obtain(event)
        return try {
            copy.offsetLocation((hostPosition[0] - contentPosition[0]).toFloat(),
                (hostPosition[1] - contentPosition[1]).toFloat())
            if (hover) scene.forwardHover(copy) else scene.dispatchTouchEvent(copy)
        } finally {
            copy.recycle()
        }
    }

    fun close() {
        host.removeView(bridge)
        if (!attached) return
        attached = false
        try {
            windows.removeViewImmediate(content)
        } catch (error: IllegalArgumentException) {
            LiquidGlassModule.log(Log.WARN, "X glass window already removed: " + error.javaClass.simpleName)
        }
    }
}
