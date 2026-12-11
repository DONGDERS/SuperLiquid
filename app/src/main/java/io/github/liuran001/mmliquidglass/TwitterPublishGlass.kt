package io.github.liuran001.mmliquidglass

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object TwitterPublishGlass {
    private const val WARMUP_ALPHA = 1f / 255f
    private const val DRAW_TIMEOUT_MS = 2000L
    private val slots = WeakHashMap<Any, Slot>()

    private class Api(private val loader: ClassLoader) {
        fun type(name: String) = Class.forName(name, false, loader)
        val int = Int::class.javaPrimitiveType!!
        val composer = type("androidx.compose.runtime.Composer")
        val modifier = type("androidx.compose.ui.Modifier")
        val function = type("kotlin.jvm.functions.Function1")
        val unit = type("kotlin.Unit").getField("a").get(null)
        private val coordinates = type("androidx.compose.ui.layout.h0")
        private val layout = type("androidx.compose.ui.layout.n")
        private val rect = type("androidx.compose.ui.geometry.b")
        private val attached = coordinates.getMethod("A")
        private val bounds = layout.getMethod("f", coordinates, Boolean::class.javaPrimitiveType!!)
        private val edges = listOf("a", "b", "c", "d").map(rect::getField)
        val onPositioned = layout.getMethod("t", modifier, function)
        val onDraw = type("androidx.compose.ui.draw.j").getMethod("g", modifier, function)
        val drawContent = type("androidx.compose.ui.node.k0").getMethod("a")
        private val state = type("androidx.compose.runtime.t1")
        val createState = state.getConstructor(int)
        val readState = state.getMethod("j")
        val writeState = state.getMethod("k", int)

        fun boundsOf(value: Any): Rect? {
            if (attached.invoke(value) != true) return null
            val box = bounds.invoke(null, value, true)
            val values = edges.map { it.getFloat(box) }
            if (values.any { !it.isFinite() }) return null
            return Rect(values[0].roundToInt(), values[1].roundToInt(),
                values[2].roundToInt(), values[3].roundToInt())
        }

        fun callback(action: (Any) -> Unit): Any = Proxy.newProxyInstance(loader, arrayOf(function)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> { args?.get(0)?.let(action); unit }
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SuperLiquid X publish modifier"
                else -> null
            }
        }
    }

    private class Slot(val api: Api) {
        private val state = api.createState.newInstance(0)
        private var coordinates: WeakReference<Any>? = null
        var onChange: (() -> Unit)? = null
        var suppressed = false
            private set

        private val positioned = api.callback { coordinates = WeakReference(it) }
        private val draw = api.callback { scope ->
            val hide = runCatching { api.readState.invoke(state) == 1 }.getOrDefault(false)
            if (!hide) api.drawContent.invoke(scope)
            if (suppressed != hide) {
                suppressed = hide
                onChange?.invoke()
            }
        }

        fun augment(modifier: Any): Any? = api.onDraw.invoke(null, api.onPositioned.invoke(null, modifier, positioned), draw)
        fun bounds(): Rect? = coordinates?.get()?.let(api::boundsOf)
        fun request(hide: Boolean) {
            val value = if (hide) 1 else 0
            if (api.readState.invoke(state) != value) api.writeState.invoke(state, value)
            if (!hide) suppressed = false
        }
    }

    fun install(loader: ClassLoader) {
        try {
            val api = Api(loader)
            runCatching { installCurrent(api) }
                .onFailure { LiquidGlassModule.logErr("X current publish hook unavailable", it) }
            val owner = ThreadLocal<Boolean>()
            val helpers = listOf("e4", "p7").map { name ->
                api.type("com.x.android.main.helpers.$name").getDeclaredMethod("d", api.modifier, api.composer, api.int)
            }
            val button = api.type("androidx.compose.material3.d5").getDeclaredMethod("a",
                api.type("kotlin.jvm.functions.Function0"), api.modifier, api.type("androidx.compose.ui.graphics.h1"),
                Long::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, api.type("androidx.compose.material3.v4"),
                api.type("androidx.compose.runtime.internal.h"), api.composer, api.int)
            helpers.forEach { helper ->
                LiquidGlassModule.hookIntercept(helper) { chain ->
                    if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                    val previous = owner.get()
                    owner.set(true)
                    try { chain.proceed() } finally {
                        if (previous == null) owner.remove() else owner.set(previous)
                    }
                }
            }
            var logged = false
            LiquidGlassModule.hookIntercept(button) { chain ->
                if (owner.get() != true) return@hookIntercept chain.proceed()
                val click = chain.args[0] ?: return@hookIntercept chain.proceed()
                val modifier = chain.args[1] ?: return@hookIntercept chain.proceed()
                val decorated = runCatching { slots.getOrPut(click) { Slot(api) }.augment(modifier) }
                    .getOrElse { LiquidGlassModule.logErr("X publish modifier unavailable", it); null }
                    ?: return@hookIntercept chain.proceed()
                if (!logged) {
                    logged = true
                    LiquidGlassModule.log(Log.INFO, "X native publish button matched")
                }
                val args = chain.args.toTypedArray()
                args[1] = decorated
                args[8] = (args[8] as Int) and 0x70.inv()
                chain.proceed(args)
            }
        } catch (error: Throwable) {
            LiquidGlassModule.logErr("X publish hook unavailable; keeping native", error)
        }
    }

    private fun installCurrent(api: Api) {
        val function0 = api.type("kotlin.jvm.functions.Function0")
        val bool = Boolean::class.javaPrimitiveType!!
        val long = Long::class.javaPrimitiveType!!
        val float = Float::class.javaPrimitiveType!!
        val scope = api.type("com.x.subscriptions.j").getDeclaredMethod("e", function0, bool,
            function0, function0, api.function, List::class.java, api.type("com.x.composer.fab.zoom.d"),
            api.modifier, api.composer, api.int)
        val button = api.type("com.x.main.largescreen.r").getDeclaredMethod("g",
            api.type("androidx.compose.foundation.y"), long, long, String::class.java, bool,
            api.type("com.x.icons.b"), function0, api.type("androidx.compose.foundation.interaction.m"),
            function0, float, bool, api.modifier, api.composer, api.int)
        val plus = api.type("com.x.icons.a").getDeclaredField("p9").apply { isAccessible = true }.get(null)
        val inScope = ThreadLocal<Boolean>()
        LiquidGlassModule.hookIntercept(scope) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val previous = inScope.get()
            inScope.set(true)
            try { chain.proceed() } finally {
                if (previous == null) inScope.remove() else inScope.set(previous)
            }
        }
        var logged = false
        LiquidGlassModule.hookIntercept(button) { chain ->
            if (inScope.get() != true || chain.args[5] !== plus) return@hookIntercept chain.proceed()
            val click = chain.args[8] ?: return@hookIntercept chain.proceed()
            val modifier = chain.args[11] ?: return@hookIntercept chain.proceed()
            val decorated = runCatching { slots.getOrPut(click) { Slot(api) }.augment(modifier) }
                .onFailure { LiquidGlassModule.logErr("X current publish modifier unavailable", it) }
                .getOrNull() ?: return@hookIntercept chain.proceed()
            if (!logged) {
                logged = true
                LiquidGlassModule.log(Log.INFO, "X native publish button matched (current FAB)")
            }
            val args = chain.args.toTypedArray()
            args[11] = decorated
            chain.proceed(args)
        }
    }

    class Binding(private val root: FrameLayout, private val page: ViewGroup, private val extreme: Boolean) {
        private val origin = IntArray(2)
        private val density = root.resources.displayMetrics.density
        private var slot: Slot? = null
        private var layer: FrameLayout? = null
        private var surface: GlassBackdropSurface? = null
        private var deadline = 0L
        private var failed = false
        private var confirmed = false
        private val observer = root.viewTreeObserver
        private val preDraw = ViewTreeObserver.OnPreDrawListener { update(); true }

        init { observer.addOnPreDrawListener(preDraw) }

        fun update() {
            try {
                root.getLocationInWindow(origin)
                val target = slots.values.mapNotNull { candidate ->
                    val bounds = candidate.bounds() ?: return@mapNotNull null
                    bounds.offset(-origin[0], -origin[1])
                    val width = bounds.width() / density
                    val height = bounds.height() / density
                    if (width !in 44f..72f || height !in 44f..72f ||
                        bounds.top < root.height / 2 || bounds.bottom > root.height ||
                        bounds.left < 0 || bounds.right > root.width) return@mapNotNull null
                    candidate to bounds
                }.singleOrNull()
                if (target == null || !root.hasWindowFocus() || !page.isShown) {
                    reset()
                    return
                }
                val (candidate, bounds) = target
                if (slot !== candidate) {
                    reset()
                    slot = candidate
                    candidate.onChange = root::postInvalidateOnAnimation
                }
                if (failed) return
                val night = root.resources.configuration.uiMode and 0x30 == 0x20
                val mount = layer ?: createLayer(night)
                val params = mount.layoutParams as FrameLayout.LayoutParams
                if (params.leftMargin != bounds.left || params.topMargin != bounds.top ||
                    params.width != bounds.width() || params.height != bounds.height()) {
                    mount.layoutParams = FrameLayout.LayoutParams(bounds.width(), bounds.height()).apply {
                        leftMargin = bounds.left
                        topMargin = bounds.top
                    }
                }
                val glass = checkNotNull(surface)
                glass.place(0, 0, bounds.width(), bounds.height(), night)
                val drawn = glass.drawn()
                if (glass.failed() || (!candidate.suppressed && SystemClock.uptimeMillis() >= deadline)) {
                    fallback()
                    LiquidGlassModule.log(Log.WARN, "X publish glass not confirmed; keeping native")
                    return
                }
                if (drawn) candidate.request(true)
                val presented = candidate.suppressed
                if (confirmed != presented) {
                    confirmed = presented
                    mount.alpha = if (presented) 1f else WARMUP_ALPHA
                    if (presented) LiquidGlassModule.log(Log.INFO, "X publish glass confirmed")
                }
            } catch (error: Throwable) {
                fallback()
                LiquidGlassModule.logErr("X publish glass failed; keeping native", error)
            }
        }

        private fun createLayer(night: Boolean): FrameLayout {
            val mount = object : FrameLayout(root.context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
            }.apply {
                alpha = WARMUP_ALPHA
                clipChildren = false
                clipToPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            layer = mount
            root.addView(mount, FrameLayout.LayoutParams(1, 1))
            val glass = GlassBackdropSurface(mount, page, extreme, night)
            surface = glass
            mount.addView(glass, FrameLayout.LayoutParams(1, 1))
            mount.addView(object : View(root.context) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f * density }
                override fun onDraw(canvas: Canvas) {
                    paint.color = if (resources.configuration.uiMode and 0x30 == 0x20) 0xffeff3f4.toInt() else 0xff0f1419.toInt()
                    val centerX = width / 2f
                    val centerY = height / 2f
                    val half = 8f * density
                    canvas.drawLine(centerX - half, centerY, centerX + half, centerY, paint)
                    canvas.drawLine(centerX, centerY - half, centerX, centerY + half, paint)
                }
            }, FrameLayout.LayoutParams(-1, -1))
            deadline = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
            return mount
        }

        private fun fallback() {
            failed = true
            confirmed = false
            runCatching { slot?.request(false) }
            surface?.close()
            surface = null
            layer?.let(root::removeView)
            layer = null
        }

        private fun reset() {
            fallback()
            slot?.onChange = null
            slot = null
            failed = false
        }

        fun close() {
            if (observer.isAlive) observer.removeOnPreDrawListener(preDraw)
            reset()
        }
    }
}
