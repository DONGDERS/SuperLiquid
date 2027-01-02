package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import java.lang.reflect.Method
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.roundToInt

internal object NeteaseHomeBar {
    private const val KEY = "netease"
    private const val PACKAGE = "com.netease.cloudmusic"
    private const val NATIVE_PLAYER = "$PACKAGE.ui.MiniNewStyleRootView"
    private val bindings = WeakHashMap<FrameLayout, WeakReference<Binding>>()

    private class HostTheme(root: View) {
        private data class Router(val instance: Method, val night: Method, val customDark: Method)

        private val router = runCatching {
            val type = root.context.classLoader.loadClass("$PACKAGE.theme.core.ResourceRouter")
            Router(type.getMethod("getInstance"), type.getMethod("isNightTheme"), type.getMethod("isCustomDarkTheme"))
        }.getOrNull()
        private var nextRead = 0L
        private var night = false

        fun night(root: View): Boolean {
            val now = SystemClock.uptimeMillis()
            if (now >= nextRead) {
                nextRead = now + 250
                night = router?.let { methods ->
                    runCatching {
                        val current = methods.instance.invoke(null)
                        methods.night.invoke(current) == true || methods.customDark.invoke(current) == true
                    }.getOrNull()
                } ?: (root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            }
            return night
        }
    }

    @JvmStatic fun onActivityResume(activity: Activity) {
        val root = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
        val binding = bindings[root]?.get() ?: Binding(root, activity.javaClass.simpleName).also {
            bindings[root] = WeakReference(it)
        }
        binding.refresh()
    }

    @JvmStatic fun refreshConfig() { bindings.values.forEach { it.get()?.refresh() } }

    private class Binding(val root: FrameLayout, private val windowName: String) : ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalLayoutListener, View.OnAttachStateChangeListener {
        private val observer = root.viewTreeObserver
        private val ids = HashMap<String, Int>()
        private var dock: Dock? = null
        private var failedMode: Boolean? = null
        private var player: Player? = null
        private var nextPlayerScan = 0L
        private val bounds = Rect()
        private val theme = HostTheme(root)
        private val guard = object : Runnable {
            override fun run() {
                if (!root.isAttachedToWindow) return
                if (root.hasWindowFocus()) root.postInvalidateOnAnimation()
                root.postDelayed(this, 250)
            }
        }

        init {
            observer.addOnPreDrawListener(this)
            observer.addOnGlobalLayoutListener(this)
            root.addOnAttachStateChangeListener(this)
            root.post(guard)
        }

        private fun id(name: String) = ids.getOrPut(name) { root.resources.getIdentifier(name, "id", PACKAGE) }
        private fun find(parent: View, name: String): View? = id(name).takeIf { it != 0 }?.let { parent.findViewById<View>(it) }

        fun refresh() {
            failedMode = null
            dock?.standard?.refresh()
            player?.retry()
            nextPlayerScan = 0L
            root.postInvalidateOnAnimation()
        }

        override fun onGlobalLayout() { nextPlayerScan = 0L }

        override fun onPreDraw(): Boolean {
            if (!root.hasWindowFocus()) return true
            val mode = GlassConfig.extremePerformance
            if (!GlassConfig.enabled || root.width <= 0 || root.height <= root.width ||
                find(root, "mainDrawerContainer")?.isShown == true) {
                clearDock()
                clearPlayer()
                failedMode = null
                return true
            }
            val container = find(root, "mainActivityRealContainer") as? RelativeLayout
            val page = container?.let { find(it, "mainActivityViewPager") } as? ViewGroup
            val night = theme.night(root)
            val adaptive = page?.let { find(it, "quickListenRootContainer") }?.let { visible(it) } == true
            try {
                if (root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
                    clearDock()
                    return true
                }
                if (failedMode == mode) return true
                val nav = container?.let { find(it, "bottomNav") } as? ViewGroup
                val header = page?.parent as? ViewGroup
                if (container == null || page == null || nav == null || header?.parent !== container ||
                    nav.parent !== container || nav.visibility == View.GONE || nav.width <= 0 || nav.height <= 0 ||
                    !page.isShown) {
                    clearDock()
                    return true
                }
                if (dock?.matches(page, nav, mode) != true) {
                    clearDock()
                    val chrome = listOf("bottomNavDividerLine", "navCenterBackground", "navigationBarBackground",
                        "navigationBarBackgroundPadLand").mapNotNull { find(container, it) }.filter { it.parent === container }
                    dock = Dock(root, page, nav, chrome, mode)
                }
                dock?.update(id("desc"), night, adaptive)
            } catch (error: Throwable) {
                clearDock()
                failedMode = mode
                LiquidGlassModule.logErr("Netease home glass", error)
            } finally {
                try {
                    updatePlayer(container, page, mode, night, adaptive)
                } catch (error: Throwable) {
                    clearPlayer()
                    nextPlayerScan = SystemClock.uptimeMillis() + 1000
                    LiquidGlassModule.logErr("Netease mini-player glass", error)
                }
            }
            return true
        }

        private fun visible(view: View): Boolean {
            if (!view.isShown || !view.isLaidOut || !view.getGlobalVisibleRect(bounds) ||
                bounds.width() < view.width / 2 || bounds.height() < view.height / 2) return false
            var ancestor: View? = view
            while (ancestor != null && ancestor !== root) {
                if (ancestor.alpha <= .01f || ancestor.width <= 0 || ancestor.height <= 0) return false
                ancestor = ancestor.parent as? View
            }
            return ancestor === root
        }

        private fun findPlayer(view: View, resolve: (View) -> Player?): Player? {
            if (view.visibility != View.VISIBLE || view.alpha <= .01f || view.width <= 0 || view.height <= 0) return null
            if ((view.id == id("miniPlayBarReallyRoot") || view.javaClass.name == NATIVE_PLAYER) &&
                view.parent is FrameLayout && visible(view)) return resolve(view)
            if (view is ViewGroup) for (index in view.childCount - 1 downTo 0) {
                findPlayer(view.getChildAt(index), resolve)?.let { return it }
            }
            return null
        }

        private fun findBackdrop(stack: View): ViewGroup? {
            var branch = stack
            while (branch !== root) {
                val parent = branch.parent as? ViewGroup ?: return null
                val index = parent.indexOfChild(branch)
                val source = (0 until index).mapNotNull { parent.getChildAt(it) as? ViewGroup }
                    .filter { it !is GlassBackdropSurface && visible(it) }
                    .maxByOrNull { it.width.toLong() * it.height }
                if (source != null) return source
                branch = parent
            }
            return null
        }

        private fun updatePlayer(container: ViewGroup?, page: ViewGroup?, mode: Boolean, night: Boolean, adaptive: Boolean) {
            val now = SystemClock.uptimeMillis()
            val active = player
            if (active != null && (!visible(active.foreground) || !visible(active.page) || active.extreme != mode)) {
                clearPlayer()
                nextPlayerScan = 0L
            }
            if (now >= nextPlayerScan) {
                nextPlayerScan = now + 250
                val next = findPlayer(root) { foreground ->
                    val content = foreground.parent as FrameLayout
                    var stack: View = content
                    var ancestor = content.parent as? View
                    while (ancestor != null && ancestor !== root) {
                        if (ancestor.javaClass.name == "$PACKAGE.module.minibar.widget.MiniBarContainer") stack = ancestor
                        if (ancestor.id == id("minPlayerBarContainer")) { stack = ancestor; break }
                        ancestor = ancestor.parent as? View
                    }
                    val source = page?.takeIf { stack.parent === container && visible(it) }
                        ?: findBackdrop(stack) ?: return@findPlayer null
                    player?.takeIf { it.matches(stack, content, foreground, source) }
                        ?: Player(stack, content, foreground, source, mode, windowName)
                }
                if (next !== player) {
                    clearPlayer()
                    player = next
                }
            }
            val bound = player ?: return
            val decorations = (0 until bound.content.childCount).map { bound.content.getChildAt(it) }.filter {
                it.id == id("v4ShadowView") || it.id == id("v4ShadowViewMask") || it.id == id("shadowView")
            }
            bound.update(decorations, night, adaptive, dock?.topInWindow())
        }

        private fun clearDock() { dock?.close(); dock = null }
        private fun clearPlayer() { player?.close(); player = null }
        fun dispose() {
            root.removeCallbacks(guard)
            val attachedObserver = if (observer.isAlive) observer else root.viewTreeObserver
            attachedObserver.removeOnPreDrawListener(this)
            attachedObserver.removeOnGlobalLayoutListener(this)
            root.removeOnAttachStateChangeListener(this)
            clearDock()
            clearPlayer()
        }
        override fun onViewDetachedFromWindow(view: View) { dispose(); bindings.remove(root) }
        override fun onViewAttachedToWindow(view: View) = Unit
    }

    private class Dock(
        private val root: FrameLayout, private val page: ViewGroup, private val nav: ViewGroup,
        private val chrome: List<View>, private val extreme: Boolean,
    ) {
        private val layer = FrameLayout(root.context).apply { clipChildren = false; clipToPadding = false }
        private val row = LinearLayout(root.context)
        var standard: LiquidGlassInstaller.StandardTabBinding? = null
            private set
        private var glasmio: GlasmioNavigationInstaller? = null
        private val deadline = SystemClock.uptimeMillis() + 1800
        private val hidden = LinkedHashSet<View>()
        private val rootPosition = IntArray(2)
        private val position = IntArray(2)
        private var tabs = emptyList<Tab>()
        private var catalogSource = emptyList<NativeTab>()
        private var nativeCatalog: RuntimeTabCatalog.Catalog? = null
        private var lastSelection: View? = null
        private var firstFrame = false
        private var handoff = NavigationSelectionHandoff<View>()
        private val pageHeight = PageHeight(page)
        private val appearance = StandardGlassAppearance(layer, page)

        init {
            root.addView(layer, FrameLayout.LayoutParams(-1, -1))
            try {
                if (extreme) glasmio = LiquidGlassInstaller.installGlasmio(layer, page, row)
                else standard = LiquidGlassInstaller.installStandardTabs(layer, row, page)
                    ?: error("standard renderer unavailable")
            } catch (error: Throwable) {
                close()
                throw error
            }
        }

        fun matches(page: ViewGroup, nav: ViewGroup, extreme: Boolean) =
            this.page === page && this.nav === nav && this.extreme == extreme

        fun update(titleId: Int, night: Boolean, adaptive: Boolean) {
            val native = (0 until nav.childCount).mapNotNull { index ->
                val frame = nav.getChildAt(index) as? ViewGroup ?: return@mapNotNull null
                val button = frame.getChildAt(0) ?: return@mapNotNull null
                val title = if (titleId == 0) null else button.findViewById<TextView>(titleId)
                if (frame.visibility == View.VISIBLE && frame.width > 0 && button.isClickable && title != null)
                    NativeTab(frame, button, title) else null
            }
            if (native.size < 2) {
                restore()
                layer.visibility = View.INVISIBLE
                return
            }
            layer.visibility = View.VISIBLE
            val actual = native.firstOrNull { it.frame.isSelected || it.button.isSelected || it.title.isSelected }?.button
                ?: lastSelection?.takeIf { old -> native.any { it.button === old } } ?: native.first().button
            lastSelection = actual
            handoff = handoff.reconcile(actual, SystemClock.uptimeMillis())
            val selected = handoff.selectedOr(actual)
            if (catalogSource != native || nativeCatalog == null) {
                catalogSource = native
                nativeCatalog = RuntimeTabCatalog.reportCells(root.context, KEY, native.map { it.button },
                    native.map { nav.indexOfChild(it.frame) })
            }
            val catalog = nativeCatalog ?: return
            if (catalog.keys.size != native.size) return
            val order = if (GlassConfig.matchesTabCatalog(catalog.keys)) {
                TabCatalogRules.candidateOrder(catalog.keys, GlassConfig.tabOrder.toList()).filter { key ->
                    val index = catalog.keys.indexOf(key)
                    key !in GlassConfig.tabHidden || catalog.locked[index] || native[index].button === selected
                }
            } else catalog.keys
            val spec = order.map { key ->
                val index = catalog.keys.indexOf(key)
                native[index] to GlassConfig.tabLabel(key, catalog.labels[index])
            }
            if (tabs.map { it.native to it.contentDescription.toString() } != spec) {
                tabs = spec.map { (item, label) -> Tab(item, label, nav) { click(it) } }
                row.removeAllViews()
                tabs.forEach { row.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
                standard?.onTabsChanged()
            }
            tabs.forEach { tab ->
                tab.isSelected = tab.native.button === selected
                tab.isEnabled = tab.native.button.isEnabled
                if (tab.native.frame.isDirty) tab.invalidate()
            }
            val active = tabs.indexOfFirst { it.isSelected }
            if (active < 0 || tabs.size < 2) { restore(); layer.visibility = View.INVISIBLE; return }
            val accent = native.firstOrNull { it.button === actual }?.title?.currentTextColor ?: 0
            if (accent != 0) HostApp.NETEASE.accentOverride = accent
            val density = root.resources.displayMetrics.density
            val scale = GlassConfig.pillScale.takeIf { it.isFinite() }?.coerceIn(.1f, 3f) ?: 1f
            val widthScale = GlassConfig.widthScale.takeIf { it.isFinite() }?.coerceIn(.5f, 1.2f) ?: 1f
            val inset = root.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())?.bottom ?: 0
            root.getLocationInWindow(rootPosition)
            nav.getLocationInWindow(position)
            val nativeBottom = position[1] - rootPosition[1] + nav.height
            val bottom = (minOf(nativeBottom, root.height - inset) - (GlassConfig.barOffsetDp * density).roundToInt()).coerceAtLeast(1)
            val offsetX = (GlassConfig.barOffsetXDp * density).roundToInt()
            val side = if (extreme) (24f * density).roundToInt() else 2 * LiquidGlassInstaller.standardTabSideInset(density)
            val sizeScale = if (extreme) 1f else scale
            val width = ((82f * tabs.size + 8f) * density * widthScale * sizeScale)
                .roundToInt().coerceIn(1, (root.width - side).coerceAtLeast(1))
            val height = if (extreme) (NavigationBarSurfaceHeight.value * density).roundToInt().coerceAtLeast(1)
                else (nav.height * scale).roundToInt().coerceIn(1, bottom)
            val left = ((root.width - width) / 2 + offsetX).coerceIn(0, root.width - width)
            standard?.layout(left, bottom - height, width, height,
                appearance.resolve(left, bottom - height, width, height, night, adaptive))
            glasmio?.let { renderer ->
                if (row.width != width || row.height != height || row.isLayoutRequested) {
                    row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    row.layout(0, 0, width, height)
                }
                renderer.show(true, true, night, root.height - bottom, offsetX, widthScale, scale, active, adaptive = adaptive)
            }
            check(standard?.isFailed() != true && glasmio?.hasFailed() != true)
            val drawn = standard?.hasDrawn() == true || (glasmio?.activePanel() as? GlasmioPanel)?.hasDrawnNavigation == true
            if (!drawn) {
                check(firstFrame || SystemClock.uptimeMillis() <= deadline) { "navigation first frame timed out" }
                root.postInvalidateOnAnimation()
                return
            }
            hide(nav)
            chrome.forEach(::hide)
            if (!firstFrame) {
                firstFrame = true
                LiquidGlassModule.log(Log.INFO, "Netease navigation ready: extreme=$extreme tabs=${tabs.size}")
            }
            page.getLocationInWindow(position)
            pageHeight.fill(rootPosition[1] + nativeBottom - position[1])
        }

        fun topInWindow(): Float? = standard?.topInWindow()
            ?: (glasmio?.activePanel() as? GlasmioPanel)?.navigationTopInWindow()

        private fun click(tab: Tab) {
            if (tab !in tabs || tab.native.frame.parent !== nav || !tab.native.button.isEnabled) return
            standard?.awaitNativeSelection(tab)
            handoff = handoff.request(tab.native.button, lastSelection, SystemClock.uptimeMillis())
            if (!tab.native.button.performClick()) handoff = NavigationSelectionHandoff()
            root.postInvalidateOnAnimation()
        }

        private fun hide(view: View) {
            if (view.visibility != View.VISIBLE) return
            hidden.add(view)
            view.visibility = View.INVISIBLE
        }

        private fun restore() {
            appearance.close()
            pageHeight.restore()
            hidden.forEach { if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE }
            hidden.clear()
        }

        fun close() {
            restore()
            standard?.close()
            glasmio?.close()
            root.removeView(layer)
        }
    }

    private data class NativeTab(val frame: ViewGroup, val button: View, val title: TextView)

    internal interface NativeSizedTab {
        fun drawArt(canvas: Canvas, width: Float, height: Float)
    }

    private class Tab(val native: NativeTab, label: String, private val nav: View, click: (Tab) -> Unit) :
        View(nav.context), NativeSizedTab, TabIconTint.Source {
        private val titleBounds = Rect()
        override fun tintSource(): View = native.frame

        init {
            contentDescription = label
            setOnClickListener { click(this) }
        }

        override fun onDraw(canvas: Canvas) = drawArt(canvas, width.toFloat(), height.toFloat())

        override fun drawArt(canvas: Canvas, width: Float, height: Float) {
            val frame = native.frame
            val title = native.title
            val top = maxOf(0, -frame.top)
            val bottom = minOf(frame.height, nav.height - frame.top)
            if (frame.width <= 0 || bottom <= top) return
            val scale = minOf(width / frame.width, height / (bottom - top))
            val left = (width - frame.width * scale) / 2f
            val y = (height - (bottom - top) * scale) / 2f - top * scale
            titleBounds.set(0, 0, title.width, title.height)
            frame.offsetDescendantRectToMyCoords(title, titleBounds)
            val hasTitle = title.visibility == View.VISIBLE && !titleBounds.isEmpty
            val save = canvas.save()
            try {
                canvas.translate(left, y)
                canvas.scale(scale, scale)
                canvas.clipRect(0, top, frame.width, bottom)
                if (hasTitle) canvas.clipOutRect(titleBounds)
                val sizes = GlassConfig.tabItemSizes
                TabItemDisplay.drawSource(canvas, frame, TabItemSizes.of(0, sizes.icon(), 0))
            } finally { canvas.restoreToCount(save) }
            if (!hasTitle) return
            val textSave = canvas.save()
            try {
                canvas.clipRect(0f, 0f, width, height)
                canvas.translate(left + titleBounds.exactCenterX() * scale - title.width / 2f,
                    (y + titleBounds.exactCenterY() * scale - title.height / 2f)
                        .coerceIn(0f, (height - title.height).coerceAtLeast(0f)))
                TabItemDisplay.drawPart(canvas, title, GlassConfig.tabItemSizes.textScale())
            } finally { canvas.restoreToCount(textSave) }
        }
    }

    private class PageHeight(private val page: View) {
        private var originalHeight = 0
        private var appliedHeight: Int? = null

        fun fill(height: Int) {
            if (height <= 0) return
            val params = page.layoutParams ?: return
            if (params.height != appliedHeight) originalHeight = params.height
            if (params.height == height) return
            appliedHeight = height
            params.height = height
            page.layoutParams = params
        }

        fun restore() {
            val params = page.layoutParams ?: return
            if (params.height == appliedHeight) {
                params.height = originalHeight
                page.layoutParams = params
            }
            appliedHeight = null
        }
    }

    private class Player(
        private val stack: View, val content: FrameLayout, val foreground: View,
        val page: ViewGroup, val extreme: Boolean, private val windowName: String,
    ) {
        private val hidden = LinkedHashSet<View>()
        private var surface: GlassBackdropSurface? = null
        private var background: Drawable? = null
        private var nativeTranslation = stack.translationY
        private var offset = 0f
        private var deadline = 0L
        private var failed = false
        private var reported = false

        fun matches(stack: View, content: FrameLayout, foreground: View, page: ViewGroup) =
            this.stack === stack && this.content === content && this.foreground === foreground && this.page === page

        fun retry() { failed = false }

        fun update(decorations: List<View>, night: Boolean, adaptive: Boolean, glassTop: Float?) {
            if (!foreground.isShown || foreground.width <= 0 || foreground.height <= 0) { close(); return }
            if (failed) return
            if (stack.translationY != nativeTranslation - offset) {
                nativeTranslation = stack.translationY
                offset = 0f
            }
            val scale = (stack.parent as? View)?.let(BottomClearance::scaleY) ?: 1f
            val naturalBottom = BottomClearance.edge(foreground, foreground.height) + offset * scale
            val extra = GlassConfig.neteasePlayerLiftDp * stack.resources.displayMetrics.density
            offset = ceil(BottomClearance.lift(naturalBottom, glassTop, scale, extra))
            val translation = nativeTranslation - offset
            if (stack.translationY != translation) stack.translationY = translation
            val glass = surface ?: GlassBackdropSurface(content, page, extreme, night).also {
                surface = it
                content.addView(it, 0, FrameLayout.LayoutParams(1, 1))
            }
            glass.place(foreground.left, foreground.top, foreground.width, foreground.height, night, adaptive)
            val now = SystemClock.uptimeMillis()
            val drawn = glass.drawn()
            if (drawn) deadline = 0L else if (deadline == 0L) deadline = now + 1800
            if (glass.failed() || !drawn && now > deadline) {
                close()
                failed = true
                LiquidGlassModule.log(Log.WARN, "Netease mini-player glass did not render: $windowName extreme=$extreme")
                return
            }
            if (!drawn) { content.postInvalidateOnAnimation(); return }
            if (!reported) {
                reported = true
                LiquidGlassModule.log(Log.INFO, "Netease mini-player ready: $windowName extreme=$extreme ${foreground.width}x${foreground.height}")
            }
            decorations.filter { it.visibility == View.VISIBLE }.forEach { hidden.add(it); it.visibility = View.INVISIBLE }
            foreground.background?.let { background = it; setBackground(null) }
        }

        private fun setBackground(drawable: Drawable?) {
            val start = foreground.paddingStart
            val top = foreground.paddingTop
            val end = foreground.paddingEnd
            val bottom = foreground.paddingBottom
            foreground.background = drawable
            foreground.setPaddingRelative(start, top, end, bottom)
        }

        fun close() {
            surface?.close(); surface = null
            deadline = 0L
            if (foreground.background == null && background != null) setBackground(background)
            background = null
            hidden.forEach { if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE }
            hidden.clear()
            if (stack.translationY == nativeTranslation - offset) stack.translationY = nativeTranslation
            offset = 0f
        }
    }
}
