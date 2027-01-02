package io.github.liuran001.mmliquidglass

import android.graphics.Canvas
import android.view.View
import android.widget.ImageView
import kotlin.math.min

/** Draws the native cell's live artwork, without moving it or changing its native slot. */
internal class QqMusicTab(
    val native: View, label: String, extremeMode: Boolean, click: (QqMusicTab) -> Unit,
) : View(native.context), TabIconTint.Source {
    private val artwork = if (extremeMode) QqMusicPagArtwork(native) else null

    fun updateArtwork() { artwork?.update() }
    fun observeArtwork() { artwork?.observe() }
    override fun tintSource(): View = native
    init {
        contentDescription = label
        setOnClickListener { click(this) }
    }

    fun accent(): Int {
        val id = resources.getIdentifier("main_desk_bottom_navigate_item_img", "id", "com.tencent.qqmusic")
        val image = if (id != 0) native.findViewById<View>(id) as? ImageView else null
        val tint = image?.let { icon ->
            icon.imageTintList?.let { it.getColorForState(icon.drawableState, it.defaultColor) }
        }
        return tint ?: RuntimeTabCatalog.titleView(native)?.currentTextColor ?: 0
    }

    override fun onDraw(canvas: Canvas) {
        val w = native.width
        val h = native.height
        if (w <= 0 || h <= 0) return
        val scale = min(1f, min(width.toFloat() / w, height.toFloat() / h))
        val save = canvas.save()
        try {
            canvas.translate((width - w * scale) / 2f, (height - h * scale) / 2f)
            canvas.scale(scale, scale)
            TabItemDisplay.drawSource(canvas, native)
            artwork?.drawFallback(canvas)
        } finally { canvas.restoreToCount(save) }
    }

    companion object {
        private const val KEY = "qqmusic"
        fun shown(cells: List<View>): List<Pair<View, String>> {
            val row = cells.first().parent as android.view.ViewGroup
            val catalog = RuntimeTabCatalog.reportCells(row.context, KEY, cells, cells.map(row::indexOfChild))
            if (catalog.keys.size != cells.size) return emptyList()
            val all = catalog.keys.mapIndexed { i, key ->
                key to (cells[i] to GlassConfig.tabLabel(key, catalog.labels[i]))
            }.toMap()
            if (!GlassConfig.matchesTabCatalog(catalog.keys)) return all.values.toList()
            val hidden = GlassConfig.tabHidden.toSet()
            return (GlassConfig.tabOrder.toList() + catalog.keys).distinct().mapNotNull { key ->
                if (key in hidden && !RuntimeTabCatalog.isLockedKey(KEY, key)) null else all[key]
            }
        }
    }
}
