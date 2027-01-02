package io.github.liuran001.mmliquidglass

import android.content.res.Resources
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
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object TwitterPublishGlass {
    private const val WARMUP_ALPHA = 1f / 255f
    private const val DRAW_TIMEOUT_MS = 2000L
    private val slots = WeakHashMap<Any, Slot>()
    private var resources: WeakReference<Resources>? = null
    enum class Action { POST, MESSAGE }

    private class Api(private val loader: ClassLoader, symbols: TwitterDexSymbols, runtime: TwitterComposeSymbols,
                      private val layout: TwitterLayoutSymbols) {
        private val draw = TwitterActionSymbols.draw(symbols)
        val function = layout.callbackType
        val invokeClick = TwitterDexSymbols.resolveType(TwitterDexSymbols.FUNCTION0, loader).getMethod("invoke")
        val unit = layout.unit
        val onPositioned = layout.positioned
        val onDraw = draw.modifier.reflect(loader)
        val drawContent = draw.content.reflect(loader)
        val createState = runtime.newState
        val readState = runtime.readState
        val writeState = runtime.writeState

        fun boundsOf(value: Any): Rect? = layout.boundsOf(value)?.let { box ->
            Rect(box.left.roundToInt(), box.top.roundToInt(), box.right.roundToInt(), box.bottom.roundToInt())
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

    private class Slot(val api: Api, click: Any, val action: Action = Action.POST, val iconId: Int = 0,
        val checkMessageIcon: Boolean = false) {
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

    fun install(loader: ClassLoader, symbols: TwitterDexSymbols, runtime: TwitterComposeSymbols, layout: TwitterLayoutSymbols) {
        runCatching {
            val api = Api(loader, symbols, runtime, layout)
            runCatching { installCurrent(api, loader, symbols) }
                .onFailure { LiquidGlassModule.logErr("X dynamic publish hook unavailable; keeping native", it) }
            runCatching { installMessages(api, loader, symbols) }
                .onFailure { LiquidGlassModule.logErr("X dynamic new-message hook unavailable; keeping native", it) }
            runCatching { installMessageIcons(api, loader, symbols) }
                .onFailure { LiquidGlassModule.logErr("X dynamic message-icon fallback unavailable; keeping native", it) }
        }.onFailure { LiquidGlassModule.logErr("X publish runtime unavailable; keeping native", it) }
    }

    private fun installMessages(api: Api, loader: ClassLoader, symbols: TwitterDexSymbols) {
        val entry = TwitterActionSymbols.messageBox(symbols) ?: run {
            LiquidGlassModule.log(Log.INFO, "X new-message box absent; using dynamic icon renderers")
            return
        }
        val button = entry.member.reflect(loader)
        val clickIndex = entry.parameters.indexOf(TwitterDexSymbols.FUNCTION0)
        val modifierIndex = entry.parameters.indexOf(TwitterDexSymbols.MODIFIER)
        val flagsIndex = entry.parameters.indexOf(TwitterDexSymbols.COMPOSER) + 1
        val icon = TwitterDexSymbols.unique("new-message icon", entry.properties.distinct().filter {
            it.owner.startsWith("Lcom/x/icons/") && it.type.startsWith("Lcom/x/icons/")
        }).reflect(loader).get(null)
        val iconId = drawableId(checkNotNull(icon))
        LiquidGlassModule.log(Log.INFO, "X dynamic new-message resolved: " + button.toGenericString())
        LiquidGlassModule.hookIntercept(button) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val click = chain.args[clickIndex] ?: return@hookIntercept chain.proceed()
            val native = chain.args[modifierIndex] ?: return@hookIntercept chain.proceed()
            val decorated = runCatching {
                slots.getOrPut(click) { Slot(api, click, Action.MESSAGE, iconId) }.augment(native)
            }.onFailure { LiquidGlassModule.logErr("X new-message modifier unavailable", it) }.getOrNull()
                ?: return@hookIntercept chain.proceed()
            val args = chain.args.toTypedArray()
            args[modifierIndex] = decorated
            args[flagsIndex] = (args[flagsIndex] as Int) and (0xe shl (modifierIndex * 3)).inv()
            chain.proceed(args)
        }
    }

    private class MessagePass(val click: Any, val iconId: Int, val surface: TwitterDexSymbols.Member) {
        var decorated = false
    }

    private fun installMessageIcons(api: Api, loader: ClassLoader, symbols: TwitterDexSymbols) {
        val buttons = TwitterActionSymbols.messageRenderers(symbols)
        check(buttons.isNotEmpty()) { "X message icon renderers not found" }
        val inScope = ThreadLocal<MessagePass>()
        buttons.map { it.surface }.distinct().forEach { surface ->
            val modifierIndex = surface.parameters.indexOf(TwitterDexSymbols.MODIFIER)
            val clickIndex = surface.parameters.indexOf(TwitterDexSymbols.FUNCTION0)
            val changedIndex = surface.parameters.lastIndex - 1
            val defaultIndex = surface.parameters.lastIndex
            LiquidGlassModule.hookIntercept(surface.reflect(loader)) { chain ->
                val pass = inScope.get() ?: return@hookIntercept chain.proceed()
                if (pass.surface != surface || pass.decorated || chain.args[clickIndex] !== pass.click ||
                    slots[pass.click]?.checkMessageIcon == false) return@hookIntercept chain.proceed()
                if ((chain.args[defaultIndex] as Int) and (1 shl modifierIndex) != 0) {
                    return@hookIntercept chain.proceed()
                }
                val native = chain.args[modifierIndex] ?: return@hookIntercept chain.proceed()
                val decorated = runCatching {
                    slots.getOrPut(pass.click) { Slot(api, pass.click, Action.MESSAGE, pass.iconId, true) }.augment(native)
                }.onFailure { LiquidGlassModule.logErr("X message-icon surface modifier failed", it) }.getOrNull()
                    ?: return@hookIntercept chain.proceed()
                pass.decorated = true
                val args = chain.args.toTypedArray()
                args[modifierIndex] = decorated
                args[changedIndex] = (args[changedIndex] as Int) and (0xe shl (modifierIndex * 3)).inv()
                chain.proceed(args)
            }
        }
        buttons.forEach { renderer ->
            LiquidGlassModule.hookIntercept(renderer.wrapper.reflect(loader)) { chain ->
                if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                val click = chain.args[renderer.clickIndex] ?: return@hookIntercept chain.proceed()
                val icon = chain.args[renderer.iconIndex] ?: return@hookIntercept chain.proceed()
                val iconId = runCatching { drawableId(icon) }.getOrNull() ?: return@hookIntercept chain.proceed()
                if (resources?.get() != null && !isMessageDrawable(iconId)) return@hookIntercept chain.proceed()
                if (inScope.get() != null) return@hookIntercept chain.proceed()
                inScope.set(MessagePass(click, iconId, renderer.surface))
                try { chain.proceed() } finally { inScope.remove() }
            }
        }
        LiquidGlassModule.log(Log.INFO, "X dynamic message-icon renderers resolved=" + buttons)
    }

    private fun isMessageDrawable(iconId: Int): Boolean = runCatching {
        resources?.get()?.getResourceEntryName(iconId) in setOf("ic_vector_compose_dm", "ic_vector_chat_plus")
    }.getOrDefault(false)

    private fun drawableId(icon: Any): Int = TwitterDexSymbols.unique("action drawable ID",
        icon.javaClass.declaredFields.filter {
            it.type == Int::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(it.modifiers)
        }).apply { isAccessible = true }.getInt(icon)

    private class CurrentFabPass(val tap: Any) {
        var gestures: Any? = null
    }

    private fun longPressFactory(loader: ClassLoader, target: Constructor<*>,
        plan: TwitterFabCaptures.Plan): (Any) -> Any? {
        fun capturedField(property: TwitterDexSymbols.Property) = property.reflect(loader).also { field ->
            check(Modifier.isFinal(field.modifiers) && !Modifier.isStatic(field.modifiers)) {
                "X native FAB field is not an instance capture: " + property.name
            }
        }
        val guards = plan.guards.map { capturedField(it.selector) to it }
        val arguments: List<(Any) -> Any?> = plan.arguments.mapIndexed { index, capture ->
            when (capture) {
                is TwitterFabCaptures.Value.Field -> {
                    val field = capturedField(capture.property)
                    field::get
                }
                is TwitterFabCaptures.Value.Literal -> {
                    val constant: Any = if (target.parameterTypes[index] == Byte::class.javaPrimitiveType)
                        capture.value.toByte() else capture.value
                    val read: (Any) -> Any? = { constant }
                    read
                }
                TwitterFabCaptures.Value.Receiver -> error("X unexpected FAB capture receiver")
            }
        }
        return { owner ->
            if (guards.all { (field, guard) -> guard.accepts((field.get(owner) as Number).toInt()) }) {
                target.newInstance(*arguments.map { it(owner) }.toTypedArray())
            } else null
        }
    }

    private fun installCurrent(api: Api, loader: ClassLoader, symbols: TwitterDexSymbols) {
        val resolved = TwitterActionSymbols.fab(symbols)
        val scope = resolved.scope.member.reflect(loader)
        val button = resolved.button.member.reflect(loader)
        val plus = checkNotNull(resolved.plus.reflect(loader).get(null))
        val handlerType = TwitterDexSymbols.resolveType(resolved.handler.name, loader)
        val hapticType = TwitterDexSymbols.resolveType(resolved.haptics, loader)
        val inScope = ThreadLocal<CurrentFabPass>()
        val gestureOwner = ThreadLocal<Any>()
        val longCallbacks = WeakHashMap<Any, Any>()
        val pointerInput = resolved.pointerInput.reflect(loader)
        val handlerIndex = resolved.pointerInput.parameters.indexOf(TwitterActionSymbols.POINTER_HANDLER)
        val invokeSymbol = TwitterDexSymbols.unique("publish pointer invoke", resolved.handler.functions.filter {
            it.member.name == "invoke" && it.parameters.lastOrNull() == "Lkotlin/coroutines/Continuation;"
        }).member
        var recreateLongPress: ((Any) -> Any?)? = null
        val longPress = runCatching { TwitterActionSymbols.nativeLongPress(symbols, resolved) }
            .onFailure { LiquidGlassModule.logErr("X native FAB long press resolution failed", it) }.getOrNull()
        if (longPress == null) LiquidGlassModule.log(Log.WARN, "X native FAB long press callback unresolved")
        longPress?.let { constructor ->
            runCatching {
                val target = TwitterDexSymbols.resolveType(constructor.owner, loader).getDeclaredConstructor(
                    *constructor.parameters.map { TwitterDexSymbols.resolveType(it, loader) }.toTypedArray()
                ).apply { isAccessible = true }
                runCatching {
                    val plan = symbols.fabCaptures(invokeSymbol, constructor)
                    if (plan != null) recreateLongPress = longPressFactory(loader, target, plan)
                    LiquidGlassModule.log(Log.INFO, "X native FAB long press factory resolved=" + (plan != null))
                }.onFailure { LiquidGlassModule.logErr("X native FAB long press factory unavailable", it) }
                LiquidGlassModule.hookAfter(target) { chain ->
                    val owner = gestureOwner.get() ?: return@hookAfter
                    if (chain.args.count { hapticType.isInstance(it) } != 1) return@hookAfter
                    val native = chain.thisObject ?: return@hookAfter
                    synchronized(longCallbacks) { longCallbacks[owner] = native }
                }
            }.onFailure { LiquidGlassModule.logErr("X native FAB long press hook unavailable", it) }
        }
        val invoke = invokeSymbol.reflect(loader)
        LiquidGlassModule.hookIntercept(invoke) { chain ->
            val owner = chain.thisObject ?: return@hookIntercept chain.proceed()
            val previous = gestureOwner.get()
            synchronized(longCallbacks) {
                longCallbacks.remove(owner)
            }
            gestureOwner.set(owner)
            try { chain.proceed() } finally {
                if (previous == null) gestureOwner.remove() else gestureOwner.set(previous)
            }
        }
        LiquidGlassModule.hookIntercept(pointerInput) { chain ->
            val pass = inScope.get()
            val handler = chain.args[handlerIndex]
            if (pass != null && handlerType.isInstance(handler)) pass.gestures = handler
            chain.proceed()
        }
        LiquidGlassModule.hookIntercept(scope) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val tap = chain.args[resolved.tapIndex] ?: return@hookIntercept chain.proceed()
            val previous = inScope.get()
            inScope.set(CurrentFabPass(tap))
            try { chain.proceed() } finally {
                if (previous == null) inScope.remove() else inScope.set(previous)
            }
        }
        LiquidGlassModule.log(Log.INFO, "X dynamic publish resolved: scope=" + scope.toGenericString() +
            " button=" + button.toGenericString() + " iconIndex=" + resolved.iconIndex +
            " modifierIndex=" + resolved.modifierIndex + " handler=" + handlerType.name)
        LiquidGlassModule.hookIntercept(button) { chain ->
            val icon = chain.args[resolved.iconIndex] ?: return@hookIntercept chain.proceed()
            val pass = inScope.get()?.takeIf { icon === plus }
            val iconId = if (pass == null) runCatching { drawableId(icon) }.getOrDefault(0) else 0
            val action = if (pass != null) Action.POST else if (isMessageDrawable(iconId)) Action.MESSAGE
                else return@hookIntercept chain.proceed()
            val click = pass?.tap ?: chain.args[resolved.clickIndex] ?: return@hookIntercept chain.proceed()
            val modifier = chain.args[resolved.modifierIndex] ?: return@hookIntercept chain.proceed()
            val decorated = runCatching {
                val handler = pass?.gestures
                val target = slots.getOrPut(handler ?: click) { Slot(api, click, action, iconId) }
                if (target.callback.get() !== click) target.callback = WeakReference(click)
                target.longPress = handler?.let { native ->
                    val reference = WeakReference(native)
                    val forward: () -> Unit = {
                        val current = checkNotNull(reference.get()) { "X native FAB no longer attached" }
                        val captured = synchronized(longCallbacks) { longCallbacks[current] }
                        val callback = captured ?: checkNotNull(recreateLongPress?.invoke(current)) {
                            "X native FAB long press not ready; no callback for this handler branch"
                        }
                        api.invokeClick.invoke(callback)
                        if (captured == null) LiquidGlassModule.log(Log.INFO, "X native FAB long press used handler captures")
                    }
                    forward
                }
                target.augment(modifier)
            }.onFailure { LiquidGlassModule.logErr("X dynamic publish modifier unavailable", it) }.getOrNull()
                ?: return@hookIntercept chain.proceed()
            val args = chain.args.toTypedArray()
            args[resolved.modifierIndex] = decorated
            chain.proceed(args)
        }
    }

    class Binding(private val root: FrameLayout, private val window: HostGlassOverlay, private val page: ViewGroup,
        private val action: Action, night: Boolean, private val extreme: Boolean) {
        private val overlay = window.content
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

        init {
            resources = WeakReference(root.resources)
            observer.addOnPreDrawListener(preDraw)
        }

        fun setNight(night: Boolean) {
            panel?.updateButton(night)
            if (dark == night) return
            dark = night
            standard?.host()?.syncExternalTheme(night)
            standard?.icon()?.setColorFilter(iconColor(), PorterDuff.Mode.SRC_ATOP)
        }

        fun refreshBackdrop() {
            panel?.refreshBackdrop()
            standard?.panel()?.invalidate()
        }

        fun setActive(enabled: Boolean) {
            if (active == enabled) return
            active = enabled
            if (!enabled) release()
        }

        fun update() {
            if (!active || failed || !root.hasWindowFocus()) return
            if (!window.isAligned()) {
                if (mount != null) release()
                return
            }
            try {
                root.getLocationInWindow(origin)
                val candidates = slots.values.mapNotNull { candidate ->
                    if (candidate.action != action) return@mapNotNull null
                    if (candidate.checkMessageIcon && !isMessageDrawable(candidate.iconId)) return@mapNotNull null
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
                if (target == null || !page.isShown) {
                    if (!missingLogged && action == Action.MESSAGE && page.isShown) {
                        missingLogged = true
                        LiquidGlassModule.log(Log.INFO, "X MESSAGE awaiting native button position")
                    }
                    release()
                    return
                }
                missingLogged = false
                val (candidate, nativeBounds) = target
                val bounds = if (action == Action.POST) publishBounds(nativeBounds, density) else nativeBounds
                if (!window.coversHostBounds(nativeBounds) || !window.coversHostBounds(bounds)) {
                    release()
                    return
                }
                val matches = candidates.map { it.first }.toSet()
                val layer = mount ?: createLayer(candidate).also { mount = it }
                val outset = if (extreme) PublishGlassButton.dragOutset(root.context, minOf(bounds.width(), bounds.height()))
                    else checkNotNull(standard).host().shadowPad()
                panel?.updateActionOutset(outset)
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
                panel?.updateActionLongClick(longPressAction.takeIf { action == Action.POST })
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

        private fun publishBounds(bounds: Rect, density: Float): Rect {
            val scale = GlassConfig.pubScale.takeIf { it.isFinite() }?.coerceIn(0.5f, 2f) ?: 1f
            val width = (bounds.width() * scale).roundToInt().coerceIn(1, root.width)
            val height = (bounds.height() * scale).roundToInt().coerceIn(1, root.height)
            val right = (bounds.right - (GlassConfig.pubSideDp.coerceIn(0, 64) * density).roundToInt())
                .coerceIn(width, root.width)
            val bottom = (bounds.bottom - (GlassConfig.pubBottomDp.coerceIn(0, 48) * density).roundToInt())
                .coerceIn(height, root.height)
            return Rect(right - width, bottom - height, right, bottom)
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
                    panel = it
                }
            } else {
                val shared = checkNotNull(PublishGlassButton.createStandard(root.context, page, dark,
                    iconColor(), artwork, label, { forwardTap.run() },
                    if (action == Action.POST) View.OnLongClickListener { forwardLongPress() } else null))
                val glass = checkNotNull(shared.panel())
                check(glass.isRenderingSupported())
                shared.host().syncExternalTheme(dark)
                standard = shared
                shared.host()
            }
            layer.addView(button, FrameLayout.LayoutParams(-1, -1))
            overlay.addView(layer, FrameLayout.LayoutParams(1, 1))
            return layer
        }

        private fun iconColor() = GlassConfig.selectedIconColor(if (dark) 0xffeff3f4.toInt() else 0xff0f1419.toInt())

        private fun forwardLongPress(): Boolean {
            if (action != Action.POST || !active) return false
            val target = slot?.takeIf { root.hasWindowFocus() && page.isShown && it.suppressed }
            val native = target?.longPress
            if (native == null) {
                LiquidGlassModule.log(Log.INFO, "X POST glass long press skipped: no active native callback")
            } else {
                runCatching(native)
                    .onSuccess { LiquidGlassModule.log(Log.INFO, "X POST glass long press forwarded to native FAB") }
                    .onFailure { LiquidGlassModule.logErr("X POST glass long press not forwarded; keeping glass", it) }
            }
            return true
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
            active = false
            if (observer.isAlive) observer.removeOnPreDrawListener(preDraw)
            release()
            mount?.let(overlay::removeView)
            mount = null
            panel = null
            standard = null
        }
    }
}
