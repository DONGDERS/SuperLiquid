package io.github.liuran001.mmliquidglass

import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.ceil

internal class YoutubeShortsLayout(private val root: ViewGroup, private val trace: (String) -> Unit) {
    private fun id(name: String) = root.resources.getIdentifier(name, "id", HostApp.YOUTUBE.pkg)
    private val browseId = id("browse_fragment_layout_coordinator_layout")
    private val footerId = id("reel_player_footer_container")
    private val timeBarId = id("reel_time_bar")
    private var reclaimed: View? = null
    private var nativeMargin = 0
    private var reclaimedPixels = 0
    private val footers = mutableMapOf<View, FooterLift>()
    private val hidden = mutableSetOf<View>()
    private var lastLayout: String? = null
    private var lastUnmatched: String? = null

    fun sync(page: ViewGroup, shorts: View?, nativeBar: View, glassTop: Float?) {
        if (shorts == null || glassTop == null) { restore(); return }
        var browse: View? = shorts
        while (browse != null && browse !== page && browse.id != browseId) browse = browse.parent as? View
        val viewport = browse?.takeIf { it !== page && it.id == browseId && it.parent === page }
        reclaim(viewport, nativeBar)
        val safeTop = glassTop - LiquidGlassInstaller.standardTabSideInset(root.resources.displayMetrics.density)
        val bottom = BottomClearance.edge(shorts, shorts.height)
        val current = mutableSetOf<View>()
        fun visit(view: View) {
            if (footerId != 0 && view.id == footerId) {
                current.add(view)
                footers.getOrPut(view) { FooterLift(view) }.sync(bottom, safeTop)
            } else if (view is ViewGroup) {
                for (index in 0 until view.childCount) visit(view.getChildAt(index))
            }
        }
        visit(shorts)
        footers.keys.filter { it !in current }.forEach { footers.remove(it)?.restore() }
        val timeBar = if (timeBarId == 0) null else root.findViewById<View>(timeBarId)
        hidden.filter { it !== timeBar }.forEach(::restoreHidden)
        if (timeBar?.visibility == View.VISIBLE) {
            val restored = !hidden.add(timeBar)
            timeBar.visibility = View.INVISIBLE
            trace("time_bar_hidden restored=" + restored)
        }
        val state = "viewportBottom=" + bottom + " glassTop=" + glassTop + " safeTop=" + safeTop +
            " reclaimed=" + reclaimedPixels + " footers=" + footers.values.map { it.lift }
        if (lastLayout != state) {
            lastLayout = state
            trace("controls_clearance " + state)
        }
    }

    private fun reclaim(view: View?, nativeBar: View) {
        if (reclaimed !== view) { restoreMargin(); reclaimed = view }
        if (view == null) return
        val parent = view.parent as? ViewGroup ?: return
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (params.height != ViewGroup.LayoutParams.MATCH_PARENT) return
        val expected = nativeMargin - reclaimedPixels
        if (reclaimedPixels > 0 && params.bottomMargin != expected) {
            nativeMargin = params.bottomMargin
            trace("native_space_restored margin=" + nativeMargin + " reclaimed=" + reclaimedPixels)
        }
        val gap = parent.height - parent.paddingBottom - view.bottom
        val barHeight = BottomClearance.edge(nativeBar, nativeBar.height) - BottomClearance.edge(nativeBar, 0)
        val parentScale = BottomClearance.scaleY(parent)
        if (reclaimedPixels == 0 && gap > 0 && parentScale > 0f &&
            abs(gap * parentScale - barHeight) <= 1f && params.bottomMargin >= gap) {
            nativeMargin = params.bottomMargin
            reclaimedPixels = gap
        }
        if (reclaimedPixels > 0 && nativeMargin >= reclaimedPixels) {
            val next = nativeMargin - reclaimedPixels
            if (params.bottomMargin != next) {
                trace("native_space_reclaim gap=" + gap + " margin=" + params.bottomMargin + "->" + next +
                    " height=" + view.height + " parentHeight=" + parent.height)
                params.bottomMargin = next
                view.layoutParams = params
            }
        }
        val state = "margin=" + params.bottomMargin + " height=" + params.height + " gap=" + gap +
            " nativeHeight=" + barHeight
        if (reclaimedPixels == 0 && lastUnmatched != state) {
            lastUnmatched = state
            trace("native_space_unmatched " + state)
        }
    }

    private fun restoreMargin() {
        val view = reclaimed
        val params = view?.layoutParams as? ViewGroup.MarginLayoutParams
        if (reclaimedPixels > 0 && view != null && params?.bottomMargin == nativeMargin - reclaimedPixels) {
            params.bottomMargin = nativeMargin
            view.layoutParams = params
            trace("native_space_restore margin=" + nativeMargin)
        }
        reclaimed = null
        nativeMargin = 0
        reclaimedPixels = 0
        lastUnmatched = null
    }

    private fun restoreHidden(view: View) {
        if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        hidden.remove(view)
    }

    fun restore() {
        restoreMargin()
        footers.values.forEach(FooterLift::restore)
        footers.clear()
        hidden.toList().forEach(::restoreHidden)
        lastLayout = null
    }

    private class FooterLift(private val view: View) {
        private var nativeY = view.translationY
        var lift = 0f
            private set

        fun sync(viewportBottom: Float, glassTop: Float) {
            if (view.translationY != nativeY - lift) { nativeY = view.translationY; lift = 0f }
            val parent = view.parent as? View ?: return
            lift = ceil(BottomClearance.lift(viewportBottom, glassTop, BottomClearance.scaleY(parent), 0f))
            val next = nativeY - lift
            if (view.translationY != next) view.translationY = next
        }

        fun restore() {
            if (view.translationY == nativeY - lift) view.translationY = nativeY
            lift = 0f
        }
    }
}
