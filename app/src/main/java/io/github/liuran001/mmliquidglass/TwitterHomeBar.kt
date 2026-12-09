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
    private const val GUARD_MS = 250L
    private const val DRAW_TIMEOUT_MS = 2000L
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

    private class Slot(val api: HostApi) : InvocationHandler {
        val state = api.newState.newInstance(0)
        var model: Model? = null
        var suppressed = false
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
        val click = function1.getMethod("invoke", Any::class.java)

        init {
            slot.getDeclaredConstructor(landing, bool, Map::class.java, tab, upload,
                function1, function1, function1, function0, composable)
        }

        fun isRegular(target: Any) = branch.getByte(target).toInt() == 6

        fun model(target: Any): Model? {
            if (hiddenArg.getBoolean(target) || !idleUpload.isInstance(uploadArg.get(target))) return null
            val entries = tabs.get(landingArg.get(target)) as? Map<*, *> ?: return null
            val selected = selectedArg.get(target) as? Enum<*> ?: return null
            if (entries.keys.map { (it as? Enum<*>)?.name } != tabNames || selected !in entries.keys) return null
            val items = entries.map { (key, value) ->
                if (key !is Enum<*> || !tab.isInstance(key) || !badge.isInstance(value)) return null
                Tab(key, title.invoke(null, key) as Int, drawable.getInt(filled.invoke(null, key)),
                    drawable.getInt(outline.invoke(null, key)), count.getInt(value))
            }
            if (items.any { it.title == 0 || it.icon == 0 || it.selectedIcon == 0 }) return null
            val tabClick = clickArg.get(target)?.takeIf(function1::isInstance) ?: return null
            return Model(items, selected, tabClick)
        }
    }

    @JvmStatic fun install(loader: ClassLoader) {
        try {
            val api = HostApi(loader)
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
            val next = slots.singleOrNull()?.takeIf { it.model != null }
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
            if (current.failed() || (!current.drawn() && now - current.createdAt >= DRAW_TIMEOUT_MS)) {
                fallback(if (confirmed) "renderer lost; native restored" else "renderer never became ready; native kept")
                return
            }
            if (!current.drawn()) return
            current.setInteractive(next.suppressed)
            if (!next.suppressed) {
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
            if (!active.suppressed || !canSuppress(active)) return
            try {
                if (model.tabs.any { it.value == tab }) active.api.click.invoke(model.click, tab)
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
            private var installed = false

            private fun dp(value: Number) = (value.toFloat() * density).roundToInt()

            fun update(model: Model, refresh: Boolean) {
                model.tabs.forEach { tab -> cells.getValue(tab.value).update(tab.badge, tab.value == model.selected, night) }
                if (!installed) {
                    setInteractive(false)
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

            fun setInteractive(active: Boolean) {
                interactive = active
                mount.importantForAccessibility = if (active) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }

            fun drawn(): Boolean = if (extreme) {
                val panel = glasmio?.activePanel() as? GlasmioPanel
                panel?.hasDrawnNavigation == true && panel.hasDrawnSurface
            } else standard?.hasDrawn() == true

            fun failed(): Boolean = if (extreme) glasmio?.hasFailed() == true else standard?.isFailed() == true

            fun close() {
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
