package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import io.github.neoruaa.glasmio.icons.SfSymbol
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

internal object YoutubeHomeBar {
    private const val KEY = "youtube"
    private const val GUARD_MS = 250L
    private const val DRAW_TIMEOUT_MS = 2000L
    private const val ARTWORK_RETRY_MS = 100L
    private val createLabels = setOf("创作", "創作", "创建", "建立", "Create", "＋", "+")
    private val homeLabels = setOf("Home", "首页", "首頁", "主頁", "主页")
    private val shortsLabels = setOf("Shorts", "短视频", "短影片")
    private var current = WeakReference<Binding>(null)

    @JvmStatic fun onHomeResume(activity: Activity) {
        val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val existing = current.get()
        if (existing != null && existing.root === root) {
            existing.refresh()
            return
        }
        existing?.dispose()
        current = WeakReference(Binding(root))
    }

    @JvmStatic fun refreshConfig() { current.get()?.refresh() }

    private data class Cell(val view: View, val icon: ImageView, val avatar: Boolean)
    private data class Dock(val container: ViewGroup, val pivot: HorizontalScrollView, val page: ViewGroup,
        val tabs: List<Cell>, val action: Cell)

    private fun ViewGroup.children() = (0 until childCount).map(::getChildAt)

    private class Binding(val root: FrameLayout) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val density = root.resources.displayMetrics.density
        private val pkg = HostApp.YOUTUBE.pkg
        private fun id(name: String) = root.resources.getIdentifier(name, "id", pkg)
        private val containerId = id("bottom_bar_container")
        private val pivotId = id("pivot_bar")
        private val pageId = id("pane_fragment_container")
        private val shortsRootId = id("reel_watch_fragment_root")
        private val shortsPlayerId = id("reel_watch_player")
        private val shortsRecyclerId = id("reel_recycler")
        private val homeBrowseId = id("browse_fragment_layout_coordinator_layout")
        private val homeTabsId = id("home_tabs_bar_host")
        private val homeResultsId = id("results")
        private val iconId = id("image")
        private val avatarId = id("pivot_bar_thumbnail")
        private val origin = IntArray(2)
        private val position = IntArray(2)
        private val shortsBounds = Rect()
        private val feedBounds = Rect()
        private val homeScrollThreshold = ViewConfiguration.get(root.context).scaledTouchSlop
        private val verticalScrollOffset by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { View::class.java.getDeclaredMethod("computeVerticalScrollOffset").apply { isAccessible = true } }
                .getOrNull()
        }
        private var homeBrowse: View? = null
        private var homeFeed: View? = null
        private var homeScrollAnchor = 0
        private var homeCompact = false
        private var holdingHomeDock = false
        private var homeFootprint: HomeFootprint? = null
        private val tracePosition = IntArray(2)
        private val traceVisible = Rect()
        private val lastGeometry = mutableMapOf<String, String>()
        private var shortsVisible = false
        private var shortsBackdrop = false
        private val shortsLayout = YoutubeShortsLayout(root, ::trace)
        private var openingShorts = false
        private var videoBackdrop: YoutubeVideoBackdrop? = null
        private var observer = root.viewTreeObserver
        private var disposed = false
        private var dock: Dock? = null
        private var catalog: RuntimeTabCatalog.Catalog? = null
        private var catalogAt = 0L
        private var mount: FrameLayout? = null
        private var row: LinearLayout? = null
        private var standard: LiquidGlassInstaller.StandardTabBinding? = null
        private var extremeNav: GlasmioPanel? = null
        private var standardAction: PublishGlassButton? = null
        private var standardActionFilter: Pair<Int, PorterDuffColorFilter>? = null
        private var extremeAction: GlasmioPanel? = null
        private var copies = emptyList<IconTab>()
        private val tabArtwork = mutableMapOf<String, Bitmap>()
        private val pendingArtwork = mutableSetOf<String>()
        private var artworkPage: String? = null
        private var artworkRetryAt = 0L
        private var tabItems = emptyList<GlasmioTabItem<View>>()
        private var selected: Cell? = null
        private var extreme = false
        private var takenOver = false
        private var deadline = 0L
        private var retryAt = 0L
        private val guard = object : Runnable {
            override fun run() {
                if (disposed || !root.isAttachedToWindow) return
                refreshObserver()
                synchronize()
                root.postDelayed(this, GUARD_MS)
            }
        }

        init {
            root.addOnAttachStateChangeListener(this)
            observer.addOnPreDrawListener(this)
            root.postDelayed(guard, GUARD_MS)
        }

        private fun refreshObserver() {
            val next = root.viewTreeObserver
            if (next === observer || !next.isAlive) return
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            observer = next
            observer.addOnPreDrawListener(this)
        }

        fun refresh() {
            refreshObserver()
            retryAt = 0L
            standard?.refresh()
            root.postInvalidateOnAnimation()
        }

        override fun onPreDraw(): Boolean {
            synchronize()
            return true
        }

        private fun synchronize() {
            if (disposed || root.windowVisibility != View.VISIBLE) return
            try { sync() } catch (error: Throwable) { fail(error) }
        }

        private fun findDock(page: ViewGroup?): Dock? {
            if (containerId == 0 || pivotId == 0 || iconId == 0 || page == null || !page.isShown) return null
            val container = root.findViewById<ViewGroup>(containerId) ?: return null
            if (container.visibility == View.GONE || (!takenOver || container !== dock?.container) && !container.isShown) return null
            val pivot = container.findViewById<HorizontalScrollView>(pivotId) ?: return null
            if (pivot.parent !== container || pivot.visibility != View.VISIBLE || pivot.alpha <= 0f || pivot.height <= 0 ||
                container.width <= 0 || container.height <= 0 || container.alpha <= 0f) return null
            val nativeRow = pivot.getChildAt(0) as? LinearLayout ?: return null
            if (nativeRow.visibility != View.VISIBLE) return null
            val previous = dock?.takeIf { it.container === container && it.pivot === pivot }
            val cells = nativeRow.children().mapNotNull { cell ->
                val retained = previous?.tabs?.firstOrNull { it.view === cell }
                    ?: previous?.action?.takeIf { it.view === cell }
                if (retained == null && (cell.visibility != View.VISIBLE || !cell.isClickable)) return@mapNotNull null
                val glyph = cell.findViewById<ImageView>(iconId)?.takeIf { it.visibility == View.VISIBLE }
                    ?: (if (avatarId == 0) null else cell.findViewById<ImageView>(avatarId)?.takeIf { it.visibility == View.VISIBLE })
                    ?: retained?.icon ?: return null
                if (retained == null && (glyph.width <= 0 || glyph.height <= 0)) return null
                Cell(cell, glyph, avatarId != 0 && glyph.id == avatarId)
            }
            val action = cells.singleOrNull { slot ->
                val label = slot.view.contentDescription?.toString()?.trim().orEmpty()
                createLabels.any { it.equals(label, ignoreCase = true) }
            } ?: return null
            val tabs = cells.filterNot { it == action }
            if (tabs.size !in 2..TabCatalogRules.MAX_TABS) return null
            return Dock(container, pivot, page, tabs, action)
        }

        private fun sync() {
            val page = if (pageId == 0) null else root.findViewById<View>(pageId) as? ViewGroup
            val shortsRoot = findShortsRoot(page)
            val shorts = shortsRoot?.takeIf { it.alpha > 0f && it.getGlobalVisibleRect(shortsBounds) }
            if (shortsVisible != (shorts != null)) {
                shortsVisible = shorts != null
                trace("shorts_visible=$shortsVisible")
                dock?.page?.takeIf { mount != null }?.let { Backdrop.setCaptureTrace(it, true) }
            }
            tracePlayer(page, shorts, "sync")
            if (!GlassConfig.enabled || !root.isHardwareAccelerated) {
                clearRenderer("disabled_or_software")
                return
            }
            if (root.width <= 0 || root.height <= 0) return
            val now = SystemClock.uptimeMillis()
            val nativeDock = findDock(page)
            val previous = dock?.takeIf { nativeDock == it || (nativeDock == null && stillOwnsDock(it, page)) }
            val browse = findHomeBrowse(nativeDock ?: previous, shortsRoot)
            updateHomeScroll(browse, if (GlassConfig.collapseOnScroll) browse?.let(::findHomeFeed) else null)
            val nativeMetrics = nativeDock?.let(::dockMetrics)
            val bottomInset = root.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
            val homeMetrics = homeFootprint?.takeIf {
                browse != null && it.browse === browse && previous != null && takenOver &&
                    it.width == root.width && it.height == root.height && it.bottomInset == bottomInset
            }?.metrics
            val retainHomeDock = homeMetrics != null && nativeMetrics != homeMetrics
            if (holdingHomeDock != retainHomeDock) {
                holdingHomeDock = retainHomeDock
                trace("home_retained_dock=$retainHomeDock native_metrics=$nativeMetrics home_metrics=$homeMetrics")
            }
            val target = nativeDock ?: previous.takeIf { homeMetrics != null }
            if (target != dock) {
                clearRenderer("dock_changed")
                dock = target
                catalog = null
                selected = null
                retryAt = 0L
            }
            if (target == null) return
            val known = catalog ?: RuntimeTabCatalog.reportCells(root.context, KEY, target.tabs.map(Cell::view)).also {
                catalog = it
                catalogAt = now + 3000L
            }
            if (now >= catalogAt) {
                RuntimeTabCatalog.publish(root.context, known)
                catalogAt = now + 3000L
            }
            selected = target.tabs.singleOrNull { it.view.isSelected || it.icon.isSelected } ?: selected
            val active = selected ?: return
            refreshArtwork(target, known.keys, active, nativeDock == target, now)
            if (mount != null && extreme != GlassConfig.extremePerformance) clearRenderer("mode_changed")
            if (now < retryAt) return
            extreme = GlassConfig.extremePerformance
            val dark = root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val geometry = (homeMetrics ?: nativeMetrics)?.let { geometry(target, it) }
                ?: run { clearRenderer("invalid_dock_geometry"); return }
            if (mount == null) {
                if (nativeMetrics == null || !root.hasWindowFocus()) return
                createRenderer(target, dark)
                deadline = now + DRAW_TIMEOUT_MS
            }
            val hasConfig = GlassConfig.matchesTabCatalog(known.keys)
            val keys = if (hasConfig) TabCatalogRules.candidateOrder(known.keys, GlassConfig.tabOrder.toList()) else known.keys
            val hidden = GlassConfig.tabHidden.toSet()
            val next = keys.mapNotNull { key ->
                val index = known.keys.indexOf(key)
                val cell = target.tabs[index]
                if (hasConfig && !known.locked[index] && key in hidden && cell != active) null
                else Triple(key, cell, if (hasConfig) GlassConfig.tabLabel(key, known.labels[index]) else known.labels[index])
            }
            if (copies.map { Triple(it.key, it.cell, it.label) } != next) {
                copies = next.map { (key, cell, label) -> IconTab(key, cell, label, ::forward) }
                tabItems = copies.map { GlasmioTabItem<View>(it, it.label, SfSymbol.House, it.label) }
                row?.let { strip ->
                    strip.removeAllViews()
                    copies.forEach { strip.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
                    standard?.onTabsChanged()
                }
            }
            var artworkChanged = false
            copies.forEach { copy ->
                val picked = copy.cell == active
                artworkChanged = copy.updateArtwork(tabArtwork[copy.key], picked) || artworkChanged
                copy.isEnabled = copy.cell.view.isEnabled
            }
            if (artworkChanged) extremeNav?.refreshTabContent()
            updateShortsBackdrop(shortsRoot)
            extremeNav?.setNativeCompact(browse != null && homeCompact)
            layout(geometry, active, dark || shortsBackdrop)
            if (standard?.isFailed() == true) error("standard navigation unavailable")
            val iconsReady = copies.isNotEmpty() && copies.all { it.key in tabArtwork }
            if ((takenOver || iconsReady) && rendererReady()) {
                if (target.container.visibility != View.GONE || homeMetrics == null) hideNative(target.container)
                if (nativeMetrics != null && browse != null && homeMetrics == null) {
                    homeFootprint = HomeFootprint(browse, root.width, root.height, bottomInset, nativeMetrics)
                }
                val navTop = if (extreme) extremeNav?.navigationTopInWindow() else standard?.topInWindow()
                val actionTop = BottomClearance.edge(root, geometry.action.top)
                shortsLayout.sync(target.page, shorts, target.container, navTop?.let { minOf(it, actionTop) })
            } else if (now >= deadline && !takenOver) {
                error(if (iconsReady) "navigation and create button did not both draw" else "native tab artwork unavailable")
            }
        }

        private fun refreshArtwork(target: Dock, keys: List<String>, active: Cell, nativeReady: Boolean, now: Long) {
            val index = target.tabs.indexOf(active)
            if (index < 0) return
            val pageKey = keys[index]
            if (artworkPage != pageKey) {
                artworkPage = pageKey
                pendingArtwork.clear()
                pendingArtwork.addAll(keys)
                artworkRetryAt = 0L
            }
            if (!nativeReady || now < artworkRetryAt ||
                (pendingArtwork.isEmpty() && keys.all(tabArtwork::containsKey))) return
            artworkRetryAt = now + ARTWORK_RETRY_MS
            keys.forEachIndexed { tabIndex, key ->
                if (key !in pendingArtwork && key in tabArtwork) return@forEachIndexed
                val cell = target.tabs[tabIndex]
                if (cell.view.visibility != View.VISIBLE) return@forEachIndexed
                val snapshot = captureIcon(cell.icon) ?: return@forEachIndexed
                tabArtwork[key] = snapshot
                pendingArtwork.remove(key)
            }
        }

        private data class Geometry(val nav: Rect, val action: Rect)
        private data class DockMetrics(val bottom: Int, val width: Int, val height: Int)
        private data class HomeFootprint(
            val browse: View, val width: Int, val height: Int, val bottomInset: Int, val metrics: DockMetrics,
        )

        private fun stillOwnsDock(target: Dock, page: ViewGroup?): Boolean {
            if (target.page !== page || !target.page.isShown || !target.container.isAttachedToWindow ||
                root.findViewById<View>(containerId) !== target.container || target.pivot.parent !== target.container) return false
            val nativeRow = target.pivot.getChildAt(0) as? LinearLayout ?: return false
            return target.tabs.all { it.view.parent === nativeRow } &&
                target.action.view.parent === nativeRow && target.action.icon.isAttachedToWindow
        }

        private fun findHomeBrowse(target: Dock?, shorts: View?): View? {
            if (target == null || shorts != null || openingShorts || homeBrowseId == 0 ||
                homeTabsId == 0 || homeResultsId == 0 || !root.hasWindowFocus() ||
                root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return null
            val picked = target.tabs.filter { it.view.isSelected || it.icon.isSelected }
            val active = when (picked.size) {
                0 -> selected?.takeIf { target == dock && homeFootprint != null }
                1 -> picked[0]
                else -> null
            } ?: return null
            val label = TabCatalogRules.accessibilityTitle(active.view.contentDescription?.toString())
            if (homeLabels.none { it.equals(label, ignoreCase = true) }) return null
            val browse = target.page.findViewById<View>(homeBrowseId) ?: return null
            return browse.takeIf { it.isShown && it.findViewById<View>(homeTabsId) != null && it.getGlobalVisibleRect(feedBounds) }
        }

        private fun findHomeFeed(browse: View): View? {
            fun result(view: View): View? {
                if (view.visibility != View.VISIBLE) return null
                if (view.id == homeResultsId && view.getGlobalVisibleRect(feedBounds) &&
                    feedBounds.width() > browse.width / 2) return view
                if (view is ViewGroup) {
                    for (index in 0 until view.childCount) result(view.getChildAt(index))?.let { return it }
                }
                return null
            }
            return result(browse)
        }

        private fun updateHomeScroll(browse: View?, feed: View?) {
            if (homeBrowse !== browse) {
                homeBrowse = browse
                homeFeed = null
                homeCompact = false
                homeFootprint = null
            }
            if (feed == null) {
                homeFeed = null
                homeCompact = false
                return
            }
            val offset = runCatching { verticalScrollOffset?.invoke(feed) as? Int }.getOrNull() ?: return
            val canScrollBack = feed.canScrollVertically(-1)
            if (homeFeed !== feed) {
                homeFeed = feed
                homeScrollAnchor = offset
                if (!canScrollBack) homeCompact = false
                return
            }
            val next = if (homeCompact) {
                homeScrollAnchor = maxOf(homeScrollAnchor, offset)
                canScrollBack && homeScrollAnchor - offset < homeScrollThreshold
            } else {
                homeScrollAnchor = minOf(homeScrollAnchor, offset)
                offset - homeScrollAnchor >= homeScrollThreshold
            }
            if (homeCompact == next) return
            homeCompact = next
            homeScrollAnchor = offset
            trace("home_compact=$next")
        }

        private fun dockMetrics(target: Dock): DockMetrics? {
            root.getLocationInWindow(origin)
            target.pivot.getLocationInWindow(position)
            val height = target.pivot.height
            val bottom = position[1] - origin[1] + height
            if (bottom !in (root.height - height)..root.height) return null
            return DockMetrics(bottom, target.pivot.width, height)
        }

        private fun geometry(target: Dock, metrics: DockMetrics): Geometry? {
            val navBottom = (metrics.bottom - dp(GlassConfig.barOffsetDp)).coerceIn(1, root.height)
            val actionBottom = (metrics.bottom - dp(GlassConfig.pubBottomDp)).coerceIn(1, root.height)
            val inset = LiquidGlassInstaller.standardTabSideInset(density)
            val minHeight = 2 * inset + 1
            if (navBottom < minHeight || actionBottom < minHeight) return null
            val navScale = GlassConfig.pillScale.sane(.1f, 3f)
            val actionSide = (metrics.height * GlassConfig.pubScale.sane(.1f, 3f)).roundToInt()
                .coerceIn(minHeight, minOf(actionBottom, root.width / 2).takeIf { it >= minHeight } ?: return null)
            val right = (root.width - dp(GlassConfig.pubSideDp)).coerceIn(actionSide, root.width)
            val action = Rect(right - actionSide, actionBottom - actionSide, right, actionBottom)
            val gap = 2 * inset
            val navMax = action.left - gap
            val minWidth = 2 * inset + target.tabs.size
            if (navMax < minWidth) return null
            val navWidth = (metrics.width.toFloat() * target.tabs.size / (target.tabs.size + 1) *
                GlassConfig.widthScale.sane(.1f, 3f) * navScale).roundToInt().coerceIn(minWidth, navMax)
            val left = (minOf(inset, navMax - navWidth) + dp(GlassConfig.barOffsetXDp)).coerceIn(0, navMax - navWidth)
            val baseHeight = if (GlassConfig.extremePerformance) NavigationBarSurfaceHeight.value * density
                else metrics.height.toFloat()
            val navHeight = (baseHeight * navScale).roundToInt().coerceIn(minHeight, navBottom)
            return Geometry(Rect(left, navBottom - navHeight, left + navWidth, navBottom), action)
        }

        private fun dp(value: Int) = (value.coerceIn(-120, 120) * density).roundToInt()
        private fun Float.sane(min: Float, max: Float) = if (isFinite()) coerceIn(min, max) else 1f

        private fun createRenderer(target: Dock, night: Boolean) {
            val container = object : FrameLayout(root.context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean =
                    takenOver && root.hasWindowFocus() && super.dispatchTouchEvent(event)
            }.apply {
                clipChildren = false
                clipToPadding = false
                alpha = .01f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            mount = container
            Backdrop.setCaptureTrace(target.page, true)
            videoBackdrop = YoutubeVideoBackdrop(root) {
                standard?.refreshBackdrop()
                standardAction?.panel()?.invalidate()
                extremeNav?.refreshBackdrop()
                extremeAction?.refreshBackdrop()
            }.also {
                val shorts = findShortsRoot(target.page)
                it.update(shorts != null, findShortsPlayer(shorts)?.let(::findVideoSurface) as? SurfaceView,
                    findShortsItem(shorts))
                Backdrop.setPixelSource(target.page, it)
            }
            Backdrop.setSamplingGuard(target.page) { !openingShorts && findShortsRoot(target.page) == null }
            trace("renderer_install page=${viewRef(target.page)}")
            root.addView(container, FrameLayout.LayoutParams(-1, -1))
            val label = RuntimeTabCatalog.label(target.action.view)
            val artwork = target.action.icon.drawable?.constantState?.newDrawable(root.resources)?.mutate()
            val nativeClick = Runnable { forward(target.action) }
            val longClick = View.OnLongClickListener { target.action.view.performLongClick() }
                .takeIf { target.action.view.isLongClickable }
            val iconColor = if (night) 0xffeff3f4.toInt() else 0xff0f1419.toInt()
            if (extreme) {
                val failed: (Throwable) -> Unit = { error -> root.post { if (mount === container) fail(error) } }
                extremeNav = GlasmioPanel(root.context, target.page, night, { (it as IconTab).performClick() }, failed,
                    captureSource = BackdropCaptureSource.GLASMIO_TAB)
                extremeAction = GlasmioPanel(root.context, target.page, night, {}, failed, onAdd = nativeClick,
                    actionLabel = label,
                    captureSource = BackdropCaptureSource.GLASMIO_PLUS).apply {
                    setActionDrawable(artwork)
                    if (longClick != null) updateActionLongClick(Runnable { longClick.onLongClick(this) })
                }
            } else {
                val strip = LinearLayout(root.context).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
                row = strip
                standard = checkNotNull(LiquidGlassInstaller.installStandardTabs(container, strip, target.page))
                standardAction = checkNotNull(PublishGlassButton.createStandard(root.context, target.page, night,
                    iconColor, artwork, label, { nativeClick.run() }, longClick)).also {
                    check(it.panel()?.isRenderingSupported == true)
                }
            }
        }

        private fun updateShortsBackdrop(shorts: View?) {
            val hasShorts = shorts != null
            videoBackdrop?.update(hasShorts, findShortsPlayer(shorts)?.let(::findVideoSurface) as? SurfaceView,
                findShortsItem(shorts))
            if (shortsBackdrop != hasShorts) {
                shortsBackdrop = hasShorts
                trace("backdrop=${if (hasShorts) "shorts_pixels" else "page"}")
            }
        }

        private fun layout(geometry: Geometry, active: Cell, dark: Boolean) {
            val nav = geometry.nav
            val action = geometry.action
            standard?.layout(nav.left, nav.top, nav.width(), nav.height(), dark)
            standardAction?.let { button ->
                button.host().syncExternalTheme(dark)
                val icon = button.icon()
                val tint = GlassConfig.selectedIconColor(if (dark) 0xffeff3f4.toInt() else 0xff0f1419.toInt())
                val filter = standardActionFilter?.takeIf { it.first == tint } ?: run {
                    (tint to PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_ATOP)).also { standardActionFilter = it }
                }
                if (icon.colorFilter !== filter.second) icon.colorFilter = filter.second
                place(button.host(), action, button.host().shadowPad())
            }
            extremeNav?.let { panel ->
                val outset = PublishGlassButton.dragOutset(root.context, minOf(nav.width(), nav.height()))
                copies.forEach(IconTab::measureIcon)
                panel.updateNavigationGeometry(nav.height(), outset)
                panel.update(tabItems, copies.firstOrNull { it.cell == active }, dark, null, null)
                place(panel, nav, outset)
            }
            extremeAction?.let { panel ->
                val outset = PublishGlassButton.dragOutset(root.context, action.width())
                panel.updateActionOutset(outset)
                panel.updateButton(dark)
                place(panel, action, outset)
            }
        }

        private fun place(view: View, bounds: Rect, pad: Int) {
            val width = bounds.width() + 2 * pad
            val height = bounds.height() + 2 * pad
            val left = bounds.left - pad
            val top = bounds.top - pad
            val existing = view.layoutParams as? FrameLayout.LayoutParams
            if (existing?.width == width && existing.height == height && existing.leftMargin == left && existing.topMargin == top) return
            val params = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = left
                topMargin = top
            }
            if (view.parent == null) mount?.addView(view, params) else view.layoutParams = params
        }

        private fun forward(cell: Cell) {
            if (!takenOver || !root.hasWindowFocus() || !cell.view.isAttachedToWindow || !cell.view.isEnabled) return
            val label = TabCatalogRules.accessibilityTitle(cell.view.contentDescription?.toString())
            val opensShorts = shortsLabels.any { it.equals(label, ignoreCase = true) }
            val page = dock?.page
            val traceClick = opensShorts || shortsVisible
            if (traceClick) {
                page?.let { Backdrop.setCaptureTrace(it, true) }
                traceGeometry("page", page, "before_native_click")
                findVisibleShorts(page)?.let { tracePlayer(page, it, "before_native_click") }
                trace("native_click_begin target=${viewRef(cell.view)} opensShorts=$opensShorts")
            }
            openingShorts = opensShorts
            val handled = try { cell.view.performClick() } finally { openingShorts = false }
            if (traceClick) {
                trace("native_click_end handled=$handled")
                traceGeometry("page", page, "after_native_click")
                findVisibleShorts(page)?.let { tracePlayer(page, it, "after_native_click") }
            }
            root.postInvalidateOnAnimation()
        }

        private fun trace(event: String) {
            val mode = if (extreme) "extreme" else "standard"
            LiquidGlassModule.log(Log.INFO, "YT_SHORTS uptimeMs=${SystemClock.uptimeMillis()} " +
                "root=${viewRef(root)} mode=$mode $event")
        }

        private fun viewRef(view: View?): String =
            view?.let { Integer.toHexString(System.identityHashCode(it)) } ?: "-"

        private fun findShortsRoot(page: ViewGroup?): View? {
            if (shortsRootId == 0) return null
            return page?.findViewById<View>(shortsRootId)?.takeIf { it.isAttachedToWindow && it.isShown }
        }

        private fun findVisibleShorts(page: ViewGroup?): View? = findShortsRoot(page)?.takeIf {
            it.alpha > 0f && it.getGlobalVisibleRect(shortsBounds)
        }

        private fun tracePlayer(page: ViewGroup?, shorts: View?, phase: String) {
            if (shorts == null && lastGeometry.isEmpty()) return
            val player = findShortsPlayer(shorts)
            traceGeometry("page", page?.takeIf { shorts != null }, phase)
            traceGeometry("shorts", shorts, phase)
            traceGeometry("player", player, phase)
            traceGeometry("surface", player?.let(::findVideoSurface), phase)
        }

        private fun findShortsPlayer(shorts: View?): View? =
            if (shortsPlayerId == 0) null else shorts?.findViewById<View>(shortsPlayerId)

        private fun findShortsItem(shorts: View?): View? {
            if (shortsRecyclerId == 0) return null
            val recycler = shorts?.findViewById<ViewGroup>(shortsRecyclerId) ?: return null
            val bounds = Rect()
            return recycler.children().mapNotNull { child ->
                if (!child.isShown || !child.getGlobalVisibleRect(bounds)) null
                else child to bounds.width().toLong() * bounds.height()
            }.maxByOrNull { it.second }?.first
        }

        private fun findVideoSurface(view: View): View? {
            if (view.visibility != View.VISIBLE) return null
            if (view is SurfaceView || view is TextureView) return view
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    findVideoSurface(view.getChildAt(index))?.let { return it }
                }
            }
            return null
        }

        private fun traceGeometry(role: String, view: View?, phase: String) {
            if (view == null) {
                if (lastGeometry.remove(role) != null) trace("geometry role=$role phase=$phase gone")
                return
            }
            view.getLocationInWindow(tracePosition)
            val visible = if (view.getGlobalVisibleRect(traceVisible)) traceVisible.toShortString() else "-"
            val params = view.layoutParams
            val margins = (params as? ViewGroup.MarginLayoutParams)?.let {
                " margins=${it.leftMargin},${it.topMargin},${it.rightMargin},${it.bottomMargin}"
            }.orEmpty() + " padding=" + listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
            val surfaceFrame = (view as? SurfaceView)?.holder?.surfaceFrame?.let {
                " holderFrame=${it.toShortString()}"
            }.orEmpty()
            val parent = view.parent as? ViewGroup
            val state = "${view.javaClass.simpleName}@${viewRef(view)} parent=${viewRef(parent)} " +
                "layout=${view.left},${view.top},${view.right},${view.bottom} " +
                "params=${params?.width}x${params?.height}$margins " +
                "window=${tracePosition[0]},${tracePosition[1]} visibleRoot=$visible " +
                "clip=${view.clipBounds?.toShortString()} parentClip=${parent?.clipChildren}/${parent?.clipToPadding} " +
                "translation=${view.translationX},${view.translationY} " +
                "scale=${view.scaleX},${view.scaleY}$surfaceFrame"
            if (lastGeometry.put(role, state) != state) trace("geometry role=$role phase=$phase $state")
        }

        private fun rendererReady(): Boolean = if (extreme) {
            extremeNav?.hasDrawnNavigation == true && extremeAction?.hasDrawnAction == true
        } else {
            standard?.hasDrawn() == true && standardAction?.panel()?.hasDrawnGlass() == true
        }

        private fun hideNative(native: View) {
            val restored = takenOver && native.visibility == View.VISIBLE
            if (native.visibility == View.VISIBLE) {
                trace("native_visibility_write view=${viewRef(native)} visible->invisible " +
                    "reason=${if (restored) "host_restored" else "takeover"}")
                native.visibility = View.INVISIBLE
            }
            if (native.visibility != View.INVISIBLE) error("initial native dock hide not confirmed")
            if (!takenOver || restored) {
                val reason = if (restored) "native dock restored by host; rehidden" else "initial native dock hide confirmed"
                val mode = if (extreme) "extreme" else "standard"
                LiquidGlassModule.log(Log.INFO, "YouTube "+reason+" ("+mode+")")
            }
            takenOver = true
            mount?.let {
                it.alpha = 1f
                it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
        }

        private fun clearRenderer(reason: String) {
            shortsLayout.restore()
            if (mount != null) {
                trace("renderer_remove reason=$reason page=${viewRef(dock?.page)}")
                dock?.page?.let {
                    Backdrop.setCaptureTrace(it, false)
                    Backdrop.setSamplingGuard(it, null)
                    Backdrop.setPixelSource(it, null)
                }
            }
            videoBackdrop?.close()
            videoBackdrop = null
            shortsBackdrop = false
            if (takenOver) dock?.container?.takeIf { it.visibility == View.INVISIBLE }?.let {
                trace("native_visibility_write view=${viewRef(it)} invisible->visible reason=$reason")
                it.visibility = View.VISIBLE
            }
            takenOver = false
            holdingHomeDock = false
            homeFootprint = null
            standard?.close()
            standard = null
            extremeNav = null
            standardAction = null
            extremeAction = null
            mount?.let(root::removeView)
            mount = null
            row = null
            copies = emptyList()
            tabItems = emptyList()
        }

        private fun fail(error: Throwable) {
            val stage = if (takenOver) "after native dock takeover" else "before native dock takeover"
            clearRenderer("renderer_failure")
            retryAt = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
            LiquidGlassModule.logErr("YouTube glass unavailable "+stage+"; native dock retained", error)
        }

        fun dispose() {
            disposed = true
            root.removeCallbacks(guard)
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            root.removeOnAttachStateChangeListener(this)
            clearRenderer("binding_disposed")
        }

        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            dispose()
            if (current.get() === this) current.clear()
        }
    }

    private fun captureIcon(icon: ImageView): Bitmap? {
        val drawable = icon.drawable ?: return null
        if (icon.visibility != View.VISIBLE || icon.alpha <= 0f || icon.width <= 0 || icon.height <= 0) return null
        val bitmap = Bitmap.createBitmap(icon.width, icon.height, Bitmap.Config.ARGB_8888)
        bitmap.density = Bitmap.DENSITY_NONE
        try {
            icon.draw(Canvas(bitmap))
        } catch (_: RuntimeException) {
            val source = drawable as? BitmapDrawable
            val pixels = source?.bitmap?.takeIf { it.config == Bitmap.Config.HARDWARE }
                ?.copy(Bitmap.Config.ARGB_8888, false)
            if (source == null || pixels == null) {
                bitmap.recycle()
                return null
            }
            bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
            val canvas = Canvas(bitmap)
            canvas.translate(icon.paddingLeft.toFloat(), icon.paddingTop.toFloat())
            canvas.concat(icon.imageMatrix)
            BitmapDrawable(icon.resources, pixels).apply {
                bounds = source.bounds
                alpha = source.alpha
                colorFilter = source.colorFilter
            }.draw(canvas)
            pixels.recycle()
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        if (pixels.any { it ushr 24 != 0 }) return bitmap
        bitmap.recycle()
        return null
    }

    private class IconTab(val key: String, val cell: Cell, val label: String, click: (Cell) -> Unit) :
        View(cell.view.context), TabIconTint.Source {
        private var artwork: Bitmap? = null
        private var tint = 0
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        init {
            contentDescription = label
            setOnClickListener { click(cell) }
        }

        override fun tintSource(): View = cell.icon

        override fun preservesNativeColor(): Boolean = cell.avatar

        override fun handlesOwnTint(): Boolean = true

        fun updateArtwork(snapshot: Bitmap?, picked: Boolean): Boolean {
            val color = if (picked && !cell.avatar) GlassConfig.selectedIconColor(0) else 0
            if (artwork === snapshot && isSelected == picked && tint == color) return false
            val filterChanged = artwork !== snapshot || tint != color
            artwork = snapshot
            isSelected = picked
            tint = color
            if (filterChanged) paint.colorFilter = if (color != 0 && snapshot != null)
                TabIconTint.artworkFilter(BitmapDrawable(resources, snapshot), resources, color) else null
            invalidate()
            return true
        }

        fun measureIcon() {
            val iconWidth = artwork?.width ?: cell.icon.width
            val iconHeight = artwork?.height ?: cell.icon.height
            if (width == iconWidth && height == iconHeight) return
            measure(MeasureSpec.makeMeasureSpec(iconWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(iconHeight, MeasureSpec.EXACTLY))
            layout(0, 0, iconWidth, iconHeight)
        }

        override fun onDraw(canvas: Canvas) {
            val icon = artwork ?: return
            val scale = minOf(1f, width.toFloat() / icon.width, height.toFloat() / icon.height)
            val save = canvas.save()
            try {
                canvas.translate((width - icon.width * scale) / 2f, (height - icon.height * scale) / 2f)
                canvas.scale(scale, scale)
                canvas.drawBitmap(icon, 0f, 0f, paint)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }
}
