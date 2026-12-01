package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.graphics.Canvas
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

    private fun find(group: ViewGroup, depth: Int): Dock? {
        if (depth > 16 || group.visibility != View.VISIBLE || group.width == 0 || group.height == 0) return null
        val children = (0 until group.childCount).map(group::getChildAt)
        val cells = children.filterIsInstance<ViewGroup>().filter {
            it.visibility == View.VISIBLE && it.isClickable && glyph(it) != null
        }.sortedBy { it.left }
        if (cells.size == 5) {
            val first = cells.first()
            val last = cells.last()
            val y = first.top
            val dock = children.singleOrNull {
                it.visibility == View.VISIBLE && !it.isClickable && it.top == y &&
                    it.left == first.left && it.right == last.right && it.bottom >= first.bottom
            }
            val page = children.filterIsInstance<ViewGroup>().singleOrNull {
                it.visibility == View.VISIBLE && it.left == first.left && it.right == last.right &&
                    it.bottom == y && it.height > first.height
            }
            if (dock != null && page != null && last.right - first.left >= group.width * .9f &&
                cells.all { it.top == y && it.bottom == first.bottom && abs(it.width - first.width) <= 2 } &&
                cells.zipWithNext().all { (a, b) -> abs(a.right - b.left) <= 1 }) {
                return Dock(page, dock, cells)
            }
        }
        for (child in children) {
            if (child is ViewGroup && child !is android.webkit.WebView) {
                find(child, depth + 1)?.let { return it }
            }
        }
        return null
    }

    private class Binding(val root: FrameLayout) : ViewTreeObserver.OnPreDrawListener,
        View.OnAttachStateChangeListener {
        private val observer = root.viewTreeObserver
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

        init {
            root.addOnAttachStateChangeListener(this)
            observer.addOnPreDrawListener(this)
        }

        fun retry() {
            failed = false
            retryAt = 0L
            catalog = null
            standard?.refresh()
            root.postInvalidateOnAnimation()
        }

        override fun onPreDraw(): Boolean {
            try { sync() } catch (error: Throwable) { fail(error) }
            return true
        }

        private fun sync() {
            if (!root.hasWindowFocus()) {
                clear()
                return
            }
            val now = SystemClock.uptimeMillis()
            val wantsExtreme = GlassConfig.extremePerformance
            var target = dock
            if (target == null || !valid(target)) {
                clear()
                if (now < retryAt) {
                    root.postInvalidateDelayed(retryAt - now)
                    return
                }
                retryAt = now + RETRY_MS
                target = find(root, 0) ?: return
                dock = target
            }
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
            val active = selected(target)
            if (active == null) {
                // During a React transaction, absence or ambiguity is not a selection.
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
            val drawn = if (extremeMode) extreme?.hasDrawnNavigation == true else standard?.hasDrawn() == true
            if (drawn) {
                deadline = 0L
                hide(target.background)
                target.cells.forEach(::hide)
                fillDockReserve(target)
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
            return target.page.isShown && nativeBottom(target.page) == first.top &&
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
            root.post { forwardClick(cell) }
        }
        private fun forwardClick(cell: ViewGroup) {
            if (!root.hasWindowFocus() || !cell.isAttachedToWindow || !cell.isEnabled || dock?.cells?.contains(cell) != true) return
            val surface = mount ?: return
            // React Native's JS responder sees touches at its root, not performClick on a leaf.
            val state = surface.visibility
            surface.visibility = View.INVISIBLE
            unhide()
            try {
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
                // Keep the native controls visible until the next observed selection.
                if (surface.parent === root) surface.visibility = state
                root.postInvalidateOnAnimation()
            }
        }

        private fun ownsPageBounds(view: View, bounds: PageBounds): Boolean =
            view.isAttachedToWindow && view.parent === bounds.parent &&
                view.left == bounds.left && view.top == bounds.top && view.right == bounds.right &&
                view.bottom == bounds.appliedBottom && view.measuredWidth == bounds.right - bounds.left &&
                view.measuredHeight == bounds.appliedBottom - bounds.top

        private fun nativeBottom(view: View): Int {
            val saved = expandedPages[view]
            return if (saved != null && ownsPageBounds(view, saved)) saved.bottom else view.bottom
        }

        /** Fill only the native dock reserve; leave window/system navigation insets alone. */
        private fun fillDockReserve(target: Dock) {
            val page = target.page
            val parent = page.parent as? ViewGroup ?: return
            val bottom = minOf(target.background.bottom, target.cells.first().bottom, parent.height)
            val oldBottom = nativeBottom(page)
            if (bottom <= oldBottom) {
                restorePageBounds()
                return
            }
            val plans = LinkedHashMap<View, PageBounds>()
            fun collect(view: ViewGroup, desiredBottom: Int, depth: Int) {
                if (depth > 12 || plans.size >= 128 || view.width <= 0 || view.height <= 0) return
                val viewParent = view.parent as? ViewGroup ?: return
                val native = nativeBottom(view)
                val oldHeight = native - view.top
                val nextHeight = desiredBottom - view.top
                if (oldHeight <= 0 || nextHeight <= oldHeight) return
                val saved = expandedPages[view]?.takeIf { ownsPageBounds(view, it) }
                plans[view] = PageBounds(viewParent, view.left, view.top, view.right, native,
                    saved?.measuredWidth ?: view.measuredWidth, saved?.measuredHeight ?: view.measuredHeight,
                    desiredBottom)
                // Resize the viewport, never walk WebView/scroll content or list rows.
                if (view is android.webkit.WebView || view is android.widget.ScrollView ||
                    view is android.widget.HorizontalScrollView || view is android.widget.AbsListView ||
                    view.canScrollVertically(-1) || view.canScrollVertically(1) ||
                    generateSequence<Class<*>>(view.javaClass) { it.superclass }.any {
                        it.name == "androidx.recyclerview.widget.RecyclerView" ||
                            it.name == "androidx.core.widget.NestedScrollView"
                    }) return
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i) as? ViewGroup ?: continue
                    if (child.visibility == View.VISIBLE && child.width >= view.width * .8f &&
                        nativeBottom(child) - child.top >= oldHeight * .5f &&
                        abs(nativeBottom(child) - oldHeight) <= 1) {
                        collect(child, nextHeight, depth + 1)
                    }
                }
            }
            // Snapshot the whole affected chain before any parent layout changes its children.
            collect(page, bottom, 0)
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
                view.measure(View.MeasureSpec.makeMeasureSpec(bounds.right - bounds.left, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(bounds.appliedBottom - bounds.top, View.MeasureSpec.EXACTLY))
                view.layout(bounds.left, bounds.top, bounds.right, bounds.appliedBottom)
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

        private fun nativeVisible(view: View): Boolean =
            view.visibility == View.VISIBLE || (view.visibility == View.INVISIBLE && original.containsKey(view))
        private fun hide(view: View) {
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
        }

        private fun clear() {
            clearRenderer()
            dock = null
            catalog = null
        }

        private fun fail(error: Throwable) {
            failed = true
            clearRenderer()
            val mode = if (extremeMode) "extreme" else "standard"
            LiquidGlassModule.logErr("Steam $mode glass unavailable; keeping native dock", error)
        }

        fun dispose() {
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
        init {
            contentDescription = label
            setOnClickListener { click(cell) }
            updateGlyph()
        }
        fun updateGlyph(): Boolean {
            val next = glyph(cell)
            if (next === art) return next?.isDirty == true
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
                icon.draw(canvas)
            } finally { canvas.restoreToCount(save) }
        }
    }
}
