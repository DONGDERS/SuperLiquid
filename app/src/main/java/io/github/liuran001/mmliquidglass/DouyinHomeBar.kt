package io.github.liuran001.mmliquidglass

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.RecordingCanvas
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import io.github.neoruaa.glasmio.icons.SfSymbol
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

internal object DouyinHomeBar {
    private const val KEY = "douyin"
    private const val GUARD_MS = 350L
    private const val LAYOUT_GRACE_MS = 2 * GUARD_MS
    private const val DRAW_TIMEOUT_MS = 2500L
    private var current = WeakReference<Binding>(null)

    @JvmStatic fun onHomeResume(activity: Activity) {
        val root = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val existing = current.get()
        if (existing?.activity === activity && existing.root === root) {
            existing.resume()
            return
        }
        existing?.dispose()
        current = WeakReference(Binding(activity, root))
    }

    @JvmStatic fun onPause(activity: Activity) { current.get()?.takeIf { it.activity === activity }?.pause() }
    @JvmStatic fun onDestroy(activity: Activity) {
        current.get()?.takeIf { it.activity === activity }?.let { it.dispose(); current.clear() }
    }
    @JvmStatic fun refreshConfig() { current.get()?.refresh() }

    private data class Slot(val view: View, val title: TextView)
    private data class NativeDock(val wrapper: ViewGroup, val row: LinearLayout, val slots: List<Slot>, val action: View)
    private data class Geometry(val nav: Rect, val action: Rect)
    private data class DockGeometry(val bounds: Geometry?, val usedLayoutEdge: Boolean = false, val detail: String = "")
    private data class Copy(val slot: Slot, val label: String, val text: TextView)
    private enum class CoveredPage { HOME_DRAWER, PROFILE_DRAWER, CHAT, COMMENTS }

    private class Binding(val activity: Activity, val root: FrameLayout) :
        ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val density = root.resources.displayMetrics.density
        private val rowId = root.resources.getIdentifier("root_view", "id", HostApp.DOUYIN.pkg)
        private val pagerId = root.resources.getIdentifier("viewpager", "id", HostApp.DOUYIN.pkg)
        private val coverVisible = Rect()
        private val pagerVisible = Rect()
        private val position = IntArray(2)
        private val origin = IntArray(2)
        private var observer = root.viewTreeObserver
        private var resumed = true
        private var disposed = false
        private var probeAt = 0L
        private var retryAt = 0L
        private var lastProbeFailure: String? = null
        private var invalidSince: Long? = null
        private var usedLayoutAnchor = false
        private var renderer: Renderer? = null
        private var coveredPage: CoveredPage? = null
        private val feed = DouyinFeedLayout(root)
        private val guard = object : Runnable {
            override fun run() {
                if (!resumed || disposed || !root.isAttachedToWindow) return
                watchObserver()
                syncSafely()
                root.postDelayed(this, GUARD_MS)
            }
        }

        init {
            root.addOnAttachStateChangeListener(this)
            observer.addOnPreDrawListener(this)
            root.postDelayed(guard, GUARD_MS)
        }

        private fun watchObserver() {
            val next = root.viewTreeObserver
            if (next === observer || !next.isAlive) return
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            observer = next
            observer.addOnPreDrawListener(this)
        }

        fun resume() {
            resumed = true
            watchObserver()
            root.removeCallbacks(guard)
            root.postDelayed(guard, GUARD_MS)
            refresh()
        }

        fun refresh() {
            retryAt = 0L
            probeAt = 0L
            renderer?.refreshConfig()
            root.postInvalidateOnAnimation()
        }

        fun pause() {
            resumed = false
            invalidSince = null
            root.removeCallbacks(guard)
            renderer?.let { active ->
                active.pauseSampling()
                if (!active.canRetainHandoff() || !GlassConfig.enabled) clear("activity paused without a valid handoff")
            }
        }

        fun dispose() {
            disposed = true
            resumed = false
            root.removeCallbacks(guard)
            clear("activity destroyed or root detached")
            if (observer.isAlive) observer.removeOnPreDrawListener(this)
            root.removeOnAttachStateChangeListener(this)
        }

        override fun onViewAttachedToWindow(view: View) { if (resumed) resume() }
        override fun onViewDetachedFromWindow(view: View) {
            if (current.get() === this) current.clear()
            dispose()
        }
        override fun onPreDraw(): Boolean { syncSafely(); return true }

        private fun clear(reason: String) {
            val previous = renderer
            renderer = null
            invalidSince = null
            usedLayoutAnchor = false
            coveredPage = null
            try { feed.restore() } finally {
                previous?.let {
                    LiquidGlassModule.log(Log.INFO, "Douyin glass removed: $reason")
                    it.close()
                }
            }
        }

        private fun waitForLayout(active: Renderer, reason: String, uptime: Long, keepRenderer: Boolean = false,
            detail: () -> String = { reason }) {
            active.pauseSampling()
            if (!active.canRetainHandoff()) {
                active.suspendHandoff(reason)
                feed.restoreLayout()
            }
            val since = invalidSince ?: uptime.also {
                invalidSince = it
                LiquidGlassModule.log(Log.INFO, "Douyin dock waiting for layout: ${detail()}")
            }
            if (uptime - since < LAYOUT_GRACE_MS) return
            if (keepRenderer) {
                // The same native row is still bound; restore native UI but reuse the renderer when it settles.
                active.suspendHandoff(detail())
                feed.restore()
                if (uptime >= probeAt) {
                    probeAt = uptime + GUARD_MS
                    val replacement = findDock()?.first
                    if (replacement != null && replacement.row !== active.dock.row) {
                        clear("host replaced the native dock while geometry was unavailable")
                        probeAt = 0L
                    }
                }
            } else {
                clear(detail())
                probeAt = 0L
            }
        }

        private fun syncSafely() {
            if (!resumed || disposed) return
            try { sync() } catch (error: Throwable) {
                try { clear("renderer failure") } finally {
                    retryAt = SystemClock.uptimeMillis() + DRAW_TIMEOUT_MS
                    LiquidGlassModule.logErr("Douyin glass unavailable; native dock restored", error)
                }
            }
        }

        private fun sync() {
            val uptime = SystemClock.uptimeMillis()
            if (!GlassConfig.enabled || !root.isHardwareAccelerated) { clear("disabled or no GPU renderer"); return }
            val activeRenderer = renderer
            if (activeRenderer != null && root.isShown) {
                val page = coveringPage(activeRenderer.dock)
                if (page != coveredPage) {
                    LiquidGlassModule.log(Log.INFO, if (page != null) "Douyin dock concealed: $page"
                        else "Douyin dock cover closed: $coveredPage")
                    coveredPage = page
                    invalidSince = null
                    if (page != null) feed.restoreLayout()
                }
                if (page != null) {
                    activeRenderer.conceal()
                    return
                }
            }
            if (root.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) {
                invalidSince = null
                renderer?.suspendHandoff("keyboard shown")
                feed.restoreLayout()
                return
            }
            if (!root.isShown || !root.hasWindowFocus() || root.width <= 0 || root.height <= 0) {
                invalidSince = null
                renderer?.pauseSampling()
                return
            }
            if (uptime < retryAt) return
            renderer?.let { existing ->
                if (existing.extreme != GlassConfig.extremePerformance) clear("performance mode changed")
                else if (!existing.dock.wrapper.isAttachedToWindow) clear("native dock detached")
                else if (!existing.matches()) {
                    waitForLayout(existing, "native dock hierarchy unavailable", uptime)
                    return
                }
            }
            val (dock, measured) = renderer?.dock?.let { it to geometry(it) } ?: run {
                if (uptime < probeAt) return
                probeAt = uptime + GUARD_MS
                findDock() ?: return
            }
            val bounds = measured.bounds ?: run {
                renderer?.let {
                    waitForLayout(it, "native dock geometry unavailable", uptime, keepRenderer = true) { measured.detail }
                }
                return
            }
            if (invalidSince != null) LiquidGlassModule.log(Log.INFO, "Douyin dock layout valid again")
            invalidSince = null
            if (measured.usedLayoutEdge != usedLayoutAnchor) {
                usedLayoutAnchor = measured.usedLayoutEdge
                LiquidGlassModule.log(Log.INFO, if (usedLayoutAnchor) {
                    "Douyin dock using verified layout edge: ${measured.detail}"
                } else "Douyin dock runtime edge recovered")
            }
            val active = renderer ?: run {
                // Do not mount the overlay for the first time behind a covering page.
                if (coveringPage(dock) != null) return
                Renderer(dock, uptime).also { renderer = it; lastProbeFailure = null }
            }
            val onFeed = feed.isActive(dock.wrapper, active.onHomeTab(), uptime)
            val night = onFeed || isNight(dock)
            val hostTop = BottomClearance.edge(root, minOf(bounds.nav.top, bounds.action.top))
            active.update(bounds, night, onFeed,
                if (onFeed) feed.videoSurface(bounds.nav, bounds.action, uptime) else null, uptime)
            if (active.takeover) {
                feed.apply(hostTop, GlassConfig.douyinVideoLiftDp * density, uptime)
            } else feed.restoreLayout()
        }

        private fun coveringPage(dock: NativeDock): CoveredPage? {
            var hostBranch: View = dock.wrapper
            var drawerPager: ViewGroup? = null
            while (hostBranch.parent is View && hostBranch.parent !== root) {
                hostBranch = hostBranch.parent as View
                if (pagerId != 0 && hostBranch.id == pagerId && hostBranch is ViewGroup &&
                    hostBranch.javaClass.simpleName == "RTMainScrollableViewPager") drawerPager = hostBranch
            }
            if (hostBranch.parent !== root) return null

            // The IM conversation is a sibling covering the home branch in the same Activity.
            // Identify its actual chat layout, not the selected Messages tab or the conversation title.
            for (index in root.indexOfChild(hostBranch) + 1 until root.childCount) {
                val branch = root.getChildAt(index) as? ViewGroup ?: continue
                if (!branch.isShown || branch.alpha <= 0f) continue
                if (containsCommentPanel(branch, 4)) return CoveredPage.COMMENTS
                if (branch.getGlobalVisibleRect(coverVisible) &&
                    coverVisible.width() >= root.width * .9f && coverVisible.height() >= root.height * .8f &&
                    containsChatLayout(branch, 4)) return CoveredPage.CHAT
            }

            // Both drawers are full-height, narrow offscreen pages of the main horizontal pager.
            // The child layout bounds stay offscreen even when open; the visible rect includes pager scroll.
            val pager = drawerPager?.takeIf { it.isShown && it.width > 0 && it.height > 0 } ?: return null
            if (!pager.getGlobalVisibleRect(pagerVisible)) return null
            var found: CoveredPage? = null
            for (index in 0 until pager.childCount) {
                val child = pager.getChildAt(index)
                if (child !is ViewGroup || child.javaClass.simpleName != "CheckHiddenFrameLayout" ||
                    !child.isShown || child.alpha <= 0f || child.width < pager.width * .5f ||
                    child.width >= pager.width || child.height < pager.height * .8f ||
                    !child.getGlobalVisibleRect(coverVisible) || !Rect.intersects(coverVisible, pagerVisible)) continue
                val side = when {
                    child.right <= 0 -> CoveredPage.HOME_DRAWER
                    child.left >= pager.width -> CoveredPage.PROFILE_DRAWER
                    else -> continue
                }
                if (found != null) return null
                found = side
            }
            return found
        }

        private fun containsCommentPanel(view: View, depth: Int): Boolean {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f) return false
            if (view.javaClass.name == "com.ss.android.ugc.aweme.comment.widget.CommentNestedLayout" &&
                view.getGlobalVisibleRect(coverVisible) && coverVisible.width() >= root.width * .8f) return true
            if (depth == 0 || view !is ViewGroup) return false
            for (index in 0 until view.childCount) {
                if (containsCommentPanel(view.getChildAt(index), depth - 1)) return true
            }
            return false
        }

        private fun containsChatLayout(view: View, depth: Int): Boolean {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f) return false
            if (view.javaClass.name == "com.ss.android.ugc.aweme.im.sdk.chat.view.ChatDiggLayout" &&
                view.getGlobalVisibleRect(coverVisible) && coverVisible.width() >= root.width * .8f &&
                coverVisible.height() >= root.height * .5f) return true
            if (depth == 0 || view !is ViewGroup) return false
            for (index in 0 until view.childCount) {
                if (containsChatLayout(view.getChildAt(index), depth - 1)) return true
            }
            return false
        }

        private fun isNight(dock: NativeDock): Boolean {
            val native = dock.slots.map { it.title.currentTextColor }.filter { Color.alpha(it) >= 128 }
            val daylight = native.count { Color.luminance(it) < .28f }
            val dark = native.count { Color.luminance(it) > .48f }
            return when {
                dark >= 2 && daylight == 0 -> true
                daylight >= 2 && dark == 0 -> false
                else -> root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
        }

        private fun findDock(): Pair<NativeDock, DockGeometry>? {
            val candidates = mutableListOf<NativeDock>()
            var rows = 0
            fun inspect(view: View) {
                if (view.visibility != View.VISIBLE) return
                if (view is LinearLayout && view.id == rowId && view.orientation == LinearLayout.HORIZONTAL) {
                    rows++
                    dockFromRow(view)?.let(candidates::add)
                }
                if (view is ViewGroup) for (index in 0 until view.childCount) inspect(view.getChildAt(index))
            }
            if (rowId != 0) inspect(root)
            val measured = candidates.map { it to geometry(it) }
            val valid = measured.filter { it.second.bounds != null }
            valid.singleOrNull()?.let { return it }
            val category = "rows=$rows structural=${candidates.size} valid=${valid.size}"
            if (category != lastProbeFailure) {
                lastProbeFailure = category
                val firstDetail = measured.firstOrNull()?.second?.detail
                LiquidGlassModule.log(Log.INFO, "Douyin native dock probe rejected: $category" +
                    if (firstDetail.isNullOrEmpty()) "" else " $firstDetail")
            }
            return null
        }

        private fun dockFromRow(row: LinearLayout): NativeDock? {
            if (row.width < root.width * .85f || row.height !in dp(35)..dp(110) || row.childCount != 5) return null
            val children = (0 until row.childCount).map(row::getChildAt)
            if (children.any { !it.isClickable || it.visibility != View.VISIBLE || it.width <= 0 }) return null
            val action = children[2]
            if (!action.isLongClickable || RuntimeTabCatalog.titleView(action) != null) return null
            val slots = children.filter { it !== action }.map { cell ->
                val title = RuntimeTabCatalog.titleView(cell) ?: return null
                Slot(cell, title)
            }
            val labels = slots.map { TabCatalogRules.normalize(KEY, it.title.text.toString()) }
            if (labels.toSet().size != slots.size || labels.firstOrNull() !in setOf("首页", "主页")) return null
            var wrapper: ViewGroup = row
            while (true) {
                val parent = wrapper.parent as? ViewGroup ?: return null
                if (parent === root || parent.height > row.height * 1.5f) break
                if (parent.width != row.width || parent.height < row.height) return null
                wrapper = parent
            }
            if (wrapper === row || wrapper.alpha <= 0f) return null
            return NativeDock(wrapper, row, slots, action)
        }

        private fun dp(value: Int) = (value * density).roundToInt()
        private fun scaled(value: Float) = if (value.isFinite()) value.coerceIn(.15f, 3f) else 1f

        // Layout edge ignores translation/scale, but still accounts for every ancestor's scroll.
        private fun layoutBottom(view: View): Int? {
            var child = view
            var bottom = child.height
            while (child !== root) {
                val parent = child.parent as? View ?: return null
                bottom += child.top - parent.scrollY
                child = parent
            }
            return bottom
        }

        private fun geometry(dock: NativeDock): DockGeometry {
            val row = dock.row
            val rootHeight = root.height
            val inset = root.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
            root.getLocationInWindow(origin)
            row.getLocationInWindow(position)
            val scale = BottomClearance.scaleY(row)
            val validScale = scale.isFinite() && scale > 0f
            val runtimeTop = position[1] - origin[1]
            val runtimeBottom = runtimeTop + if (validScale) (row.height * scale).roundToInt() else 0
            val nativeRange = (rootHeight - row.height)..rootHeight
            val runtimeInBand = row.height > 0 && validScale && runtimeBottom in nativeRange
            val layoutEdge = if (runtimeInBand) null else layoutBottom(row)
            fun detail(reason: String) = "$reason runtime=$runtimeTop..$runtimeBottom layoutBottom=$layoutEdge " +
                "root=${root.width}x$rootHeight inset=$inset row=${row.width}x${row.height} scaleY=$scale " +
                "translationY=${row.translationY}/${dock.wrapper.translationY}"
            val useLayout = !runtimeInBand && layoutEdge != null && layoutEdge in nativeRange &&
                row.height > 0 && validScale && runtimeTop < rootHeight && runtimeBottom > nativeRange.first &&
                abs(runtimeBottom.toLong() - layoutEdge) <= row.height.toLong()
            if (!runtimeInBand && !useLayout) return DockGeometry(null, detail = detail("bottom edge outside dock band"))
            val nativeEdge = if (useLayout) checkNotNull(layoutEdge) else runtimeBottom
            val bottom = minOf(nativeEdge, rootHeight - inset)
            val navBottom = (bottom - dp(GlassConfig.barOffsetDp.coerceIn(-120, 120))).coerceIn(0, rootHeight)
            val actionBottom = (bottom - dp(GlassConfig.pubBottomDp.coerceIn(-120, 120))).coerceIn(0, rootHeight)
            val minSize = dp(30)
            val sideInset = LiquidGlassInstaller.standardTabSideInset(density)
            if (minOf(navBottom, actionBottom, root.width / 2) < minSize) {
                return DockGeometry(null, detail = detail("minimum glass size unavailable nav=$navBottom action=$actionBottom"))
            }
            val actionSide = (dock.row.height * scaled(GlassConfig.pubScale)).roundToInt()
                .coerceIn(minSize, minOf(actionBottom, root.width / 2))
            val right = (root.width - dp(GlassConfig.pubSideDp.coerceIn(-120, 120))).coerceIn(actionSide, root.width)
            val action = Rect(right - actionSide, actionBottom - actionSide, right, actionBottom)
            val maxWidth = action.left - sideInset * 2
            if (maxWidth < 2 * sideInset + dock.slots.size) {
                return DockGeometry(null, detail = detail("no horizontal space maxWidth=$maxWidth action=$action"))
            }
            val navScale = scaled(GlassConfig.pillScale)
            val width = (dock.row.width.toFloat() * dock.slots.size / dock.row.childCount *
                scaled(GlassConfig.widthScale) * navScale).roundToInt().coerceIn(2 * sideInset + dock.slots.size, maxWidth)
            val left = (sideInset + dp(GlassConfig.barOffsetXDp.coerceIn(-120, 120))).coerceIn(0, maxWidth - width)
            val base = if (GlassConfig.extremePerformance) NavigationBarSurfaceHeight.value * density else dock.row.height.toFloat()
            val height = (base * navScale).roundToInt().coerceIn(minSize, navBottom)
            val bounds = Geometry(Rect(left, navBottom - height, left + width, navBottom), action)
            return DockGeometry(bounds, useLayout, if (useLayout) detail("runtime edge outside dock band") else "")
        }

        private inner class Renderer(val dock: NativeDock, uptime: Long) {
            val extreme = GlassConfig.extremePerformance
            var takeover = false
                private set
            private var readyBy = uptime + DRAW_TIMEOUT_MS
            private val overlay = HostGlassOverlay(activity, root, ::interactive, "Douyin")
            private val mount = FrameLayout(root.context).apply {
                alpha = .01f
                clipChildren = false
                clipToPadding = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            private val row = LinearLayout(root.context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            private val pixels = WindowPixelBackdrop(activity.window, extreme, ::refreshBackdrop, hostLabel = "Douyin")
            private val video = SurfaceVideoBackdrop(root, fillBlack = false, traceTag = "DOUYIN_PIXELS",
                onFrame = ::refreshBackdrop)
            private val backdrop = object : Backdrop.PixelSource {
                override fun draw(canvas: RecordingCanvas, left: Int, top: Int, width: Int, height: Int,
                    source: BackdropCaptureSource): Boolean {
                    // The host window remains the fallback, including portions outside the video.
                    val windowDrawn = pixels.draw(canvas, left, top, width, height, source)
                    return video.draw(canvas, left, top, width, height, source) || windowDrawn
                }

                override fun requestFrame() = pixels.requestFrame()
            }
            private var standard: LiquidGlassInstaller.StandardTabBinding? = null
            private var standardAction: PublishGlassButton? = null
            private var glassNav: GlasmioPanel? = null
            private var glassAction: GlasmioPanel? = null
            private var copies = emptyList<Copy>()
            private var tabItems = emptyList<GlasmioTabItem<View>>()
            private val catalog = RuntimeTabCatalog.reportCells(root.context, KEY, dock.slots.map(Slot::view))
            private var catalogAt = uptime + 3000L
            private var installed = false
            private var failure: Throwable? = null
            private var selected: Slot? = null
            private var actionColor: Int? = null
            private var suspended = false
            private var everTookOver = false
            private var readyLostAt: Long? = null
            private var restartDeadline = false

            private fun interactive() = takeover && !suspended && resumed && invalidSince == null &&
                coveredPage == null && readyLostAt == null && root.hasWindowFocus()

            fun canRetainHandoff() = takeover && dock.wrapper.isAttachedToWindow &&
                dock.wrapper.visibility == View.INVISIBLE && (dock.wrapper.parent as? View)?.isShown == true

            fun matches(): Boolean = dock.wrapper.isAttachedToWindow && dock.wrapper.alpha > 0f &&
                (dock.wrapper.visibility == View.VISIBLE || takeover && dock.wrapper.visibility == View.INVISIBLE) &&
                (dock.wrapper.parent as? View)?.isShown == true && dock.row.visibility == View.VISIBLE &&
                dock.slots.all { it.view.parent === dock.row && it.view.visibility == View.VISIBLE } &&
                dock.action.parent === dock.row && dock.action.visibility == View.VISIBLE

            private fun activeSlot(): Slot? {
                val marked = dock.slots.singleOrNull { it.view.isSelected || it.title.isSelected || it.view.isActivated }
                if (marked != null) return marked
                val groups = dock.slots.groupBy { it.title.currentTextColor }
                if (groups.size == 2) groups.values.singleOrNull { it.size == 1 }?.single()?.let { return it }
                return selected
            }

            fun onHomeTab() = activeSlot()?.let { it === dock.slots.first() } ?: true

            fun update(bounds: Geometry, night: Boolean, onFeed: Boolean, surface: SurfaceView?, uptime: Long) {
                failure?.let { throw IllegalStateException("Glasmio render failed", it) }
                if (restartDeadline) {
                    readyBy = uptime + DRAW_TIMEOUT_MS
                    restartDeadline = false
                }
                if (mount.alpha == 0f) mount.alpha = .01f
                if (overlay.sync()) pixels.reset()
                if (!installed) {
                    if (mount.parent == null) overlay.content.addView(mount, FrameLayout.LayoutParams(-1, -1))
                    if (!mount.isAttachedToWindow) {
                        check(uptime < readyBy) { "Dual glass window did not attach" }
                        return
                    }
                    install(night)
                    installed = true
                }
                if (uptime >= catalogAt) {
                    RuntimeTabCatalog.publish(root.context, catalog)
                    catalogAt = uptime + 3000L
                }
                val picked = activeSlot() ?: dock.slots.first()
                if (picked != selected) { selected = picked; pixels.reset() }
                updateTabs(picked, night)
                val nav = bounds.nav
                val action = bounds.action
                standard?.layout(nav.left, nav.top, nav.width(), nav.height(), night)
                standardAction?.let { button ->
                    button.host().syncExternalTheme(night)
                    val color = GlassConfig.selectedIconColor(ink(night))
                    if (actionColor != color) { button.icon().setColorFilter(color); actionColor = color }
                    place(button.host(), action, button.host().shadowPad())
                }
                glassNav?.let { panel ->
                    val outset = PublishGlassButton.dragOutset(root.context, minOf(nav.width(), nav.height()))
                    panel.updateNavigationGeometry(nav.height(), outset)
                    panel.update(tabItems, picked.view, night, ink(night), null)
                    place(panel, nav, outset)
                }
                glassAction?.let { panel ->
                    val outset = PublishGlassButton.dragOutset(root.context, action.width())
                    panel.updateActionOutset(outset)
                    panel.updateButton(night)
                    place(panel, action, outset)
                }
                check(standard?.isFailed() != true)
                val focused = root.hasWindowFocus()
                pixels.setActive(focused)
                val sampleVideo = focused && onFeed && picked === dock.slots.first()
                video.update(sampleVideo, surface, null)
                pixels.onHostFrame()
                val drawn = if (extreme) glassNav?.hasDrawnNavigation == true && glassAction?.hasDrawnAction == true
                    else standard?.hasDrawn() == true && standardAction?.panel()?.hasDrawnGlass() == true &&
                        (takeover || copies.isNotEmpty() && copies.all { it.text.width > 0 && it.text.layout != null })
                val ready = drawn && overlay.coversHostBounds(nav) && overlay.coversHostBounds(action)
                if (ready) {
                    readyLostAt = null
                    val restored = takeover && dock.wrapper.visibility == View.VISIBLE
                    if (!takeover || restored) {
                        dock.wrapper.visibility = View.INVISIBLE
                        check(dock.wrapper.visibility == View.INVISIBLE) { "native dock hide failed" }
                        val event = when {
                            restored -> "restored by host; hidden again"
                            everTookOver -> "handoff resumed"
                            else -> "initial hide confirmed"
                        }
                        LiquidGlassModule.log(Log.INFO, "Douyin dock $event; extreme=$extreme")
                    }
                    everTookOver = true
                    suspended = false
                    takeover = true
                    mount.alpha = 1f
                    mount.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                } else if (takeover) {
                    val since = readyLostAt ?: uptime.also { readyLostAt = it }
                    if (!canRetainHandoff() || uptime - since >= LAYOUT_GRACE_MS) {
                        suspendHandoff("glass draw or alignment unavailable")
                    }
                } else if (uptime >= readyBy) error("Dual glass first draw or alignment timed out")
            }

            private fun install(night: Boolean) {
                Backdrop.setReadOnlyPixelSource(root, backdrop)
                val click = Runnable { if (interactive()) dock.action.performClick() }
                val long = View.OnLongClickListener { interactive() && dock.action.performLongClick() }
                if (extreme) {
                    val fail: (Throwable) -> Unit = { failure = it; root.postInvalidateOnAnimation() }
                    glassNav = GlasmioPanel(root.context, root, night, {
                        if (interactive() && it.isEnabled) it.performClick()
                    }, fail, navigationTextOnly = true, captureSource = BackdropCaptureSource.GLASMIO_TAB)
                    glassAction = GlasmioPanel(root.context, root, night, {}, fail, onAdd = click,
                        actionLabel = "发布", captureSource = BackdropCaptureSource.GLASMIO_PLUS).apply {
                        updateActionLongClick(Runnable { long.onLongClick(this) })
                    }
                } else {
                    standard = checkNotNull(LiquidGlassInstaller.installStandardTabs(mount, row, root))
                    standardAction = checkNotNull(PublishGlassButton.createStandard(root.context, root, night,
                        ink(night), null, "发布", { click.run() }, long))
                    check(standardAction?.panel()?.isRenderingSupported == true)
                }
            }

            private fun updateTabs(picked: Slot, night: Boolean) {
                check(catalog.keys.size == dock.slots.size)
                val custom = GlassConfig.matchesTabCatalog(catalog.keys)
                val keys = if (custom) TabCatalogRules.candidateOrder(catalog.keys, GlassConfig.tabOrder.toList()) else catalog.keys
                val next = keys.mapNotNull { key ->
                    val index = catalog.keys.indexOf(key)
                    val slot = dock.slots[index]
                    if (custom && !catalog.locked[index] && key in GlassConfig.tabHidden && slot !== picked) null
                    else slot to (if (custom) GlassConfig.tabLabel(key, catalog.labels[index]) else catalog.labels[index])
                }
                if (extreme) {
                    if (tabItems.size != next.size || tabItems.indices.any {
                            tabItems[it].key !== next[it].first.view || tabItems[it].label != next[it].second
                        }) {
                        tabItems = next.map { (slot, label) -> GlasmioTabItem(slot.view, label, SfSymbol.House, label) }
                    }
                    return
                }
                if (copies.map { it.slot to it.label } != next) {
                    row.removeAllViews()
                    copies = next.map { (slot, label) ->
                        val text = TextView(root.context).apply {
                            this.text = label
                            contentDescription = label
                            gravity = Gravity.CENTER
                            setSingleLine(true)
                            includeFontPadding = false
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setOnClickListener {
                                if (interactive() && slot.view.isEnabled && slot.view.performClick()) {
                                    standard?.awaitNativeSelection(this)
                                }
                            }
                        }
                        row.addView(text, LinearLayout.LayoutParams(0, -1, 1f))
                        Copy(slot, label, text)
                    }
                    standard?.onTabsChanged()
                }
                for (copy in copies) {
                    val text = copy.text
                    val isSelected = copy.slot === picked
                    text.isSelected = isSelected
                    text.isEnabled = copy.slot.view.isEnabled
                    val nativeColor = copy.slot.title.currentTextColor
                    val color = if (isSelected) GlassConfig.selectedIconColor(ink(night))
                    else if (Color.alpha(nativeColor) != 0) nativeColor else ink(night)
                    if (text.currentTextColor != color) text.setTextColor(color)
                    val size = copy.slot.title.textSize * GlassConfig.tabItemSizes.textOnlyScale()
                    if (size > 0f && text.textSize != size) {
                        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
                    }
                    if (text.typeface !== copy.slot.title.typeface) text.typeface = copy.slot.title.typeface
                }
            }

            private fun ink(night: Boolean) = if (night) Color.WHITE else 0xff161823.toInt()

            private fun place(view: View, bounds: Rect, pad: Int) {
                val existing = view.layoutParams as? FrameLayout.LayoutParams
                val width = bounds.width() + pad * 2
                val height = bounds.height() + pad * 2
                val left = bounds.left - pad
                val top = bounds.top - pad
                if (existing?.width == width && existing.height == height &&
                    existing.leftMargin == left && existing.topMargin == top) return
                val layout = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = left
                    topMargin = top
                }
                if (view.parent == null) mount.addView(view, layout) else view.layoutParams = layout
            }

            private fun refreshBackdrop() {
                standard?.refreshBackdrop()
                standardAction?.panel()?.invalidate()
                glassNav?.refreshBackdrop()
                glassAction?.refreshBackdrop()
            }

            fun refreshConfig() { standard?.refresh(); mount.postInvalidateOnAnimation() }

            fun pauseSampling() {
                pixels.setActive(false)
                video.update(false, null, null)
                restartDeadline = true
                readyLostAt = null
            }

            fun conceal() {
                if (mount.alpha != 0f) {
                    mount.alpha = 0f
                    mount.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    pauseSampling()
                }
                // Keep the confirmed handoff, so the native bar cannot flash above a covering page.
                if (takeover && dock.wrapper.visibility == View.VISIBLE && matches()) {
                    dock.wrapper.visibility = View.INVISIBLE
                }
            }

            fun suspendHandoff(reason: String) {
                if (suspended && mount.alpha == 0f) return
                if (!suspended) LiquidGlassModule.log(Log.INFO, "Douyin glass suspended: $reason; takeover=$takeover")
                suspended = true
                pauseSampling()
                restoreNativeDock()
            }

            private fun restoreNativeDock() {
                if (takeover && dock.wrapper.visibility == View.INVISIBLE) dock.wrapper.visibility = View.VISIBLE
                takeover = false
                mount.alpha = 0f
                mount.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }

            fun close() {
                restoreNativeDock()
                Backdrop.setReadOnlyPixelSource(root, null)
                pixels.close()
                video.close()
                try { standard?.close() } finally { overlay.close() }
            }
        }
    }
}
