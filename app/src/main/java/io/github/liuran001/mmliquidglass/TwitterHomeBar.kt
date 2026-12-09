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
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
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

    private class Slot(val api: HostApi) : InvocationHandler {
        val state = api.newState.newInstance(0)
        var model: Model? = null
        var suppressed = false
        var compactHeight: Any? = null
        val isHidden: Boolean get() = suppressed &&
            (compactHeight?.let { (api.stateValue.invoke(it) as Number).toInt() == 0 } ?: true)
        val requested: Boolean get() = api.readState.invoke(state) == 1

        fun request(hide: Boolean) {
            if (requested != hide) api.writeState.invoke(state, if (hide) 1 else 0)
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
        LiquidGlassModule.hookIntercept(compact.height) { chain ->
            val pass = activePass.get()
            if (pass == null || pass.slot != null || pass.composer !== chain.args[2] ||
                chain.args[3] != 384 || chain.args[4] != 8) return@hookIntercept chain.proceed()
            val slot = api.rememberCompactSlot(pass.composer)
            pass.slot = slot
            pass.hide = slot.requested && pass.model != null && binding?.canSuppress(slot) == true
            val result = if (pass.hide && chain.args[0] != 0) {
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
            val model = pass.model?.takeIf { chain.args[1] == true }
            val hide = pass.hide && model != null
            val result = if (hide) {
                val args = chain.args.toTypedArray()
                args[1] = false
                args[4] = compact.noExit
                args[8] = (args[8] as Int) and (0x30 or 0xe000).inv()
                chain.proceed(args)
            } else chain.proceed()
            if (slot.suppressed != hide || slot.model != model) {
                slot.suppressed = hide
                slot.model = model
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
            activePass.set(CompactPass(composer, model))
            try {
                chain.proceed()
            } finally {
                if (previous == null) activePass.remove() else activePass.set(previous)
            }
        }
    }

    @JvmStatic fun install(loader: ClassLoader) {
        try {
            val api = HostApi(loader)
            TwitterPublishGlass.install(loader)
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
                    val pass = ChromePass(composer, slot.requested && model != null && binding?.canSuppress(slot) == true)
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

    @JvmStatic fun onHomeResume(activity: Activity) {
        if (binding?.activity === activity) { binding?.schedule(); return }
        binding?.close()
        binding = null
        val version = runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).longVersionCode }.getOrNull()
        if (version != VERSION) return
        val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        binding = Binding(activity, root).also { it.schedule() }
    }

    @JvmStatic fun onPause(activity: Activity) {
        if (binding?.activity !== activity) return
        binding?.close()
        binding = null
    }

    @JvmStatic fun refreshConfig() {
        main.post { binding?.refresh() }
    }

    private class Binding(val activity: Activity, private val root: FrameLayout) : View.OnAttachStateChangeListener {
        private var dock: Dock? = null
        private var slot: Slot? = null
        private var ready = false
        private var retryAt = 0L
        private var requestedAt = 0L
        private var confirmed = false
        private var configDirty = false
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

        init { root.addOnAttachStateChangeListener(this) }

        fun schedule() { main.removeCallbacks(pulse); main.post(pulse) }

        fun refresh() {
            retryAt = 0L
            configDirty = true
            schedule()
        }

        fun canSuppress(candidate: Slot): Boolean = ready && slot === candidate && GlassConfig.enabled &&
            GlassConfig.extremePerformance == dock?.extreme && root.isAttachedToWindow && root.hasWindowFocus()

        private fun update() {
            val next = slots.filter { it.model != null }.singleOrNull()
            val model = next?.model
            val page = (0 until root.childCount).map(root::getChildAt).filterIsInstance<ViewGroup>()
                .singleOrNull { it.javaClass.name == "androidx.compose.ui.platform.ComposeView" && it.isShown }
            if (next == null || model == null || page == null || !root.hasWindowFocus() ||
                !root.isHardwareAccelerated || !GlassConfig.enabled || root.width <= 0 || root.height <= 0 ||
                root.width / root.resources.displayMetrics.density >= 600f || activity.isInMultiWindowMode) {
                clear()
                return
            }
            val now = SystemClock.uptimeMillis()
            if (slot !== next || dock?.page !== page || dock?.extreme != GlassConfig.extremePerformance) clear()
            if (now < retryAt) return
            slot = next
            val current = dock ?: Dock(this, page, model, now).also { dock = it }
            current.update(model, configDirty)
            configDirty = false
            val drawn = current.drawn()
            if (current.failed() || (!drawn && now - current.createdAt >= DRAW_TIMEOUT_MS)) {
                fallback(if (confirmed) "renderer lost; native restored" else "renderer never became ready; native kept")
                return
            }
            val hidden = drawn && next.isHidden
            current.setPresented(hidden)
            if (!drawn) return
            if (!hidden) {
                if (confirmed) {
                    LiquidGlassModule.log(Log.WARN, "X native slot restored; requesting suppression again")
                    confirmed = false
                    requestedAt = now
                    next.request(false)
                    return
                }
                if (requestedAt == 0L) requestedAt = now
                if (now - requestedAt >= DRAW_TIMEOUT_MS) {
                    fallback("first suppression not confirmed; native kept")
                    return
                }
            } else if (!confirmed) {
                confirmed = true
                LiquidGlassModule.log(Log.INFO, "X suppression branch confirmed")
            }
            ready = true
            next.request(true)
        }

        private fun fallback(reason: String) {
            LiquidGlassModule.log(Log.WARN, "X glass fallback: $reason")
            retryAt = SystemClock.uptimeMillis() + 3000L
            clear()
        }

        private fun clear() {
            ready = false
            confirmed = false
            requestedAt = 0L
            val previous = slot
            slot = null
            try {
                previous?.request(false)
            } finally {
                dock?.close()
                dock = null
            }
        }

        fun close() {
            main.removeCallbacks(pulse)
            root.removeOnAttachStateChangeListener(this)
            clear()
        }

        override fun onViewAttachedToWindow(view: View) { schedule() }
        override fun onViewDetachedFromWindow(view: View) { onPause(activity) }

        private fun activate(tab: Enum<*>) {
            val active = slot ?: return
            val model = active.model ?: return
            if (!canSuppress(active)) return
            try {
                if (active.isHidden && model.tabs.any { it.value == tab }) active.api.click.invoke(model.click, tab)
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
                    glasmio?.show(true, true, night, bottom, offsetX.coerceIn(-maxOffset, maxOffset),
                        GlassConfig.widthScale, GlassConfig.pillScale)
                } else {
                    val maxWidth = (laneWidth - dp(16)).coerceAtLeast(1)
                    val width = (dp(82 * TabBarBridge.tabCount(row) + 8) * GlassConfig.widthScale).roundToInt().coerceIn(1, maxWidth)
                    val height = dp(52)
                    val left = ((laneWidth - width) / 2 + offsetX).coerceIn(0, laneWidth - width)
                    standard?.layout(left, root.height - height - bottom, width, height, night)
                }
            }

            fun setPresented(active: Boolean) {
                interactive = active
                val alpha = if (active) 1f else WARMUP_ALPHA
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
