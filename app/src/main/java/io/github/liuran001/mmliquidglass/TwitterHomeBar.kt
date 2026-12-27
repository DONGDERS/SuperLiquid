package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.Context
import android.content.pm.ApplicationInfo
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
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.resolveType
import io.github.liuran001.mmliquidglass.TwitterDexSymbols.Companion.unique

internal object TwitterHomeBar {
    private const val KEY = "twitter"
    private const val SLOT_GROUP = 0x32580001
    private const val COMPACT_SLOT_GROUP = 0x32580002
    private const val APPEARANCE_GROUP = 0x32580003
    private const val GUARD_MS = 250L
    private const val DRAW_TIMEOUT_MS = 2000L
    private const val VIDEO_SAMPLING_QUIET_MS = 1500L
    private const val GROK_GLASS_GAP_DP = 8f
    private const val WARMUP_ALPHA = 1f / 255f
    private const val ACCENT = 0xff1d9bf0.toInt()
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
        var checkedSkipping = false
        var heightSeen = false
        var hide = false
    }

    private class PostDetail(loader: ClassLoader, symbols: TwitterDexSymbols, private val layout: TwitterLayoutSymbols) {
        private val function = symbols.postScreen()
        private val screen = function.member.reflect(loader)
        private val modifierIndex = function.parameters.indexOf(TwitterDexSymbols.MODIFIER)
        private val flagsIndex = function.parameters.lastIndex
        private val placements = WeakHashMap<Any, Unit>()
        private val callback = Proxy.newProxyInstance(loader, arrayOf(layout.callbackType)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    args?.get(0)?.let { placements[it] = Unit }
                    layout.unit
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
                val native = chain.args[modifierIndex] ?: return@hookIntercept chain.proceed()
                val tracked = runCatching { layout.positioned.invoke(null, native, callback) }
                    .onFailure { LiquidGlassModule.logErr("X PostDetail placement hook failed", it) }
                    .getOrNull() ?: return@hookIntercept chain.proceed()
                val args = chain.args.toTypedArray()
                args[modifierIndex] = tracked
                args[flagsIndex] = (args[flagsIndex] as Int) and (0xe shl (modifierIndex * 3)).inv()
                chain.proceed(args)
            }
        }

        fun visible(): Boolean = placements.keys.any { coordinates ->
            runCatching {
                val rect = layout.boundsOf(coordinates) ?: return@runCatching false
                rect.width() > 0f && rect.height() > 0f
            }.getOrDefault(false)
        }
    }

    private class GrokInput(private val loader: ClassLoader, private val api: HostApi, symbols: TwitterDexSymbols,
                            private val layout: TwitterLayoutSymbols) {
        private val grok = TwitterGrokSymbols(symbols, loader)
        private val callbackType = layout.callbackType
        private val unit = layout.unit
        private val scope = ThreadLocal<Any>()
        private val state = api.newState.newInstance(0)
        private var anchor: WeakReference<Any>? = null
        private var surface: WeakReference<Any>? = null
        private val anchorCallback = observe("anchor") { anchor = WeakReference(it) }
        private val surfaceCallback = observe("surface") { surface = WeakReference(it) }
        private var measuredLift = 0
        private val clearanceModifier by lazy {
            val insets = Proxy.newProxyInstance(loader, arrayOf(grok.paddingValues)) { proxy, method, args ->
                when {
                    method.name == grok.bottomMethod && method.parameterCount == 0 -> {
                        val value = api.readState.invoke(state) as Int
                        if (measuredLift != value) {
                            measuredLift = value
                            binding?.schedule()
                        }
                        value / 100f
                    }
                    method.returnType == Float::class.javaPrimitiveType -> 0f
                    method.name == "equals" -> proxy === args?.get(0)
                    method.name == "hashCode" -> System.identityHashCode(proxy)
                    method.name == "toString" -> "SuperLiquid X Grok bottom padding"
                    else -> error("Unexpected padding method: ${method.name}")
                }
            }
            val outer = layout.positioned.invoke(null, grok.empty, anchorCallback)
            val padded = grok.pad(checkNotNull(outer), insets)
            layout.placed.invoke(null, padded, surfaceCallback)
        }
        private var lift = 0
        private var lastGap: Int? = null
        private var lastMeasuredLift = 0
        private var loggedSurface = false

        fun install() {
            LiquidGlassModule.log(Log.INFO, "X dynamic Grok input resolved: " + grok.container.toGenericString() +
                " composerIndex=" + grok.composerIndex)
            LiquidGlassModule.hookIntercept(grok.container) { chain ->
                if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                val previous = scope.get()
                scope.set(chain.args[grok.composerIndex])
                try { chain.proceed() } finally {
                    if (previous == null) scope.remove() else scope.set(previous)
                }
            }
            LiquidGlassModule.hookIntercept(grok.materialize) { chain ->
                val activeComposer = scope.get() ?: return@hookIntercept chain.proceed()
                if (chain.args[0] !== activeComposer) return@hookIntercept chain.proceed()
                val native = chain.args[1] ?: return@hookIntercept chain.proceed()
                val decorated = runCatching {
                    if (grok.isSurface(native)) grok.then.invoke(clearanceModifier, native) else null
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
            layout.boundsOf(value, false)?.bottom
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
        var appliedRevision: Int? = null
        val offset: Int? get() = compactHeight?.let { (api.value(it) as Number).toInt() }
        val isHidden: Boolean get() = suppressed && (keepNativeReserve || (offset ?: 0) == 0)
        val revision: Int get() = api.readState.invoke(state) as Int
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
            when {
                method.name == api.runtime.rememberedCallback -> { slots.add(this); binding?.schedule(); null }
                method.name in api.runtime.forgottenCallbacks -> { slots.remove(this); binding?.schedule(); null }
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "equals" -> proxy === args?.get(0)
                method.name == "toString" -> "SuperLiquid X navigation slot"
                else -> null
            }
    }

    private class HostApi(private val loader: ClassLoader, symbols: TwitterDexSymbols) {
        val navigation = symbols.navigation()
        val runtime = TwitterComposeSymbols(symbols, navigation, loader)
        val chrome = navigation.regular.member.reflect(loader)
        private val lambdaParameters = navigation.regular.parameters.filterIndexed { index, _ ->
            index != 5 && index < navigation.regular.parameters.size - 2
        }
        private val lambdaFactory = unique("regular navigation lambda", navigation.landing.calls.distinct().filter {
            it.name == "<init>" && it.parameters == lambdaParameters
        })
        val newRegular = resolveType(lambdaFactory.owner, loader)
            .getDeclaredConstructor(*lambdaFactory.parameters.map { resolveType(it, loader) }.toTypedArray())
            .apply { isAccessible = true }
        val invoke = resolveType(lambdaFactory.owner, loader)
            .getDeclaredMethod("invoke", Any::class.java, Any::class.java)
        private val regularModels = WeakHashMap<Any, Model?>()
        private val tab = resolveType(navigation.tabs.name, loader)
        private val modelType = symbols.type(navigation.regular.parameters.first())
        private val tabs = unique("navigation tab map", modelType.properties.filter {
            it.type == "Ljava/util/LinkedHashMap;" && !java.lang.reflect.Modifier.isStatic(it.flags)
        }).reflect(loader)
        private val tabRenderer: TwitterDexSymbols.Function = unique("navigation item renderer",
            symbols.type(navigation.regular.member.owner).functions.filter { function ->
                navigation.tabs.name in function.parameters &&
                    function.calls.distinct().count {
                        it.parameters == listOf(navigation.tabs.name) && it.returns.startsWith("Lcom/x/icons/")
                    } == 2
            })
        private val icons = tabRenderer.calls.distinct().filter {
            it.parameters == listOf(navigation.tabs.name) && it.returns.startsWith("Lcom/x/icons/")
        }
        private val title = unique("navigation title", tabRenderer.calls.distinct().filter {
            it.parameters == listOf(navigation.tabs.name) && it.returns == "I"
        }).reflect(loader)
        private val filled = icons.first().reflect(loader)
        private val outline = icons.last().reflect(loader)
        private val drawable = unique("navigation drawable", resolveType(icons.first().returns, loader)
            .declaredFields.filter { it.type == Int::class.javaPrimitiveType &&
                !java.lang.reflect.Modifier.isStatic(it.modifiers) }).apply { isAccessible = true }
        private val badge: TwitterDexSymbols.Type = unique("navigation badge",
            tabRenderer.parameters.distinct().mapNotNull { symbols.typeOrNull(it) }
            .filter { type -> type.functions.any {
                it.member.name == "<init>" && it.parameters == listOf("I", "Z")
            } })
        private val badgeCount: java.lang.reflect.Field = unique("navigation badge count", badge.properties.filter { it.type == "I" })
            .reflect(loader)
        private val idleUpload = resolveType(unique("idle upload", symbols.types.values.filter { type ->
            val uploadType = navigation.regular.parameters[4]
            (type.parent == uploadType || uploadType in type.interfaces) &&
                type.properties.any { it.type == type.name && java.lang.reflect.Modifier.isStatic(it.flags) } &&
                type.properties.none { !java.lang.reflect.Modifier.isStatic(it.flags) }
        }).name, loader)
        private val function1 = resolveType(TwitterDexSymbols.FUNCTION1, loader)
        val click = function1.getMethod("invoke", Any::class.java)
        val observer get() = runtime.observer
        val empty get() = runtime.empty
        val start get() = runtime.start
        val end get() = runtime.end
        val remembered get() = runtime.remembered
        val remember get() = runtime.remember
        val newState get() = runtime.newState
        val readState get() = runtime.readState
        val writeState get() = runtime.writeState
        private val valueReaders = mutableMapOf<Class<*>, Method>()
        fun value(state: Any): Any? = valueReaders.getOrPut(state.javaClass) {
            state.javaClass.getMethod("getValue")
        }.invoke(state)

        fun updateAppearance(slot: Slot, currentComposer: Any) {
            if (slot.activity?.get() == null) {
                binding?.activity?.let { slot.activity = WeakReference(it) }
            }
            val value = runCatching { (runtime.theme?.invoke(null, currentComposer) as? Enum<*>)?.name }.getOrNull()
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

        fun idle(value: Any?) = idleUpload.isInstance(value)

        fun captureRegular(target: Any, args: List<Any?>) {
            regularModels[target] = if (args[1] == true || !idle(args[4])) null
                else model(args[0], args[3], args[lambdaParameters.indexOf(TwitterDexSymbols.FUNCTION1)])
        }

        fun isRegular(target: Any) = regularModels.containsKey(target)
        fun model(target: Any): Model? = regularModels[target]

        fun model(landingValue: Any?, selection: Any?, callback: Any?): Model? {
            val entries = tabs.get(landingValue) as? Map<*, *> ?: return null
            val selected = selection as? Enum<*> ?: return null
            if (entries.isEmpty() || selected !in entries.keys) return null
            val items = entries.map { (key, value) ->
                if (key !is Enum<*> || !tab.isInstance(key) || value == null || !badgeCount.declaringClass.isInstance(value)) return null
                Tab(key, title.invoke(null, key) as Int, drawable.getInt(filled.invoke(null, key)),
                    drawable.getInt(outline.invoke(null, key)), badgeCount.getInt(value))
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

    private class CompactApi(loader: ClassLoader, val api: HostApi, symbols: TwitterDexSymbols) {
        val navigation = api.navigation
        private val composableType = navigation.regular.parameters[10]
        private val chromeFunction = unique("compact navigation", navigation.landing.calls.distinct().filter {
            val parameters = it.parameters
            parameters.size == 11 && parameters[0] == composableType &&
                parameters[1].startsWith("Ldev/chrisbanes/haze/") &&
                parameters[2] == TwitterDexSymbols.FUNCTION1 && parameters[3] == TwitterDexSymbols.MODIFIER &&
                parameters[4] in listOf(composableType, TwitterDexSymbols.FUNCTION2) &&
                parameters.subList(5, 8) == listOf("Z", "Z", "Z") &&
                parameters.takeLast(3) == listOf(composableType, TwitterDexSymbols.COMPOSER, "I")
        }).let(symbols::function)
        val chrome = chromeFunction.member.reflect(loader)
        private val restart = symbols.compactRestart(chromeFunction, navigation.composer.name)
        val startRestart = restart.start.reflect(loader)
        val shouldExecute = restart.gate?.reflect(loader)
        private val restartFactory = restart.constructor
        private val restartType = resolveType(restartFactory.owner, loader)
        val newRestart = restartType.getDeclaredConstructor(*restartFactory.parameters.map { resolveType(it, loader) }
            .toTypedArray()).apply { isAccessible = true }
        val restartInvoke = restart.invoke.reflect(loader)
        val height = unique("compact height animation", chromeFunction.calls.filter {
            it.owner.startsWith("Landroidx/compose/animation/core/") &&
                it.parameters.size == 5 && it.parameters[0] == "I" &&
                it.parameters.takeLast(3) == listOf(TwitterDexSymbols.COMPOSER, "I", "I") &&
                it.returns.startsWith("Landroidx/compose/")
        }).reflect(loader)
        private val visibilityFunction = unique("compact visibility", chromeFunction.calls.distinct().filter {
            val parameters = it.parameters
            it.owner.startsWith("Landroidx/compose/animation/") && parameters.size == 10 &&
                parameters[1] == "Z" && parameters[2] == TwitterDexSymbols.MODIFIER &&
                parameters[5] == "Ljava/lang/String;" && parameters[6] == composableType &&
                parameters.takeLast(3) == listOf(TwitterDexSymbols.COMPOSER, "I", "I")
        })
        val visibility = visibilityFunction.reflect(loader)
        private val exitType = symbols.type(visibilityFunction.parameters[4])
        val noExit: Any = unique("empty exit transition", exitType.properties.filter {
            it.type == exitType.name && java.lang.reflect.Modifier.isStatic(it.flags)
        }.mapNotNull { it.reflect(loader).get(null) }.filter { it.toString() == "ExitTransition.None" })
        private val navContent = resolveType(unique("compact content", chromeFunction.calls.distinct().filter {
            it.name == "<init>" && it.parameters.size == 5 && it.parameters[0] == "Z" &&
                it.parameters[1] == chromeFunction.parameters[1] && it.parameters[3] == "F" &&
                it.parameters[4] == composableType
        }).owner, loader)
        private val composable = resolveType(composableType, loader)
        private val block = unique("composable block", symbols.type(composableType).properties.filter {
            it.type == "Ljava/lang/Object;"
        }).reflect(loader)
        val landingChrome = navigation.landing.member.reflect(loader)
        private val callbackIndex = navigation.landing.parameters.indexOf(TwitterDexSymbols.FUNCTION1)
        private val uploadIndex = navigation.landing.parameters.indexOf(navigation.regular.parameters[4])
        private val nativeChrome = navigation.landing.calls.distinct().filter { call ->
            call.owner.startsWith("Lcom/x/ui/common/glass/") && call.returns == "V" &&
                navigation.tabs.name in call.parameters && TwitterDexSymbols.COMPOSER in call.parameters &&
                TwitterDexSymbols.MODIFIER in call.parameters
        }.singleOrNull()
        private val route = runCatching {
            val native = checkNotNull(nativeChrome) { "X native glass navigation entry is not unique" }
            val route = unique("native glass navigation route", navigation.landing.routes.filter {
                (native in it.zeroOnly && chromeFunction.member in it.nonzeroOnly) ||
                    (native in it.nonzeroOnly && chromeFunction.member in it.zeroOnly)
            })
            val index = route.parameterIndex
            check(navigation.landing.parameters[index] == "Z")
            val flagsIndex = navigation.composerIndex + 1 + index / 10
            check(navigation.landing.parameters.getOrNull(flagsIndex) == "I")
            Triple(index, chromeFunction.member in route.nonzeroOnly, flagsIndex)
        }.onFailure { LiquidGlassModule.logErr("X native glass route unresolved; retaining native branch", it) }
            .getOrNull()
        private var routeLogged = false

        fun route(args: Array<Any?>): Boolean {
            val (index, value, flagsIndex) = route ?: return false
            if (!GlassConfig.enabled || args[index] == value) return false
            args[index] = value
            args[flagsIndex] = ((args[flagsIndex] as Int) and (0xe shl (index % 10 * 3)).inv()) or 1
            if (!routeLogged) {
                routeLogged = true
                LiquidGlassModule.log(Log.INFO, "X native glass navigation routed to tracked container; parameter=$index")
            }
            return true
        }

        fun model(args: List<Any?>): Model? {
            if (!api.idle(args[uploadIndex])) return null
            return api.model(args[0], args[navigation.selectedIndex], args[callbackIndex])
        }

        fun isNavigation(value: Any?): Boolean = composable.isInstance(value) &&
            navContent.isInstance(block.get(value))
    }

    private fun installCompact(loader: ClassLoader, api: HostApi, symbols: TwitterDexSymbols) {
        val compact = CompactApi(loader, api, symbols)
        val activePass = ThreadLocal<CompactPass>()
        val landingPass = ThreadLocal<Pair<Any, Model?>>()
        val restartPass = ThreadLocal<Pair<Any, Slot>>()
        val slotsByComposer = WeakHashMap<Any, WeakReference<Slot>>()
        val restartOwners = WeakHashMap<Any, WeakReference<Slot>>()
        var restartLogged = false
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
        LiquidGlassModule.hookAfter(compact.newRestart) { chain ->
            val target = chain.thisObject ?: return@hookAfter
            val slot = activePass.get()?.slot ?: return@hookAfter
            restartOwners[target] = WeakReference(slot)
        }
        LiquidGlassModule.hookIntercept(compact.restartInvoke) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val target = chain.thisObject ?: return@hookIntercept chain.proceed()
            val composer = chain.args[0] ?: return@hookIntercept chain.proceed()
            val owner = restartOwners[target]?.get()?.takeIf { it in slots } ?: return@hookIntercept chain.proceed()
            val previous = restartPass.get()
            restartPass.set(composer to owner)
            try { chain.proceed() } finally {
                if (previous == null) restartPass.remove() else restartPass.set(previous)
            }
        }
        LiquidGlassModule.hookIntercept(compact.startRestart) { chain ->
            val composer = chain.proceed()
            val pass = activePass.get() ?: return@hookIntercept composer
            if (pass.slot != null || pass.composer !== chain.thisObject || composer !== pass.composer) {
                return@hookIntercept composer
            }
            val slot = api.rememberCompactSlot(pass.composer)
            api.start.invoke(pass.composer, APPEARANCE_GROUP)
            try { api.updateAppearance(slot, pass.composer) } finally { api.end.invoke(pass.composer, false) }
            pass.slot = slot
            slotsByComposer[pass.composer] = WeakReference(slot)
            if (slot.model != pass.model) {
                slot.model = pass.model
                binding?.schedule()
            }
            val requested = slot.requested
            pass.hide = requested && pass.model != null && binding?.canSuppress(slot) == true
            composer
        }
        compact.shouldExecute?.let { method ->
            LiquidGlassModule.hookIntercept(method) { chain ->
                val pass = activePass.get() ?: return@hookIntercept chain.proceed()
                val slot = pass.slot ?: return@hookIntercept chain.proceed()
                if (pass.checkedSkipping || pass.composer !== chain.thisObject) return@hookIntercept chain.proceed()
                pass.checkedSkipping = true
                if (slot.appliedRevision == slot.revision && slot.suppressed == pass.hide) {
                    return@hookIntercept chain.proceed()
                }
                val args = chain.args.toTypedArray()
                args[1] = true
                chain.proceed(args)
            }
        }
        LiquidGlassModule.hookIntercept(compact.height) { chain ->
            val pass = activePass.get() ?: return@hookIntercept chain.proceed()
            val slot = pass.slot ?: return@hookIntercept chain.proceed()
            if (pass.heightSeen || pass.composer !== chain.args[2]) return@hookIntercept chain.proceed()
            pass.heightSeen = true
            slot.recordPass(pass.hide)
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
            if (!pass.heightSeen || pass.composer !== chain.args[7] || !compact.isNavigation(chain.args[6])) {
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
            slot.appliedRevision = slot.revision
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
            val composer = chain.args[9] ?: return@hookIntercept chain.proceed()
            val landing = landingPass.get()?.takeIf { it.first === composer }
            val restart = restartPass.get()?.takeIf { it.first === composer }
            if (landing == null && restart == null) return@hookIntercept chain.proceed()
            val model = if (landing != null) landing.second else restart?.second?.model
            if (landing == null && !restartLogged) {
                restartLogged = true
                LiquidGlassModule.log(Log.INFO, "X 56dp navigation resumed directly from Compose restart callback")
            }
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
        LiquidGlassModule.hookIntercept(compact.landingChrome) { chain ->
            if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
            val composer = chain.args[compact.navigation.composerIndex] ?: return@hookIntercept chain.proceed()
            val model = runCatching { compact.model(chain.args) }
                .onFailure { LiquidGlassModule.logErr("X landing navigation model rejected", it) }.getOrNull()
            val previous = landingPass.get()
            landingPass.set(composer to model)
            try {
                val args: Array<Any?> = chain.args.toTypedArray()
                val changed = compact.route(args)
                (if (changed) chain.proceed(args) else chain.proceed()).also { syncSkippedLayout(composer, model) }
            } finally {
                if (previous == null) landingPass.remove() else landingPass.set(previous)
            }
        }
    }

    @JvmStatic fun install(loader: ClassLoader, applicationInfo: ApplicationInfo) {
        var index: TwitterDexSymbols? = null
        try {
            val started = SystemClock.uptimeMillis()
            val symbols = TwitterDexSymbols.read(listOf(applicationInfo.sourceDir) +
                applicationInfo.splitSourceDirs.orEmpty()).also { index = it }
            val api = HostApi(loader, symbols)
            LiquidGlassModule.log(Log.INFO, "X dynamic navigation resolved: regular=" +
                api.chrome.toGenericString() + " landing=" + api.navigation.landing.member +
                " selectedIndex=" + api.navigation.selectedIndex +
                " composerIndex=" + api.navigation.composerIndex +
                " elapsedMs=" + (SystemClock.uptimeMillis() - started))
            try {
                installCompact(loader, api, symbols)
            } catch (error: Throwable) {
                LiquidGlassModule.logErr("X 56dp navigation hook unavailable; keeping native", error)
            }
            val layout = runCatching { TwitterLayoutSymbols(symbols, loader) }
            runCatching { GrokInput(loader, api, symbols, layout.getOrThrow()).also { it.install() } }
                .onSuccess { grokInput = it }
                .onFailure { LiquidGlassModule.logErr("X Grok input hook unavailable", it) }
            runCatching { TwitterPublishGlass.install(loader, symbols, api.runtime, layout.getOrThrow()) }
                .onFailure { LiquidGlassModule.logErr("X publish layout unavailable; keeping native", it) }
            runCatching { installDrawer(loader, api, symbols) }
                .onFailure { LiquidGlassModule.logErr("X drawer state unavailable", it) }
            runCatching { PostDetail(loader, symbols, layout.getOrThrow()).also { it.install() } }
                .onSuccess { postDetail = it }
                .onFailure { LiquidGlassModule.logErr("X PostDetail hook unavailable", it) }
            LiquidGlassModule.hookAfter(api.newRegular) { chain ->
                chain.thisObject?.let { target ->
                    runCatching { api.captureRegular(target, chain.args) }
                        .onFailure { LiquidGlassModule.logErr("X navigation lambda model rejected", it) }
                }
            }
            val activePass = ThreadLocal<ChromePass>()
            LiquidGlassModule.hookIntercept(api.chrome) { chain ->
                val pass = activePass.get()
                if (pass == null || pass.seen || pass.composer !== chain.args[11]) {
                    return@hookIntercept chain.proceed()
                }
                pass.seen = true
                if (!pass.hide || chain.args[5] != false) return@hookIntercept chain.proceed()
                val args = chain.args.toTypedArray()
                args[1] = true
                args[12] = ((args[12] as Int) and 0x70.inv()) or 1
                chain.proceed(args).also { pass.hidden = true }
            }
            LiquidGlassModule.hookIntercept(api.invoke) { chain ->
                if (Looper.myLooper() != Looper.getMainLooper()) return@hookIntercept chain.proceed()
                val target = chain.thisObject ?: return@hookIntercept chain.proceed()
                if (!api.isRegular(target)) return@hookIntercept chain.proceed()
                val composer = chain.args[0] ?: return@hookIntercept chain.proceed()
                val flags = chain.args[1] as Int
                val model = api.model(target)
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
        } finally {
            index?.releaseIndex()
        }
    }

    private fun installDrawer(loader: ClassLoader, api: HostApi, symbols: TwitterDexSymbols) {
        val owner = symbols.type(api.navigation.regular.member.owner)
        val method = unique("drawer state observer", owner.functions.filter { function ->
            val parameters = function.parameters
            function.isStatic && parameters.size == 3 &&
                parameters.takeLast(2) == listOf(TwitterDexSymbols.COMPOSER, "I") &&
                symbols.types[parameters[0]]?.functions?.any {
                    it.member.name == "isOpen" && it.parameters.isEmpty() && it.returns == "Z"
                } == true
        })
        drawerIsOpen = unique("drawer isOpen", symbols.type(method.parameters[0]).functions.filter {
            it.member.name == "isOpen" && it.parameters.isEmpty() && it.returns == "Z"
        }).member.reflect(loader)
        LiquidGlassModule.hookAfter(method.member.reflect(loader)) { chain ->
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
        if (root == null) return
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
        private val videoBounds = Rect()
        private var videoSeenAt = 0L
        private var lastVideoBlocker: String? = null

        private fun videoSamplingBlocker(page: ViewGroup): String? {
            val now = SystemClock.uptimeMillis()
            if (page.isShown && page.windowVisibility == View.VISIBLE) {
                findVideoSamplingBlocker(page)?.let { blocker ->
                    videoSeenAt = now
                    lastVideoBlocker = blocker
                }
            }
            return lastVideoBlocker?.takeIf { now - videoSeenAt < VIDEO_SAMPLING_QUIET_MS }
        }

        private fun findVideoSamplingBlocker(view: View): String? {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f) return null
            return when (view) {
                is SurfaceView -> when {
                    !isVideoInViewport(view) -> null
                    view.holder.surface.isValid -> "visible SurfaceView"
                    else -> "visible SurfaceView awaiting surface"
                }
                is TextureView -> when {
                    !isVideoInViewport(view) -> null
                    view.isAvailable -> "visible TextureView"
                    else -> "visible TextureView awaiting surface"
                }
                is ViewGroup -> {
                    for (index in 0 until view.childCount) {
                        findVideoSamplingBlocker(view.getChildAt(index))?.let { return it }
                    }
                    null
                }
                else -> null
            }
        }

        private fun isVideoInViewport(view: View) = view.isAttachedToWindow && view.getGlobalVisibleRect(videoBounds)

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
                        "X dock background sampling resumed: no visible video surface for ${VIDEO_SAMPLING_QUIET_MS}ms; mode=$mode"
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
