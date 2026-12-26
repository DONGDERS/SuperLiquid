package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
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
    private val createLabels = setOf("创作", "創作", "创建", "建立", "Create", "＋", "+")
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

    private data class Cell(val view: View, val icon: ImageView)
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
        private val iconId = id("image")
        private val avatarId = id("pivot_bar_thumbnail")
        private val origin = IntArray(2)
        private val position = IntArray(2)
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
        private var extremeAction: GlasmioPanel? = null
        private var copies = emptyList<IconTab>()
        private var tabItems = emptyList<GlasmioTabItem<View>>()
        private var selected: Cell? = null
        private var extreme = false
        private var night = false
        private var actionOutset = 0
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

        private fun findDock(): Dock? {
            if (containerId == 0 || pivotId == 0 || pageId == 0 || iconId == 0) return null
            val container = root.findViewById<ViewGroup>(containerId) ?: return null
            if (container.visibility == View.GONE || (!takenOver || container !== dock?.container) && !container.isShown) return null
            val pivot = container.findViewById<HorizontalScrollView>(pivotId) ?: return null
            if (pivot.parent !== container || pivot.visibility != View.VISIBLE || pivot.alpha <= 0f || pivot.height <= 0 ||
                container.width <= 0 || container.height <= 0 || container.alpha <= 0f) return null
            val nativeRow = pivot.getChildAt(0) as? LinearLayout ?: return null
            if (nativeRow.visibility != View.VISIBLE) return null
            val page = root.findViewById<ViewGroup>(pageId)?.takeIf { it.isShown } ?: return null
            val cells = nativeRow.children().filter { it.visibility == View.VISIBLE && it.isClickable }.map { cell ->
                val glyph = cell.findViewById<ImageView>(iconId)?.takeIf { it.visibility == View.VISIBLE }
                    ?: if (avatarId == 0) null else cell.findViewById<ImageView>(avatarId)
                if (glyph == null || glyph.width <= 0 || glyph.height <= 0) return null
                Cell(cell, glyph)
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
            if (!GlassConfig.enabled || !root.isHardwareAccelerated) {
                clearRenderer()
                return
            }
            val target = findDock()
            if (target != dock) {
                clearRenderer()
                dock = target
                catalog = null
                selected = null
                retryAt = 0L
            }
            if (target == null || root.width <= 0 || root.height <= 0) return
            val now = SystemClock.uptimeMillis()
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
            if (mount != null && extreme != GlassConfig.extremePerformance) clearRenderer()
            if (now < retryAt) return
            extreme = GlassConfig.extremePerformance
            val dark = root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            val geometry = geometry(target) ?: run { clearRenderer(); return }
            val outset = if (extreme) PublishGlassButton.dragOutset(root.context, geometry.action.width()) else 0
            if (mount != null && (dark != night || actionOutset != outset)) clearRenderer()
            if (mount == null) {
                if (!root.hasWindowFocus()) return
                night = dark
                actionOutset = outset
                createRenderer(target)
                deadline = now + DRAW_TIMEOUT_MS
            }
            val hasConfig = GlassConfig.matchesTabCatalog(known.keys)
            val keys = if (hasConfig) TabCatalogRules.candidateOrder(known.keys, GlassConfig.tabOrder.toList()) else known.keys
            val hidden = GlassConfig.tabHidden.toSet()
            val next = keys.mapNotNull { key ->
                val index = known.keys.indexOf(key)
                val cell = target.tabs[index]
                if (hasConfig && !known.locked[index] && key in hidden && cell != active) null
                else cell to if (hasConfig) GlassConfig.tabLabel(key, known.labels[index]) else known.labels[index]
            }
            if (copies.map { it.cell to it.label } != next) {
                copies = next.map { (cell, label) -> IconTab(cell, label, ::forward) }
                tabItems = copies.map { GlasmioTabItem<View>(it, it.label, SfSymbol.House, it.label) }
                row?.let { strip ->
                    strip.removeAllViews()
                    copies.forEach { strip.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
                    standard?.onTabsChanged()
                }
            }
            copies.forEach { copy ->
                val picked = copy.cell == active
                if (copy.isSelected != picked) { copy.isSelected = picked; copy.invalidate() }
                copy.isEnabled = copy.cell.view.isEnabled
                if (copy.cell.icon.isDirty || copy.cell.icon.drawable !== copy.artwork) {
                    copy.artwork = copy.cell.icon.drawable
                    copy.invalidate()
                    extremeNav?.refreshTabContent()
                }
            }
            layout(geometry, active)
            if (standard?.isFailed() == true) error("standard navigation unavailable")
            if (ready()) {
                hideNative(target.container)
            } else if (now >= deadline && !takenOver) {
                error("navigation and create button did not both draw")
            }
        }

        private data class Geometry(val nav: Rect, val action: Rect)

        private fun geometry(target: Dock): Geometry? {
            root.getLocationInWindow(origin)
            target.pivot.getLocationInWindow(position)
            val nativeBottom = position[1] - origin[1] + target.pivot.height
            if (nativeBottom !in (root.height - target.pivot.height)..root.height) return null
            val navBottom = (nativeBottom - dp(GlassConfig.barOffsetDp)).coerceIn(1, root.height)
            val actionBottom = (nativeBottom - dp(GlassConfig.pubBottomDp)).coerceIn(1, root.height)
            val inset = LiquidGlassInstaller.standardTabSideInset(density)
            val minHeight = 2 * inset + 1
            if (navBottom < minHeight || actionBottom < minHeight) return null
            val navScale = GlassConfig.pillScale.sane(.1f, 3f)
            val actionSide = (target.pivot.height * GlassConfig.pubScale.sane(.1f, 3f)).roundToInt()
                .coerceIn(minHeight, minOf(actionBottom, root.width / 2).takeIf { it >= minHeight } ?: return null)
            val right = (root.width - dp(GlassConfig.pubSideDp)).coerceIn(actionSide, root.width)
            val action = Rect(right - actionSide, actionBottom - actionSide, right, actionBottom)
            val gap = 2 * inset
            val navMax = action.left - gap
            val minWidth = 2 * inset + target.tabs.size
            if (navMax < minWidth) return null
            val navWidth = (target.pivot.width.toFloat() * target.tabs.size / (target.tabs.size + 1) *
                GlassConfig.widthScale.sane(.1f, 3f) * navScale).roundToInt().coerceIn(minWidth, navMax)
            val left = (minOf(inset, navMax - navWidth) + dp(GlassConfig.barOffsetXDp)).coerceIn(0, navMax - navWidth)
            val baseHeight = if (GlassConfig.extremePerformance) NavigationBarSurfaceHeight.value * density
                else target.pivot.height.toFloat()
            val navHeight = (baseHeight * navScale).roundToInt().coerceIn(minHeight, navBottom)
            return Geometry(Rect(left, navBottom - navHeight, left + navWidth, navBottom), action)
        }

        private fun dp(value: Int) = (value.coerceIn(-120, 120) * density).roundToInt()
        private fun Float.sane(min: Float, max: Float) = if (isFinite()) coerceIn(min, max) else 1f

        private fun createRenderer(target: Dock) {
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
            root.addView(container, FrameLayout.LayoutParams(-1, -1))
            val label = RuntimeTabCatalog.label(target.action.view)
            val artwork = target.action.icon.drawable?.constantState?.newDrawable(root.resources)?.mutate()
            val nativeClick = Runnable { forward(target.action) }
            val longClick = View.OnLongClickListener { target.action.view.performLongClick() }
                .takeIf { target.action.view.isLongClickable }
            val iconColor = if (night) 0xffeff3f4.toInt() else 0xff0f1419.toInt()
            if (extreme) {
                val failed: (Throwable) -> Unit = { error -> root.post { if (mount === container) fail(error) } }
                extremeNav = GlasmioPanel(root.context, target.page, night, { (it as IconTab).performClick() }, failed)
                extremeAction = GlasmioPanel(root.context, target.page, night, {}, failed, onAdd = nativeClick,
                    actionIconColor = iconColor, actionDrawOutsetPx = actionOutset, actionLabel = label).apply {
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

        private fun layout(geometry: Geometry, active: Cell) {
            val nav = geometry.nav
            val action = geometry.action
            standard?.layout(nav.left, nav.top, nav.width(), nav.height(), night)
            standardAction?.let { button ->
                button.host().syncExternalTheme(night)
                place(button.host(), action, button.host().shadowPad())
            }
            extremeNav?.let { panel ->
                val outset = PublishGlassButton.dragOutset(root.context, minOf(nav.width(), nav.height()))
                copies.forEach(IconTab::measureIcon)
                panel.updateNavigationGeometry(nav.height(), outset)
                panel.update(tabItems, copies.firstOrNull { it.cell == active }, night, null, null)
                place(panel, nav, outset)
            }
            extremeAction?.let { panel ->
                panel.updateButton(night)
                place(panel, action, actionOutset)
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
            cell.view.performClick()
            root.postInvalidateOnAnimation()
        }

        private fun ready(): Boolean = if (extreme) {
            extremeNav?.hasDrawnNavigation == true && extremeAction?.hasDrawnAction == true
        } else {
            standard?.hasDrawn() == true && standardAction?.panel()?.hasDrawnGlass() == true
        }

        private fun hideNative(native: View) {
            val restored = takenOver && native.visibility == View.VISIBLE
            if (native.visibility == View.VISIBLE) native.visibility = View.INVISIBLE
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

        private fun clearRenderer() {
            if (takenOver) dock?.container?.takeIf { it.visibility == View.INVISIBLE }?.visibility = View.VISIBLE
            takenOver = false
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
            clearRenderer()
            retryAt = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
            LiquidGlassModule.logErr("YouTube glass unavailable "+stage+"; native dock retained", error)
        }

        fun dispose() {
            disposed = true
            root.removeCallbacks(guard)
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            root.removeOnAttachStateChangeListener(this)
            clearRenderer()
        }

        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            dispose()
            if (current.get() === this) current.clear()
        }
    }

    private class IconTab(val cell: Cell, val label: String, click: (Cell) -> Unit) :
        View(cell.view.context), TabIconTint.Source {
        var artwork = cell.icon.drawable

        init {
            contentDescription = label
            setOnClickListener { click(cell) }
        }

        override fun tintSource(): View = cell.icon

        fun measureIcon() {
            val icon = cell.icon
            if (width == icon.width && height == icon.height) return
            measure(MeasureSpec.makeMeasureSpec(icon.width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(icon.height, MeasureSpec.EXACTLY))
            layout(0, 0, icon.width, icon.height)
        }

        override fun onDraw(canvas: Canvas) {
            val icon = cell.icon
            val scale = minOf(1f, width.toFloat() / icon.width, height.toFloat() / icon.height)
            val save = canvas.save()
            try {
                canvas.translate((width - icon.width * scale) / 2f, (height - icon.height * scale) / 2f)
                canvas.scale(scale, scale)
                icon.draw(canvas)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }
}
