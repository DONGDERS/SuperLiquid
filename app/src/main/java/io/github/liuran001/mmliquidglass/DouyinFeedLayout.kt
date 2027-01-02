package io.github.liuran001.mmliquidglass

import android.graphics.Point
import android.graphics.Rect
import android.util.Log
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import kotlin.math.abs
import kotlin.math.ceil

internal class DouyinFeedLayout(private val root: ViewGroup) {
    private fun id(name: String) = root.resources.getIdentifier(name, "id", HostApp.DOUYIN.pkg)
    private val spacerId = id("bottom_space")
    private val pagerId = id("viewpager")
    private val commentId = id("comment_layout")
    private val visible = Rect()
    private var nextProbe = 0L
    private var feed: Feed? = null
    private var extension: Extension? = null
    private var rejected: ViewGroup? = null
    private var rejectedControls: RejectedControls? = null
    private var controlsPadding: ControlsPadding? = null
    private var controlsProbe: ControlsProbe? = null
    private var progressOffset: ProgressOffset? = null
    private var progressProbe: ProgressProbe? = null
    private var progressTrace: String? = null
    private var rejectedProgress: ViewGroup? = null
    private var surfacePagerChildren = emptyList<View>()
    private var surfaceProbeAt = 0L
    private var videoSurfaces = emptyList<SurfaceView>()
    private val surfaceVisible = Rect()
    private val hostOrigin = Point()
    private val pagerVisible = Rect()
    private val cardVisible = Rect()
    private val navInRoot = Rect()
    private val actionInRoot = Rect()
    private var selectedSurface: SurfaceView? = null
    private var surfaceTrace: String? = null

    private enum class Viewport { RESERVED, FULL }
    private data class Feed(val pager: ViewGroup, val spacer: View, val parent: RelativeLayout)
    private data class Controls(val parent: RelativeLayout, val actions: View, val bottomStack: View)
    private data class ControlsProbe(val card: ViewGroup, val controls: Controls?, val nextProbe: Long)
    private data class ProgressTarget(val host: ViewGroup, val container: ViewGroup, val track: View)
    private data class ProgressProbe(val card: ViewGroup, val target: ProgressTarget?, val nextProbe: Long)
    private data class ProgressOffset(val container: ViewGroup, val track: View, val stack: View,
        val nativeTrackBottom: Int, val nativeTrackHeight: Int, val written: Float)
    private data class RejectedControls(val control: Controls, val padding: Int)
    private data class ControlsPadding(val control: Controls, val original: Int, val written: Int,
        val nativeStackGap: Float, val nativeActionSpacing: Float, val deadline: Long,
        val verified: Boolean = false)
    private data class Extension(val feed: Feed, val original: RelativeLayout.LayoutParams,
        val written: RelativeLayout.LayoutParams, val spacerVisibility: Int, val height: Int, val deadline: Long,
        val card: ViewGroup?, val surface: View?, val verified: Boolean = false)

    fun isActive(dock: View, home: Boolean, uptime: Long): Boolean {
        if (!home) { restore(); return false }
        val current = feed
        if (current != null && current.pager.parent === current.parent && current.spacer.parent === current.parent &&
            current.pager.isShown && current.pager.getGlobalVisibleRect(visible) && visible.width() >= root.width * .8f) return true
        if (current != null) restore()
        if (uptime < nextProbe || spacerId == 0 || pagerId == 0) return false
        nextProbe = uptime + 350L
        val chrome = dock.parent as? ViewGroup ?: return false
        var scope: ViewGroup? = chrome
        while (scope != null) {
            val candidates = mutableListOf<Feed>()
            scope.walk { spacer ->
                if (spacer.id != spacerId || spacer.visibility != View.VISIBLE || spacer.height <= 0) return@walk
                val parent = spacer.parent as? RelativeLayout ?: return@walk
                val pager = parent.children().filterIsInstance<ViewGroup>().singleOrNull {
                    it.id == pagerId && it.isShown && it.width == parent.width
                } ?: return@walk
                val viewport = viewportKind(pager, spacer, parent) ?: return@walk
                if (spacer.width != parent.width ||
                    abs(BottomClearance.edge(parent, parent.height) - BottomClearance.edge(root, root.height)) > 2f ||
                    !pager.getGlobalVisibleRect(visible) || visible.width() < root.width * .8f) return@walk
                if (pager.children().none { card ->
                        card.isShown && card.getGlobalVisibleRect(visible) &&
                            (card.hasMedia() || viewport == Viewport.FULL && card.hasVideoContainer())
                    }) return@walk
                candidates += Feed(pager, spacer, parent)
            }
            if (candidates.size > 1) return false
            candidates.singleOrNull()?.let {
                feed = it
                LiquidGlassModule.log(Log.INFO, "Douyin feed bound: pagerBottom=${it.pager.bottom} " +
                    "spacer=${it.spacer.top}..${it.spacer.bottom} parentHeight=${it.parent.height}")
                return true
            }
            scope = scope.parent as? ViewGroup
        }
        return false
    }

    // Scope discovery to the bound feed, but recalculate coverage even when a swipe is held still.
    fun videoSurface(nav: Rect, action: Rect, uptime: Long): SurfaceView? {
        val pager = feed?.pager ?: return null
        // All visible rectangles are already in Android's root-view coordinates. A view's own
        // globalOffset includes its scroll (notably the feed pager), so never add a per-view offset.
        if (!pager.getGlobalVisibleRect(pagerVisible)) return skipVideoSurface("pager not visible")
        // The glass rects are local to our non-scrolling host root; map both with the same origin.
        if (root.scrollX != 0 || root.scrollY != 0 || !root.getGlobalVisibleRect(visible, hostOrigin)) {
            return skipVideoSurface("glass origin unavailable")
        }
        val pagesChanged = pager.childCount != surfacePagerChildren.size ||
            surfacePagerChildren.indices.any { pager.getChildAt(it) !== surfacePagerChildren[it] }
        if (pagesChanged || uptime >= surfaceProbeAt) {
            surfacePagerChildren = pager.children()
            surfaceProbeAt = uptime + 350L
            val found = mutableListOf<SurfaceView>()
            pager.walk { if (it is SurfaceView) found += it }
            videoSurfaces = found
        }
        navInRoot.set(nav)
        navInRoot.offset(hostOrigin.x, hostOrigin.y)
        actionInRoot.set(action)
        actionInRoot.offset(hostOrigin.x, hostOrigin.y)

        var visibleWindows = 0
        var coveringWindows = 0
        var unavailableWindows = 0
        val coverage = videoSurfaces.mapNotNull { surface ->
            if (!surface.isAttachedToWindow || !surface.isShown || surface.width <= 0 || surface.height <= 0) {
                return@mapNotNull null
            }
            var card: View = surface
            while (card.parent !== pager) {
                if (card.alpha <= 0f) return@mapNotNull null
                card = card.parent as? View ?: return@mapNotNull null
            }
            if (card.alpha <= 0f || !card.getGlobalVisibleRect(cardVisible) ||
                !surface.getGlobalVisibleRect(surfaceVisible) || !surfaceVisible.intersect(cardVisible) ||
                !surfaceVisible.intersect(pagerVisible)) return@mapNotNull null
            visibleWindows++
            val navArea = overlapArea(surfaceVisible, navInRoot)
            val actionArea = overlapArea(surfaceVisible, actionInRoot)
            if (navArea + actionArea == 0L) return@mapNotNull null
            coveringWindows++
            if (!surface.holder.surface.isValid) {
                unavailableWindows++
                return@mapNotNull null
            }
            SurfaceCoverage(surface, navArea, actionArea)
        }
        val best = coverage.maxOfOrNull { it.area }
        val leaders = coverage.filter { it.area == best }
        // Prefer the current source on a coverage tie to avoid oscillating at a page boundary.
        val match = leaders.singleOrNull() ?: leaders.singleOrNull { it.surface === selectedSurface }
        val state = when {
            match != null -> "bound ${Integer.toHexString(System.identityHashCode(match.surface))} covering=${coverage.size}"
            coverage.isNotEmpty() -> "coverage tie=${leaders.size}"
            unavailableWindows > 0 -> "covering surfaces not ready"
            else -> "no coverage"
        }
        if (match == null) surfaceProbeAt = minOf(surfaceProbeAt, uptime + 100L)
        if (state != surfaceTrace) {
            surfaceTrace = state
            LiquidGlassModule.log(Log.INFO, "Douyin video surface $state: candidates=${videoSurfaces.size} " +
                "visible=$visibleWindows covering=$coveringWindows unavailable=$unavailableWindows " +
                "navPx2=${match?.navArea} actionPx2=${match?.actionArea} " +
                "pagerScrollY=${pager.scrollY} pager=$pagerVisible nav=$navInRoot action=$actionInRoot")
        }
        return match?.surface.also { selectedSurface = it }
    }

    private data class SurfaceCoverage(val surface: SurfaceView, val navArea: Long, val actionArea: Long) {
        val area get() = navArea + actionArea
    }

    private fun skipVideoSurface(reason: String): SurfaceView? {
        selectedSurface = null
        if (surfaceTrace != reason) {
            surfaceTrace = reason
            LiquidGlassModule.log(Log.INFO, "Douyin video surface skipped: $reason")
        }
        return null
    }

    private fun overlapArea(a: Rect, b: Rect): Long {
        val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
        val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return if (width > 0 && height > 0) width.toLong() * height else 0L
    }

    fun apply(glassTop: Float, customLift: Float, uptime: Long) {
        val current = feed ?: return
        if (!current.pager.isShown || current.pager.height <= 0) { restore(); return }
        extend(current, uptime)
        if (feed == null) return
        val pager = current.pager
        if (!pager.getGlobalVisibleRect(visible)) {
            restoreProgress()
            restoreControlsPadding()
            return
        }
        val viewportHeight = visible.height()
        val settled = pager.children().filterIsInstance<ViewGroup>().singleOrNull { card ->
            card.isShown && card.getGlobalVisibleRect(visible) && abs(visible.height() - viewportHeight) <= 2
        }
        if (settled == null) {
            restoreProgress()
            val previous = controlsProbe
            if (previous?.card?.let { it.parent === pager && it.isShown && it.getGlobalVisibleRect(visible) } != true) {
                restoreControlsPadding()
            }
            return
        }
        val cached = controlsProbe
        if (cached == null || cached.card !== settled || uptime >= cached.nextProbe ||
            cached.controls?.let { !belongsTo(it.parent, settled) || !belongsTo(it.actions, it.parent) ||
                it.bottomStack.parent !== it.parent } == true) {
            val found = findControls(settled)
            if (found == null && cached?.card !== settled) {
                LiquidGlassModule.log(Log.INFO, "Douyin controls padding skipped: native bottom chain unmatched")
            }
            controlsProbe = ControlsProbe(settled, found, uptime + 350L)
        }
        val controls = controlsProbe?.controls
        val stackReady = if (controls == null) {
            restoreControlsPadding()
            false
        } else {
            applyControlsPadding(controls, glassTop, customLift, uptime)
        }
        updateProgress(current, settled, controls?.bottomStack, stackReady, glassTop, uptime)
    }

    private fun applyControlsPadding(controls: Controls, glassTop: Float, customLift: Float, uptime: Long): Boolean {
        val parent = controls.parent
        var applied = controlsPadding
        if (applied != null && applied.control != controls) {
            restoreControlsPadding()
            applied = null
        }
        if (applied != null && parent.paddingBottom != applied.written) {
            rejectedControls = RejectedControls(controls, applied.written)
            LiquidGlassModule.log(Log.WARN, "Douyin controls padding overwritten by host: " +
                "written=${applied.written} actual=${parent.paddingBottom}")
            controlsPadding = null
            applied = null
        }
        val scale = BottomClearance.scaleY(parent)
        val bottom = BottomClearance.edge(parent, parent.height)
        if (!scale.isFinite() || scale <= 0f || !bottom.isFinite() || !glassTop.isFinite() ||
            !customLift.isFinite()) { restoreControlsPadding(); return false }
        val native = applied?.original ?: parent.paddingBottom
        val required = maxOf(native, ceil((bottom - glassTop + customLift.coerceAtLeast(0f)) / scale).toInt())
        val actionBottom = BottomClearance.edge(controls.actions, controls.actions.height)
        val stackBottom = BottomClearance.edge(controls.bottomStack, controls.bottomStack.height)
        val laidOut = !parent.isLayoutRequested && !controls.actions.isLayoutRequested &&
            !controls.bottomStack.isLayoutRequested
        val clearsGlass = actionBottom <= glassTop + 1f && stackBottom <= glassTop + 1f
        if (required <= native || required >= parent.height - parent.paddingTop) {
            restoreControlsPadding()
            return required <= native && applied == null && laidOut && clearsGlass
        }
        if (rejectedControls == RejectedControls(controls, required)) return false
        val stackGap = bottom - stackBottom
        val actionSpacing = stackBottom - actionBottom
        if (applied != null && applied.written == required) {
            val keepsSpacing = abs(actionSpacing - applied.nativeActionSpacing) <= 2f
            val reflowed = abs(stackGap - applied.nativeStackGap - (required - native) * scale) <= 2f
            if (!applied.verified && laidOut && reflowed && keepsSpacing && clearsGlass) {
                controlsPadding = applied.copy(verified = true)
                LiquidGlassModule.log(Log.INFO, "Douyin controls padding applied: native=$native bottom=$required " +
                    "actionsBottom=$actionBottom stackBottom=$stackBottom glassTop=$glassTop")
            } else if ((!applied.verified && uptime >= applied.deadline) ||
                (applied.verified && laidOut && !clearsGlass)) {
                restoreControlsPadding()
                rejectedControls = RejectedControls(controls, required)
                LiquidGlassModule.log(Log.WARN, "Douyin controls padding rejected: bottom=$required " +
                    "actionsBottom=$actionBottom stackBottom=$stackBottom glassTop=$glassTop " +
                    "reflowed=$reflowed keepsSpacing=$keepsSpacing")
            }
            return controlsPadding?.verified == true && laidOut && clearsGlass
        }
        // Keep the host's rules between the bottom stack and the right-side buttons intact.
        controlsPadding = ControlsPadding(controls, native, required, applied?.nativeStackGap ?: stackGap,
            applied?.nativeActionSpacing ?: actionSpacing, uptime + 700L)
        setBottomPadding(parent, required)
        return false
    }

    private fun findProgress(feed: Feed): ProgressTarget? {
        // The seek bar is a sibling of the feed branch, not a child of the video card.
        val candidates = ancestors(feed.parent, root).plus(sequenceOf(root)).filterIsInstance<ViewGroup>()
            .filter { it.javaClass.simpleName == "ProTouchDelegateFrameLayout" && it.isShown &&
                belongsTo(feed.parent, it) }
            .flatMap { host ->
                host.children().asSequence().filterIsInstance<ViewGroup>().filter {
                    it.javaClass.simpleName == "DProSeekBar" && it.visibility != View.GONE &&
                        it.width == host.width && it.height == host.height && !belongsTo(feed.parent, it)
                }.flatMap { container ->
                    container.children().asSequence().filter {
                        // INVISIBLE and alpha-zero tracks may be revealed on the first press.
                        it.javaClass.simpleName == "ProSeekBarView" && it.visibility != View.GONE && it.isLaidOut &&
                            it.width >= container.width * .8f && it.height in 1..feed.spacer.height
                    }.map { ProgressTarget(host, container, it) }
                }
            }.take(2).toList()
        return candidates.singleOrNull()
    }

    private fun updateProgress(feed: Feed, card: ViewGroup, stack: View?, stackReady: Boolean,
        glassTop: Float, uptime: Long) {
        val previous = progressProbe
        if (previous?.card !== card) clearProgressOffset()
        if (stack == null && previous?.card !== card) return
        if (previous == null || previous.card !== card || uptime >= previous.nextProbe ||
            previous.target?.let { (host, container, track) ->
                track.parent !== container || container.parent !== host || !belongsTo(feed.parent, host) ||
                    !host.isShown || container.visibility == View.GONE || track.visibility == View.GONE
            } == true) {
            progressProbe = ProgressProbe(card, findProgress(feed), uptime + 350L)
        }
        val target = progressProbe?.target ?: return skipProgress("native seek bar unmatched or ambiguous")
        val (host, container, track) = target
        if (progressOffset?.let { it.container !== container || it.track !== track } == true) clearProgressOffset()
        val applied = progressOffset
        if (applied != null && container.translationY != applied.written) {
            progressOffset = null
            rejectedProgress = container
        }
        if (container === rejectedProgress || (applied == null && container.translationY != 0f)) {
            return skipProgress("host owns seek bar translation")
        }
        if (generateSequence(track) { it.parent as? View }.any { it.touchDelegate != null }) {
            return skipProgress("fixed touch delegate present")
        }
        // An inflated preview is not proof of a gesture. The same native track is pressed and
        // expands upward around its fixed bottom edge in both observed scrub paths.
        if (track.isPressed) {
            traceProgress(if (applied != null) "holding prepositioned seek bar" else "native (not prepositioned before drag)")
            return
        }
        if (applied != null && track.bottom == applied.nativeTrackBottom && track.height > applied.nativeTrackHeight) return
        if (stack == null || (applied != null && applied.stack !== stack)) {
            skipProgress("content stack changed or unavailable")
            return
        }
        // The host can briefly hide or relayout the same content during the transition back.
        if (!stackReady || !stack.isShown || stack.height <= 0 || stack.isLayoutRequested ||
            host.isLayoutRequested || container.isLayoutRequested || track.isLayoutRequested) return
        val scale = BottomClearance.scaleY(host)
        val currentTop = BottomClearance.edge(track, 0)
        val trackHeight = BottomClearance.edge(track, track.height) - currentTop
        val targetTop = BottomClearance.edge(stack, stack.height) + 2f * root.resources.displayMetrics.density
        val hostTop = BottomClearance.edge(host, 0)
        if (!scale.isFinite() || scale <= 0f || !trackHeight.isFinite() || trackHeight <= 0f ||
            !targetTop.isFinite() || !glassTop.isFinite() || !currentTop.isFinite() || !hostTop.isFinite() ||
            targetTop < hostTop || targetTop + trackHeight > glassTop - 1f) {
            return skipProgress("not enough room below content stack")
        }
        val written = applied?.written ?: 0f
        val delta = targetTop - currentTop
        val next = written + delta / scale
        if (!next.isFinite() || next > 0f) return skipProgress("target would move seek bar down")
        if (abs(delta) > 1f) {
            container.translationY = next
            progressOffset = if (next == 0f) null else
                ProgressOffset(container, track, stack, track.bottom, track.height, next)
        }
        traceProgress("prepositioned below content stack")
    }

    private fun traceProgress(state: String) {
        if (progressTrace == state) return
        progressTrace = state
        LiquidGlassModule.log(Log.INFO, "Douyin progress layout: $state")
    }

    private fun skipProgress(reason: String) {
        clearProgressOffset()
        traceProgress("native ($reason)")
    }

    private fun clearProgressOffset() {
        val applied = progressOffset ?: return
        progressOffset = null
        if (applied.container.translationY == applied.written) applied.container.translationY = 0f
        else rejectedProgress = applied.container
    }

    private fun restoreProgress() {
        clearProgressOffset()
        progressProbe = null
        progressTrace = null
    }

    private fun findControls(card: ViewGroup): Controls? {
        if (commentId == 0) return null
        val candidates = mutableListOf<Controls>()
        card.walk { view ->
            if (view.id != commentId) return@walk
            val chain = ancestors(view, card).toList()
            val actions = chain.singleOrNull { it.javaClass.simpleName == "FeedRightScaleView" &&
                it.width in 1..(card.width / 3) } ?: return@walk
            val parent = chain.filterIsInstance<RelativeLayout>().singleOrNull {
                it.javaClass.simpleName == "PenetrateTouchRelativeLayout" && it.width == card.width &&
                    abs(it.height - card.height) <= 2 && belongsTo(actions, it)
            } ?: return@walk
            if (parent.hasMedia()) return@walk
            val rightBranch = parent.children().singleOrNull { it === actions ||
                it is ViewGroup && belongsTo(actions, it) } ?: return@walk
            val rightLayout = rightBranch.layoutParams as? RelativeLayout.LayoutParams ?: return@walk
            val bottomStack = parent.children().singleOrNull { child ->
                child !== rightBranch && child.id != View.NO_ID && child.visibility == View.VISIBLE &&
                    child.width == parent.width && child.height in 1..(parent.height / 4) &&
                    (rightLayout.getRule(RelativeLayout.ABOVE) == child.id ||
                        rightLayout.getRule(RelativeLayout.ALIGN_BOTTOM) == child.id) &&
                    (child.layoutParams as? RelativeLayout.LayoutParams)
                        ?.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM) == -1
            } ?: return@walk
            candidates += Controls(parent, actions, bottomStack)
        }
        return candidates.distinct().singleOrNull()
    }

    private fun setBottomPadding(parent: RelativeLayout, bottom: Int) {
        if (parent.isPaddingRelative) parent.setPaddingRelative(parent.paddingStart, parent.paddingTop,
            parent.paddingEnd, bottom)
        else parent.setPadding(parent.paddingLeft, parent.paddingTop, parent.paddingRight, bottom)
    }

    private fun restoreControlsPadding() {
        val applied = controlsPadding ?: return
        controlsPadding = null
        val parent = applied.control.parent
        if (parent.paddingBottom == applied.written) setBottomPadding(parent, applied.original)
    }

    private fun viewportKind(pager: ViewGroup, spacer: View, parent: RelativeLayout): Viewport? {
        if (pager.top != 0 || abs(parent.height - spacer.bottom) > 2 || spacer.top <= 0) return null
        return when {
            abs(pager.bottom - spacer.top) <= 2 -> Viewport.RESERVED
            abs(pager.bottom - parent.height) <= 2 -> Viewport.FULL
            else -> null
        }
    }

    private fun View.hasVideoContainer(): Boolean {
        var found = false
        walk { view ->
            if (view is ViewGroup && view.javaClass.simpleName == "VideoPinchViewContainer" &&
                view.width >= width * .8f && view.height > 0 && view.getGlobalVisibleRect(visible)) found = true
        }
        return found
    }

    private fun ancestors(view: View, stop: View) = generateSequence(view.parent as? View) { it.parent as? View }
        .takeWhile { it !== stop }

    private fun belongsTo(view: View, group: ViewGroup): Boolean =
        generateSequence(view.parent as? View) { it.parent as? View }.any { it === group }

    private fun viewportSurface(card: ViewGroup): View? {
        val surfaces = mutableListOf<View>()
        card.walk { view ->
            if ((view is TextureView || view is SurfaceView) && view.width == card.width &&
                abs(view.height - card.height) <= 2 && view.getGlobalVisibleRect(visible) &&
                visible.height() >= card.height - 2) surfaces += view
        }
        return surfaces.singleOrNull()
    }

    private fun View.hasMedia(): Boolean {
        if (visibility != View.VISIBLE) return false
        if (this is TextureView || this is SurfaceView) return width > 0 && height > 0
        return this is ViewGroup && children().any { it.hasMedia() }
    }

    private fun ViewGroup.children() = (0 until childCount).map(::getChildAt)

    private fun View.walk(visit: (View) -> Unit) {
        if (visibility != View.VISIBLE) return
        visit(this)
        if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).walk(visit)
    }

    private fun extend(current: Feed, uptime: Long) {
        val pager = current.pager
        val spacer = current.spacer
        val applied = extension
        if (applied != null) {
            if (pager.layoutParams !== applied.written || current.parent.height != applied.height) {
                // The host may take ownership of an already full viewport. Keep control avoidance.
                restoreExtension()
                LiquidGlassModule.log(Log.INFO, "Douyin viewport ownership changed: " +
                    "pagerBottom=${pager.bottom} parentHeight=${current.parent.height}")
                if (viewportKind(pager, spacer, current.parent) == null) restore()
                return
            }
            if (spacer.visibility == View.VISIBLE) spacer.visibility = View.INVISIBLE
            if (!applied.verified) {
                val card = applied.card?.takeIf { it.parent === pager && it.isShown }
                val surface = applied.surface?.takeIf { card != null && belongsTo(it, card) && it.isShown }
                val pagerExpanded = pager.top == 0 && abs(pager.bottom - current.parent.height) <= 2
                val cardExpanded = card == null || abs(card.height - applied.height) <= 2
                val surfaceExpanded = surface == null || abs(surface.height - applied.height) <= 2
                if (pagerExpanded && cardExpanded && surfaceExpanded) {
                    extension = applied.copy(verified = true)
                    LiquidGlassModule.log(Log.INFO, "Douyin viewport expanded: pager=${pager.height} " +
                        "card=${card?.height} surface=${surface?.height}")
                } else if (uptime >= applied.deadline) {
                    rejected = pager
                    restoreExtension()
                    LiquidGlassModule.log(Log.WARN, "Douyin viewport expansion not confirmed; restoring native layout " +
                        "target=${applied.height} pager=${pager.height} card=${card?.height} surface=${surface?.height}")
                }
            }
            return
        }
        if (pager === rejected || spacer.visibility != View.VISIBLE || spacer.height <= 0 ||
            viewportKind(pager, spacer, current.parent) != Viewport.RESERVED) return
        val original = pager.layoutParams as? RelativeLayout.LayoutParams ?: return
        val above = original.getRule(RelativeLayout.ABOVE)
        if (above != 0 && above != spacer.id) return
        val target = current.parent.height
        if (target <= pager.height || target - pager.height > spacer.height + 2) return
        val next = RelativeLayout.LayoutParams(original).apply {
            height = target
            if (above == spacer.id) removeRule(RelativeLayout.ABOVE)
            if (bottomMargin in 1..(spacer.height + 2)) bottomMargin = 0
        }
        val card = pager.children().filterIsInstance<ViewGroup>().singleOrNull {
            it.height == pager.height && it.getGlobalVisibleRect(visible) && visible.height() >= pager.height - 2
        }
        extension = Extension(current, original, next, spacer.visibility, target, uptime + 700L,
            card, card?.let(::viewportSurface))
        spacer.visibility = View.INVISIBLE
        pager.layoutParams = next
        LiquidGlassModule.log(Log.INFO, "Douyin video viewport request: native=" + pager.height + " target=" + target)
    }

    private fun restoreExtension() {
        val applied = extension ?: return
        extension = null
        if (applied.feed.pager.layoutParams === applied.written) applied.feed.pager.layoutParams = applied.original
        if (applied.feed.spacer.visibility == View.INVISIBLE) applied.feed.spacer.visibility = applied.spacerVisibility
    }

    fun restoreLayout() {
        restoreProgress()
        restoreControlsPadding()
        controlsProbe = null
        rejectedControls = null
        rejectedProgress = null
        restoreExtension()
    }

    fun restore() {
        restoreLayout()
        feed = null
        surfaceProbeAt = 0L
        surfacePagerChildren = emptyList()
        videoSurfaces = emptyList()
        selectedSurface = null
        surfaceTrace = null
        rejected = null
    }
}
