package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.liuran001.mmliquidglass.SpotifyNavSemantics.Role
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import io.github.neoruaa.glasmio.icons.SfSymbol
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import kotlin.math.roundToInt

internal object SpotifyHomeBar {
    private const val KEY = "spotify"
    private const val GUARD_MS = 250L
    private const val DRAW_TIMEOUT_MS = 2000L
    private const val SEMANTICS_GRACE_MS = 1000L
    private const val OVERLAP_TOUCH_ID = "fragment_container_bottom_overlap_touch_event_consumer"
    private val gradientIds = listOf("bottom_gradient", "bottom_gradient_black_fade")
    private var current = WeakReference<Binding>(null)
    private val nativeTouchHooks = mutableSetOf<Method>()
    private val overlapTouchHooks = mutableSetOf<Method>()

    @JvmStatic fun onHomeResume(activity: Activity) {
        if (Build.VERSION.SDK_INT < 34) {
            LiquidGlassModule.log(Log.INFO, "Spotify native retained: direct Compose navigation needs Android 14")
            return
        }
        val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val old = current.get()
        if (old != null && old.root === root) { old.resume(); return }
        old?.dispose()
        current = WeakReference(Binding(root))
        LiquidGlassModule.log(Log.INFO, "Spotify glass layout probe started: " + activity.javaClass.name)
    }

    @JvmStatic fun refreshConfig() { current.get()?.refresh() }
    @JvmStatic fun onPause(activity: Activity) { bindingFor(activity)?.pause() }
    @JvmStatic fun onDestroy(activity: Activity) { bindingFor(activity)?.dispose() }

    private fun bindingFor(activity: Activity) = current.get()?.takeIf {
        it.root === activity.window.peekDecorView()?.findViewById<View>(android.R.id.content)
    }

    private fun watchTouchDispatch(view: ViewGroup) {
        val dispatch = view.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java)
        if (dispatch in nativeTouchHooks) return
        LiquidGlassModule.hookIntercept(dispatch) { chain ->
            val binding = current.get() ?: return@hookIntercept chain.proceed()
            val target = chain.thisObject
            val suppress = binding.ownsNativeTouch(target)
            val route = binding.touchRoute(target)
            if (!suppress && route == null) return@hookIntercept chain.proceed()
            val event = chain.getArg(0) as? MotionEvent ?: return@hookIntercept chain.proceed()
            if (suppress && event.actionMasked != MotionEvent.ACTION_CANCEL) return@hookIntercept false
            if (route == TouchRoute.ROOT && event.actionMasked == MotionEvent.ACTION_DOWN) binding.startTouchTrace(event)
            val handled = chain.proceed()
            if (route != null) binding.traceTouch(route, event, handled == true)
            handled
        }
        nativeTouchHooks.add(dispatch)
    }

    private fun watchOverlapTouch(view: View) {
        val touch = view.javaClass.getMethod("onTouchEvent", MotionEvent::class.java)
        if (touch.declaringClass != view.javaClass || touch in overlapTouchHooks) return
        LiquidGlassModule.hookIntercept(touch) { chain ->
            val handled = chain.proceed()
            current.get()?.traceOverlapTouch(chain.thisObject, chain.getArg(0) as? MotionEvent, handled == true)
            handled
        }
        overlapTouchHooks.add(touch)
    }

    private enum class TouchRoute { ROOT, PAGE, GLASS, OVERLAP }

    private class TouchTrace(val downX: Float, val downY: Float, val downTime: Long) {
        var vertical = false
        var routes = 0
        var moveRoutes = 0
    }

    private data class Dock(val nav: ViewGroup, val page: ViewGroup)
    private data class Geometry(val tabs: Rect, val action: Rect)

    @android.annotation.TargetApi(34)
    private class Binding(val root: FrameLayout) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val ids = mutableMapOf<String, Int>()
        private val density = root.resources.displayMetrics.density
        private var observer = root.viewTreeObserver
        private var dock: Dock? = null
        private var semantics: SpotifyNavSemantics? = null
        private var snapshot: SpotifyNavSemantics.Snapshot? = null
        private var catalog: RuntimeTabCatalog.Catalog? = null
        private var nextReport = 0L
        private var nextScan = 0L
        private var retryAt = 0L
        private var unreadableSince = 0L
        private var resumed = true
        private var disposed = false
        private var missing = ""
        private var mount: FrameLayout? = null
        private var row: LinearLayout? = null
        private var standard: LiquidGlassInstaller.StandardTabBinding? = null
        private var standardAction: PublishGlassButton? = null
        private var extremeNav: GlasmioPanel? = null
        private var extremeAction: GlasmioPanel? = null
        private var copied = emptyList<Pair<Role, String>>()
        private var icons = emptyList<ImageView>()
        private var items = emptyList<GlasmioTabItem<View>>()
        private var selected: Role? = null
        private var iconColor = 0
        private var extreme = false
        private var deadline = 0L
        private var takenOver = false
        private var nativeOwner: View? = null
        private val hiddenLayer = Paint().apply { alpha = 0 }
        private var ownsLayer = false
        private var nativeAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        private val gradients = linkedSetOf<View>()
        private var player: SpotifyMiniPlayer? = null
        private var playerMismatch = false
        private var hitGeometry: Geometry? = null
        private var overlapTouch: View? = null
        private var touchTrace: TouchTrace? = null
        private var nextTouchLog = 0L
        private val touchSlop = android.view.ViewConfiguration.get(root.context).scaledTouchSlop
        private val rootLocation = IntArray(2)
        private val viewLocation = IntArray(2)
        private val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused && resumed && !disposed) {
                resetPendingChecks()
                root.postInvalidateOnAnimation()
            }
        }
        private val guard = object : Runnable {
            override fun run() {
                if (disposed || !resumed || !root.isAttachedToWindow) return
                sync()
                root.postDelayed(this, GUARD_MS)
            }
        }

        init {
            observer.addOnPreDrawListener(this)
            observer.addOnWindowFocusChangeListener(focusListener)
            root.addOnAttachStateChangeListener(this)
            root.postDelayed(guard, GUARD_MS)
        }

        fun refresh() {
            if (disposed) return
            if (!GlassConfig.enabled) { clear(); return }
            if (!resumed) return
            val next = root.viewTreeObserver
            if (next !== observer && next.isAlive) {
                removeObserverListeners()
                observer = next
                observer.addOnPreDrawListener(this)
                observer.addOnWindowFocusChangeListener(focusListener)
            }
            nextScan = 0L
            retryAt = 0L
            standard?.refresh()
            root.postInvalidateOnAnimation()
        }

        private fun removeObserverListeners() {
            if (!observer.isAlive) return
            observer.removeOnPreDrawListener(this)
            observer.removeOnWindowFocusChangeListener(focusListener)
        }

        private fun resetPendingChecks() {
            nextScan = 0L
            unreadableSince = 0L
            if (mount != null && !takenOver) deadline = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
            player?.resume()
        }

        fun resume() {
            if (!resumed) {
                resumed = true
                resetPendingChecks()
                root.postDelayed(guard, GUARD_MS)
            }
            refresh()
        }

        fun pause() {
            resumed = false
            touchTrace = null
            root.removeCallbacks(guard)
        }

        fun ownsNativeTouch(target: Any?) = takenOver && target === dock?.nav

        fun touchRoute(target: Any?): TouchRoute? {
            if (!takenOver || !resumed) return null
            return when {
                target === root -> TouchRoute.ROOT
                target === dock?.page -> TouchRoute.PAGE
                else -> null
            }
        }

        fun startTouchTrace(event: MotionEvent) {
            touchTrace = TouchTrace(event.rawX, event.rawY, event.downTime)
        }

        fun traceOverlapTouch(target: Any?, event: MotionEvent?, handled: Boolean) {
            if (target != null && target === overlapTouch && event != null) traceTouch(TouchRoute.OVERLAP, event, handled)
        }

        fun traceTouch(route: TouchRoute, event: MotionEvent, handled: Boolean) {
            val gesture = touchTrace?.takeIf { it.downTime == event.downTime } ?: return
            val action = event.actionMasked
            if (handled && action == MotionEvent.ACTION_DOWN) gesture.routes = gesture.routes or (1 shl route.ordinal)
            if (action == MotionEvent.ACTION_MOVE) {
                if (handled) gesture.moveRoutes = gesture.moveRoutes or (1 shl route.ordinal)
                val vertical = kotlin.math.abs(event.rawY - gesture.downY)
                if (vertical > touchSlop && vertical > kotlin.math.abs(event.rawX - gesture.downX)) gesture.vertical = true
            }
            if (route != TouchRoute.ROOT || (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL)) return
            touchTrace = null
            val now = SystemClock.uptimeMillis()
            if (!gesture.vertical || now < nextTouchLog) return
            nextTouchLog = now + 1000L
            val down = TouchRoute.entries.filter { gesture.routes and (1 shl it.ordinal) != 0 }
            val move = TouchRoute.entries.filter { gesture.moveRoutes and (1 shl it.ordinal) != 0 }
            LiquidGlassModule.log(Log.INFO, "Spotify vertical touch: extreme=$extreme down=$down move=$move " +
                "cancelled=${action == MotionEvent.ACTION_CANCEL}")
        }

        private fun installTouchDiagnostics(target: Dock) {
            runCatching {
                watchTouchDispatch(root)
                watchTouchDispatch(target.page)
                val parent = target.nav.parent as? ViewGroup ?: return@runCatching
                val overlap = find(parent, OVERLAP_TOUCH_ID)?.takeIf { it.parent === parent && it !is ViewGroup }
                overlapTouch = overlap
                if (overlap != null) watchOverlapTouch(overlap)
            }.onFailure { LiquidGlassModule.logErr("Spotify touch diagnostics unavailable", it) }
        }

        override fun onPreDraw(): Boolean { sync(); return true }

        private fun find(parent: View, name: String): View? = ids.getOrPut(name) {
            root.resources.getIdentifier(name, "id", HostApp.SPOTIFY.pkg)
        }.takeIf { it != 0 }?.let { parent.findViewById<View>(it) }

        private fun locate(): Dock? {
            val nav = find(root, "navigation_bar") as? ViewGroup ?: return null
            val layout = nav.parent as? ViewGroup ?: return null
            val page = find(layout, "fragment_container") as? ViewGroup ?: return null
            val overlay = find(layout, "fragment_overlay_container") as? ViewGroup
            if (overlay?.isShown == true && overlay.childCount > 0 &&
                (0 until overlay.childCount).any { overlay.getChildAt(it).let { child -> child.isShown && child.alpha > 0f && child.height > 0 } }) return null
            if (!GlassConfig.enabled || !root.isHardwareAccelerated || !nav.isShown || nav.alpha < .99f ||
                !page.isShown || nav.width <= 0 || nav.height <= 0 ||
                root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return null
            return Dock(nav, page)
        }

        private fun sync() {
            if (disposed || !resumed || !root.hasWindowFocus() || root.windowVisibility != View.VISIBLE) return
            val now = SystemClock.uptimeMillis()
            try {
                val target = locate()
                if (target != dock) {
                    clear()
                    dock = target
                    semantics = target?.let { SpotifyNavSemantics(it.nav) }
                    snapshot = null
                    catalog = null
                    nextScan = 0L
                    retryAt = 0L
                }
                if (target == null || now < retryAt) return
                val scanned = now >= nextScan
                if (scanned) {
                    nextScan = now + GUARD_MS
                    val live = semantics?.read()
                    if (live == null) {
                        val owner = nativeOwner
                        if (takenOver && owner != null && owner.parent === target.nav && owner.isShown) {
                            if (unreadableSince == 0L) unreadableSince = now
                            if (now - unreadableSince < SEMANTICS_GRACE_MS) return
                        }
                        fallback("navigation semantics not uniquely matched")
                        return
                    }
                    unreadableSince = 0L
                    if (snapshot?.owner !== live.owner || snapshot?.create?.label != live.create.label) clear()
                    if (snapshot?.tabs?.map { it.role to it.label } != live.tabs.map { it.role to it.label }) catalog = null
                    snapshot = live
                }
                val live = snapshot ?: return
                if (live.owner.parent !== target.nav || live.owner.visibility != View.VISIBLE || !live.owner.isAttachedToWindow) {
                    fallback("navigation owner changed"); nextScan = 0L; return
                }
                if (mount != null && extreme != GlassConfig.extremePerformance) clear()
                extreme = GlassConfig.extremePerformance
                val geometry = geometry(target, live.tabs.size) ?: run { fallback("invalid bottom geometry"); return }
                if (mount == null) {
                    create(target, live)
                    deadline = now + DRAW_TIMEOUT_MS
                }
                if (scanned || copied.isEmpty()) syncTabs(live, now)
                layout(geometry)
                if (standard?.isFailed() == true) error("standard tab selection failed")
                if (!ready()) {
                    if (!takenOver && now >= deadline) error("both glass surfaces did not draw")
                    return
                }
                hideNative(target, live.owner)
                val tabTop = if (extreme) extremeNav?.navigationTopInWindow() else standard?.topInWindow()
                val plus = standardAction?.host() ?: extremeAction
                val plusTop = plus?.takeIf { it.isLaidOut && !it.isLayoutRequested }?.let {
                    val outset = standardAction?.host()?.shadowPad() ?: actionOutset(geometry.action.width())
                    BottomClearance.edge(it, outset)
                }
                val top = if (tabTop != null && plusTop != null) minOf(tabTop, plusTop) else null
                syncPlayer(target, top)
                missing = ""
            } catch (error: Throwable) {
                val stage = if (takenOver) "after takeover" else "before takeover"
                clear()
                retryAt = now + DRAW_TIMEOUT_MS
                LiquidGlassModule.logErr("Spotify glass failure $stage; native restored", error)
            }
        }

        private fun fallback(reason: String) {
            if (reason != missing) {
                val stage = if (takenOver) "takeover lost" else "initial takeover not confirmed"
                LiquidGlassModule.log(Log.INFO, "Spotify $stage: $reason; native retained")
                missing = reason
            }
            clear()
            snapshot = null
        }

        private fun dp(value: Int) = (value.coerceIn(-120, 120) * density).roundToInt()
        private fun Float.scale() = if (isFinite()) coerceIn(.1f, 3f) else 1f

        private fun geometry(target: Dock, count: Int): Geometry? {
            val nav = target.nav
            root.getLocationInWindow(rootLocation)
            nav.getLocationInWindow(viewLocation)
            val left = viewLocation[0] - rootLocation[0]
            val top = viewLocation[1] - rootLocation[1]
            val right = left + nav.width
            val bottom = top + nav.height
            if (left < 0 || right > root.width || bottom > root.height || bottom < root.height * 3 / 4) return null
            val inset = LiquidGlassInstaller.standardTabSideInset(density)
            val minimum = 2 * inset + 1
            val actionBottom = (bottom - dp(GlassConfig.pubBottomDp)).coerceAtMost(root.height)
            val navBottom = (bottom - dp(GlassConfig.barOffsetDp)).coerceAtMost(root.height)
            val actionLimit = minOf(actionBottom, nav.width / 2)
            if (actionLimit < minimum || navBottom < minimum) return null
            val side = (nav.height * GlassConfig.pubScale.scale()).roundToInt().coerceIn(minimum, actionLimit)
            val actionRight = (right - dp(GlassConfig.pubSideDp)).coerceIn(left + side, right)
            val action = Rect(actionRight - side, actionBottom - side, actionRight, actionBottom)
            val navRight = action.left - 2 * inset
            val available = navRight - left
            val minWidth = 2 * inset + count
            if (available < minWidth) return null
            val scale = GlassConfig.pillScale.scale()
            val navWidth = (nav.width.toFloat() * count / (count + 1) * GlassConfig.widthScale.scale() * scale)
                .roundToInt().coerceIn(minWidth, available)
            val navLeft = (left + inset + dp(GlassConfig.barOffsetXDp)).coerceIn(left, navRight - navWidth)
            val baseHeight = if (extreme) NavigationBarSurfaceHeight.value * density else nav.height.toFloat()
            val navHeight = (baseHeight * scale).roundToInt().coerceIn(minimum, navBottom)
            return Geometry(Rect(navLeft, navBottom - navHeight, navLeft + navWidth, navBottom), action)
        }

        private fun drawable(role: Role, active: Boolean = false): Drawable {
            val resources = root.resources
            val names = role.artworkNames(active)
            val id = checkNotNull(names.firstNotNullOfOrNull { name ->
                resources.getIdentifier(name, "drawable", HostApp.SPOTIFY.pkg).takeIf { it != 0 }
            }) { "missing Spotify navigation artwork: ${names.joinToString()}" }
            return resources.getDrawable(id, root.context.theme).mutate()
        }

        private fun create(target: Dock, live: SpotifyNavSemantics.Snapshot) {
            val container = object : FrameLayout(root.context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (!takenOver || !resumed || !root.hasWindowFocus()) return false
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        val hit = hitGeometry ?: return false
                        if (!hit.tabs.contains(event.x.toInt(), event.y.toInt()) &&
                            !hit.action.contains(event.x.toInt(), event.y.toInt())) return false
                    }
                    return super.dispatchTouchEvent(event).also { traceTouch(TouchRoute.GLASS, event, it) }
                }
            }.apply {
                alpha = .01f
                clipChildren = false
                clipToPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            mount = container
            root.addView(container, FrameLayout.LayoutParams(-1, -1))
            val art = drawable(Role.CREATE)
            val click = Runnable { forward(Role.CREATE) }
            if (extreme) {
                val failed: (Throwable) -> Unit = { error -> root.post {
                    if (mount === container) {
                        LiquidGlassModule.logErr("Spotify Glasmio navigation renderer failed", error)
                        fallback("Glasmio navigation renderer failed")
                        retryAt = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
                    }
                } }
                extremeNav = GlasmioPanel(root.context, target.page, true, { it.performClick() }, failed,
                    captureSource = BackdropCaptureSource.GLASMIO_TAB)
                extremeAction = GlasmioPanel(root.context, target.page, true, {}, failed, onAdd = click,
                    actionLabel = live.create.label, captureSource = BackdropCaptureSource.GLASMIO_PLUS).apply { setActionDrawable(art) }
            } else {
                val strip = LinearLayout(root.context).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
                row = strip
                standard = checkNotNull(LiquidGlassInstaller.installStandardTabs(container, strip, target.page))
                standardAction = checkNotNull(PublishGlassButton.createStandard(root.context, target.page, true,
                    Color.WHITE, art, live.create.label, { click.run() }, null)).also {
                    it.host().syncExternalTheme(true)
                    check(it.panel()?.isRenderingSupported == true)
                }
            }
        }

        private fun syncTabs(live: SpotifyNavSemantics.Snapshot, now: Long) {
            val known = (catalog ?: RuntimeTabCatalog.Catalog(KEY).also { entry ->
                live.tabs.forEachIndexed { index, item ->
                    entry.keys.add(TabCatalogRules.cellKey(item.role.ordinal, item.role.name))
                    entry.labels.add(item.label)
                    entry.candidates.add(listOf(item.label))
                    entry.indices.add(index)
                    entry.locked.add(index == 0)
                }
                catalog = entry
                nextReport = 0L
            })
            if (now >= nextReport) {
                RuntimeTabCatalog.publish(root.context, known)
                nextReport = now + 3000L
            }
            val configured = GlassConfig.matchesTabCatalog(known.keys)
            val order = if (configured) TabCatalogRules.candidateOrder(known.keys, GlassConfig.tabOrder.toList()) else known.keys
            val next = order.mapNotNull { key ->
                val index = known.keys.indexOf(key)
                val item = live.tabs[index]
                if (configured && !known.locked[index] && key in GlassConfig.tabHidden && item.role != live.selected) null
                else item.role to if (configured) GlassConfig.tabLabel(key, item.label) else item.label
            }
            val color = GlassConfig.selectedIconColor(Color.WHITE)
            val changed = copied != next
            if (changed) {
                copied = next
                icons = next.map { (role, label) -> ImageView(root.context).apply {
                    contentDescription = label
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    setOnClickListener { forward(role) }
                } }
                items = icons.mapIndexed { index, icon ->
                    GlasmioTabItem<View>(icon, next[index].second, SfSymbol.House, next[index].second)
                }
                row?.let { strip ->
                    strip.removeAllViews()
                    icons.forEach { strip.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
                    standard?.onTabsChanged()
                }
            }
            if (changed || selected != live.selected || iconColor != color) {
                selected = live.selected
                iconColor = color
                icons.forEachIndexed { index, icon ->
                    val role = next[index].first
                    val active = role == selected
                    icon.isSelected = active
                    icon.setImageDrawable(drawable(role, active))
                    icon.imageTintList = ColorStateList.valueOf(if (active) color else 0xffb3b3b3.toInt())
                    val size = icon.drawable.intrinsicWidth.coerceAtLeast(1)
                    if (extreme) {
                        val spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
                        icon.measure(spec, spec)
                        icon.layout(0, 0, size, size)
                    }
                }
                extremeNav?.refreshTabContent()
            }
        }

        private fun actionOutset(side: Int) = PublishGlassButton.dragOutset(root.context, side)

        private fun layout(geometry: Geometry) {
            hitGeometry = geometry
            val tabs = geometry.tabs
            val action = geometry.action
            standard?.layout(tabs.left, tabs.top, tabs.width(), tabs.height(), true)
            standardAction?.let { place(it.host(), action, it.host().shadowPad()) }
            extremeNav?.let { nav ->
                val outset = actionOutset(minOf(tabs.width(), tabs.height()))
                nav.updateNavigationGeometry(tabs.height(), outset)
                nav.update(items, icons.firstOrNull { it.isSelected }, true, iconColor, Color.WHITE)
                place(nav, tabs, outset)
            }
            extremeAction?.let { button ->
                val outset = actionOutset(action.width())
                button.updateActionOutset(outset)
                button.updateButton(true)
                place(button, action, outset)
            }
        }

        private fun place(view: View, bounds: Rect, pad: Int) {
            val width = bounds.width() + 2 * pad
            val height = bounds.height() + 2 * pad
            val left = bounds.left - pad
            val top = bounds.top - pad
            val old = view.layoutParams as? FrameLayout.LayoutParams
            if (old?.width == width && old.height == height && old.leftMargin == left && old.topMargin == top) return
            val params = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = left
                topMargin = top
            }
            if (view.parent == null) mount?.addView(view, params) else view.layoutParams = params
        }

        private fun forward(role: Role) {
            root.post {
                if (!takenOver || !resumed || !root.hasWindowFocus() || locate() != dock) return@post
                val success = runCatching {
                    val live = semantics?.read()?.takeIf { it.owner === nativeOwner } ?: return@runCatching false
                    val item = (live.tabs + live.create).singleOrNull { it.role == role } ?: return@runCatching false
                    item.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }.getOrDefault(false)
                nextScan = 0L
                if (success) root.postInvalidateOnAnimation() else {
                    LiquidGlassModule.log(Log.WARN, "Spotify native action not dispatched: " + role.name)
                    root.postInvalidateOnAnimation()
                }
            }
        }

        private fun ready() = if (extreme) extremeNav?.hasDrawnNavigation == true && extremeAction?.hasDrawnAction == true
            else standard?.hasDrawn() == true && standardAction?.panel()?.hasDrawnGlass() == true

        private fun hideNative(target: Dock, owner: View) {
            val initial = !takenOver
            val restored = !initial && (owner.layerType != View.LAYER_TYPE_HARDWARE ||
                target.nav.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
            if (initial) {
                watchTouchDispatch(target.nav)
                check(owner.layerType == View.LAYER_TYPE_NONE) { "navigation owner already has a rendering layer" }
                installTouchDiagnostics(target)
                nativeOwner = owner
                nativeAccessibility = target.nav.importantForAccessibility
            }
            if (target.nav.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS) {
                nativeAccessibility = target.nav.importantForAccessibility
                target.nav.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            if (owner.layerType != View.LAYER_TYPE_HARDWARE) {
                check(owner.layerType == View.LAYER_TYPE_NONE) { "navigation owner changed rendering layer" }
                owner.setLayerType(View.LAYER_TYPE_HARDWARE, hiddenLayer)
                ownsLayer = true
            }
            check(owner.layerType == View.LAYER_TYPE_HARDWARE &&
                target.nav.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
            for (name in gradientIds) {
                find(target.nav.parent as View, name)?.takeIf { it.parent === target.nav.parent && it.visibility == View.VISIBLE }?.let {
                    gradients.add(it)
                    it.visibility = View.INVISIBLE
                }
            }
            takenOver = true
            mount?.let {
                if (it.alpha != 1f) it.alpha = 1f
                if (it.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_AUTO)
                    it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
            if (initial || restored) LiquidGlassModule.log(Log.INFO, if (initial)
                "Spotify native navigation initially hidden" else "Spotify native navigation restored by host and rehidden")
        }

        private fun syncPlayer(target: Dock, glassTop: Float?) {
            val parent = target.nav.parent as? ViewGroup ?: return
            val stack = find(parent, "now_playing_view_container")?.takeIf { it.parent === parent && it.isShown && it.alpha > 0f }
            val foreground = stack?.let { find(it, "now_playing_bar_layout") } as? ViewGroup
            val content = foreground?.parent as? FrameLayout
            if (stack == null || foreground == null || content == null || !foreground.isShown || foreground.width <= 0 || foreground.height <= 0 ||
                find(foreground, "progress_bar")?.parent !== foreground ||
                find(foreground, "cover_image") == null || find(foreground, "play_pause_button") == null ||
                find(foreground, "tracks_carousel_view") == null) {
                if (stack?.height?.let { it > 0 } == true && !playerMismatch) {
                    playerMismatch = true
                    LiquidGlassModule.log(Log.INFO, "Spotify mini-player structure not matched; native kept")
                }
                player?.close(); player = null; return
            }
            playerMismatch = false
            if (player?.matches(stack, foreground) != true) {
                player?.close()
                player = SpotifyMiniPlayer(stack, content, foreground, target.page, extreme)
            }
            player?.sync(glassTop)
        }

        private fun clear() {
            player?.close(); player = null
            nativeOwner?.let { owner ->
                if (ownsLayer && owner.layerType == View.LAYER_TYPE_HARDWARE) owner.setLayerType(View.LAYER_TYPE_NONE, null)
                dock?.nav?.let {
                    if (it.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
                        it.importantForAccessibility = nativeAccessibility
                }
            }
            nativeOwner = null
            touchTrace = null
            overlapTouch = null
            ownsLayer = false
            unreadableSince = 0L
            hitGeometry = null
            gradients.forEach { if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE }
            gradients.clear()
            takenOver = false
            standard?.close(); standard = null
            mount?.let(root::removeView); mount = null
            standardAction = null; extremeNav = null; extremeAction = null; row = null
            copied = emptyList(); icons = emptyList(); items = emptyList()
        }

        fun dispose() {
            if (disposed) return
            disposed = true
            root.removeCallbacks(guard)
            removeObserverListeners()
            root.removeOnAttachStateChangeListener(this)
            clear()
            if (current.get() === this) current.clear()
        }

        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            dispose()
        }
    }
}
