package io.github.liuran001.mmliquidglass

import android.view.View
import android.view.ViewGroup
import android.view.SurfaceView
import android.view.TextureView
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal class YoutubeShortsLayout(private val root: ViewGroup, private val trace: (String) -> Unit) {
    private fun id(name: String) = root.resources.getIdentifier(name, "id", HostApp.YOUTUBE.pkg)
    private val browseId = id("browse_fragment_layout_coordinator_layout")
    private val playerId = id("reel_watch_player")
    private val footerId = id("reel_player_footer_container")
    private val delegatedId = id("reel_player_delegated_overlay")
    private val timeBarId = id("reel_time_bar")
    private val dividerId = id("navigation_bar_divider_frame")
    private var reclaimed: View? = null
    private var spaceParent: ViewGroup? = null
    private var nativeMargin = 0
    private var nativeHeight = 0
    private var nativePadding = 0
    private var appliedSize: YoutubeBottomSpace? = null
    private var reclaimedPixels = 0
    private var innerPadding: Pair<FrameLayout, Int>? = null
    private val footers = mutableMapOf<View, ControlLift>()
    private val adOverlays = mutableMapOf<FrameLayout, OverlayInset>()
    private var progress: ViewGroup? = null
    private var progressLift: ControlLift? = null
    private var lastLayout: String? = null
    private var lastSpaceState: String? = null
    private var divider: View? = null
    private var dividerDrawingDisabled = false

    fun sync(page: ViewGroup, shorts: View?, nativeBar: View, glassTop: Float?) {
        if (shorts == null || glassTop == null) { restore(); return }
        var browse: View? = shorts
        while (browse != null && browse !== page && browse.id != browseId) browse = browse.parent as? View
        val viewport = browse?.takeIf { it !== page && it.id == browseId && it.parent === page }
        reclaim(viewport, nativeBar)
        reclaimInnerPadding(shorts as? FrameLayout, viewport, nativeBar)
        hideDivider()
        val gap = LiquidGlassInstaller.standardTabSideInset(root.resources.displayMetrics.density)
        val safeTop = glassTop - gap
        val timeBar = if (timeBarId == 0) null else root.findViewById<ViewGroup>(timeBarId)
        if (progress !== timeBar) {
            progressLift?.restore()
            progress = timeBar
            progressLift = timeBar?.let(::ControlLift)
        }
        val track = timeBar?.takeIf { it.isShown }?.let { wrapper ->
            (0 until wrapper.childCount).map(wrapper::getChildAt).singleOrNull {
                it.visibility == View.VISIBLE && it.width > 0 && it.height > 0 && it.isClickable
            }
        }
        var footerTop = safeTop
        if (track != null) {
            progressLift?.syncBottom(track, safeTop)
            footerTop = minOf(safeTop, BottomClearance.edge(track, 0) - gap)
        } else {
            progressLift?.restore()
        }
        val bottom = BottomClearance.edge(shorts, shorts.height)
        val current = mutableSetOf<View>()
        val currentAds = mutableSetOf<FrameLayout>()
        fun visit(view: View) {
            if (footerId != 0 && view.id == footerId) {
                current.add(view)
                footers.getOrPut(view) { ControlLift(view) }.syncBottom(view, footerTop)
            } else if (delegatedId != 0 && view.id == delegatedId && view is FrameLayout) {
                if (view.isShown && view.width > 0 && view.height > 0 && !containsVideo(view)) {
                    currentAds.add(view)
                    adOverlays.getOrPut(view) { OverlayInset(view) }.sync(footerTop)
                }
            } else if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
        }
        visit(shorts)
        footers.keys.filter { it !in current }.forEach { footers.remove(it)?.restore() }
        adOverlays.keys.filter { it !in currentAds }.forEach { adOverlays.remove(it)?.restore() }
        val state = "viewportBottom=" + bottom + " glassTop=" + glassTop + " safeTop=" + safeTop +
            " footerTop=" + footerTop + " progressLift=" + progressLift?.lift +
            " progressBottom=" + track?.let { BottomClearance.edge(it, it.height) } +
            " reclaimed=" + (reclaimedPixels + (innerPadding?.second ?: 0)) + " footers=" + footers.values.map { it.lift } +
            " adInsets=" + adOverlays.values.map { it.inset }
        if (lastLayout != state) {
            lastLayout = state
            trace("controls_clearance " + state)
        }
    }

    private fun containsVideo(view: View): Boolean {
        if (view is SurfaceView || view is TextureView) return true
        return view is ViewGroup && (0 until view.childCount).any { containsVideo(view.getChildAt(it)) }
    }

    private fun reclaimInnerPadding(shorts: FrameLayout?, viewport: View?, nativeBar: View) {
        if (innerPadding?.first !== shorts) restoreInnerPadding()
        if (shorts == null || viewport == null || reclaimedPixels != 0 || playerId == 0 ||
            nativeBar.visibility != View.INVISIBLE) {
            restoreInnerPadding()
            return
        }
        val player = (0 until shorts.childCount).map(shorts::getChildAt).singleOrNull {
            it.id == playerId && it.isShown && it.width == shorts.width && it.height > 0
        }
        val params = player?.layoutParams as? FrameLayout.LayoutParams
        val scale = BottomClearance.scaleY(shorts)
        val bottom = BottomClearance.edge(shorts, shorts.height)
        val barBottom = BottomClearance.edge(nativeBar, nativeBar.height)
        if (player == null || params == null || !scale.isFinite() || scale <= 0f ||
            abs(bottom - barBottom) > 1f || abs(BottomClearance.edge(viewport, viewport.height) - bottom) > 1f) {
            restoreInnerPadding()
            return
        }
        val barHeight = barBottom - BottomClearance.edge(nativeBar, 0)
        val reserve = (barHeight / scale).roundToInt()
        val padding = shorts.paddingBottom
        val original = if (padding == 0) innerPadding?.second ?: 0 else padding
        val next = YoutubeBottomSpace.reclaim(params.height, params.bottomMargin, original,
            shorts.height - player.top, reserve)
        if (original <= 0 || next == null || next.parentPadding() != 0 ||
            next.height() != params.height || next.bottomMargin() != params.bottomMargin) {
            restoreInnerPadding()
            return
        }
        if (padding == 0) return
        val playerGap = bottom - BottomClearance.edge(player, player.height)
        if (abs(playerGap - barHeight) > 1f) return
        val restored = innerPadding != null
        shorts.setPadding(shorts.paddingLeft, shorts.paddingTop, shorts.paddingRight, next.parentPadding())
        innerPadding = shorts to original
        trace("native_space_inner_reclaim restored=$restored padding=$padding->0 playerGap=$playerGap dockHeight=$barHeight")
    }

    private fun restoreInnerPadding() {
        innerPadding?.let { (view, padding) ->
            if (view.paddingBottom == 0) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, padding)
                trace("native_space_inner_restore padding=$padding")
            }
        }
        innerPadding = null
    }

    private fun reclaim(view: View?, nativeBar: View) {
        if (reclaimed !== view || spaceParent !== view?.parent) {
            restoreSize()
            reclaimed = view
            spaceParent = view?.parent as? ViewGroup
        }
        if (view == null) return
        val parent = view.parent as? ViewGroup ?: return
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val previous = appliedSize
        if (previous == null || params.bottomMargin != previous.bottomMargin()) nativeMargin = params.bottomMargin
        if (previous == null || params.height != previous.height()) nativeHeight = params.height
        if (previous == null || parent.paddingBottom != previous.parentPadding()) nativePadding = parent.paddingBottom
        val gap = parent.height - view.bottom
        val barHeight = BottomClearance.edge(nativeBar, nativeBar.height) - BottomClearance.edge(nativeBar, 0)
        val parentScale = BottomClearance.scaleY(parent)
        if (parentScale <= 0f) return
        val reserve = (barHeight / parentScale).roundToInt()
        val available = parent.height - view.top
        val next = YoutubeBottomSpace.reclaim(nativeHeight, nativeMargin, nativePadding, available, reserve)
        if (next != null && (previous != null || abs(gap * parentScale - barHeight) <= 1f)) {
            if (params.height != next.height() || params.bottomMargin != next.bottomMargin() ||
                parent.paddingBottom != next.parentPadding()) {
                trace("native_space_reclaim restored=" + (previous != null) + " gap=" + gap +
                    " height=" + params.height + "->" + next.height() +
                    " margin=" + params.bottomMargin + "->" + next.bottomMargin() +
                    " parentPadding=" + parent.paddingBottom + "->" + next.parentPadding() +
                    " parentHeight=" + parent.height)
                if (params.height != next.height() || params.bottomMargin != next.bottomMargin()) {
                    params.height = next.height()
                    params.bottomMargin = next.bottomMargin()
                    view.layoutParams = params
                }
                if (parent.paddingBottom != next.parentPadding()) {
                    parent.setPadding(parent.paddingLeft, parent.paddingTop, parent.paddingRight, next.parentPadding())
                }
            }
            appliedSize = next
            reclaimedPixels = reserve
        } else if (previous != null) {
            restoreSize()
            reclaimed = view
            spaceParent = parent
        }
        val state = "margin=" + params.bottomMargin + " height=" + params.height + " gap=" + gap +
            " parentPadding=" + parent.paddingBottom + " measuredHeight=" + view.measuredHeight +
            " viewportBottom=" + BottomClearance.edge(view, view.height) +
            " parentBottom=" + BottomClearance.edge(parent, parent.height) +
            " dockHeight=" + barHeight
        if (lastSpaceState != state) {
            lastSpaceState = state
            trace((if (reclaimedPixels == 0) "native_space_unmatched " else "native_space_applied ") + state)
        }
    }

    private fun restoreSize() {
        val view = reclaimed
        val params = view?.layoutParams as? ViewGroup.MarginLayoutParams
        val parent = spaceParent
        val previous = appliedSize
        if (view != null && params != null && previous != null) {
            var changed = false
            if (params.height == previous.height() && params.height != nativeHeight) {
                params.height = nativeHeight
                changed = true
            }
            if (params.bottomMargin == previous.bottomMargin() && params.bottomMargin != nativeMargin) {
                params.bottomMargin = nativeMargin
                changed = true
            }
            if (changed) {
                view.layoutParams = params
                trace("native_space_restore height=" + params.height + " margin=" + params.bottomMargin)
            }
        }
        if (parent != null && previous != null && parent.paddingBottom == previous.parentPadding() &&
            parent.paddingBottom != nativePadding) {
            parent.setPadding(parent.paddingLeft, parent.paddingTop, parent.paddingRight, nativePadding)
            trace("native_space_restore parentPadding=" + nativePadding)
        }
        reclaimed = null
        spaceParent = null
        nativeMargin = 0
        nativeHeight = 0
        nativePadding = 0
        appliedSize = null
        reclaimedPixels = 0
        lastSpaceState = null
    }

    private fun hideDivider() {
        val current = if (dividerId == 0) null else root.findViewById<View>(dividerId)?.takeIf {
            it.javaClass.name == "com.google.android.apps.youtube.app.common.ui.navigationbar.NavigationBarDividerLayout"
        }
        if (divider !== current) {
            restoreDivider()
            divider = current
        }
        if (current != null && !current.willNotDraw()) {
            trace("divider_drawing_hidden restored=" + dividerDrawingDisabled)
            current.setWillNotDraw(true)
            current.invalidate()
            dividerDrawingDisabled = true
        }
    }

    private fun restoreDivider() {
        divider?.takeIf { dividerDrawingDisabled && it.willNotDraw() }?.let {
            it.setWillNotDraw(false)
            it.invalidate()
        }
        divider = null
        dividerDrawingDisabled = false
    }

    fun restore() {
        restoreInnerPadding()
        restoreSize()
        restoreDivider()
        footers.values.forEach(ControlLift::restore)
        footers.clear()
        adOverlays.values.forEach(OverlayInset::restore)
        adOverlays.clear()
        progressLift?.restore()
        progressLift = null
        progress = null
        lastLayout = null
    }

    private inner class OverlayInset(private val view: FrameLayout) {
        private var nativePadding = view.paddingBottom
        private var appliedPadding = nativePadding
        var inset = 0
            private set

        fun sync(safeTop: Float) {
            val restored = view.paddingBottom != appliedPadding
            if (restored) nativePadding = view.paddingBottom
            val scale = BottomClearance.scaleY(view)
            if (!scale.isFinite() || scale <= 0f) return
            val naturalBottom = BottomClearance.edge(view, view.height) - nativePadding * scale
            inset = ceil(BottomClearance.lift(naturalBottom, safeTop, scale, 0f)).toInt()
            val next = nativePadding + inset
            if (view.paddingBottom != next) {
                trace("ad_overlay_inset restored=" + restored + " nativePadding=" + nativePadding +
                    " appliedPadding=" + next + " bottom=" + naturalBottom + " safeTop=" + safeTop)
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, next)
            }
            appliedPadding = next
        }

        fun restore() {
            if (view.paddingBottom == appliedPadding && view.paddingBottom != nativePadding) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, nativePadding)
                trace("ad_overlay_restore nativePadding=" + nativePadding)
            }
            inset = 0
        }
    }

    private class ControlLift(private val view: View) {
        private var nativeY = view.translationY
        var lift = 0f
            private set

        private fun liftInWindow(): Float = if (view.translationY == nativeY - lift)
            lift * ((view.parent as? View)?.let(BottomClearance::scaleY) ?: 1f) else 0f

        fun syncBottom(anchor: View, safeTop: Float) {
            val naturalBottom = BottomClearance.edge(anchor, anchor.height) + liftInWindow()
            if (view.translationY != nativeY - lift) { nativeY = view.translationY; lift = 0f }
            val parent = view.parent as? View ?: return
            lift = ceil(BottomClearance.lift(naturalBottom, safeTop, BottomClearance.scaleY(parent), 0f))
            val next = nativeY - lift
            if (view.translationY != next) view.translationY = next
        }

        fun restore() {
            if (view.translationY == nativeY - lift) view.translationY = nativeY
            lift = 0f
        }
    }
}
