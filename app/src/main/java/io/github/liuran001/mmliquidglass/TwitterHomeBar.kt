package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object TwitterHomeBar {
    private const val KEY = "twitter"
    private const val VERSION = 312490001L
    private const val SLOT_GROUP = 0x32580001
    private const val COMPACT_SLOT_GROUP = 0x32580002
    private const val GUARD_MS = 250L
    private const val DRAW_TIMEOUT_MS = 2000L
    private const val WARMUP_ALPHA = 1f / 255f
    private const val ACCENT = 0xff1d9bf0.toInt()
    private val tabNames = listOf("HOME", "EXPLORE", "GROK", "NOTIFICATIONS", "DM")
    private val main = Handler(Looper.getMainLooper())
    private val slots = mutableSetOf<Slot>()
    private var binding: Binding? = null
    private var bindingSequence = 0
    private var drawerState: WeakReference<Any>? = null
    private var drawerIsOpen: Method? = null
    private var grokInput: GrokInput? = null

    private data class Tab(val value: Enum<*>, val title: Int, val selectedIcon: Int, val icon: Int, val badge: Int)
    private data class Model(val tabs: List<Tab>, val selected: Enum<*>, val click: Any)
    private class ChromePass(val composer: Any, val hide: Boolean) {
        var seen = false
        var hidden = false
    }

    private class CompactPass(val composer: Any, val model: Model?) {
        var slot: Slot? = null
        var hide = false
    }

    private class GrokInput(loader: ClassLoader, private val api: HostApi) : InvocationHandler {
        private val modifier = loader.loadClass("androidx.compose.ui.Modifier")
        private val callbackType = loader.loadClass("kotlin.jvm.functions.Function1")
        private val unit = loader.loadClass("kotlin.Unit").getField("a").get(null)
        private val layout = loader.loadClass("androidx.compose.ui.layout.n")
        private val coordinateType = loader.loadClass("androidx.compose.ui.layout.h0")
        private val attached = coordinateType.getMethod("A")
        private val bounds = layout.getMethod("f", coordinateType, Boolean::class.javaPrimitiveType!!)
        private val bottom = loader.loadClass("androidx.compose.ui.geometry.b").getField("d")
        private val positioned = layout.getMethod("t", modifier, callbackType)
        private val padding = loader.loadClass("androidx.compose.foundation.layout.c").getMethod("I", modifier,
            Float::class.javaPrimitiveType!!, Float::class.javaPrimitiveType!!,
            Float::class.javaPrimitiveType!!, Float::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!)
        private val tag = loader.loadClass("androidx.compose.ui.platform.i0").getDeclaredMethod("w", modifier, String::class.java)
        private val input = loader.loadClass("ai.x.grok.conversation.input.i1")
            .getDeclaredMethod("invoke", Any::class.java, Any::class.java)
        private val scope = ThreadLocal<Boolean>()
        private val state = api.newState.newInstance(0)
        private val callback = Proxy.newProxyInstance(loader, arrayOf(callbackType), this)
        private var coordinates: WeakReference<Any>? = null
        private var lift = 0

        fun install() {
            LiquidGlassModule.hookIntercept(input) { chain ->
                if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                val previous = scope.get()
                scope.set(true)
                try { chain.proceed() } finally {
                    if (previous == null) scope.remove() else scope.set(previous)
                }
            }
            LiquidGlassModule.hookIntercept(tag) { chain ->
                if (scope.get() != true || chain.args[1] != "chat_text_input") return@hookIntercept chain.proceed()
                val adjusted = runCatching {
                    val dp = (api.readState.invoke(state) as Int) / 100f
                    val outer = positioned.invoke(null, chain.args[0], callback)
                    if (dp > 0f) padding.invoke(null, outer, 0f, 0f, 0f, dp, 0) else outer
                }.getOrNull() ?: return@hookIntercept chain.proceed()
                chain.proceed(arrayOf(adjusted, chain.args[1]))
            }
        }

        fun update(glassTop: Int?, density: Float) {
            val inputBottom = if (glassTop == null) null else runCatching {
                val value = coordinates?.get() ?: return@runCatching null
                if (attached.invoke(value) != true) return@runCatching null
                bottom.getFloat(bounds.invoke(null, value, false)).takeIf { it.isFinite() }
            }.getOrNull()
            val next = if (glassTop != null && inputBottom != null) {
                ((inputBottom - glassTop + 4f * density) / density * 100f).roundToInt().coerceIn(0, 9600)
            } else 0
            if (next == lift) return
            api.writeState.invoke(state, next)
            lift = next
            LiquidGlassModule.log(Log.INFO, "X Grok input clearance=${next / 100f}dp")
        }

        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? = when (method.name) {
            "invoke" -> { args?.get(0)?.let { coordinates = WeakReference(it) }; unit }
            "equals" -> proxy === args?.get(0)
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "SuperLiquid X Grok input coordinates"
            else -> null
        }
    }

    private class Slot(val api: HostApi) : InvocationHandler {
        val state = api.newState.newInstance(0)
        var model: Model? = null
        var suppressed = false
        var compactHeight: Any? = null
        var keepNativeReserve = false
        var hostVisible = true
        var hostPasses = 0
        var suppressionPasses = 0
        val offset: Int? get() = compactHeight?.let { (api.stateValue.invoke(it) as Number).toInt() }
        val isHidden: Boolean get() = suppressed && (keepNativeReserve || (offset ?: 0) == 0)
        private val revision: Int get() = api.readState.invoke(state) as Int
        val requested: Boolean get() = (revision and 1) == 1

        fun request(hide: Boolean) {
            val current = revision
            if (((current and 1) == 1) == hide) return
            suppressed = false
            api.writeState.invoke(state, current + 1)
        }

        fun refreshRequest() {
            val current = revision
            if ((current and 1) == 1) api.writeState.invoke(state, current + 2)
        }

        fun recordPass(hide: Boolean): Boolean {
            hostPasses++
            if (hide) suppressionPasses++
            return hide
        }

        val observer: Any = Proxy.newProxyInstance(api.observer.classLoader, arrayOf(api.observer), this)

        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? =
            when (method.name) {
                "f" -> { slots.add(this); binding?.schedule(); null }
                "c", "g" -> { slots.remove(this); binding?.schedule(); null }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                "toString" -> "SuperLiquid X navigation slot"
                else -> null
            }
    }

    private class HostApi(private val loader: ClassLoader) {
        private fun type(name: String) = Class.forName(name, false, loader)
        private val slot = type("ai.x.grok.bots.cards.p5")
        private val composer = type("androidx.compose.runtime.o0")
        private val state = type("androidx.compose.runtime.t1")
        private val landing = type("com.x.main.api.landing.x0")
        private val badge = type("com.x.main.api.landing.n1")
        private val tab = type("com.x.navigation.bf")
        private val artwork = type("com.x.main.f")
        private val icon = type("com.x.icons.b")
        private val idleUpload = type("com.x.upload.d")
        private val upload = type("com.x.upload.e")
        private val composable = type("androidx.compose.runtime.internal.h")
        private val function0 = type("kotlin.jvm.functions.Function0")
        private val function1 = type("kotlin.jvm.functions.Function1")
        private val int = Int::class.javaPrimitiveType!!
        private val bool = Boolean::class.javaPrimitiveType!!
        private val branch = slot.getField("a")
        private val landingArg = slot.getField("c")
        private val hiddenArg = slot.getField("d")
        private val selectedArg = slot.getField("f")
        private val uploadArg = slot.getField("g")
        private val clickArg = slot.getField("h")
        private val tabs = landing.getField("d")
        private val count = badge.getField("a")
        private val title = artwork.getDeclaredMethod("d", tab).apply { isAccessible = true }
        private val filled = artwork.getDeclaredMethod("e", tab).apply { isAccessible = true }
        private val outline = artwork.getDeclaredMethod("f", tab).apply { isAccessible = true }
        private val drawable = icon.getField("a")
        val invoke = slot.getDeclaredMethod("invoke", Any::class.java, Any::class.java)
        val chrome = type("com.x.main.n0").getDeclaredMethod("q", landing, bool, Map::class.java, tab,
            upload, bool, function1, function1, function1, function0, composable,
            type("androidx.compose.runtime.Composer"), int).apply { isAccessible = true }
        val observer = type("androidx.compose.runtime.r2")
        val empty: Any = type("androidx.compose.runtime.m").getField("a").get(null)!!
        val start = composer.getMethod("k0", int)
        val end = composer.getMethod("u", bool)
        val remembered = composer.getMethod("V")
        val remember = composer.getMethod("v0", Any::class.java)
        val newState = state.getConstructor(int)
        val readState = state.getMethod("j")
        val writeState = state.getMethod("k", int)
        val stateValue = type("androidx.compose.runtime.i3").getMethod("getValue")
        val click = function1.getMethod("invoke", Any::class.java)

        init {
            slot.getDeclaredConstructor(landing, bool, Map::class.java, tab, upload,
                function1, function1, function1, function0, composable)
        }

        fun isRegular(target: Any) = branch.getByte(target).toInt() == 6

        fun model(target: Any): Model? {
            if (hiddenArg.getBoolean(target) || !idleUpload.isInstance(uploadArg.get(target))) return null
            return model(landingArg.get(target), selectedArg.get(target), clickArg.get(target))
        }

        fun model(landingValue: Any?, selection: Any?, callback: Any?): Model? {
            val entries = tabs.get(landingValue) as? Map<*, *> ?: return null
            val selected = selection as? Enum<*> ?: return null
            if (entries.keys.map { (it as? Enum<*>)?.name } != tabNames || selected !in entries.keys) return null
            val items = entries.map { (key, value) ->
                if (key !is Enum<*> || !tab.isInstance(key) || !badge.isInstance(value)) return null
                Tab(key, title.invoke(null, key) as Int, drawable.getInt(filled.invoke(null, key)),
                    drawable.getInt(outline.invoke(null, key)), count.getInt(value))
            }
            if (items.any { it.title == 0 || it.icon == 0 || it.selectedIcon == 0 }) return null
            val tabClick = callback?.takeIf(function1::isInstance) ?: return null
            return Model(items, selected, tabClick)
        }

        fun rememberCompactSlot(currentComposer: Any): Slot {
            start.invoke(currentComposer, COMPACT_SLOT_GROUP)
            return try {
                val existing = remembered.invoke(currentComposer)
                if (existing === empty) Slot(this).also { remember.invoke(currentComposer, it.observer) }
                else Proxy.getInvocationHandler(existing) as Slot
            } finally {
                end.invoke(currentComposer, false)
            }
        }
    }

    private class CompactApi(private val loader: ClassLoader) {
        private fun type(name: String) = Class.forName(name, false, loader)
        private val composer = type("androidx.compose.runtime.Composer")
        private val composable = type("androidx.compose.runtime.internal.h")
        private val modifier = type("androidx.compose.ui.Modifier")
        private val exit = type("androidx.compose.animation.v1")
        private val tabContent = type("com.x.main.q")
        private val uploadContent = type("com.x.main.p")
        private val navContent = type("com.x.ui.common.n3")
        private val idleUpload = type("com.x.upload.d")
        private val branch = tabContent.getField("a")
        private val landing = tabContent.getField("b")
        private val selected = tabContent.getField("c")
        private val callback = tabContent.getField("e")
        private val upload = uploadContent.getField("b")
        private val key = composable.getField("a")
        private val block = composable.getField("c")
        private val int = Int::class.javaPrimitiveType!!
        private val bool = Boolean::class.javaPrimitiveType!!
        val chrome = type("com.x.ui.common.q3").getDeclaredMethod("a", composable,
            type("dev.chrisbanes.haze.e1"), type("kotlin.jvm.functions.Function1"), modifier,
            composable, bool, bool, bool, composable, composer, int)
        val height = type("androidx.compose.animation.core.g").getDeclaredMethod("c", int,
            type("androidx.compose.animation.core.y"), composer, int, int)
        val visibility = type("androidx.compose.animation.p").getDeclaredMethod("h",
            type("androidx.compose.foundation.layout.g0"), bool, modifier, type("androidx.compose.animation.u1"),
            exit, String::class.java, composable, composer, int, int)
        val noExit: Any = checkNotNull(exit.getField("b").get(null))
        val landingChrome: Method = type("com.x.main.n0").declaredMethods.single {
            it.name == "h" && it.parameterCount == 34 &&
                it.parameterTypes[0] == type("com.x.main.api.landing.x0") &&
                it.parameterTypes[11] == type("com.x.navigation.bf") && it.parameterTypes[31] == composer
        }

        fun tabBlock(value: Any?): Any? = composableBlock(value, 0x031d8056, tabContent)
            ?.takeIf { branch.getByte(it).toInt() == 0 }

        fun model(api: HostApi, target: Any, uploadValue: Any?): Model? {
            val uploadBlock = composableBlock(uploadValue, 0xacff7c7a.toInt(), uploadContent) ?: return null
            if (!idleUpload.isInstance(upload.get(uploadBlock))) return null
            return api.model(landing.get(target), selected.get(target), callback.get(target))
        }

        fun isNavigation(value: Any?): Boolean = composableBlock(value, 0x083c6017, navContent) != null

        private fun composableBlock(value: Any?, expectedKey: Int, expectedType: Class<*>): Any? {
            if (!composable.isInstance(value) || key.getInt(value) != expectedKey) return null
            return block.get(value)?.takeIf(expectedType::isInstance)
        }
    }

    private fun installCompact(loader: ClassLoader, api: HostApi) {
        val compact = CompactApi(loader)
        val activePass = ThreadLocal<CompactPass>()
        val slotsByComposer = WeakHashMap<Any, WeakReference<Slot>>()
        fun syncSkippedLayout(composer: Any, model: Model?) {
            val existing = slotsByComposer[composer]?.get() ?: return
            if (existing !in slots || existing.model == model) return
            val oldSelection = existing.model?.selected
            existing.model = model
            if (oldSelection != model?.selected) {
                LiquidGlassModule.log(Log.INFO, "X selection updated outside layout: ${model?.selected?.name}")
                existing.refreshRequest()
            }
            binding?.schedule()
        }
        LiquidGlassModule.hookIntercept(compact.height) { chain ->
            val pass = activePass.get()
            if (pass == null || pass.slot != null || pass.composer !== chain.args[2] ||
                chain.args[3] != 384 || chain.args[4] != 8) return@hookIntercept chain.proceed()
            val slot = api.rememberCompactSlot(pass.composer)
            pass.slot = slot
            slotsByComposer[pass.composer] = WeakReference(slot)
            if (slot.model != pass.model) {
                slot.model = pass.model
                binding?.schedule()
            }
            pass.hide = slot.recordPass(slot.requested && pass.model != null && binding?.canSuppress(slot) == true)
            val keepNativeReserve = pass.model?.selected?.name == "GROK"
            if (slot.keepNativeReserve != keepNativeReserve) {
                slot.keepNativeReserve = keepNativeReserve
                binding?.schedule()
            }
            val result = if (pass.hide && !keepNativeReserve && chain.args[0] != 0) {
                val args = chain.args.toTypedArray()
                args[0] = 0
                chain.proceed(args)
            } else chain.proceed()
            slot.compactHeight = result
            result
        }
        LiquidGlassModule.hookIntercept(compact.visibility) { chain ->
            val pass = activePass.get() ?: return@hookIntercept chain.proceed()
            val slot = pass.slot ?: return@hookIntercept chain.proceed()
            if (pass.composer !== chain.args[7] || !compact.isNavigation(chain.args[6])) {
                return@hookIntercept chain.proceed()
            }
            val hostVisible = chain.args[1] == true
            val hide = pass.hide
            val result = if (hide) {
                val args = chain.args.toTypedArray()
                args[1] = false
                args[4] = compact.noExit
                args[8] = (args[8] as Int) and (0x30 or 0xe000).inv()
                chain.proceed(args)
            } else chain.proceed()
            if (slot.suppressed != hide || slot.hostVisible != hostVisible) {
                slot.suppressed = hide
                slot.hostVisible = hostVisible
                binding?.schedule()
            }
            result
        }
        var logged = false
        LiquidGlassModule.hookIntercept(compact.chrome) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val target = compact.tabBlock(chain.args[0]) ?: return@hookIntercept chain.proceed()
            val composer = chain.args[9] ?: return@hookIntercept chain.proceed()
            val model = runCatching { compact.model(api, target, chain.args[4]) }.getOrNull()
            if (!logged) {
                logged = true
                LiquidGlassModule.log(Log.INFO, "X 56dp navigation matched; model=${if (model != null) "ready" else "unavailable"}")
            }
            val previous = activePass.get()
            val pass = CompactPass(composer, model)
            activePass.set(pass)
            try {
                chain.proceed().also {
                    if (pass.slot == null) syncSkippedLayout(composer, model)
                }
            } finally {
                if (previous == null) activePass.remove() else activePass.set(previous)
            }
        }
        LiquidGlassModule.hookAfter(compact.landingChrome) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper() || chain.args[4] == true) return@hookAfter
            val composer = chain.args[31] ?: return@hookAfter
            val existing = slotsByComposer[composer]?.get() ?: return@hookAfter
            val model = existing.model ?: return@hookAfter
            val selection = chain.args[11] as? Enum<*> ?: return@hookAfter
            if (model.selected != selection && model.tabs.any { it.value == selection }) {
                syncSkippedLayout(composer, model.copy(selected = selection))
            }
        }
    }

    @JvmStatic fun install(loader: ClassLoader) {
        try {
            val api = HostApi(loader)
            runCatching { GrokInput(loader, api).also { it.install() } }
                .onSuccess { grokInput = it }
                .onFailure { LiquidGlassModule.logErr("X Grok input hook unavailable", it) }
            TwitterPublishGlass.install(loader)
            runCatching { installDrawer(loader) }
                .onFailure { LiquidGlassModule.logErr("X drawer state unavailable", it) }
            try {
                installCompact(loader, api)
            } catch (error: Throwable) {
                LiquidGlassModule.logErr("X 56dp navigation hook unavailable; keeping native", error)
            }
            val activePass = ThreadLocal<ChromePass>()
            LiquidGlassModule.hookIntercept(api.chrome) { chain ->
                val pass = activePass.get()
                if (pass == null || pass.seen || pass.composer !== chain.args[11]) {
                    chain.proceed()
                } else {
                    pass.seen = true
                    if (!pass.hide || chain.args[5] != false) chain.proceed()
                    else {
                        val args = chain.args.toTypedArray()
                        args[1] = true
                        chain.proceed(args).also { pass.hidden = true }
                    }
                }
            }
            LiquidGlassModule.hookIntercept(api.invoke) { chain ->
                val target = chain.thisObject
                if (target == null || Looper.myLooper() != Looper.getMainLooper() || !api.isRegular(target)) {
                    return@hookIntercept chain.proceed()
                }
                val composer = chain.args[0] ?: return@hookIntercept chain.proceed()
                val flags = chain.args[1] as Int
                val model = runCatching { api.model(target) }.getOrNull()
                api.start.invoke(composer, SLOT_GROUP)
                try {
                    val existing = api.remembered.invoke(composer)
                    val slot = if (existing === api.empty) Slot(api).also { api.remember.invoke(composer, it.observer) }
                        else Proxy.getInvocationHandler(existing) as Slot
                    val changed = slot.model != model
                    slot.model = model
                    val pass = ChromePass(composer,
                        slot.recordPass(slot.requested && model != null && binding?.canSuppress(slot) == true))
                    val previous = activePass.get()
                    activePass.set(pass)
                    try {
                        chain.proceed(arrayOf(composer, flags or 1)).also {
                            val suppressed = if (pass.seen) pass.hidden else slot.suppressed && pass.hide
                            if (slot.suppressed != suppressed) {
                                LiquidGlassModule.log(Log.INFO, "X dock entered ${if (suppressed) "glass" else "native"} branch")
                                slot.suppressed = suppressed
                                binding?.schedule()
                            } else if (changed) binding?.schedule()
                        }
                    } finally {
                        if (previous == null) activePass.remove() else activePass.set(previous)
                    }
                } finally {
                    api.end.invoke(composer, false)
                }
            }
        } catch (error: Throwable) {
            LiquidGlassModule.logErr("X regular navigation hook unavailable; keeping native", error)
        }
    }

    private fun installDrawer(loader: ClassLoader) {
        val state = loader.loadClass("com.x.main.drawer.e0")
        val method = loader.loadClass("com.x.main.n0").getDeclaredMethod("d", state,
            loader.loadClass("androidx.compose.runtime.Composer"), Int::class.javaPrimitiveType!!)
        drawerIsOpen = state.getMethod("isOpen")
        LiquidGlassModule.hookAfter(method) { chain ->
            if (Looper.myLooper() == Looper.getMainLooper()) {
                val next = chain.args[0]
                if (next != null && drawerState?.get() !== next) {
                    drawerState = WeakReference(next)
                    binding?.schedule()
                }
            }
        }
    }

    @JvmStatic fun onHomeResume(activity: Activity) {
        if (binding?.activity === activity) { binding?.schedule(); return }
        binding?.close()
        binding = null
        val version = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).longVersionCode }.getOrNull()
        if (version != VERSION) return
        val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        binding = Binding(activity, root, ++bindingSequence).also { it.schedule() }
    }

    @JvmStatic fun onPause(activity: Activity) {
        if (binding?.activity !== activity) return
        binding?.close()
        binding = null
    }

    @JvmStatic fun refreshConfig() {
        main.post { binding?.refresh() }
    }

    private class Binding(val activity: Activity, private val root: FrameLayout, private val id: Int) : View.OnAttachStateChangeListener {
        private val startedAt = SystemClock.uptimeMillis()
        private var dock: Dock? = null
        private var slot: Slot? = null
        private var mountSequence = 0
        private var rendererDrawn = false
        private var ready = false
        private var retryAt = 0L
        private var requestedAt = 0L
        private var lastRetry = 0L
        private var retries = 0
        private var passesAtRequest = 0
        private var suppressionPassesAtRequest = 0
        private var confirmed = false
        private var stage: String? = null
        private var configDirty = false
        private val observer = root.viewTreeObserver
        private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { schedule() }
        private var drawerOpen = false
        private val drawerGuard = ViewTreeObserver.OnPreDrawListener { updateDrawer(); true }
        private val pulse = object : Runnable {
            override fun run() {
                try { update() } catch (error: Throwable) {
                    fallback("renderer or host state failed")
                    LiquidGlassModule.logErr("X glass update failed", error)
                } finally {
                    if (binding === this@Binding) main.postDelayed(this, GUARD_MS)
                }
            }
        }

        init {
            root.addOnAttachStateChangeListener(this)
            observer.addOnWindowFocusChangeListener(focusListener)
            observer.addOnPreDrawListener(drawerGuard)
            report("binding started; focused=${root.hasWindowFocus()}")
        }

        fun schedule() { main.removeCallbacks(pulse); main.post(pulse) }

        fun refresh() {
            retryAt = 0L
            configDirty = true
            schedule()
        }

        fun canSuppress(candidate: Slot): Boolean = ready && slot === candidate && GlassConfig.enabled &&
            GlassConfig.extremePerformance == dock?.extreme && root.isAttachedToWindow && root.hasWindowFocus()

        private fun updateDrawer() {
            val state = drawerState?.get()
            val open = state != null && runCatching { drawerIsOpen?.invoke(state) == true }.getOrDefault(false)
            if (drawerOpen == open) return
            drawerOpen = open
            if (open) {
                dock?.setPresented(false, concealed = true)
                grokInput?.update(null, root.resources.displayMetrics.density)
            }
            report("drawer ${if (open) "opened" else "closed"}")
            schedule()
        }

        private fun update() {
            val candidates = slots.filter { it.model != null }
            val next = candidates.singleOrNull()
            val model = next?.model
            val page = (0 until root.childCount).map(root::getChildAt).filterIsInstance<ViewGroup>()
                .singleOrNull { it.javaClass.name == "androidx.compose.ui.platform.ComposeView" && it.isShown }
            val blocked = when {
                next == null || model == null -> "eligible Compose slots=${candidates.size}"
                page == null -> "Compose page unavailable"
                !GlassConfig.enabled -> "disabled"
                !root.isAttachedToWindow -> "window detached"
                !root.isHardwareAccelerated || root.width <= 0 || root.height <= 0 -> "window not drawable"
                root.width / root.resources.displayMetrics.density >= 600f || activity.isInMultiWindowMode -> "unsupported window"
                else -> null
            }
            if (blocked != null || next == null || model == null || page == null) {
                trace("waiting: $blocked")
                clear()
                return
            }
            val now = SystemClock.uptimeMillis()
            if (dock != null && (slot !== next || dock?.page !== page || dock?.extreme != GlassConfig.extremePerformance)) {
                trace("clearing: Compose slot, page, or renderer changed")
                clear()
            }
            if (!root.hasWindowFocus()) {
                dock?.setPresented(false)
                if (requestedAt > 0L) report("handoff interrupted by window focus loss; ${evidence(now)}")
                releaseSuppression()
                trace("waiting: X window not focused")
                return
            }
            if (now < retryAt) {
                trace("waiting: fallback cooldown")
                return
            }
            slot = next
            val current = dock ?: Dock(this, page, model, now).also {
                dock = it
                mountSequence++
                report("renderer mounted; path=${if (next.compactHeight != null) "56dp" else "80dp"}; extreme=${it.extreme}")
            }
            current.update(model, configDirty)
            configDirty = false
            val drawn = current.drawn()
            if (current.failed() || (!drawn && now - current.createdAt >= DRAW_TIMEOUT_MS)) {
                fallback(if (confirmed) "renderer lost; native restored" else "renderer never became ready; native kept")
                return
            }
            val hidden = drawn && next.requested && next.isHidden
            val presented = hidden && next.hostVisible && !drawerOpen
            current.setPresented(presented, concealed = drawerOpen)
            val ime = root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
            val grokTop = if (presented && !ime && model.selected.name == "GROK") current.topInWindow() else null
            grokInput?.update(grokTop, root.resources.displayMetrics.density)
            if (!drawn) {
                trace("waiting: renderer first draw")
                return
            }
            if (!rendererDrawn) {
                rendererDrawn = true
                report("renderer first draw after ${now - current.createdAt} ms")
            }
            if (!hidden) {
                if (confirmed) {
                    report("native suppression lost; ${evidence(now)}", Log.WARN)
                    confirmed = false
                    requestedAt = 0L
                }
                if (requestedAt == 0L) {
                    requestedAt = now
                    lastRetry = now
                    retries = 0
                    passesAtRequest = next.hostPasses
                    suppressionPassesAtRequest = next.suppressionPasses
                }
                trace(if (next.suppressed) "waiting: native offset to settle" else "waiting: host to acknowledge suppression")
                if (now - requestedAt >= DRAW_TIMEOUT_MS) {
                    fallback("suppression not confirmed")
                    return
                }
                if (next.requested && !next.suppressed && now - lastRetry >= GUARD_MS) {
                    lastRetry = now
                    retries++
                    next.refreshRequest()
                }
            } else {
                if (!confirmed) {
                    confirmed = true
                    report("suppression branch confirmed; ${evidence(now)}")
                }
                trace(when {
                    drawerOpen -> "hidden: drawer open"
                    next.hostVisible -> "presented: ${model.selected.name}"
                    else -> "hidden: host visibility off"
                })
            }
            ready = true
            if (!next.requested) {
                report("native suppression requested; selected=${model.selected.name}")
                next.request(true)
            }
        }

        private fun trace(next: String) {
            if (stage == next) return
            stage = next
            report(next)
        }

        private fun report(message: String, priority: Int = Log.INFO) {
            LiquidGlassModule.log(priority, "X dock [$id/$mountSequence +${SystemClock.uptimeMillis() - startedAt}ms] $message")
        }

        private fun evidence(now: Long): String {
            val active = slot ?: return "no active slot"
            val elapsed = if (requestedAt > 0L) now - requestedAt else 0L
            val offset = runCatching { active.offset?.toString() ?: "n/a" }.getOrDefault("unreadable")
            return "elapsed=${elapsed}ms retries=$retries hostPasses=${active.hostPasses - passesAtRequest} " +
                "suppressionPasses=${active.suppressionPasses - suppressionPassesAtRequest} " +
                "hostVisible=${active.hostVisible} suppressed=${active.suppressed} " +
                "keepNativeReserve=${active.keepNativeReserve} offset=$offset"
        }

        private fun fallback(reason: String) {
            val now = SystemClock.uptimeMillis()
            retryAt = now + 3000L
            try {
                report("fallback: $reason; ${evidence(now)}", Log.WARN)
            } finally {
                clear()
            }
        }

        private fun releaseSuppression() {
            ready = false
            confirmed = false
            requestedAt = 0L
            lastRetry = 0L
            slot?.request(false)
            grokInput?.update(null, root.resources.displayMetrics.density)
        }

        private fun clear() {
            try {
                releaseSuppression()
            } finally {
                slot = null
                dock?.close()
                dock = null
                rendererDrawn = false
            }
        }

        fun close() {
            main.removeCallbacks(pulse)
            root.removeOnAttachStateChangeListener(this)
            val currentObserver = root.viewTreeObserver
            setOf(observer, currentObserver).filter { it.isAlive }.forEach {
                it.removeOnWindowFocusChangeListener(focusListener)
                it.removeOnPreDrawListener(drawerGuard)
            }
            trace("binding stopped: activity paused or root detached")
            clear()
        }

        override fun onViewAttachedToWindow(view: View) { schedule() }
        override fun onViewDetachedFromWindow(view: View) { onPause(activity) }

        private fun activate(tab: Enum<*>) {
            val active = slot ?: return
            val model = active.model ?: return
            if (!canSuppress(active) || !active.hostVisible || drawerOpen) return
            try {
                if (active.requested && active.isHidden && model.tabs.any { it.value == tab }) active.api.click.invoke(model.click, tab)
            } catch (error: Throwable) {
                LiquidGlassModule.logErr("X native action failed", error)
                fallback("native action unavailable")
            }
        }

        private class Dock(owner: Binding, val page: ViewGroup, model: Model, val createdAt: Long) {
            private val root = owner.root
            private val ownerActivity = owner.activity
            private val context = root.context
            private val density = context.resources.displayMetrics.density
            val extreme = GlassConfig.extremePerformance
            private var interactive = false
            private val mount = object : FrameLayout(context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean = interactive && super.dispatchTouchEvent(event)
            }.apply { clipChildren = false; clipToPadding = false }
            private val lane = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
            private val row = object : LinearLayout(context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean = !extreme && super.dispatchTouchEvent(event)
            }.apply { orientation = LinearLayout.HORIZONTAL }
            private val night get() = context.resources.configuration.uiMode and 0x30 == 0x20
            private val cells = model.tabs.associate { tab ->
                tab.value to Cell(owner.activity, tab).apply {
                    setOnClickListener { owner.activate(tab.value) }
                    row.addView(this, LinearLayout.LayoutParams(0, -1, 1f))
                }
            }
            private var standard: LiquidGlassInstaller.StandardTabBinding? = null
            private var glasmio: GlasmioNavigationInstaller? = null
            private var publish: TwitterPublishGlass.Binding? = null
            private var installed = false
            private var standardTop = 0

            private fun dp(value: Number) = (value.toFloat() * density).roundToInt()

            fun update(model: Model, refresh: Boolean) {
                model.tabs.forEach { tab -> cells.getValue(tab.value).update(tab.badge, tab.value == model.selected, night) }
                if (!installed) {
                    setPresented(false)
                    root.addView(mount, FrameLayout.LayoutParams(-1, -1))
                    mount.addView(lane, FrameLayout.LayoutParams(1, -1))
                    if (extreme) {
                        row.alpha = 0f
                        row.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        lane.addView(row, FrameLayout.LayoutParams(-1, dp(52), Gravity.BOTTOM))
                        glasmio = LiquidGlassInstaller.installGlasmio(lane, page, row)
                    } else {
                        standard = checkNotNull(LiquidGlassInstaller.installStandardTabs(lane, row, page))
                    }
                    RuntimeTabCatalog.watch(row, KEY)
                }
                if (!installed || refresh) {
                    TabLayoutApplier.apply(row, KEY)
                    standard?.onTabsChanged()
                    standard?.refresh()
                }
                installed = true
                val nav = root.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
                val rect = Rect()
                val decor = Rect()
                val inset = if (nav > 0 && root.getGlobalVisibleRect(rect) &&
                    ownerActivity.window.decorView.getGlobalVisibleRect(decor))
                    (rect.bottom - decor.bottom + nav).coerceIn(0, nav) else 0
                val bottom = inset + dp(GlassConfig.barOffsetDp)
                val offsetX = dp(GlassConfig.barOffsetXDp)
                val laneWidth = (root.width - dp(76)).coerceAtLeast(1)
                val laneParams = lane.layoutParams as FrameLayout.LayoutParams
                if (laneParams.width != laneWidth) {
                    laneParams.width = laneWidth
                    lane.layoutParams = laneParams
                }
                if (extreme) {
                    val maxOffset = dp(10)
                    val selected = cells[model.selected]
                    val selectedIndex = (0 until TabBarBridge.tabCount(row)).firstOrNull {
                        TabBarBridge.tabAt(row, it) === selected
                    } ?: -1
                    glasmio?.show(true, true, night, bottom, offsetX.coerceIn(-maxOffset, maxOffset),
                        GlassConfig.widthScale, GlassConfig.pillScale, selection = selectedIndex)
                } else {
                    val maxWidth = (laneWidth - dp(16)).coerceAtLeast(1)
                    val width = (dp(82 * TabBarBridge.tabCount(row) + 8) * GlassConfig.widthScale).roundToInt().coerceIn(1, maxWidth)
                    val height = dp(52)
                    val left = ((laneWidth - width) / 2 + offsetX).coerceIn(0, laneWidth - width)
                    standardTop = root.height - height - bottom
                    standard?.layout(left, standardTop, width, height, night)
                }
            }

            fun topInWindow(): Int? {
                val position = IntArray(2)
                if (!extreme) {
                    root.getLocationInWindow(position)
                    return position[1] + standardTop
                }
                val panel = glasmio?.activePanel() ?: return null
                panel.getLocationInWindow(position)
                return position[1]
            }

            fun setPresented(active: Boolean, concealed: Boolean = false) {
                interactive = active
                val alpha = if (active) 1f else if (concealed) 0f else WARMUP_ALPHA
                if (mount.alpha != alpha) mount.alpha = alpha
                mount.importantForAccessibility = if (active) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                if (active) {
                    val action = publish ?: TwitterPublishGlass.Binding(root, page, extreme).also { publish = it }
                    action.update()
                } else {
                    publish?.close()
                    publish = null
                }
            }

            fun drawn(): Boolean = if (extreme) {
                (glasmio?.activePanel() as? GlasmioPanel)?.hasDrawnNavigation == true
            } else standard?.hasDrawn() == true

            fun failed(): Boolean = if (extreme) glasmio?.hasFailed() == true else standard?.isFailed() == true

            fun close() {
                publish?.close()
                standard?.close()
                glasmio?.close()
                root.removeView(mount)
            }
        }
    }

    private class Cell(activity: Activity, tab: Tab) : View(activity) {
        private val selectedIcon: Drawable = checkNotNull(activity.getDrawable(tab.selectedIcon)).mutate()
        private val icon: Drawable = checkNotNull(activity.getDrawable(tab.icon)).mutate()
        private val density = resources.displayMetrics.density
        private val title = activity.getString(tab.title)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var badge = -1
        private var dark = false

        init { isFocusable = true; contentDescription = title }

        fun update(count: Int, selected: Boolean, night: Boolean) {
            if (isSelected == selected && badge == count && dark == night) return
            isSelected = selected
            badge = count
            dark = night
            val color = if (night) 0xffeff3f4.toInt() else 0xff0f1419.toInt()
            icon.setTint(color)
            selectedIcon.setTint(color)
            contentDescription = title
            stateDescription = if (count > 0) count.toString() else null
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val glyph = if (isSelected) selectedIcon else icon
            val half = (12 * density).roundToInt()
            val centerX = width / 2
            val centerY = height / 2
            glyph.setBounds(centerX - half, centerY - half, centerX + half, centerY + half)
            glyph.draw(canvas)
            if (badge <= 0) return
            val text = if (badge > 99) "99+" else badge.toString()
            val x = centerX + 10f * density
            val y = centerY - 10f * density
            paint.textSize = 9f * density
            paint.textAlign = Paint.Align.CENTER
            val radius = 7f * density
            val extra = (paint.measureText(text) / 2 - 3f * density).coerceAtLeast(0f)
            paint.color = ACCENT
            canvas.drawRoundRect(x - radius - extra, y - radius, x + radius + extra, y + radius, radius, radius, paint)
            paint.color = android.graphics.Color.WHITE
            canvas.drawText(text, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}
