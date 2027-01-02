package io.github.liuran001.mmliquidglass

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.runtime.mutableIntStateOf

/** Reuses the host glyph while its replacement PAG surface is not sampled by the bar. */
internal class QqMusicPagArtwork(private val cell: View) {
    private val icon = child("main_desk_bottom_navigate_item_img") as? ImageView
    private val pag = child("gbv") as? TextureView
    private val safePag = child("gbu")
    private val revision = mutableIntStateOf(0)
    private val bounds = Rect()
    private val scratchBounds = Rect()
    private val lastIconBounds = Rect()
    private var drawable: Drawable? = null
    private var lastDrawable: Drawable? = null
    private var fallback = false
    private var logged = -1

    fun observe() = revision.intValue

    fun update() {
        val image = icon ?: return
        val current = image.drawable
        val hidden = !visibleInCell(image)
        val directPag = pag?.takeIf(::visibleInCell)
        val wrappedPag = safePag?.takeIf(::visibleInCell)
        val texture = directPag ?: wrappedPag?.let(::visibleTexture)
        // A non-texture PAGImageView is already included in cell.draw().
        val alternateIcon = wrappedPag?.let(::hasPagImage) == true
        val useFallback = hidden && !alternateIcon && (directPag != null || wrappedPag != null || fallback)
        val positioned = localBounds(image)
        if (!hidden && current != null && positioned != null) {
            lastDrawable = current
            lastIconBounds.set(positioned)
        }
        val next = if (useFallback) current ?: lastDrawable else current
        val nextBounds = when {
            useFallback && !lastIconBounds.isEmpty -> lastIconBounds
            positioned != null -> positioned
            useFallback -> (directPag ?: wrappedPag)?.let(::localBounds)
            else -> null
        }
        if (fallback != useFallback || drawable !== next ||
            (nextBounds?.let { bounds != it } ?: !bounds.isEmpty)
        ) {
            fallback = useFallback
            drawable = next
            if (nextBounds != null) bounds.set(nextBounds) else bounds.setEmpty()
            revision.intValue++
        }
        val state = if (!useFallback) 0 else 1 + (if (texture?.isAvailable == true) 1 else 0) +
            (if (next != null && !bounds.isEmpty) 2 else 0)
        if (state != logged && (state != 0 || logged > 0)) {
            LiquidGlassModule.log(Log.INFO, "QQMusicNav pag tab=${cell.contentDescription} " +
                "fallback=$useFallback textureAvailable=${texture?.isAvailable} drawable=${next != null && !bounds.isEmpty}")
        }
        logged = state
    }

    fun drawFallback(canvas: Canvas) {
        val image = icon ?: return
        val art = drawable ?: return
        if (!fallback || bounds.isEmpty) return
        val save = canvas.save()
        try {
            TabItemDisplay.scaleAt(canvas, GlassConfig.tabItemSizes.iconScale(), bounds.exactCenterX(), bounds.exactCenterY())
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            if (image.drawable === art && image.width > 0 && image.height > 0) {
                canvas.scale(bounds.width().toFloat() / image.width, bounds.height().toFloat() / image.height)
                image.draw(canvas)
            } else {
                // The host may clear the hidden ImageView; retain its last drawable without mutating it.
                val b = art.bounds
                if (!b.isEmpty) {
                    val scale = minOf(bounds.width().toFloat() / b.width(), bounds.height().toFloat() / b.height())
                    canvas.translate((bounds.width() - b.width() * scale) / 2f, (bounds.height() - b.height() * scale) / 2f)
                    canvas.scale(scale, scale)
                    canvas.translate(-b.left.toFloat(), -b.top.toFloat())
                    art.draw(canvas)
                }
            }
        } finally { canvas.restoreToCount(save) }
    }

    private fun child(name: String): View? = cell.resources.getIdentifier(name, "id", "com.tencent.qqmusic")
        .takeIf { it != 0 }?.let { cell.findViewById<View>(it) }

    private fun visibleInCell(view: View): Boolean {
        var current: View? = view
        while (current != null && current !== cell) {
            if (current.visibility != View.VISIBLE || current.alpha <= 0f) return false
            current = current.parent as? View
        }
        return current === cell
    }

    private fun visibleTexture(view: View): TextureView? = when (view) {
        is TextureView -> view.takeIf(::visibleInCell)
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { visibleTexture(view.getChildAt(it)) }
        else -> null
    }
    private fun hasPagImage(view: View): Boolean = view.javaClass.name == "org.libpag.PAGImageView" &&
        visibleInCell(view) || view is ViewGroup && (0 until view.childCount).any { hasPagImage(view.getChildAt(it)) }

    private fun localBounds(view: View): Rect? {
        if (view.width <= 0 || view.height <= 0) return null
        scratchBounds.set(0, 0, view.width, view.height)
        (cell as? ViewGroup)?.offsetDescendantRectToMyCoords(view, scratchBounds)
        return scratchBounds
    }
}
