package io.github.liuran001.mmliquidglass

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout
import kotlin.math.roundToInt

internal class QqMusicVideoLayout(private val root: FrameLayout, private val dock: QqMusicDock) {
    private class SizeState(view: View) {
        var height = view.layoutParams.height
        var margin = (view.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin
        var appliedHeight = height
        var appliedMargin = margin
        private var removedAbove = 0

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
            if (changed) view.layoutParams = params
        }
    }

    private val sizes = LinkedHashMap<View, SizeState>()
    private val hidden = LinkedHashSet<View>()
    private val visible = Rect()
    private val position = IntArray(2)
    private var video: ViewGroup? = null
    private val portId = id("iqx")
    private val coverId = id("f4n")
    private val pagerId = id("main_desk_fragment_pager")

    fun update(barTopInWindow: Int) {
        val port = dock.page.findViewById<View>(portId) as? ViewGroup
        if (port == null || port.javaClass.name != "com.tencent.qqmusic.business.fullscreen.video.PortVideoLayout" ||
            port.height <= 1 || !port.getGlobalVisibleRect(visible) ||
            visible.width() < root.width / 2 || root.width >= root.height) {
            close()
            return
        }
        val path = generateSequence<View>(port) { it.parent as? View }.takeWhile { it !== dock.page }.toList()
        if (path.none { it.id == pagerId } || path.lastOrNull()?.parent !== dock.page ||
            port.parent !is FrameLayout || (port.parent as View).id != id("ir8")) {
            close()
            return
        }
        if (video !== port) { close(); video = port }
        val retained = LinkedHashSet<View>()
        for (view in path.asReversed()) {
            if (view.id == pagerId) continue
            val parent = view.parent as? ViewGroup ?: continue
            if (view.top != 0 || parent.height <= 0) continue
            retained.add(view)
            resize(view, ViewGroup.LayoutParams.MATCH_PARENT, 0, id("bw3"))
        }
        val pager = path.firstOrNull { it.id == id("fkb") }
        val reserve = (pager?.parent as? ViewGroup)?.findViewById<View>(id("bw3"))
        if (reserve != null && reserve.parent === pager?.parent && reserve.visibility == View.VISIBLE) {
            reserve.visibility = View.INVISIBLE
            hidden.add(reserve)
        }
        port.getLocationInWindow(position)
        val extra = (GlassConfig.qqMusicVideoLiftDp * root.resources.displayMetrics.density).roundToInt()
        val clearance = (position[1] + port.height - barTopInWindow + extra).coerceIn(0, port.height - 1)
        fun fitCovers(group: ViewGroup) {
            for (slot in 0 until group.childCount) {
                val child = group.getChildAt(slot)
                if (child.id == coverId && child is FrameLayout && child.parent is ViewGroup) {
                    val parent = child.parent as ViewGroup
                    if (child.width > 0 && parent.height > 0) {
                        retained.add(child)
                        resize(child, ViewGroup.LayoutParams.MATCH_PARENT, clearance)
                    }
                } else if (child is ViewGroup) fitCovers(child)
            }
        }
        fitCovers(port)
        val stale = sizes.keys.filter { it !in retained }
        stale.forEach { view -> sizes.remove(view)?.restore(view) }
        hidden.filter { it !== reserve }.forEach { view ->
            if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
            hidden.remove(view)
        }
    }

    private fun resize(view: View, height: Int, bottomMargin: Int, reserveId: Int = 0) {
        sizes.getOrPut(view) { SizeState(view) }.apply(view, height, bottomMargin, reserveId)
    }

    fun close() {
        sizes.forEach { (view, state) -> state.restore(view) }
        sizes.clear()
        hidden.forEach { if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE }
        hidden.clear()
        video = null
    }

    private fun id(name: String): Int = root.resources.getIdentifier(name, "id", "com.tencent.qqmusic")
}
