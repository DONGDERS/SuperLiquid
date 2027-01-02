package io.github.liuran001.mmliquidglass

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Animatable
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import io.github.neoruaa.glasmio.icons.SfSymbol
import kotlin.math.roundToInt

/** Detached visuals keep native cell indices and click listeners intact. */
internal class XhsTabGlass(
    private val root: FrameLayout, page: ViewGroup, night: Boolean, private val extreme: Boolean,
    private val accent: Int,
) {
    companion object {
        private const val SWITCH_REFRESH_MS = 1500L

        @JvmStatic
        fun surfaceHeight(extreme: Boolean, density: Float, nativeHeight: Int): Int =
            if (extreme) (NavigationBarSurfaceHeight.value * density).roundToInt() else nativeHeight
    }

    private val idlefish = LiquidGlassModule.app() == HostApp.IDLEFISH
    private val host = FrameLayout(root.context).apply { clipChildren = false; clipToPadding = false }
    private var standard: LiquidGlassInstaller.StandardTabBinding? = null
    private var navigation: GlasmioPanel? = null
    private var row: LinearLayout? = null
    private var cells = emptyList<View>()
    private var items = emptyList<GlasmioTabItem<View>>()
    private val artwork = mutableMapOf<View, TabArtwork>()
    private val animationId = if (idlefish) root.resources.getIdentifier("tab_icon_animation", "id", HostApp.IDLEFISH.pkg) else 0
    private val iconId = if (idlefish) root.resources.getIdentifier("tab_icon", "id", HostApp.IDLEFISH.pkg) else 0
    private var lastSelection: View? = null
    private var lastArtworkTint = 0
    private var refreshUntil = 0L
    private var animationWasRunning = false
    private var failed = false

    init {
        if (extreme) {
            navigation = GlasmioPanel(root.context, page, night, ::click, { error ->
                failed = true
                val hostKey = if (LiquidGlassModule.app() == HostApp.IDLEFISH) "idlefish" else "xhs"
                LiquidGlassModule.logErr("$hostKey: extreme Tab renderer failed", error)
                root.postInvalidateOnAnimation()
            }, navigationTextOnly = !idlefish, navigationArt = if (idlefish) ::drawArtwork else null)
                .also { host.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        } else {
            val labels = LinearLayout(root.context).apply {
                // Shared controller slots are ordered by child index, left to right.
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            row = labels
            standard = LiquidGlassInstaller.installStandardTabs(root, labels, page)
        }
    }
    fun isFailed(): Boolean = failed || (!extreme && standard?.isFailed() != false)
    fun hasDrawn(): Boolean = !isFailed() &&
        (if (extreme) host.isLaidOut && navigation?.hasDrawnNavigation == true else standard?.hasDrawn() == true)

    fun sync(next: List<View>, selected: View?, night: Boolean, left: Int, top: Int, width: Int, height: Int) {
        val nextItems = next.map { cell ->
            val description = cell.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            val label = title(cell)?.text?.toString()?.takeIf { it.isNotBlank() }
                ?: description?.substringBefore('，') ?: RuntimeTabCatalog.label(cell)
            GlasmioTabItem(cell, label, SfSymbol.House, description ?: label)
        }
        val structureChanged = cells != next
        val itemsChanged = items != nextItems
        items = nextItems
        if (structureChanged || (!idlefish && itemsChanged)) {
            cells = next.toList()
            if (idlefish) {
                artwork.keys.retainAll(cells.toSet())
                cells.forEach { cell -> artwork.getOrPut(cell) { TabArtwork(cell) } }
            }
            row?.let { strip ->
                strip.removeAllViews()
                items.forEach { item ->
                    val tab = if (idlefish) NativeTab(item.key, item.contentDescription)
                    else TabLabel(item.key, item.label, item.contentDescription)
                    strip.addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
                }
                standard?.onTabsChanged()
            }
        }
        val artworkTint = if (idlefish) GlassConfig.selectedIconColor(0) else 0
        val tintChanged = artworkTint != lastArtworkTint
        lastArtworkTint = artworkTint
        val redrawAnimation = idlefish && (tickAnimation(selected) || tintChanged)
        if (!extreme) {
            row?.let { strip ->
                for (index in cells.indices) {
                    val source = cells[index]
                    val tab = strip.getChildAt(index)
                    val isSelected = source === selected
                    if (tab is NativeTab && tab.contentDescription != items[index].contentDescription) {
                        // Update metadata without tearing down the drag handoff.
                        tab.contentDescription = items[index].contentDescription
                    }
                    if (tab is NativeTab && (redrawAnimation || tab.isSelected != isSelected || source.isDirty)) {
                        tab.invalidate()
                    }
                    tab.isSelected = isSelected
                    tab.isEnabled = source.isEnabled
                    if (tab is TabLabel) tab.updateStyle(night)
                }
            }
            standard?.layout(left, top, width, height, night)
            return
        }
        val outset = PublishGlassButton.dragOutset(root.context, minOf(width, height))
        navigation?.apply {
            updateNavigationGeometry(height, outset)
            update(items, selected, night, accent, null)
            if (redrawAnimation) refreshTabContent()
        }
        val frameWidth = width + 2 * outset
        val frameHeight = height + 2 * outset
        val lp = host.layoutParams as? FrameLayout.LayoutParams
        if (lp == null || lp.width != frameWidth || lp.height != frameHeight ||
            lp.leftMargin != left - outset || lp.topMargin != top - outset) {
            val nextLp = FrameLayout.LayoutParams(frameWidth, frameHeight, Gravity.TOP or Gravity.LEFT).apply {
                leftMargin = left - outset
                topMargin = top - outset
            }
            if (host.parent == null) root.addView(host, nextLp) else host.layoutParams = nextLp
        }
    }

    fun setDrawerSuppressed(suppressed: Boolean) {
        val visibility = if (suppressed) View.INVISIBLE else View.VISIBLE
        if (extreme) host.visibility = visibility else standard?.setVisibility(visibility)
    }
    fun refresh() { standard?.refresh() }

    fun close() {
        standard?.close()
        root.removeView(host)
    }
    private fun click(cell: View) {
        if (cell in cells && cell.isAttachedToWindow && cell.isEnabled) {
            if (idlefish) refreshUntil = SystemClock.uptimeMillis() + SWITCH_REFRESH_MS
            NativeTabClick.forward(cell)
        }
        root.postInvalidateOnAnimation()
    }

    private fun tickAnimation(selected: View?): Boolean {
        val now = SystemClock.uptimeMillis()
        if (lastSelection !== selected) {
            lastSelection = selected
            refreshUntil = now + SWITCH_REFRESH_MS
        }
        val running = artwork.values.any { it.isRunning() }
        val refresh = running || animationWasRunning || now <= refreshUntil
        if (running != animationWasRunning) {
            val mode = if (extreme) "extreme" else "standard"
            LiquidGlassModule.log(Log.INFO, "idlefish: tab animation running=$running mode=$mode")
        }
        animationWasRunning = running
        if (refresh && root.windowVisibility == View.VISIBLE) root.postInvalidateOnAnimation()
        return refresh
    }

    private fun drawArtwork(source: View, canvas: Canvas, width: Float, height: Float) {
        artwork[source]?.draw(canvas, width, height)
    }

    private fun title(view: View): TextView? {
        if (view is TextView && view.visibility == View.VISIBLE && !view.text.isNullOrBlank()) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.visibility == View.VISIBLE) title(child)?.let { return it }
            }
        }
        return null
    }

    private inner class NativeTab(private val source: View, description: String) : View(root.context), TabIconTint.Source {
        override fun tintSource(): View = source

        init {
            contentDescription = description
            setOnClickListener {
                standard?.awaitNativeSelection(this)
                click(source)
            }
        }

        override fun onDraw(canvas: Canvas) = drawArtwork(source, canvas, width.toFloat(), height.toFloat())
    }

    private inner class TabArtwork(private val source: View) {
        private val iconBounds = Rect()
        private var animationFrame: Bitmap? = null
        private val framePaint = Paint()
        private var frameTint = 0
        private var tintSource: android.graphics.drawable.Drawable? = null

        private fun animation(): ImageView? = if (animationId != 0) {
            (source.findViewById<View>(animationId) as? ImageView)?.takeIf { it.isShown }
        } else null

        fun isRunning(): Boolean = (animation()?.drawable as? Animatable)?.isRunning == true

        fun draw(canvas: Canvas, width: Float, height: Float) {
            if (source.width <= 0 || source.height <= 0 || source.visibility != View.VISIBLE) return
            val scale = minOf(1f, width / source.width, height / source.height)
            val save = canvas.save()
            try {
                canvas.translate((width - source.width * scale) / 2f, (height - source.height * scale) / 2f)
                canvas.scale(scale, scale)
                val sizes = GlassConfig.tabItemSizes
                val animation = animation()
                val drawable = animation?.drawable
                if (source !is ViewGroup || animation == null || animation.width <= 0 || animation.height <= 0) {
                    TabItemDisplay.drawSource(canvas, source, sizes)
                    return
                }
                val staticIcon = if (iconId != 0) source.findViewById<View>(iconId) as? ImageView else null
                if (staticIcon?.parent !== animation.parent) {
                    TabItemDisplay.drawSource(canvas, source, sizes)
                    return
                }
                iconBounds.set(0, 0, animation.width, animation.height)
                source.offsetDescendantRectToMyCoords(animation, iconBounds)
                val cellSave = canvas.save()
                try {
                    canvas.clipOutRect(iconBounds)
                    TabItemDisplay.drawSource(canvas, source, TabItemSizes.of(0, 0, sizes.text()))
                } finally { canvas.restoreToCount(cellSave) }
                TabItemDisplay.scaleAt(canvas, sizes.iconScale(), iconBounds.exactCenterX(), iconBounds.exactCenterY())
                canvas.clipRect(iconBounds)
                val frame = animationFrame?.takeIf { it.width == animation.width && it.height == animation.height }
                    ?: Bitmap.createBitmap(animation.width, animation.height, Bitmap.Config.ARGB_8888).also { animationFrame = it }
                frame.eraseColor(Color.TRANSPARENT)
                if (drawable is Animatable && !drawable.bounds.isEmpty) {
                    val frameCanvas = Canvas(frame)
                    frameCanvas.translate(animation.paddingLeft.toFloat(), animation.paddingTop.toFloat())
                    frameCanvas.concat(animation.imageMatrix)
                    drawable.draw(frameCanvas)
                }
                val opaqueCorners = Color.alpha(frame.getPixel(0, 0)) > 0 &&
                    Color.alpha(frame.getPixel(frame.width - 1, 0)) > 0 &&
                    Color.alpha(frame.getPixel(0, frame.height - 1)) > 0 &&
                    Color.alpha(frame.getPixel(frame.width - 1, frame.height - 1)) > 0
                if (drawable !is Animatable || drawable.bounds.isEmpty || opaqueCorners) {
                    staticIcon?.let { icon ->
                        canvas.translate(iconBounds.left + icon.paddingLeft.toFloat(), iconBounds.top + icon.paddingTop.toFloat())
                        canvas.concat(icon.imageMatrix)
                        icon.drawable?.draw(canvas)
                    }
                } else {
                    val color = if (source === lastSelection) lastArtworkTint else 0
                    val reference = staticIcon?.drawable
                    if (frameTint != color || reference !== tintSource) {
                        frameTint = color
                        tintSource = reference
                        framePaint.colorFilter = if (color != 0)
                            TabIconTint.artworkFilter(reference, source.resources, color) else null
                    }
                    canvas.drawBitmap(frame, iconBounds.left.toFloat(), iconBounds.top.toFloat(), framePaint)
                }
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

    private inner class TabLabel(private val source: View, label: String, description: String) : TextView(root.context) {
        private val defaultTextSize = textSize

        init {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            includeFontPadding = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 0)
            setOnClickListener { click(source) }
        }

        fun updateStyle(night: Boolean) {
            val native = title(source)
            val color = if (isSelected) GlassConfig.selectedIconColor(accent)
            else native?.currentTextColor ?: if (night) 0xFFF2F2F2.toInt() else 0xFF222222.toInt()
            if (currentTextColor != color) setTextColor(color)
            val size = (native?.textSize ?: defaultTextSize) * GlassConfig.tabItemSizes.textOnlyScale()
            if (size > 0f && textSize != size) setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            if (native != null && typeface !== native.typeface) typeface = native.typeface
        }
    }
}
