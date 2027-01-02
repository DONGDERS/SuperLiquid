package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.graphics.PixelFormat
import android.graphics.Rect
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.ceil

internal class HostGlassOverlay(
    activity: Activity,
    private val host: FrameLayout,
    private val interactive: () -> Boolean,
    private val hostLabel: String,
) {
    private val windows = activity.windowManager
    private val hostPosition = IntArray(2)
    private val contentPosition = IntArray(2)
    private val viewportPosition = IntArray(2)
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
    private val viewport = object : FrameLayout(host.context) {
        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            alignScene()
        }
    }.apply { addView(scene, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.LEFT)) }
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
        setTitle("SuperLiquid $hostLabel glass")
    }
    private var attached = false

    fun sync(): Boolean {
        if (!host.isAttachedToWindow || host.width <= 0 || host.height <= 0) return false
        host.getLocationOnScreen(hostPosition)
        if (attached && params.x == hostPosition[0] && params.y == hostPosition[1] &&
            params.width == host.width && params.height == host.height) return alignScene()
        params.x = hostPosition[0]
        params.y = hostPosition[1]
        params.width = host.width
        params.height = host.height
        scene.layoutParams = FrameLayout.LayoutParams(params.width, params.height, Gravity.TOP or Gravity.LEFT)
        if (attached) {
            windows.updateViewLayout(viewport, params)
        } else {
            windows.addView(viewport, params)
            attached = true
            host.addView(bridge, FrameLayout.LayoutParams(-1, -1))
        }
        return true
    }

    private fun alignScene(): Boolean {
        if (!viewport.isAttachedToWindow || !host.isAttachedToWindow) return false
        host.getLocationOnScreen(hostPosition)
        viewport.getLocationOnScreen(viewportPosition)
        val offsetX = (hostPosition[0] - viewportPosition[0]).toFloat()
        val offsetY = (hostPosition[1] - viewportPosition[1]).toFloat()
        if (scene.translationX == offsetX && scene.translationY == offsetY) return false
        scene.translationX = offsetX
        scene.translationY = offsetY
        return true
    }

    fun toHostWindowY(value: Float): Float {
        host.getLocationOnScreen(hostPosition)
        host.getLocationInWindow(contentPosition)
        val hostWindowOrigin = hostPosition[1] - contentPosition[1]
        viewport.getLocationOnScreen(hostPosition)
        viewport.getLocationInWindow(contentPosition)
        return value + hostPosition[1] - contentPosition[1] - hostWindowOrigin
    }

    fun isAligned(): Boolean {
        if (!host.isAttachedToWindow || !viewport.isAttachedToWindow || !viewport.isLaidOut || !scene.isLaidOut ||
            scene.width != host.width || scene.height != host.height) return false
        host.getLocationOnScreen(hostPosition)
        scene.getLocationOnScreen(contentPosition)
        return hostPosition.contentEquals(contentPosition)
    }

    fun coversHostBounds(bounds: Rect): Boolean {
        if (!isAligned()) return false
        viewport.getLocationOnScreen(viewportPosition)
        return coversScreenBounds(hostPosition[0] + bounds.left, hostPosition[1] + bounds.top,
            hostPosition[0] + bounds.right, hostPosition[1] + bounds.bottom)
    }

    fun covers(view: View): Boolean {
        if (!isAligned() || !view.isLaidOut || view.isLayoutRequested || !view.isShown ||
            view.width <= 0 || view.height <= 0) return false
        viewport.getLocationOnScreen(viewportPosition)
        view.getLocationOnScreen(contentPosition)
        val left = contentPosition[0]
        val top = contentPosition[1]
        return coversScreenBounds(left, top, left + ceil(view.width * ViewGeom.cumulativeScale(view)).toInt(),
            top + ceil(view.height * BottomClearance.scaleY(view)).toInt())
    }

    private fun coversScreenBounds(left: Int, top: Int, right: Int, bottom: Int): Boolean =
        left >= viewportPosition[0] && top >= viewportPosition[1] &&
            right <= viewportPosition[0] + viewport.width && bottom <= viewportPosition[1] + viewport.height

    fun geometry(): String {
        host.getLocationOnScreen(hostPosition)
        viewport.getLocationOnScreen(viewportPosition)
        return "host=" + hostPosition.contentToString() + "/" + host.width + "x" + host.height +
            " window=" + viewportPosition.contentToString() + "/" + viewport.width + "x" + viewport.height +
            " sceneOffset=" + scene.translationX + "," + scene.translationY
    }

    private fun forward(event: MotionEvent, hover: Boolean): Boolean {
        if (!content.isAttachedToWindow || (event.actionMasked != MotionEvent.ACTION_CANCEL &&
                (!interactive() || !isAligned()))) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            viewport.getLocationOnScreen(viewportPosition)
            val left = viewportPosition[0]
            val top = viewportPosition[1]
            if (event.rawX < left || event.rawX >= left + viewport.width ||
                event.rawY < top || event.rawY >= top + viewport.height) return false
        }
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
            windows.removeViewImmediate(viewport)
        } catch (error: IllegalArgumentException) {
            LiquidGlassModule.log(Log.WARN, "$hostLabel glass window already removed: " + error.javaClass.simpleName)
        }
    }
}
