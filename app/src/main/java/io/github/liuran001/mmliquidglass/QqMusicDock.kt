package io.github.liuran001.mmliquidglass

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Direct-child relationships verified on 21.0.5.8; fail closed on layout changes. */
internal class QqMusicDock(
    val page: ViewGroup, val stack: ViewGroup, val section: ViewGroup,
    val player: View, val row: LinearLayout, val chrome: List<View>,
) {
    private val hidden = LinkedHashSet<View>()
    private var nativeY = stack.translationY
    var appliedLift = 0
        private set
    private val position = IntArray(2)
    fun cells(): List<View> = (0 until row.childCount).map(row::getChildAt).filter {
        it.visibility == View.VISIBLE && it.isClickable && it.width > 0 && it.height > 0 &&
            !it.contentDescription.isNullOrBlank()
    }
    fun valid(root: FrameLayout): Boolean {
        if (page.parent !== stack.parent || !page.isShown || !stack.isShown || !section.isShown ||
            section.parent !== stack || row.parent !== section || player.parent !== section ||
            row.visibility == View.GONE || (row.visibility == View.INVISIBLE && row !in hidden) ||
            row.height <= 0 || row.width <= 0 || page.height < root.height - row.height) return false
        row.getLocationInWindow(position)
        val bottom = position[1] + row.height + appliedLift
        root.getLocationInWindow(position)
        return bottom >= position[1] + root.height * 3 / 4 && cells().size >= 2
    }
    fun suppress(lift: Int) {
        for (view in chrome + row) if (view.visibility == View.VISIBLE) {
            view.visibility = View.INVISIBLE // keep native cells laid out, but not drawn or tappable
            hidden.add(view)
        }
        val old = nativeY - appliedLift
        if (stack.translationY != old) nativeY = stack.translationY
        appliedLift = if (player.isShown) lift else 0
        val target = nativeY - appliedLift
        // The stack is the mini player's hit area. Move it too so controls still receive taps.
        if (stack.translationY != target) stack.translationY = target
    }
    fun restore() {
        if (appliedLift != 0 && stack.translationY == nativeY - appliedLift) stack.translationY = nativeY
        appliedLift = 0
        for (view in hidden) if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        hidden.clear()
    }
    companion object {
        fun find(root: FrameLayout): QqMusicDock? {
            val id = root.resources.getIdentifier("gcs", "id", "com.tencent.qqmusic")
            if (id == 0) return null
            val stack = root.findViewById<View>(id) as? FrameLayout ?: return null
            val parent = stack.parent as? ViewGroup ?: return null
            val page = child(parent, "gcf") as? ViewGroup ?: return null
            val section = child(stack, "gbl") as? ViewGroup ?: return null
            val row = child(section, "gbm") as? LinearLayout ?: return null
            val player = child(section, "gc8") ?: return null
            val shade = child(section, "hqw") ?: return null
            val divider = child(section, "l7x") ?: return null
            if (row.orientation != LinearLayout.HORIZONTAL) return null
            val known = setOf(row, player, shade, divider)
            if ((0 until section.childCount).map(section::getChildAt).any { it.isShown && it !in known }) return null
            return QqMusicDock(page, stack, section, player, row, listOf(shade, divider)).takeIf { it.valid(root) }
        }
        private fun child(group: ViewGroup, name: String): View? {
            val id = group.resources.getIdentifier(name, "id", "com.tencent.qqmusic")
            return if (id == 0) null else (0 until group.childCount).asSequence()
                .map(group::getChildAt).firstOrNull { it.id == id }
        }
    }
}
