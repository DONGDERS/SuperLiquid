package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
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
import android.view.SurfaceView
import android.view.TextureView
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
    private const val APPEARANCE_GROUP = 0x32580003
    private const val GUARD_MS = 250L
    private const val DRAW_TIMEOUT_MS = 2000L
    private const val VIDEO_SAMPLING_QUIET_MS = 1500L
    private const val GROK_GLASS_GAP_DP = 8f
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
    private var postDetail: PostDetail? = null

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

    private class PostDetail(loader: ClassLoader) {
        private val modifier = loader.loadClass("androidx.compose.ui.Modifier")
        private val callbackType = loader.loadClass("kotlin.jvm.functions.Function1")
        private val unit = loader.loadClass("kotlin.Unit").getField("a").get(null)
        private val layout = loader.loadClass("androidx.compose.ui.layout.n")
        private val coordinatesType = loader.loadClass("androidx.compose.ui.layout.h0")
        private val attached = coordinatesType.getMethod("A")
        private val bounds = layout.getMethod("f", coordinatesType, Boolean::class.javaPrimitiveType!!)
        private val edges = loader.loadClass("androidx.compose.ui.geometry.b").let { rect ->
            listOf("a", "b", "c", "d").map(rect::getField)
        }
        private val positioned = layout.getMethod("t", modifier, callbackType)
        private val screen = loader.loadClass("com.x.postdetail.c").getDeclaredMethod("d",
            loader.loadClass("com.x.compose.core.w2"), loader.loadClass("com.x.postdetail.q"), modifier,
            loader.loadClass("androidx.compose.runtime.Composer"), Int::class.javaPrimitiveType!!)
        private val placements = WeakHashMap<Any, Unit>()
        private val callback = Proxy.newProxyInstance(loader, arrayOf(callbackType)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    args?.get(0)?.let { placements[it] = Unit }
                    unit
                }
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SuperLiquid X PostDetail placement"
                else -> null
            }
        }

        fun install() {
            LiquidGlassModule.hookIntercept(screen) { chain ->
                if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                val native = chain.args[2] ?: return@hookIntercept chain.proceed()
                val tracked = runCatching { positioned.invoke(null, native, callback) }
                    .onFailure { LiquidGlassModule.logErr("X PostDetail placement hook failed", it) }
                    .getOrNull() ?: return@hookIntercept chain.proceed()
                val args = chain.args.toTypedArray()
                args[2] = tracked
                args[4] = (args[4] as Int) and 0x380.inv()
                chain.proceed(args)
            }
        }

        fun visible(): Boolean = placements.keys.any { coordinates ->
            runCatching {
                if (attached.invoke(coordinates) != true) return@runCatching false
                val rect = bounds.invoke(null, coordinates, true)
                val (left, top, right, bottom) = edges.map { it.getFloat(rect) }
                right > left && bottom > top
            }.getOrDefault(false)
        }
    }

    private class GrokInput(private val loader: ClassLoader, private val api: HostApi) {
        private val modifier = loader.loadClass("androidx.compose.ui.Modifier")
        private val callbackType = loader.loadClass("kotlin.jvm.functions.Function1")
        private val unit = loader.loadClass("kotlin.Unit").getField("a").get(null)
        private val layout = loader.loadClass("androidx.compose.ui.layout.n")
        private val coordinateType = loader.loadClass("androidx.compose.ui.layout.h0")
        private val attached = coordinateType.getMethod("A")
        private val bounds = layout.getMethod("f", coordinateType, Boolean::class.javaPrimitiveType!!)
        private val bottom = loader.loadClass("androidx.compose.ui.geometry.b").getField("d")
        private val positioned = layout.getMethod("t", modifier, callbackType)
        private val placed = layout.getMethod("q", modifier, callbackType)
        private val emptyModifier = loader.loadClass("androidx.compose.ui.p").getField("a").get(null)
        private val then = modifier.getMethod("S", modifier)
        private val paddingValues = loader.loadClass("androidx.compose.foundation.layout.b3")
        private val padding = loader.loadClass("androidx.compose.foundation.layout.c")
            .getMethod("D", paddingValues, modifier)
        private val composer = loader.loadClass("androidx.compose.runtime.Composer")
        private val inputContainer = loader.loadClass("ai.x.grok.conversation.input.n").declaredMethods.single {
            it.name == "l" && it.parameterCount == 48 && it.parameterTypes[4] == modifier &&
                it.parameterTypes[41] == composer
        }
        private val materialize = loader.loadClass("androidx.compose.ui.a").getDeclaredMethod("d", composer, modifier)
        private val combined = loader.loadClass("androidx.compose.ui.j")
        private val outerModifier = combined.getField("a")
        private val fillWidth = loader.loadClass("androidx.compose.foundation.layout.p2")
        private val fillFraction = fillWidth.getField("a")
        private val fills = fillWidth.getField("b")
        private val scope = ThreadLocal<Any>()
        private val state = api.newState.newInstance(0)
        private var anchor: WeakReference<Any>? = null
        private var surface: WeakReference<Any>? = null
        private val anchorCallback = observe("anchor") { anchor = WeakReference(it) }
        private val surfaceCallback = observe("surface") { surface = WeakReference(it) }
        private var measuredLift = 0
        private val clearanceModifier by lazy {
            val insets = Proxy.newProxyInstance(loader, arrayOf(paddingValues)) { proxy, method, args ->
                when (method.name) {
                    "a" -> {
                        val value = api.readState.invoke(state) as Int
                        if (measuredLift != value) {
                            measuredLift = value
                            binding?.schedule()
                        }
                        value / 100f
                    }
                    "b", "c", "d" -> 0f
                    "equals" -> proxy === args?.get(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "SuperLiquid X Grok bottom padding"
                    else -> error("Unexpected padding method: ${method.name}")
                }
            }
            val outer = positioned.invoke(null, emptyModifier, anchorCallback)
            val padded = padding.invoke(null, insets, outer)
            placed.invoke(null, padded, surfaceCallback)
        }
        private var lift = 0
        private var lastGap: Int? = null
        private var lastMeasuredLift = 0
        private var loggedSurface = false

        private fun isSurfaceModifier(native: Any): Boolean {
            if (!combined.isInstance(native)) return false
            var first = outerModifier.get(native)
            while (combined.isInstance(first)) first = outerModifier.get(first)
            return fillWidth.isInstance(first) && fillFraction.getFloat(first) == 1f && fills.getBoolean(first)
        }

        fun install() {
            LiquidGlassModule.hookIntercept(inputContainer) { chain ->
                if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                val previous = scope.get()
                scope.set(chain.args[41])
                try { chain.proceed() } finally {
                    if (previous == null) scope.remove() else scope.set(previous)
                }
            }
            LiquidGlassModule.hookIntercept(materialize) { chain ->
                val activeComposer = scope.get() ?: return@hookIntercept chain.proceed()
                if (chain.args[0] !== activeComposer) return@hookIntercept chain.proceed()
                val native = chain.args[1] ?: return@hookIntercept chain.proceed()
                val decorated = runCatching {
                    if (isSurfaceModifier(native)) then.invoke(clearanceModifier, native) else null
                }
                    .onFailure { LiquidGlassModule.logErr("X Grok surface clearance unavailable", it) }
                    .getOrNull() ?: return@hookIntercept chain.proceed()
                scope.remove()
                if (!loggedSurface) {
                    loggedSurface = true
                    LiquidGlassModule.log(Log.INFO, "X Grok composer outer surface hooked")
                }
                chain.proceed(arrayOf(activeComposer, decorated))
            }
        }

        private fun bottomOf(reference: WeakReference<Any>?): Float? = runCatching {
            val value = reference?.get() ?: return@runCatching null
            if (attached.invoke(value) != true) return@runCatching null
            bottom.getFloat(bounds.invoke(null, value, false)).takeIf { it.isFinite() }
        }.getOrNull()

        fun update(glassTop: Float?, density: Float) {
            val inputBottom = if (glassTop == null) null else bottomOf(anchor)
            if (glassTop != null && inputBottom == null) return
            val next = if (glassTop != null && inputBottom != null) {
                val liftPx = BottomClearance.lift(inputBottom, glassTop - GROK_GLASS_GAP_DP * density, 1f,
                    GlassConfig.twitterGrokLiftDp * density)
                kotlin.math.ceil(liftPx / density * 100f).toInt()
            } else 0
            val surfaceBottom = if (glassTop == null) null else bottomOf(surface)
            val gap = if (glassTop != null && surfaceBottom != null) (glassTop - surfaceBottom).roundToInt() else null
            if (next != lift) {
                api.writeState.invoke(state, next)
                lift = next
            } else if (gap == lastGap && measuredLift == lastMeasuredLift) return
            lastGap = gap
            lastMeasuredLift = measuredLift
            LiquidGlassModule.log(Log.INFO, "X Grok composer lift=${next / 100f}dp measured=${measuredLift / 100f}dp; " +
                "anchorBottom=$inputBottom surfaceBottom=$surfaceBottom glassTop=$glassTop gapPx=$gap")
        }

        private fun observe(label: String, record: (Any) -> Unit): Any =
            Proxy.newProxyInstance(loader, arrayOf(callbackType)) { proxy, method, args ->
                when (method.name) {
                    "invoke" -> {
                        args?.get(0)?.let(record)
                        binding?.schedule()
                        unit
                    }
                    "equals" -> proxy === args?.get(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "SuperLiquid X Grok input $label"
                    else -> null
                }
            }
    }

    private class Slot(val api: HostApi) : InvocationHandler {
        val state = api.newState.newInstance(0)
        var model: Model? = null
        var activity: WeakReference<Activity>? = null
        var night: Boolean? = null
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
        private val contextLocal = runCatching {
            type("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt")
                .getDeclaredField("b").apply { isAccessible = true }.get(null)
        }.getOrNull()
        private val consume = runCatching { composer.getMethod("m", type("androidx.compose.runtime.g2")) }.getOrNull()
        private val theme = runCatching {
            type("com.x.compose.theme.e").getDeclaredMethod("d", type("androidx.compose.runtime.Composer"))
                .apply { isAccessible = true }
        }.getOrNull()

        init {
            slot.getDeclaredConstructor(landing, bool, Map::class.java, tab, upload,
                function1, function1, function1, function0, composable)
        }

        fun isRegular(target: Any) = branch.getByte(target).toInt() == 6

        fun updateAppearance(slot: Slot, currentComposer: Any) {
            val consumeLocal = consume
            if (slot.activity?.get() == null && contextLocal != null && consumeLocal != null) {
                var context = runCatching { consumeLocal.invoke(currentComposer, contextLocal) as? Context }.getOrNull()
                while (context is ContextWrapper && context !is Activity) {
                    val base = context.baseContext
                    if (base === context) break
                    context = base
                }
                if (context is Activity) {
                    slot.activity = WeakReference(context)
                    binding?.schedule()
                }
            }
            val value = runCatching { (theme?.invoke(null, currentComposer) as? Enum<*>)?.name }.getOrNull()
            val night = when (value) {
                "STANDARD" -> false
                "DIM", "LIGHTS_OUT" -> true
                else -> null
            }
            if (slot.night != night) {
                slot.night = night
                binding?.schedule()
            }
        }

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
            api.start.invoke(pass.composer, APPEARANCE_GROUP)
            try { api.updateAppearance(slot, pass.composer) } finally { api.end.invoke(pass.composer, false) }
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
            runCatching { PostDetail(loader).also { it.install() } }
                .onSuccess { postDetail = it }
                .onFailure { LiquidGlassModule.logErr("X PostDetail hook unavailable", it) }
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
                    api.updateAppearance(slot, composer)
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
        val root = activity.findViewById<FrameLayout>(android.R.id.content)
        val current = binding
        if (current != null && current.matches(activity, root)) {
            current.resume()
            return
        }
        binding = null
        current?.close()
        val version = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).longVersionCode }.getOrNull()
        if (version != VERSION || root == null) return
        binding = Binding(activity, root, ++bindingSequence).also { it.schedule() }
    }

    @JvmStatic fun onPause(activity: Activity) {
        binding?.takeIf { it.activity === activity }?.pause()
    }

    @JvmStatic fun onDestroy(activity: Activity) {
        if (binding?.activity !== activity) return
        val current = binding
        binding = null
        current?.close()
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
        private var redrawStartedAt: Long? = null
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
        private var resumed = true
        private val observer = root.viewTreeObserver
        private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { schedule() }
        private var drawerOpen = false
        private var postDetailVisible = false
        private var videoSeenAt = 0L
        private var lastVideoBlocker: String? = null

        private fun videoSamplingBlocker(page: ViewGroup): String? {
            val now = SystemClock.uptimeMillis()
            findVideoSamplingBlocker(page, page.isShown)?.let { blocker ->
                videoSeenAt = now
                lastVideoBlocker = blocker
            }
            return lastVideoBlocker?.takeIf { now - videoSeenAt < VIDEO_SAMPLING_QUIET_MS }
        }

        private fun findVideoSamplingBlocker(view: View, parentShown: Boolean): String? {
            val shown = parentShown && view.visibility == View.VISIBLE
            return when (view) {
                is SurfaceView -> when {
                    !view.isAttachedToWindow -> null
                    view.holder.surface.isValid -> "live SurfaceView"
                    shown -> "SurfaceView awaiting surface"
                    else -> null
                }
                is TextureView -> when {
                    !view.isAttachedToWindow -> null
                    view.isAvailable -> "live TextureView"
                    shown -> "TextureView awaiting surface"
                    else -> null
                }
                is ViewGroup -> {
                    for (index in 0 until view.childCount) {
                        findVideoSamplingBlocker(view.getChildAt(index), shown)?.let { return it }
                    }
                    null
                }
                else -> null
            }
        }
        private val screenGuard = ViewTreeObserver.OnPreDrawListener {
            if (resumed) {
                updateDrawer()
                updatePostDetail()
            }
            dock?.updateVideoSampling()
            true
        }
        private val pulse = object : Runnable {
            override fun run() {
                try { update() } catch (error: Throwable) {
                    fallback("renderer or host state failed")
                    LiquidGlassModule.logErr("X glass update failed", error)
                } finally {
                    if (binding === this@Binding && isInteractive()) main.postDelayed(this, GUARD_MS)
                }
            }
        }

        init {
            root.addOnAttachStateChangeListener(this)
            observer.addOnWindowFocusChangeListener(focusListener)
            observer.addOnPreDrawListener(screenGuard)
            report("binding started; focused=${root.hasWindowFocus()}")
        }

        fun matches(candidate: Activity, content: FrameLayout?) = activity === candidate && root === content

        fun resume() {
            resumed = true
            if (confirmed) report("activity resumed; patrolling retained handoff")
            schedule()
        }

        fun pause() {
            resumed = false
            redrawStartedAt = null
            main.removeCallbacks(pulse)
            if (canRetainHandoff()) {
                trace("activity paused; retaining confirmed handoff")
            } else {
                trace("activity paused; no valid confirmed handoff")
                clear()
            }
        }

        fun schedule() {
            main.removeCallbacks(pulse)
            if (resumed) main.post(pulse)
        }

        fun refresh() {
            retryAt = 0L
            configDirty = true
            if (resumed) schedule()
            else if (!canRetainHandoff()) clear()
        }

        private fun isInteractive() = resumed && root.hasWindowFocus()

        private fun canRetainHandoff(): Boolean {
            val active = slot ?: return false
            val current = dock ?: return false
            return confirmed && active in slots && active.model != null && active.requested &&
                root.isAttachedToWindow && current.page.parent === root && GlassConfig.enabled &&
                current.extreme == GlassConfig.extremePerformance && !current.failed()
        }

        fun canSuppress(candidate: Slot): Boolean = ready && slot === candidate && GlassConfig.enabled &&
            GlassConfig.extremePerformance == dock?.extreme && root.isAttachedToWindow &&
            (isInteractive() || canRetainHandoff())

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

        private fun updatePostDetail() {
            val visible = postDetail?.visible() == true
            if (postDetailVisible == visible) return
            postDetailVisible = visible
            if (visible) {
                dock?.setPresented(false, concealed = true)
                grokInput?.update(null, root.resources.displayMetrics.density)
            }
            report("PostDetail ${if (visible) "entered; glass concealed" else "exited; resyncing dock"}")
            schedule()
        }

        private fun update() {
            if (!isInteractive()) {
                if (canRetainHandoff()) {
                    trace("waiting: X window not focused; retaining confirmed handoff")
                } else {
                    trace("waiting: X window not focused; no valid confirmed handoff")
                    clear()
                }
                return
            }
            updateDrawer()
            updatePostDetail()
            val eligible = slots.filter { it.model != null }
            val owned = eligible.filter { it.activity?.get() === activity }
            val candidates = owned.ifEmpty { eligible.filter { it.activity == null } }
            val next = candidates.singleOrNull()
            val model = next?.model
            val page = (0 until root.childCount).map(root::getChildAt).filterIsInstance<ViewGroup>()
                .singleOrNull { it.javaClass.name == "androidx.compose.ui.platform.ComposeView" && it.isShown }
            val blocked = when {
                next == null || model == null -> "eligible Compose slots=${candidates.size}/${eligible.size} for current activity"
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
            if (postDetailVisible) {
                trace("hidden: PostDetail")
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
            val night = next.night ?: (root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES)
            RuntimeTabCatalog.reportTwitterNight(activity, night)
            current.update(model, configDirty, night)
            configDirty = false
            val drawn = current.drawn()
            if (current.failed()) {
                fallback(if (confirmed) "renderer failed; native restored" else "renderer unavailable; native kept")
                return
            }
            if (drawn) {
                redrawStartedAt?.let { report("renderer redrawn after ${now - it} ms") }
                redrawStartedAt = null
            } else if (rendererDrawn) {
                val since = redrawStartedAt ?: now.also {
                    redrawStartedAt = it
                    report("renderer awaiting redraw; retaining existing handoff")
                }
                if (now - since >= DRAW_TIMEOUT_MS) {
                    fallback("renderer redraw timed out; native restored")
                    return
                }
                current.requestRedraw()
            } else if (now - current.createdAt >= DRAW_TIMEOUT_MS) {
                fallback("renderer never became ready; native kept")
                return
            }
            val hidden = (drawn || rendererDrawn) && next.requested && next.isHidden
            val ime = root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
            val concealed = drawerOpen || ime
            val compact = current.extreme && !next.hostVisible && !concealed
            val presented = hidden && (next.hostVisible || compact) && !concealed
            current.setCompact(compact)
            current.setPresented(presented, concealed)
            current.updateAction(if (concealed || (!hidden && !(ready && next.requested))) null else when (model.selected.name) {
                "HOME", "EXPLORE", "NOTIFICATIONS" -> TwitterPublishGlass.Action.POST
                "DM" -> TwitterPublishGlass.Action.MESSAGE
                else -> null
            }, night)
            val grokPresented = presented && model.selected.name == "GROK"
            if (!grokPresented || drawn) {
                grokInput?.update(if (grokPresented) current.topInWindow() else null, root.resources.displayMetrics.density)
            }
            if (!drawn && !rendererDrawn) {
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
                    ime -> "hidden: keyboard open"
                    compact -> "presented: compact ${model.selected.name}"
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
                redrawStartedAt = null
            }
        }

        fun close() {
            resumed = false
            main.removeCallbacks(pulse)
            root.removeOnAttachStateChangeListener(this)
            val currentObserver = root.viewTreeObserver
            setOf(observer, currentObserver).filter { it.isAlive }.forEach {
                it.removeOnWindowFocusChangeListener(focusListener)
                it.removeOnPreDrawListener(screenGuard)
            }
            trace("binding stopped: activity destroyed or content replaced/detached")
            clear()
        }

        override fun onViewAttachedToWindow(view: View) { schedule() }
        override fun onViewDetachedFromWindow(view: View) { onDestroy(activity) }

        private fun activate(tab: Enum<*>) {
            val active = slot ?: return
            val model = active.model ?: return
            if (!isInteractive() || !canSuppress(active) ||
                (!active.hostVisible && dock?.extreme != true) || drawerOpen || postDetailVisible) return
            try {
                if (active.requested && active.isHidden && model.tabs.any { it.value == tab }) active.api.click.invoke(model.click, tab)
            } catch (error: Throwable) {
                LiquidGlassModule.logErr("X native action failed", error)
                fallback("native action unavailable")
            }
        }

        private class Dock(private val owner: Binding, val page: ViewGroup, model: Model, val createdAt: Long) {
            private val root = owner.root
            private val ownerActivity = owner.activity
            private val context = root.context
            private val density = context.resources.displayMetrics.density
            val extreme = GlassConfig.extremePerformance
            private var interactive = false
            private val mount = object : FrameLayout(context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                    interactive && owner.isInteractive() && super.dispatchTouchEvent(event)
            }.apply { clipChildren = false; clipToPadding = false }
            private val lane = FrameLayout(context).apply { clipChildren = false; clipToPadding = false }
            private val row = object : LinearLayout(context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean = !extreme && super.dispatchTouchEvent(event)
            }.apply { orientation = LinearLayout.HORIZONTAL }
            private val cells = model.tabs.associate { tab ->
                tab.value to Cell(owner.activity, tab).apply {
                    setOnClickListener { owner.activate(tab.value) }
                    row.addView(this, LinearLayout.LayoutParams(0, -1, 1f))
                }
            }
            private var standard: LiquidGlassInstaller.StandardTabBinding? = null
            private var glasmio: GlasmioNavigationInstaller? = null
            private val actions = mutableMapOf<TwitterPublishGlass.Action, TwitterPublishGlass.Binding>()
            private val samplingGuard = java.util.function.BooleanSupplier { owner.videoSamplingBlocker(page) == null }
            private var sampling = true
            private var installed = false

            init { Backdrop.setSamplingGuard(page, samplingGuard) }

            private fun dp(value: Number) = (value.toFloat() * density).roundToInt()

            fun update(model: Model, refresh: Boolean, night: Boolean) {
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
                    if (refresh) (glasmio?.activePanel() as? GlasmioPanel)?.refreshTabContent()
                } else {
                    val maxWidth = (laneWidth - dp(16)).coerceAtLeast(1)
                    val width = (dp(82 * TabBarBridge.tabCount(row) + 8) * GlassConfig.widthScale).roundToInt().coerceIn(1, maxWidth)
                    val height = dp(52)
                    val left = ((laneWidth - width) / 2 + offsetX).coerceIn(0, laneWidth - width)
                    standard?.layout(left, root.height - height - bottom, width, height, night)
                }
                updateVideoSampling()
            }

            fun updateVideoSampling() {
                val blocker = owner.videoSamplingBlocker(page)
                val enabled = blocker == null
                glasmio?.setSamplingEnabled(enabled)
                if (enabled != sampling) {
                    sampling = enabled
                    standard?.setSamplingEnabled(enabled)
                    actions.values.forEach { it.setSamplingEnabled(enabled) }
                    val mode = if (extreme) "Glasmio" else "standard"
                    LiquidGlassModule.log(Log.INFO, if (enabled)
                        "X dock background sampling resumed: no surface in capture source for ${VIDEO_SAMPLING_QUIET_MS}ms; mode=$mode"
                    else "X dock background sampling paused: $blocker in capture source; mode=$mode")
                }
            }

            fun topInWindow(): Float? = standard?.topInWindow()
                ?: (glasmio?.activePanel() as? GlasmioPanel)?.navigationTopInWindow()

            fun setCompact(compact: Boolean) {
                (glasmio?.activePanel() as? GlasmioPanel)?.setNativeCompact(compact)
            }

            fun setPresented(active: Boolean, concealed: Boolean = false) {
                interactive = active
                val alpha = if (active) 1f else if (concealed) 0f else WARMUP_ALPHA
                if (mount.alpha != alpha) mount.alpha = alpha
                mount.importantForAccessibility = if (active) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                if (concealed) clearAction()
            }

            fun updateAction(kind: TwitterPublishGlass.Action?, night: Boolean) {
                actions.forEach { (action, binding) -> binding.setActive(action == kind) }
                if (kind == null) return
                val action = actions.getOrPut(kind) {
                    TwitterPublishGlass.Binding(root, page, kind, night, extreme)
                }
                action.setActive(true)
                action.setNight(night)
                action.setSamplingEnabled(sampling)
                action.update()
            }

            private fun clearAction() {
                actions.values.forEach { it.close() }
                actions.clear()
            }

            fun drawn(): Boolean = if (extreme) {
                (glasmio?.activePanel() as? GlasmioPanel)?.hasDrawnNavigation == true
            } else standard?.hasDrawn() == true

            fun requestRedraw() {
                standard?.refresh()
                mount.postInvalidateOnAnimation()
            }

            fun failed(): Boolean = if (extreme) glasmio?.hasFailed() == true else standard?.isFailed() == true

            fun close() {
                clearAction()
                standard?.close()
                glasmio?.close()
                root.removeView(mount)
                Backdrop.setSamplingGuard(page, null)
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
        private var selectedTint = 0

        init { isFocusable = true; contentDescription = title }

        fun update(count: Int, selected: Boolean, night: Boolean) {
            val color = GlassConfig.twitterSelectedIconDefault(night)
            val tint = GlassConfig.selectedIconColor(0)
            if (isSelected == selected && badge == count && dark == night && selectedTint == tint) return
            isSelected = selected
            badge = count
            dark = night
            icon.setTint(color)
            if (tint == 0) {
                if (selectedTint != 0) selectedIcon.clearColorFilter()
                selectedIcon.setTint(color)
            } else if (selectedTint != tint) {
                selectedIcon.setTintList(null)
                selectedIcon.setColorFilter(TabIconTint.artworkFilter(selectedIcon, resources, tint))
            }
            selectedTint = tint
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
