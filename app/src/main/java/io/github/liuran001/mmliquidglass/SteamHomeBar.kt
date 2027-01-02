package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import io.github.neoruaa.glasmio.icons.SfSymbol
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/** Steam 3.10.14: React Native controls are siblings of the page and dock backdrop. */
internal object SteamHomeBar {
    private const val KEY = "steam"
    private const val RETRY_MS = 300L
    private const val GUARD_MS = 250L
    private const val FIRST_FRAME_TIMEOUT_MS = 2000L
    private var current = WeakReference<Binding>(null)

    @JvmStatic fun onHomeResume(activity: Activity) {
        val root = activity.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
        val existing = current.get()
        if (existing != null && existing.root === root) {
            existing.retry()
            return
        }
        existing?.dispose()
        current = WeakReference(Binding(root))
    }

    @JvmStatic fun refreshConfig() { current.get()?.retry() }

    private data class Dock(val page: ViewGroup, val background: View, val cells: List<ViewGroup>)
    private fun glyph(cell: ViewGroup): View? = (0 until cell.childCount)
        .map(cell::getChildAt).singleOrNull {
            it.javaClass.name == "com.horcrux.svg.SvgView" && it.visibility == View.VISIBLE &&
                it.width > 0 && it.height > 0
        }

    private fun selected(dock: Dock): ViewGroup? = dock.cells.singleOrNull { cell ->
        (0 until cell.childCount).any { i ->
            val line = cell.getChildAt(i)
            line.visibility == View.VISIBLE && (line !is ViewGroup || line.childCount == 0) && !line.isClickable &&
                line.top in 0..1 && line.height > 0 && line.height <= cell.height * .08f &&
                line.width in (cell.width / 2)..cell.width &&
                abs(2 * line.left + line.width - cell.width) <= 2
        }
    }

    private fun fitsDockPage(page: ViewGroup, dockTop: Int, dockBottom: Int, bottom: (View) -> Int): Boolean {
        val edge = bottom(page)
        // React may return the same ScreenContainer already laid out through the
        // dock. Accept that geometry only for the native screen viewport.
        return dockTop > page.top && (edge == dockTop ||
            (page.javaClass.name == "com.swmansion.rnscreens.ScreenContainer" && edge >= dockBottom))
    }

    private fun find(root: FrameLayout, visible: (View) -> Boolean, bottom: (View) -> Int): Dock? {
        val rootPosition = IntArray(2)
        val position = IntArray(2)
        root.getLocationOnScreen(rootPosition)
        var match: Dock? = null
        fun visit(group: ViewGroup, depth: Int): Boolean {
            if (depth > 16 || group.visibility != View.VISIBLE || group.width <= 0 || group.height <= 0 ||
                group is android.webkit.WebView) return true
            val children = (0 until group.childCount).map(group::getChildAt)
            val cells = children.filterIsInstance<ViewGroup>().filter {
                visible(it) && it.isClickable && glyph(it) != null
            }.sortedBy { it.left }
            if (cells.size == 5) {
                val first = cells.first()
                val last = cells.last()
                val y = first.top
                val backdrop = children.singleOrNull {
                    visible(it) && !it.isClickable && it.top == y &&
                        it.left == first.left && it.right == last.right && it.bottom >= first.bottom
                }
                val page = children.filterIsInstance<ViewGroup>().singleOrNull {
                    visible(it) && it.left == first.left && it.right == last.right &&
                        fitsDockPage(it, y, backdrop?.bottom ?: first.bottom, bottom) && y - it.top > first.height
                }
                first.getLocationOnScreen(position)
                val gap = rootPosition[1] + root.height - position[1] - first.height
                if (backdrop != null && page != null && first.height > 0 && gap in 0..first.height &&
                    last.right - first.left >= root.width * .9f &&
                    cells.all { it.top == y && it.bottom == first.bottom && abs(it.width - first.width) <= 2 } &&
                    cells.zipWithNext().all { (a, b) -> abs(a.right - b.left) <= 1 }) {
                    if (match != null) return false
                    match = Dock(page, backdrop, cells)
                }
            }
            return children.filterIsInstance<ViewGroup>().all { visit(it, depth + 1) }
        }
        return if (visit(root, 0)) match else null
    }

    private class Binding(val root: FrameLayout) : ViewTreeObserver.OnPreDrawListener,
        View.OnAttachStateChangeListener {
        private var observer = root.viewTreeObserver
        private var disposed = false
        private var syncing = false
        private var lastSelection: ViewGroup? = null
        private var lastSelectionIndex = -1
        private var mismatchSince = -1L
        private var revivalCount = 0
        private var revivalLoggedAt = 0L
        private var dockGeometryLogged = false
        private var reserveGeometryLogged = false
        private val original = LinkedHashMap<View, Int>()
        private data class PageBounds(
            val parent: ViewGroup, val left: Int, val top: Int, val right: Int, val bottom: Int,
            val measuredWidth: Int, val measuredHeight: Int, val appliedBottom: Int,
        )
        private val expandedPages = LinkedHashMap<View, PageBounds>()
        private val rootPosition = IntArray(2)
        private val cellPosition = IntArray(2)
        private var dock: Dock? = null
        private var catalog: RuntimeTabCatalog.Catalog? = null
        private var catalogRetryAt = 0L
        private var mount: FrameLayout? = null
        private var standard: LiquidGlassInstaller.StandardTabBinding? = null
        private var extreme: GlasmioPanel? = null
        private var row: LinearLayout? = null
        private var copies = emptyList<IconTab>()
        private var extremeMode = false
        private var failed = false
        private var retryAt = 0L
        private var deadline = 0L

        private val guard = object : Runnable {
            override fun run() {
                if (disposed || !root.isAttachedToWindow) return
                ensureObserver()
                syncSafely()
                if (!disposed) root.postDelayed(this, GUARD_MS)
            }
        }
        init {
            root.addOnAttachStateChangeListener(this)
            observer.addOnPreDrawListener(this)
            root.postDelayed(guard, GUARD_MS)
        }
        private fun ensureObserver() {
            val next = root.viewTreeObserver
            if (next === observer || !next.isAlive) return
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            observer = next
            observer.addOnPreDrawListener(this)
        }
        fun retry() {
            if (disposed) return
            ensureObserver()
            failed = false
            retryAt = 0L
            catalog = null
            standard?.refresh()
            root.postInvalidateOnAnimation()
        }

        override fun onPreDraw(): Boolean {
            syncSafely()
            return true
        }
        private fun syncSafely() {
            if (disposed || syncing) return
            syncing = true
            try { sync() } catch (error: Throwable) { fail(error) }
            finally { syncing = false }
        }
        private fun rendererDrawn(): Boolean =
            if (extremeMode) extreme?.hasDrawnNavigation == true else standard?.hasDrawn() == true
        private fun containsVisibleCameraView(page: ViewGroup): Boolean {
            fun visit(view: View): Boolean {
                if (view.visibility != View.VISIBLE || !view.isShown || view.alpha <= 0f) return false
                if (view.javaClass.name == "expo.modules.camera.ExpoCameraView") return true
                val group = view as? ViewGroup ?: return false
                return (0 until group.childCount).any { visit(group.getChildAt(it)) }
            }
            return visit(page)
        }

        private var coveredBy: String? = null

        private fun coveringPage(target: Dock): String? {
            var branch: View = target.page
            while (branch !== root) {
                val parent = branch.parent as? ViewGroup ?: break
                val parentClass = parent.javaClass.name
                val avatarHost = parentClass == "com.th3rdwave.safeareacontext.SafeAreaProvider"
                val menuHost = parentClass == "com.swmansion.gesturehandler.react.RNGestureHandlerRootView"
                if (avatarHost || menuHost) {
                    for (i in parent.indexOfChild(branch) + 1 until parent.childCount) {
                        val front = parent.getChildAt(i)
                        if (front.javaClass.name != "com.facebook.react.views.view.ReactViewGroup" ||
                            front.visibility != View.VISIBLE || front.alpha <= 0f ||
                            front.width <= 0 || front.height <= 0 ||
                            front.x > branch.x + 1f || front.y > branch.y + 1f ||
                            front.x + front.width < branch.x + branch.width - 1f ||
                            front.y + front.height < branch.y + branch.height - 1f) continue
                        if (menuHost && front.isClickable) return "menu"
                        if (avatarHost && front is ViewGroup && front.childCount > 0) return "profile"
                    }
                }
                branch = parent
            }
            return null
        }

        private fun pauseForCover(target: Dock): Boolean {
            val cover = coveringPage(target)
            if (coveredBy != cover) {
                coveredBy = cover
                LiquidGlassModule.log(android.util.Log.INFO,
                    if (cover == null) "Steam dock uncovered: resuming home binding"
                    else "Steam dock suspended: $cover covers home")
                retryAt = 0L
                mismatchSince = -1L
            }
            if (cover == null) return false
            mount?.visibility = View.INVISIBLE
            extreme?.setSamplingEnabled(false)
            // Keep the already-suppressed dock hidden without relaying out the
            // home viewport while React is moving its screen fragments.
            for (view in original.keys) {
                if (view.isAttachedToWindow && view.visibility == View.VISIBLE) hide(view)
            }
            deadline = 0L
            return true
        }

        private fun sync() {
            if (!root.hasWindowFocus()) {
                clear()
                return
            }
            val now = SystemClock.uptimeMillis()
            val wantsExtreme = GlassConfig.extremePerformance
            if ((!GlassConfig.enabled || !root.isHardwareAccelerated) && mount != null) clearRenderer()
            var target = dock
            if (target != null && pauseForCover(target)) return
            if (target == null || !valid(target)) {
                val previous = target
                if (now < retryAt) {
                    root.postInvalidateDelayed(retryAt - now)
                    return
                }
                target = find(root, ::nativeVisible, ::nativeBottom)
                if (target == null) {
                    if (mismatchSince < 0L) mismatchSince = now
                    if (!rendererDrawn() || now - mismatchSince >= RETRY_MS) {
                        if (rendererDrawn()) LiquidGlassModule.log(android.util.Log.INFO,
                            "Steam dock rebind timed out; restoring native dock")
                        clear()
                    }
                    retryAt = now + if (rendererDrawn()) 16L else RETRY_MS
                    root.postInvalidateDelayed(retryAt - now)
                    return
                }
                if (previous != null && previous != target) {
                    val retained = rendererDrawn() && extremeMode == wantsExtreme &&
                        (previous.page === target.page || extreme != null)
                    if (retained) extreme?.updatePage(target.page) else clearRenderer()
                    catalog = null
                    dockGeometryLogged = false
                    reserveGeometryLogged = false
                    LiquidGlassModule.log(android.util.Log.INFO, "Steam dock rebound: retainedRenderer=$retained")
                }
                dock = target
                if (pauseForCover(target)) return
            }
            mismatchSince = -1L
            retryAt = 0L
            // The settings catalog describes the native row, not renderer readiness.
            val c = catalog?.also {
                if (now >= catalogRetryAt) {
                    catalogRetryAt = now + 3000L
                    RuntimeTabCatalog.publish(root.context, it)
                }
            } ?: RuntimeTabCatalog.reportCells(root.context, KEY, target.cells).also {
                catalog = it
                catalogRetryAt = now + 3000L
            }
            if (!GlassConfig.enabled || !root.isHardwareAccelerated) {
                clearRenderer()
                return
            }
            if (failed && extremeMode == wantsExtreme) return
            val observed = selected(target)
            if (observed != null) {
                if (lastSelection !== observed) reserveGeometryLogged = false
                lastSelection = observed
                lastSelectionIndex = target.cells.indexOf(observed)
            }
            // A brief React transaction must not expose the native dock after first draw.
            val active = observed ?: if (rendererDrawn()) {
                lastSelection?.takeIf { it in target.cells } ?: target.cells.getOrNull(lastSelectionIndex)
            } else null
            if (active == null) {
                unhide()
                mount?.visibility = View.INVISIBLE
                deadline = 0L
                return
            }
            val hasConfig = GlassConfig.matchesTabCatalog(c.keys)
            val hidden = GlassConfig.tabHidden.toSet()
            val order = if (hasConfig) TabCatalogRules.candidateOrder(c.keys, GlassConfig.tabOrder.toList()) else c.keys
            val next = order.mapNotNull { key ->
                val i = c.keys.indexOf(key)
                if (i < 0 || (hasConfig && !c.locked[i] && key in hidden && target.cells[i] !== active)) null
                else target.cells[i] to (if (hasConfig) GlassConfig.tabLabel(key, c.labels[i]) else c.labels[i])
            }
            if (next.isEmpty()) return
            if (mount != null && extremeMode != wantsExtreme) clearRenderer()
            extremeMode = wantsExtreme
            failed = false
            if (mount == null) createRenderer(target)
            val surface = mount ?: return
            val cameraPage = extremeMode && containsVisibleCameraView(target.page)
            if (extreme?.setSamplingEnabled(!cameraPage) == true) {
                LiquidGlassModule.log(android.util.Log.INFO,
                    if (cameraPage) "Steam glass sampling disabled: visible camera page"
                    else "Steam glass sampling resumed: camera page not visible")
            }
            if (copies.map { it.cell to it.label } != next) {
                copies = next.map { (cell, label) -> IconTab(cell, label, ::click) }
                row?.let { strip ->
                    strip.removeAllViews()
                    copies.forEach { strip.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
                    standard?.onTabsChanged()
                }
            }
            copies.forEach {
                val picked = it.cell === active
                if (it.isSelected != picked) it.isSelected = picked
                if (it.isEnabled != it.cell.isEnabled) it.isEnabled = it.cell.isEnabled
                if (it.updateGlyph() || it.cell.isDirty) it.invalidate()
            }
            layout(surface, target, active)
            if (standard?.isFailed() == true) error("Steam standard renderer unavailable")
            if (rendererDrawn()) {
                deadline = 0L
                suppressNativeDock(target)
                return
            }
            if (deadline == 0L) deadline = now + FIRST_FRAME_TIMEOUT_MS
            if (now > deadline) {
                val mode = if (extremeMode) "extreme" else "standard"
                val detail = extreme?.let { "panel=${it.width}x${it.height}, attached=${it.isAttachedToWindow}" }
                    ?: "row=${row?.width}x${row?.height}"
                error("Steam $mode first frame timed out ($detail, tabs=${copies.size})")
            }
            root.postInvalidateOnAnimation()
        }

        private fun valid(target: Dock): Boolean {
            val parent = target.page.parent ?: return false
            val first = target.cells.first()
            val last = target.cells.last()
            return target.page.isShown && fitsDockPage(target.page, first.top, target.background.bottom, ::nativeBottom) &&
                target.background.parent === parent && nativeVisible(target.background) &&
                target.background.top == first.top && target.background.left == first.left &&
                target.background.right == last.right && target.background.bottom >= first.bottom &&
                target.cells.all { it.parent === parent && nativeVisible(it) && it.top == first.top &&
                    it.bottom == first.bottom && abs(it.width - first.width) <= 2 && glyph(it) != null } &&
                target.cells.zipWithNext().all { (a, b) -> abs(a.right - b.left) <= 1 }
        }

        private fun createRenderer(target: Dock) {
            val container = FrameLayout(root.context).apply {
                clipChildren = false
                clipToPadding = false
            }
            mount = container
            if (extremeMode) {
                extreme = GlasmioPanel(root.context, target.page, true, { (it as? IconTab)?.performClick() },
                    { error -> root.post { if (mount === container) fail(error) } })
            } else {
                root.addView(container, FrameLayout.LayoutParams(-1, -1))
                val strip = LinearLayout(root.context).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
                row = strip
                standard = LiquidGlassInstaller.installStandardTabs(container, strip, target.page)
                    ?: error("Steam standard installer could not attach")
            }
        }

        private fun layout(surface: FrameLayout, target: Dock, active: View) {
            val density = root.resources.displayMetrics.density
            val scale = GlassConfig.pillScale.finiteIn(.1f, 3f)
            val widthScale = GlassConfig.widthScale.finiteIn(.5f, 1.2f)
            val inset = LiquidGlassInstaller.standardTabSideInset(density)
            val reserve = if (extremeMode) (24 * density).roundToInt() else 2 * inset
            val maxWidth = (root.width - reserve).coerceAtLeast(1)
            val nominalWidth = (82f * copies.size + 8f) * density
            val minWidth = (2 * inset + copies.size).coerceAtMost(maxWidth)
            val width = (nominalWidth * widthScale * scale).roundToInt().coerceIn(minWidth, maxWidth)
            val left = ((root.width - width) / 2 + GlassConfig.barOffsetXDp.coerceIn(-120, 120)
                .times(density).roundToInt()).coerceIn(0, root.width - width)
            root.getLocationOnScreen(rootPosition)
            val first = target.cells.first()
            first.getLocationOnScreen(cellPosition)
            // Anchor to the bottom of the tappable row, excluding the system navigation area.
            val bottom = (cellPosition[1] - rootPosition[1] + first.height -
                (GlassConfig.barOffsetDp.coerceIn(-120, 120) * density).roundToInt()).coerceIn(1, root.height)
            val baseHeight = if (extremeMode) NavigationBarSurfaceHeight.value * density
                else first.height.toFloat()
            val height = (baseHeight * scale).roundToInt().coerceIn((2 * inset + 1).coerceAtMost(bottom), bottom)
            val top = bottom - height
            val night = true // Steam mobile's native dock uses a dark material.
            surface.visibility = View.VISIBLE
            standard?.layout(left, top, width, height, night)
            extreme?.let { panel ->
                copies.forEach(IconTab::layoutForGlasmio)
                val outset = PublishGlassButton.dragOutset(root.context, minOf(width, height))
                val x = left - outset
                val y = top - outset
                val w = width + 2 * outset
                val h = height + 2 * outset
                panel.updateNavigationGeometry(height, outset)
                panel.update(copies.map { GlasmioTabItem<View>(it, it.label, SfSymbol.House, it.label) },
                    copies.firstOrNull { it.cell === active }, night, null, null)
                val lp = panel.layoutParams as? FrameLayout.LayoutParams
                if (lp == null || lp.width != w || lp.height != h || lp.leftMargin != x || lp.topMargin != y) {
                    val next = FrameLayout.LayoutParams(w, h, android.view.Gravity.TOP or android.view.Gravity.LEFT)
                        .apply { leftMargin = x; topMargin = y }
                    if (panel.parent == null) surface.addView(panel, next) else panel.layoutParams = next
                }
                if (surface.parent == null) root.addView(surface, FrameLayout.LayoutParams(-1, -1))
            }
        }

        private fun Float.finiteIn(min: Float, max: Float): Float = if (isFinite()) coerceIn(min, max) else 1f

        private fun click(cell: ViewGroup) {
            copies.firstOrNull { it.cell === cell }?.let { standard?.awaitNativeSelection(it) }
            // Finish the glass gesture before dispatching a new touch sequence at the root.
            root.post {
                try { forwardClick(cell) } catch (error: Throwable) { fail(error) }
            }
        }
        private fun forwardClick(cell: ViewGroup) {
            if (!root.hasWindowFocus() || !cell.isAttachedToWindow || !cell.isEnabled) return
            val target = dock?.takeIf { cell in it.cells } ?: return
            val surface = mount ?: return
            // React Native's JS responder sees touches at its root, not performClick on a leaf.
            val state = surface.visibility
            val nativeParent = cell.parent ?: return
            val previousVisibility = cell.visibility
            surface.visibility = View.INVISIBLE
            try {
                // Keep the backdrop and other cells hidden during native touch dispatch.
                if (original.containsKey(cell)) cell.visibility = View.VISIBLE
                root.getLocationOnScreen(rootPosition)
                cell.getLocationOnScreen(cellPosition)
                val x = cellPosition[0] - rootPosition[0] + cell.width / 2f
                val y = cellPosition[1] - rootPosition[1] + cell.height / 2f
                val time = SystemClock.uptimeMillis()
                for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, time, action, x, y, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { root.dispatchTouchEvent(event) } finally { event.recycle() }
                }
            } finally {
                if (mount === surface && surface.parent === root) {
                    surface.visibility = state
                    if (cell.parent === nativeParent && original.containsKey(cell) &&
                        cell.visibility == View.VISIBLE) cell.visibility = previousVisibility
                    if (root.hasWindowFocus() && GlassConfig.enabled && !failed &&
                        dock === target && rendererDrawn()) syncSafely()
                }
                root.postInvalidateOnAnimation()
            }
        }

        private fun samePageGeometry(view: View, bounds: PageBounds): Boolean =
            view.isAttachedToWindow && view.parent === bounds.parent &&
                view.left == bounds.left && view.top == bounds.top && view.right == bounds.right &&
                view.bottom == bounds.appliedBottom

        private fun ownsPageBounds(view: View, bounds: PageBounds): Boolean =
            samePageGeometry(view, bounds) && view.measuredWidth == bounds.right - bounds.left &&
                view.measuredHeight == bounds.appliedBottom - bounds.top

        private fun nativeBottom(view: View): Int {
            val saved = expandedPages[view]
            return if (saved != null && samePageGeometry(view, saved)) saved.bottom else view.bottom
        }

        /** Extend a confirmed dock's viewport through a shallow, full-width host reserve. */
        private fun fillDockReserve(target: Dock) {
            val page = target.page
            val parent = page.parent as? ViewGroup ?: return
            val safeBottom = safeWindowBottom() ?: return restorePageBounds()
            val parentPosition = IntArray(2)
            parent.getLocationOnScreen(parentPosition)
            val parentNativeHeight = nativeBottom(parent) - parent.top
            val dockBottom = parentPosition[1] + target.background.bottom
            val reserve = safeBottom - dockBottom
            val ancestors = ArrayList<Pair<ViewGroup, PageBounds>>()
            var bottom = minOf(target.background.bottom, parentNativeHeight, safeBottom - parentPosition[1])
            // Recognize a blank band after the dock by geometry and ownership, not by color.
            if (reserve in 1..(target.cells.first().height / 2) &&
                parentPosition[0] == rootPosition[0] && parent.width == root.width &&
                target.background.left == 0 && target.background.right == parent.width) {
                var branch = parent
                var branchY = parentPosition[1]
                while (branch !== root && branchY + nativeBottom(branch) - branch.top < safeBottom) {
                    val owner = branch.parent as? ViewGroup ?: break
                    val native = nativeBottom(branch)
                    if (branch.left != 0 || branch.width != owner.width ||
                        branchY + native - branch.top != dockBottom ||
                        (0 until owner.childCount).any { index ->
                            val sibling = owner.getChildAt(index)
                            sibling !== branch && sibling.visibility == View.VISIBLE &&
                                sibling.width > 0 && sibling.height > 0
                        }) break
                    val saved = expandedPages[branch]?.takeIf { samePageGeometry(branch, it) }
                    ancestors.add(branch to PageBounds(owner, branch.left, branch.top, branch.right, native,
                        saved?.measuredWidth ?: branch.measuredWidth, saved?.measuredHeight ?: branch.measuredHeight,
                        branch.top + safeBottom - branchY))
                    branch = owner
                    branch.getLocationOnScreen(cellPosition)
                    branchY = cellPosition[1]
                }
                if (branchY + nativeBottom(branch) - branch.top >= safeBottom &&
                    (0 until parent.childCount).none { index ->
                        val sibling = parent.getChildAt(index)
                        sibling !== page && sibling !== target.background && sibling !in target.cells &&
                            sibling.visibility == View.VISIBLE && sibling.height > 0 &&
                            sibling.top < safeBottom - parentPosition[1] && sibling.bottom > target.background.bottom
                    }) {
                    bottom = safeBottom - parentPosition[1]
                } else {
                    ancestors.clear()
                }
            }
            val oldBottom = nativeBottom(page)
            if (bottom < oldBottom) {
                restorePageBounds()
                return
            }
            val plans = LinkedHashMap<View, PageBounds>()
            ancestors.asReversed().forEach { (view, bounds) -> plans[view] = bounds }
            // RN may stretch its wrappers while leaving the viewport at the native dock top.
            val dockTop = target.cells.first().top - page.top
            fun collect(view: ViewGroup, desiredBottom: Int, depth: Int, offsetY: Int) {
                if (depth > 12 || plans.size >= 128 || view.width <= 0 || view.height <= 0) return
                val viewParent = view.parent as? ViewGroup ?: return
                val native = nativeBottom(view)
                val oldHeight = native - view.top
                val nextHeight = desiredBottom - view.top
                if (oldHeight <= 0 || nextHeight < oldHeight) return
                val saved = expandedPages[view]?.takeIf { samePageGeometry(view, it) }
                if (nextHeight > oldHeight) {
                    plans[view] = PageBounds(viewParent, view.left, view.top, view.right, native,
                        saved?.measuredWidth ?: view.measuredWidth, saved?.measuredHeight ?: view.measuredHeight,
                        desiredBottom)
                }
                // Apply bounds to the viewport, not to scroll content or camera surfaces.
                if (view is android.webkit.WebView || view is android.widget.ScrollView ||
                    view is android.widget.HorizontalScrollView || view is android.widget.AbsListView ||
                    view.javaClass.name == "expo.modules.camera.ExpoCameraView" ||
                    generateSequence<Class<*>>(view.javaClass) { it.superclass }.any {
                        it.name == "androidx.recyclerview.widget.RecyclerView" ||
                            it.name == "androidx.core.widget.NestedScrollView"
                    }) return
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i) as? ViewGroup ?: continue
                    val childBottom = nativeBottom(child)
                    val endsAtDock = abs(offsetY + childBottom - dockTop) <= 1
                    val followsParent = abs(childBottom - oldHeight) <= 1 ||
                        abs(childBottom - nextHeight) <= 1
                    if (child.visibility == View.VISIBLE && child.width >= view.width * .8f &&
                        childBottom - child.top >= oldHeight * .5f && (endsAtDock || followsParent)) {
                        collect(child, nextHeight, depth + 1, offsetY + child.top)
                    }
                }
            }
            // Snapshot the whole affected chain before any parent layout changes its children.
            collect(page, bottom, 0, 0)
            restorePageBounds(plans.keys)
            for ((view, bounds) in plans) {
                // Parent layout may already have resized a child or replaced its geometry.
                if (view.parent !== bounds.parent || view.left != bounds.left || view.top != bounds.top ||
                    view.right != bounds.right || (view.bottom != bounds.bottom && view.bottom != bounds.appliedBottom)) {
                    expandedPages.remove(view)
                    continue
                }
                expandedPages[view] = bounds
                if (ownsPageBounds(view, bounds)) continue
                // Some RN wrappers keep the requested bounds from the preceding measure pass.
                view.forceLayout()
                view.measure(View.MeasureSpec.makeMeasureSpec(bounds.right - bounds.left, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(bounds.appliedBottom - bounds.top, View.MeasureSpec.EXACTLY))
                view.layout(bounds.left, bounds.top, bounds.right, bounds.appliedBottom)
            }
            if (!reserveGeometryLogged && plans.isNotEmpty()) {
                reserveGeometryLogged = true
                LiquidGlassModule.log(android.util.Log.INFO,
                    "Steam bottom reserve: dockBottom=$dockBottom, pageBottom=${parentPosition[1] + page.bottom}, " +
                        "windowLimit=$safeBottom, applied=${plans.count { (view, bounds) -> ownsPageBounds(view, bounds) }}/${plans.size}, " +
                        "viewports=${plans.entries.filter { it.key !== page }.takeLast(8).joinToString { (view, bounds) -> "${view.javaClass.simpleName}:${view.bottom}/${bounds.appliedBottom}" }}")
            }
        }

        private fun restorePageBounds(keep: Set<View> = emptySet()) {
            val saved = expandedPages.entries.filter { it.key !in keep }.map { it.key to it.value }
            saved.forEach { (view, _) -> expandedPages.remove(view) }
            // Restore descendants first; a parent may perform its own child layout on restoration.
            for ((view, bounds) in saved.asReversed()) {
                // A host relayout owns any new geometry; restore only our still-applied bounds.
                if (!ownsPageBounds(view, bounds)) continue
                view.measure(View.MeasureSpec.makeMeasureSpec(bounds.measuredWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(bounds.measuredHeight, View.MeasureSpec.EXACTLY))
                view.layout(bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
        }

        /** Only plain, non-interactive decoration in the confirmed native dock branch. */
        private fun dockDecoration(view: View, depth: Int = 0): Boolean {
            if (depth > 4 || view.isClickable || view.isLongClickable || view.isFocusable ||
                !view.contentDescription.isNullOrEmpty() || view is android.widget.TextView ||
                view is android.widget.ImageView || view is android.webkit.WebView ||
                view.javaClass.name.startsWith("com.horcrux.svg.")) return false
            val group = view as? ViewGroup ?: return view.javaClass == View::class.java
            if (group.childCount > 12) return false
            return (0 until group.childCount).all { dockDecoration(group.getChildAt(it), depth + 1) }
        }
        private fun safeWindowBottom(): Int? {
            val insets = root.rootWindowInsets ?: return null
            if (insets.isVisible(android.view.WindowInsets.Type.ime())) return null
            val types = android.view.WindowInsets.Type.navigationBars() or
                android.view.WindowInsets.Type.mandatorySystemGestures() or android.view.WindowInsets.Type.displayCutout()
            root.getLocationOnScreen(rootPosition)
            return rootPosition[1] + root.height - insets.getInsetsIgnoringVisibility(types).bottom
        }

        private fun safeDockBottom(parent: ViewGroup): Int {
            val safeBottom = safeWindowBottom() ?: return 0
            parent.getLocationOnScreen(cellPosition)
            return minOf(parent.height, safeBottom - cellPosition[1])
        }

        private fun suppressNativeDock(target: Dock) {
            hide(target.background)
            target.cells.forEach(::hide)
            val parent = target.page.parent as? ViewGroup ?: return
            val first = target.cells.first()
            val last = target.cells.last()
            // A system gesture handle/navigation background is outside the app's safe viewport.
            val safeBottom = safeDockBottom(parent)
            if (!dockGeometryLogged && safeBottom > 0) {
                dockGeometryLogged = true
                val origin = cellPosition[1]
                LiquidGlassModule.log(android.util.Log.INFO,
                    "Steam dock suppressed: row=${origin + first.top}..${origin + first.bottom}, " +
                    "backdrop=${origin + target.background.top}..${origin + target.background.bottom}, " +
                    "page=${origin + nativeBottom(target.page)}, safeBottom=${origin + safeBottom}, " +
                    "rootBottom=${rootPosition[1] + root.height}")
            }
            val decorations = LinkedHashSet<View>()
            for (i in 0 until parent.childCount) {
                val view = parent.getChildAt(i)
                if (view === target.page || view === target.background || view in target.cells || view === mount ||
                    !nativeVisible(view) || view.width <= 0 || view.height <= 0) continue
                val horizontal = view.left >= first.left - 1 && view.right <= last.right + 1 &&
                    view.width >= first.width && abs(view.left + view.right - first.left - last.right) <= 2
                val vertical = view.top >= first.top - 1 && view.bottom <= safeBottom &&
                    view.height <= first.height && view.top <= first.bottom + 1
                if (horizontal && vertical && dockDecoration(view)) decorations.add(view)
            }
            // New siblings are re-scanned on every draw and on the independent guard timer.
            // Release stale records rather than retaining old React view subtrees indefinitely.
            val keep = decorations + target.cells + target.background
            val stale = original.keys.filter { it !in keep }
            for (view in stale) {
                val visibility = original.remove(view) ?: continue
                if (view.isAttachedToWindow && view.visibility == View.INVISIBLE) view.visibility = visibility
            }
            decorations.forEach(::hide)
            fillDockReserve(target)
            val now = SystemClock.uptimeMillis()
            if (revivalCount > 0 && now - revivalLoggedAt >= 5000L) {
                LiquidGlassModule.log(android.util.Log.ERROR,
                    "Steam dock guard reapplied: revived=$revivalCount, decorations=${decorations.size}")
                revivalCount = 0
                revivalLoggedAt = now
            }
        }

        private fun nativeVisible(view: View): Boolean =
            view.visibility == View.VISIBLE || (view.visibility == View.INVISIBLE && original.containsKey(view))
        private fun hide(view: View) {
            if (view.visibility == View.VISIBLE && original.containsKey(view)) revivalCount++
            original.putIfAbsent(view, view.visibility)
            if (view.visibility != View.INVISIBLE) view.visibility = View.INVISIBLE
        }

        private fun unhide() {
            restorePageBounds()
            original.forEach { (view, visibility) ->
                if (view.visibility == View.INVISIBLE) view.visibility = visibility
            }
            original.clear()
        }

        private fun clearRenderer() {
            unhide()
            standard?.close()
            standard = null
            mount?.let(root::removeView)
            mount = null
            deadline = 0L
            extreme = null
            row = null
            copies = emptyList()
            lastSelection = null
            lastSelectionIndex = -1
        }
        private fun clear() {
            coveredBy = null
            mismatchSince = -1L
            clearRenderer()
            dock = null
            catalog = null
            dockGeometryLogged = false
            reserveGeometryLogged = false
        }

        private fun fail(error: Throwable) {
            failed = true
            clearRenderer()
            val mode = if (extremeMode) "extreme" else "standard"
            LiquidGlassModule.logErr("Steam $mode glass unavailable; keeping native dock", error)
        }

        fun dispose() {
            if (disposed) return
            disposed = true
            root.removeCallbacks(guard)
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            root.viewTreeObserver.takeIf { it !== observer && it.isAlive }?.removeOnPreDrawListener(this)
            root.removeOnAttachStateChangeListener(this)
            clear()
        }

        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            dispose()
            if (current.get() === this) current.clear()
        }
    }

    private class IconTab(val cell: ViewGroup, val label: String, click: (ViewGroup) -> Unit) : View(cell.context) {
        private var art: View? = null
        private val tintPaint = Paint()
        private var appliedTint = 0
        private var tintSource: View? = null
        init {
            contentDescription = label
            setOnClickListener { click(cell) }
            updateGlyph()
        }
        fun updateGlyph(): Boolean {
            val next = glyph(cell)
            val tint = if (isSelected) GlassConfig.selectedIconColor(0) else 0
            val tintChanged = appliedTint != tint || tintSource !== next
            if (tintChanged) {
                tintPaint.colorFilter = if (tint != 0 && next != null) TabIconTint.renderedArtworkFilter(next, tint) else null
                appliedTint = tint
                tintSource = next
            }
            if (next === art) return tintChanged || next?.isDirty == true
            art = next
            return true
        }
        // Glasmio records the icon view directly; these copies have no Android parent.
        fun layoutForGlasmio() {
            val icon = art ?: return
            if (width == icon.width && height == icon.height) return
            measure(View.MeasureSpec.makeMeasureSpec(icon.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(icon.height, View.MeasureSpec.EXACTLY))
            layout(0, 0, icon.width, icon.height)
        }
        override fun onDraw(canvas: Canvas) {
            val icon = art ?: return
            if (icon.width <= 0 || icon.height <= 0) return
            val scale = minOf(1f, width.toFloat() / icon.width, height.toFloat() / icon.height)
            val save = canvas.save()
            try {
                canvas.translate((width - icon.width * scale) / 2, (height - icon.height * scale) / 2)
                canvas.scale(scale, scale)
                val layer = if (appliedTint != 0)
                    canvas.saveLayer(0f, 0f, icon.width.toFloat(), icon.height.toFloat(), tintPaint) else canvas.save()
                try { TabItemDisplay.drawPart(canvas, icon, GlassConfig.tabItemSizes.iconScale()) }
                finally { canvas.restoreToCount(layer) }
            } finally { canvas.restoreToCount(save) }
        }
    }
}
