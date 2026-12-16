package io.github.liuran001.mmliquidglass

import android.graphics.PorterDuff
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.util.Log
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
    enum class Action { POST, MESSAGE }

    private class Api(private val loader: ClassLoader) {
        fun type(name: String) = Class.forName(name, false, loader)
        val int = Int::class.javaPrimitiveType!!
        val composer = type("androidx.compose.runtime.Composer")
        val modifier = type("androidx.compose.ui.Modifier")
        val function = type("kotlin.jvm.functions.Function1")
        val invokeClick = type("kotlin.jvm.functions.Function0").getMethod("invoke")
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

    private class Slot(val api: Api, click: Any, val action: Action = Action.POST, val iconId: Int = 0) {
        var callback = WeakReference(click)
        fun click(): Boolean {
            val native = callback.get() ?: return false
            api.invokeClick.invoke(native)
            return true
        }
        var longPress: (() -> Unit)? = null
        var placement = 0L
            private set
        private val state = api.createState.newInstance(0)
        private var coordinates: WeakReference<Any>? = null
        var onChange: (() -> Unit)? = null
        var suppressed = false
            private set

        private val positioned = api.callback {
            coordinates = WeakReference(it)
            placement = SystemClock.uptimeMillis()
        }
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
            runCatching { installMessages(api) }
                .onFailure { LiquidGlassModule.logErr("X new-message glass hook unavailable", it) }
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
                val decorated = runCatching { slots.getOrPut(click) { Slot(api, click) }.augment(modifier) }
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

    private fun installMessages(api: Api) {
        val owner = api.type("com.x.dm.convlist.p")
        val function0 = api.type("kotlin.jvm.functions.Function0")
        val icon = api.type("com.x.icons.a").getDeclaredField("s1").apply { isAccessible = true }.get(null)
        val iconType = api.type("com.x.icons.b")
        val iconId = iconType.getField("a").getInt(icon)
        fun decorate(click: Any, native: Any): Any? = runCatching {
            slots.getOrPut(click) { Slot(api, click, Action.MESSAGE, iconId) }.augment(native)
        }.onFailure { LiquidGlassModule.logErr("X new-message modifier unavailable", it) }.getOrNull()

        val button = owner.getDeclaredMethod("G", api.type("com.x.dm.convlist.g1"), function0,
            api.modifier, api.composer, api.int)
        var logged = false
        LiquidGlassModule.hookIntercept(button) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val click = chain.args[1] ?: return@hookIntercept chain.proceed()
            val native = chain.args[2] ?: return@hookIntercept chain.proceed()
            val decorated = decorate(click, native) ?: return@hookIntercept chain.proceed()
            if (!logged) {
                logged = true
                LiquidGlassModule.log(Log.INFO, "X native new-message box matched")
            }
            val args = chain.args.toTypedArray()
            args[2] = decorated
            args[4] = (args[4] as Int) and 0x380.inv()
            chain.proceed(args)
        }

        val iconButton = api.type("com.x.ui.common.j5").getDeclaredMethod("g", api.int, api.int,
            api.composer, api.modifier, iconType, String::class.java, function0)
        val emptyModifier = api.type("androidx.compose.ui.p").getField("a").get(null)
        var iconLogged = false
        LiquidGlassModule.hookIntercept(iconButton) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper() || chain.args[4] !== icon) {
                return@hookIntercept chain.proceed()
            }
            val click = chain.args[6] ?: return@hookIntercept chain.proceed()
            val defaults = chain.args[1] as Int
            val native = if (defaults and 0x8 != 0) emptyModifier else chain.args[3]
            val decorated = decorate(click, native ?: return@hookIntercept chain.proceed())
                ?: return@hookIntercept chain.proceed()
            if (!iconLogged) {
                iconLogged = true
                LiquidGlassModule.log(Log.INFO, "X native new-message icon FAB matched")
            }
            val args = chain.args.toTypedArray()
            args[0] = (args[0] as Int) and 0x1c00.inv()
            args[1] = defaults and 0x8.inv()
            args[3] = decorated
            chain.proceed(args)
        }
    }

    private class CurrentFabPass(val tap: Any) {
        var gestures: Any? = null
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
        val message = api.type("com.x.icons.a").getDeclaredField("s1").apply { isAccessible = true }.get(null)
        val messageIconId = api.type("com.x.icons.b").getField("a").getInt(message)
        val pointerHandler = api.type("androidx.compose.ui.input.pointer.PointerInputEventHandler")
        val pointerInput = api.type("androidx.compose.ui.input.pointer.g0")
            .getDeclaredMethod("b", api.modifier, Any::class.java, pointerHandler)
        val fabHandler = api.type("com.x.composer.fab.ui.t")
        val hapticType = api.type("androidx.compose.ui.hapticfeedback.a")
        val hapticField = fabHandler.getDeclaredField("b").apply { isAccessible = true }
        val expandedField = fabHandler.getDeclaredField("e").apply { isAccessible = true }
        val longActionField = fabHandler.getDeclaredField("f").apply { isAccessible = true }
        val nativeLongPress = api.type("androidx.compose.foundation.gestures.j0").getDeclaredConstructor(
            Any::class.java, Any::class.java, Any::class.java, Byte::class.javaPrimitiveType!!
        )
        val inScope = ThreadLocal<CurrentFabPass>()
        LiquidGlassModule.hookIntercept(pointerInput) { chain ->
            val pass = inScope.get()
            val handler = chain.args[2]
            if (pass != null && fabHandler.isInstance(handler)) pass.gestures = handler
            chain.proceed()
        }
        LiquidGlassModule.hookIntercept(scope) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val tap = chain.args[2] ?: return@hookIntercept chain.proceed()
            val previous = inScope.get()
            inScope.set(CurrentFabPass(tap))
            try { chain.proceed() } finally {
                if (previous == null) inScope.remove() else inScope.set(previous)
            }
        }
        var logged = false
        LiquidGlassModule.hookIntercept(button) { chain ->
            val pass = inScope.get()
            val action = when {
                chain.args[5] === message -> Action.MESSAGE
                pass != null && chain.args[5] === plus -> Action.POST
                else -> return@hookIntercept chain.proceed()
            }
            val post = pass?.takeIf { action == Action.POST }
            val click = post?.tap ?: chain.args[8] ?: return@hookIntercept chain.proceed()
            val modifier = chain.args[11] ?: return@hookIntercept chain.proceed()
            val decorated = runCatching {
                val handler = post?.gestures
                val target = slots.getOrPut(handler ?: click) {
                    Slot(api, click, action, if (action == Action.MESSAGE) messageIconId else 0)
                }
                if (target.callback.get() !== click) target.callback = WeakReference(click)
                target.longPress = handler?.let { native ->
                    val reference = WeakReference(native)
                    val forward: () -> Unit = {
                        val current = checkNotNull(reference.get()) { "X native FAB no longer attached" }
                        val callback = nativeLongPress.newInstance(hapticType.cast(hapticField.get(current)),
                            expandedField.get(current), longActionField.get(current), 17.toByte())
                        api.invokeClick.invoke(callback)
                    }
                    forward
                }
                target.augment(modifier)
            }
                .onFailure { LiquidGlassModule.logErr("X current publish modifier unavailable", it) }
                .getOrNull() ?: return@hookIntercept chain.proceed()
            if (!logged) {
                logged = true
                LiquidGlassModule.log(Log.INFO, "X native ${action.name} button matched (current FAB)")
            }
            val args = chain.args.toTypedArray()
            args[11] = decorated
            chain.proceed(args)
        }
    }

    class Binding(private val root: FrameLayout, private val page: ViewGroup,
        private val action: Action, night: Boolean, private val extreme: Boolean) {
        private val origin = IntArray(2)
        private val density = root.resources.displayMetrics.density
        private var targets = emptySet<Slot>()
        private var slot: Slot? = null
        private var mount: FrameLayout? = null
        private var panel: GlasmioPanel? = null
        private var standard: PublishGlassButton? = null
        private var missingDrawSince: Long? = null
        private var failed = false
        private var confirmed = false
        private var hideRequestedAt = 0L
        private var missingLogged = false
        private var dark = night
        private var sampling = true
        private var active = false
        private val longPressAction = Runnable { forwardLongPress() }
        private val forwardTap = Runnable {
            runCatching { slot?.click() }
                .onSuccess { forwarded ->
                    if (action == Action.POST && forwarded == true) {
                        LiquidGlassModule.log(Log.INFO, "X POST glass tap forwarded to native FAB")
                    }
                }
                .onFailure { fail("native action failed", it) }
        }
        private val observer = root.viewTreeObserver
        private val preDraw = ViewTreeObserver.OnPreDrawListener { update(); true }

        init { observer.addOnPreDrawListener(preDraw) }

        fun setNight(night: Boolean) {
            panel?.updateButton(night)
            if (dark == night) return
            dark = night
            standard?.host()?.syncExternalTheme(night)
            standard?.icon()?.setColorFilter(iconColor(), PorterDuff.Mode.SRC_ATOP)
        }

        fun setSamplingEnabled(enabled: Boolean) {
            sampling = enabled
            panel?.setSamplingEnabled(enabled)
            standard?.panel()?.setSamplingEnabled(enabled)
        }

        fun setActive(enabled: Boolean) {
            if (active == enabled) return
            active = enabled
            if (!enabled) release()
        }

        fun update() {
            if (!active || failed) return
            try {
                root.getLocationInWindow(origin)
                val candidates = slots.values.mapNotNull { candidate ->
                    if (candidate.action != action) return@mapNotNull null
                    val bounds = candidate.bounds() ?: return@mapNotNull null
                    bounds.offset(-origin[0], -origin[1])
                    val width = bounds.width() / density
                    val height = bounds.height() / density
                    if (width !in 44f..72f || height !in 44f..72f ||
                        bounds.top < root.height / 2 || bounds.bottom > root.height ||
                        bounds.left < root.width / 2 || bounds.right > root.width) return@mapNotNull null
                    candidate to bounds
                }
                val target = candidates.maxByOrNull { it.first.placement }
                if (target == null || !root.hasWindowFocus() || !page.isShown) {
                    if (!missingLogged && action == Action.MESSAGE && root.hasWindowFocus() && page.isShown) {
                        missingLogged = true
                        LiquidGlassModule.log(Log.INFO, "X MESSAGE awaiting native button position")
                    }
                    release()
                    return
                }
                missingLogged = false
                val (candidate, bounds) = target
                val matches = candidates.map { it.first }.toSet()
                val layer = mount ?: createLayer(candidate).also { mount = it }
                val outset = if (extreme) PublishGlassButton.dragOutset(root.context, minOf(bounds.width(), bounds.height()))
                    else checkNotNull(standard).host().shadowPad()
                val width = bounds.width() + 2 * outset
                val height = bounds.height() + 2 * outset
                val left = bounds.left - outset
                val top = bounds.top - outset
                val params = layer.layoutParams as FrameLayout.LayoutParams
                if (params.leftMargin != left || params.topMargin != top ||
                    params.width != width || params.height != height) {
                    layer.layoutParams = FrameLayout.LayoutParams(width, height).apply {
                        leftMargin = left
                        topMargin = top
                    }
                }
                val drawn = panel?.hasDrawnAction ?: (standard?.panel()?.hasDrawnGlass() == true)
                if (!drawn) {
                    val now = SystemClock.uptimeMillis()
                    val since = missingDrawSince ?: now.also { missingDrawSince = it }
                    if (now - since >= DRAW_TIMEOUT_MS) {
                        fail("renderer not ready")
                        return
                    }
                    if (slot == null) {
                        layer.alpha = WARMUP_ALPHA
                        return
                    }
                } else {
                    missingDrawSince = null
                }
                if (targets != matches) {
                    (targets - matches).forEach { it.request(false); it.onChange = null }
                    hideRequestedAt = SystemClock.uptimeMillis()
                }
                slot = candidate
                targets = matches
                panel?.updateActionLongClick(longPressAction.takeIf { candidate.longPress != null })
                matches.forEach {
                    it.onChange = root::postInvalidateOnAnimation
                    it.request(true)
                }
                layer.alpha = 1f
                layer.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                val suppressed = matches.all { it.suppressed }
                if (!suppressed && SystemClock.uptimeMillis() - hideRequestedAt >= DRAW_TIMEOUT_MS) {
                    fail(if (confirmed) "native drawing restored" else "initial native hide not confirmed")
                    return
                }
                if (suppressed && !confirmed) {
                    LiquidGlassModule.log(Log.INFO, "X ${action.name} glass action confirmed; renderer=${if (extreme) "Glasmio" else "standard"}")
                }
                confirmed = suppressed
            } catch (error: Throwable) {
                fail("update failed", error)
            }
        }

        private fun createLayer(candidate: Slot): FrameLayout {
            val layer = object : FrameLayout(root.context) {
                override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
                    active && slot != null && alpha == 1f && super.dispatchTouchEvent(event)
            }.apply {
                alpha = WARMUP_ALPHA
                clipChildren = false
                clipToPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            val label = if (action == Action.MESSAGE) "新私信" else "发帖"
            val artwork = candidate.iconId.takeIf { it != 0 }?.let { root.context.getDrawable(it)?.mutate() }
            val button = if (extreme) {
                val bounds = checkNotNull(candidate.bounds())
                val outset = PublishGlassButton.dragOutset(root.context, minOf(bounds.width(), bounds.height()))
                GlasmioPanel(root.context, page, dark, {}, { fail("renderer failed", it) },
                    onAdd = forwardTap, actionDrawOutsetPx = outset, actionLabel = label).also {
                    it.setActionDrawable(artwork)
                    it.setSamplingEnabled(sampling)
                    panel = it
                }
            } else {
                val shared = checkNotNull(PublishGlassButton.createStandard(root.context, page, dark,
                    iconColor(), artwork, label, { forwardTap.run() },
                    if (action == Action.POST) View.OnLongClickListener { forwardLongPress() } else null))
                val glass = checkNotNull(shared.panel())
                check(glass.isRenderingSupported())
                glass.setSamplingEnabled(sampling)
                shared.host().syncExternalTheme(dark)
                standard = shared
                shared.host()
            }
            layer.addView(button, FrameLayout.LayoutParams(-1, -1))
            root.addView(layer, FrameLayout.LayoutParams(1, 1))
            return layer
        }

        private fun iconColor() = GlassConfig.selectedIconColor(if (dark) 0xffeff3f4.toInt() else 0xff0f1419.toInt())

        private fun forwardLongPress(): Boolean {
            val native = slot?.takeIf { active && root.hasWindowFocus() && page.isShown && it.suppressed }
                ?.longPress ?: return false
            return runCatching(native)
                .onSuccess { LiquidGlassModule.log(Log.INFO, "X POST glass long press forwarded to native FAB") }
                .onFailure { fail("native long press failed", it) }.isSuccess
        }

        private fun release() {
            targets.forEach {
                runCatching { it.request(false) }
                it.onChange = null
            }
            targets = emptySet()
            slot = null
            panel?.updateActionLongClick(null)
            confirmed = false
            missingDrawSince = null
            hideRequestedAt = 0L
            mount?.let {
                it.alpha = 0f
                it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
        }

        private fun fail(reason: String, error: Throwable? = null) {
            if (failed) return
            failed = true
            release()
            if (error == null) LiquidGlassModule.log(Log.WARN, "X ${action.name}: $reason; keeping native")
            else LiquidGlassModule.logErr("X ${action.name}: $reason; keeping native", error)
        }

        fun close() {
            if (observer.isAlive) observer.removeOnPreDrawListener(preDraw)
            release()
            mount?.let(root::removeView)
            mount = null
            panel = null
            standard = null
        }
    }
}
