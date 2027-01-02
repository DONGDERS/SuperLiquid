package io.github.liuran001.mmliquidglass

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo

internal class SpotifyNavSemantics(private val nav: ViewGroup) {
    enum class Role(
        val titleResources: List<String>,
        private val icon: String,
        private val selectedIcon: String = icon,
        private val inactiveFallback: String? = null,
    ) {
        HOME(listOf("home"), "encore_icon_home_24", "encore_icon_home_active_24", inactiveFallback = "ic_eis_home"),
        SEARCH(listOf("search"), "encore_icon_search_24", "encore_icon_search_active_24"),
        LIBRARY(listOf("library", "yourlibrary"), "ic_eis_your_library", "encore_icon_collection_active_24"),
        PREMIUM(emptyList(), "encore_icon_spotify_logo_24"),
        CREATE(listOf("create"), "encore_icon_plus_24");

        // Spotify 9.2.10.3040 no longer exposes the old inactive Home drawable.
        fun artworkNames(active: Boolean): List<String> =
            if (active) listOf(selectedIcon) else listOfNotNull(icon, inactiveFallback)
    }

    data class Item(val role: Role, val label: String, val node: AccessibilityNodeInfo)
    data class Snapshot(val owner: View, val tabs: List<Item>, val create: Item, val selected: Role)

    private val titles = Role.entries.associateWith { role ->
        if (role == Role.PREMIUM) listOf("Premium") else role.titleResources.mapNotNull { suffix ->
            val id = nav.resources.getIdentifier("navigationbar_musicappitems_" + suffix + "_title", "string", nav.context.packageName)
            id.takeIf { it != 0 }?.let(nav.resources::getString)
        }
    }

    @android.annotation.TargetApi(34)
    fun read(): Snapshot? {
        val compose = (0 until nav.childCount).map(nav::getChildAt)
            .filter { it.width > 0 && it.height > 0 && it.accessibilityNodeProvider != null }
            .singleOrNull() ?: return null
        val tree = compose.accessibilityNodeProvider?.createAccessibilityNodeInfo(View.NO_ID) ?: return null
        tree.setQueryFromAppProcessEnabled(compose, true)
        val navBounds = Rect().also(tree::getBoundsInScreen)
        if (navBounds.isEmpty || tree.childCount !in 4..5) return null
        val items = ArrayList<Item>(tree.childCount)
        val occupied = ArrayList<Rect>(tree.childCount)
        var selected: Role? = null
        for (index in 0 until tree.childCount) {
            val node = tree.getChild(index, 0) ?: return null
            if (!node.isEnabled || node.actionList.none { it.id == AccessibilityNodeInfo.ACTION_CLICK }) return null
            val bounds = Rect().also(node::getBoundsInScreen)
            if (bounds.isEmpty || !navBounds.contains(bounds) || occupied.any { Rect.intersects(it, bounds) }) return null
            occupied.add(bounds)
            if (node.childCount > 6) return null
            val readings = listOf(node) + (0 until node.childCount).mapNotNull { node.getChild(it, 0) }
            val labels = readings.flatMap { listOfNotNull(it.contentDescription, it.text) }
                .map { it.toString().substringBefore(',').substringBefore('，').trim() }.distinct()
            val role = Role.entries.singleOrNull { candidate -> labels.any { it in titles.getValue(candidate) } }
                ?: return null
            val label = labels.first { it in titles.getValue(role) }
            if (items.any { it.role == role }) return null
            items += Item(role, label, node)
            if (node.isChecked || node.isSelected) {
                if (selected != null || role == Role.CREATE) return null
                selected = role
            }
        }
        val roles = items.map(Item::role).toSet()
        if (!roles.containsAll(listOf(Role.HOME, Role.SEARCH, Role.LIBRARY, Role.CREATE))) return null
        return Snapshot(compose, items.filter { it.role != Role.CREATE }, items.single { it.role == Role.CREATE }, selected ?: return null)
    }
}
