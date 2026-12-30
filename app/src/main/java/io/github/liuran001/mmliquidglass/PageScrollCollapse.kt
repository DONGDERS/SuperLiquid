package io.github.liuran001.mmliquidglass

import android.graphics.Point
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

internal class PageScrollCollapse(private val bar: View, private val setCompact: (Boolean) -> Unit) {
    private companion object {
        val observers = WeakHashMap<View, WeakReference<PageScrollCollapse>>()
        val installed = mutableMapOf<Method, Boolean>()

        fun observe(root: View): Boolean = runCatching {
            val dispatch = root.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
            if (dispatch.declaringClass == ViewGroup::class.java ||
                dispatch.declaringClass == View::class.java) return@runCatching false
            installed.getOrPut(dispatch) {
                runCatching {
                    LiquidGlassModule.hookAfter(dispatch) { chain ->
                        val surface = chain.thisObject as? View ?: return@hookAfter
                        val event = chain.getArg(0) as? MotionEvent ?: return@hookAfter
                        observers[surface]?.get()?.onTouch(event)
                    }
                }.onFailure { LiquidGlassModule.logErr("Bottom bar scroll observation unavailable", it) }.isSuccess
            }
        }.getOrDefault(false)
    }

    private val touchSlop = ViewConfiguration.get(bar.context).scaledTouchSlop
    private val bounds = Rect()
    private val origin = Point()
    private val screen = IntArray(2)
    private var root: View? = null
    private var page: ViewGroup? = null
    private var compact = false
    private var tracking = false
    private var vertical = false
    private var downX = 0f
    private var downY = 0f
    private var anchorY = 0f

    fun bind(page: ViewGroup) {
        val root = bar.rootView
        if (this.page === page && this.root === root) return
        unbind()
        this.page = page
        this.root = root
        if (observe(root)) observers[root] = WeakReference(this)
    }

    fun unbind() {
        root?.let { if (observers[it]?.get() === this) observers.remove(it) }
        root = null
        page = null
        reset()
    }

    fun reset() {
        tracking = false
        vertical = false
        compact = false
        setCompact(false)
    }

    private fun hit(view: View, rawX: Float, rawY: Float): Boolean {
        if (view.visibility != View.VISIBLE || view.alpha <= 0f || !view.getGlobalVisibleRect(bounds, origin)) return false
        view.getLocationOnScreen(screen)
        bounds.offset(screen[0] - origin.x, screen[1] - origin.y)
        return bounds.contains(rawX.toInt(), rawY.toInt())
    }

    private fun canScrollAt(view: View, direction: Int): Boolean {
        if (!hit(view, downX, downY)) return false
        if (view.canScrollVertically(direction)) return true
        return view is ViewGroup && (view.childCount - 1 downTo 0).any { canScrollAt(view.getChildAt(it), direction) }
    }

    private fun onTouch(event: MotionEvent) {
        val activePage = page ?: return
        if (!GlassConfig.collapseOnScroll || !bar.isShown || !bar.hasWindowFocus() || !activePage.isShown) {
            reset()
            return
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                anchorY = downY
                vertical = false
                bar.getLocationOnScreen(screen)
                tracking = downY < screen[1] && hit(activePage, downX, downY)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking || event.pointerCount != 1) return
                val y = event.rawY
                if (!vertical) {
                    val dx = abs(event.rawX - downX)
                    val dy = abs(y - downY)
                    if (maxOf(dx, dy) <= touchSlop) return
                    vertical = dy > dx
                    tracking = vertical
                    if (!vertical) return
                }
                anchorY = if (compact) minOf(anchorY, y) else maxOf(anchorY, y)
                val delta = y - anchorY
                if (if (compact) delta <= touchSlop else delta >= -touchSlop) return
                val direction = if (compact) -1 else 1
                if (!canScrollAt(activePage, direction) && !(compact && canScrollAt(activePage, 1))) return
                compact = !compact
                anchorY = y
                setCompact(compact)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tracking = false
        }
    }
}
