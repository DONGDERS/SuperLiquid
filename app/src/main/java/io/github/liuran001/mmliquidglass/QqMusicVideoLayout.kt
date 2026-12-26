package io.github.liuran001.mmliquidglass

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import kotlin.math.ceil

internal class QqMusicVideoLayout(private val root: FrameLayout) {
    private companion object {
        fun traceWrite(view: View, change: String) {
            val ref = Integer.toHexString(System.identityHashCode(view))
            LiquidGlassModule.log(Log.INFO, "VIDEO_LAYOUT uptimeMs=${SystemClock.uptimeMillis()} " +
                "source=QqMusicVideoLayout view=${view.javaClass.simpleName}@$ref " +
                "id=${view.id} bounds=${view.left},${view.top},${view.right},${view.bottom} $change")
        }
    }

    private class SizeState(view: View) {
        var height = view.layoutParams.height
        var margin = (view.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin
        var appliedHeight = height
        var appliedMargin = margin
        private var removedAbove = 0
        private var paddingBottom: Int? = null

        fun clearBottomPadding(view: View) {
            if (view.paddingBottom != 0) {
                paddingBottom = view.paddingBottom
                traceWrite(view, "apply paddingBottom=${view.paddingBottom}->0")
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, 0)
            }
        }

        fun apply(view: View, nextHeight: Int, nextMargin: Int, reserveId: Int) {
            val params = view.layoutParams
            val margins = params as? ViewGroup.MarginLayoutParams
            val relative = params as? RelativeLayout.LayoutParams
            val removeAbove = reserveId != 0 && relative?.getRule(RelativeLayout.ABOVE) == reserveId
            if (params.height != appliedHeight) height = params.height
            if (margins?.bottomMargin != appliedMargin) margin = margins?.bottomMargin
            appliedHeight = nextHeight
            appliedMargin = if (margins != null) nextMargin else null
            if (params.height == nextHeight && margins?.bottomMargin == appliedMargin && !removeAbove) return
            traceWrite(view, "apply height=${params.height}->$nextHeight " +
                "bottomMargin=${margins?.bottomMargin}->$appliedMargin removeAbove=$removeAbove")
            params.height = nextHeight
            if (margins != null) margins.bottomMargin = nextMargin
            if (removeAbove) {
                removedAbove = reserveId
                relative?.removeRule(RelativeLayout.ABOVE)
            }
            view.layoutParams = params
        }

        fun restore(view: View) {
            val params = view.layoutParams
            val margins = params as? ViewGroup.MarginLayoutParams
            val previousHeight = params.height
            val previousMargin = margins?.bottomMargin
            val previousAbove = (params as? RelativeLayout.LayoutParams)?.getRule(RelativeLayout.ABOVE)
            var changed = false
            if (removedAbove != 0 && params is RelativeLayout.LayoutParams &&
                params.getRule(RelativeLayout.ABOVE) == 0) {
                params.addRule(RelativeLayout.ABOVE, removedAbove)
                changed = true
            }
            if (params.height == appliedHeight && params.height != height) {
                params.height = height
                changed = true
            }
            if (margins != null && margins.bottomMargin == appliedMargin && margin != null &&
                margins.bottomMargin != margin) {
                margins.bottomMargin = margin!!
                changed = true
            }
            val originalPadding = paddingBottom
            if (view.paddingBottom == 0 && originalPadding != null) {
                traceWrite(view, "restore paddingBottom=0->$originalPadding")
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, originalPadding)
            }
            if (changed) {
                val above = (params as? RelativeLayout.LayoutParams)?.getRule(RelativeLayout.ABOVE)
                traceWrite(view, "restore height=$previousHeight->${params.height} " +
                    "bottomMargin=$previousMargin->${margins?.bottomMargin} above=$previousAbove->$above")
                view.layoutParams = params
            }
        }
    }

    private val sizes = LinkedHashMap<View, SizeState>()
    private val hidden = LinkedHashSet<View>()
    private val visible = Rect()
    private var video: ViewGroup? = null
    private var glassTop: Float? = null
    private val portId = id("iqx")
    private val coverId = id("f4n")
    private val pagerId = id("main_desk_fragment_pager")
    private val childPagerId = id("fkb")
    private val reserveId = id("bw3")
    private val videoFrameId = id("ir8")

    fun setGlassTop(top: Float?) {
        val next = if (video != null) top else null
        if (glassTop != next) {
            glassTop = next
            root.postInvalidateOnAnimation()
        }
    }

    private fun findVideo(group: ViewGroup): ViewGroup? {
        if (!group.isShown || !group.getGlobalVisibleRect(visible) || visible.width() < root.width / 2) return null
        if (group.id == portId &&
            group.javaClass.name == "com.tencent.qqmusic.business.fullscreen.video.PortVideoLayout" &&
            group.height > 1) {
            return group
        }
        for (slot in 0 until group.childCount) {
            val child = group.getChildAt(slot) as? ViewGroup ?: continue
            findVideo(child)?.let { return it }
        }
        return null
    }

    fun update(): Boolean {
        if (root.width <= 0 || root.width >= root.height || pagerId == 0 || childPagerId == 0 ||
            reserveId == 0 || videoFrameId == 0) {
            close()
            return false
        }
        val outerPager = root.findViewById<View>(pagerId) as? ViewGroup
        val port = outerPager?.let(::findVideo)
        val frame = port?.parent as? FrameLayout
        val pager = frame?.parent as? ViewGroup
        val container = pager?.parent as? RelativeLayout
        val reserve = container?.findViewById<View>(reserveId)
        if (port == null || frame?.id != videoFrameId || pager?.id != childPagerId ||
            reserve == null || reserve.parent !== container || outerPager == null) {
            close()
            return false
        }
        val path = generateSequence<View>(port) {
            if (it === outerPager) null else it.parent as? View
        }.toList()
        if (video !== port) { close(); video = port }
        if (reserve.visibility == View.VISIBLE || reserve in hidden) {
            if (reserve.visibility != View.GONE) {
                traceWrite(reserve, "hide_reserve visibility=${reserve.visibility}->${View.GONE}")
                reserve.visibility = View.GONE
            }
            hidden.add(reserve)
        }
        val retained = LinkedHashSet<View>()
        for (view in path.asReversed()) {
            val parent = view.parent as? ViewGroup ?: continue
            if (view.top != 0 || parent.height <= 0) continue
            retained.add(view)
            resize(view, ViewGroup.LayoutParams.MATCH_PARENT, 0, if (view === pager) reserveId else 0)
            sizes[view]?.clearBottomPadding(view)
        }
        fun fitCovers(group: ViewGroup) {
            for (slot in 0 until group.childCount) {
                val child = group.getChildAt(slot)
                if (child.id == coverId && child is FrameLayout && child.parent is ViewGroup) {
                    val parent = child.parent as ViewGroup
                    if (child.width > 0 && parent.height > 0) {
                        retained.add(child)
                        val naturalBottom = BottomClearance.edge(parent, parent.height - parent.paddingBottom)
                        val scale = BottomClearance.scaleY(parent)
                        val extra = GlassConfig.qqMusicVideoLiftDp * root.resources.displayMetrics.density
                        val lift = ceil(BottomClearance.lift(naturalBottom, glassTop, scale, extra))
                            .toInt().coerceIn(0, parent.height - 1)
                        resize(child, ViewGroup.LayoutParams.MATCH_PARENT, lift)
                    }
                } else if (child is ViewGroup) fitCovers(child)
            }
        }
        fitCovers(port)
        val stale = sizes.keys.filter { it !in retained }
        stale.forEach { view -> sizes.remove(view)?.restore(view) }
        hidden.filter { it !== reserve }.forEach { view ->
            restoreReserve(view)
            hidden.remove(view)
        }
        return true
    }

    private fun resize(view: View, height: Int, bottomMargin: Int, reserveId: Int = 0) {
        sizes.getOrPut(view) { SizeState(view) }.apply(view, height, bottomMargin, reserveId)
    }

    fun close() {
        sizes.forEach { (view, state) -> state.restore(view) }
        sizes.clear()
        hidden.forEach(::restoreReserve)
        hidden.clear()
        video = null
        glassTop = null
    }

    private fun restoreReserve(view: View) {
        if (view.visibility == View.GONE) {
            traceWrite(view, "restore_reserve visibility=${View.GONE}->${View.VISIBLE}")
            view.visibility = View.VISIBLE
        }
    }

    private fun id(name: String): Int = root.resources.getIdentifier(name, "id", "com.tencent.qqmusic")
}
