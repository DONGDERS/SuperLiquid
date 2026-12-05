package io.github.liuran001.mmliquidglass

import android.graphics.Canvas
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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
    private var failed = false

    init {
        if (extreme) {
            navigation = GlasmioPanel(root.context, page, night, ::click, { error ->
                failed = true
                val hostKey = if (LiquidGlassModule.app() == HostApp.IDLEFISH) "idlefish" else "xhs"
                LiquidGlassModule.logErr("$hostKey: extreme Tab renderer failed", error)
                root.postInvalidateOnAnimation()
            }, navigationTextOnly = !idlefish).also { host.addView(it, FrameLayout.LayoutParams(-1, -1)) }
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
        if (items != nextItems) {
            cells = next.toList()
            items = nextItems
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
        if (!extreme) {
            row?.let { strip ->
                for (index in cells.indices) {
                    val source = cells[index]
                    val tab = strip.getChildAt(index)
                    val isSelected = source === selected
                    if (tab is NativeTab && (tab.isSelected != isSelected || source.isDirty)) tab.invalidate()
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
        if (cell in cells && cell.isAttachedToWindow && cell.isEnabled) NativeTabClick.forward(cell)
        root.postInvalidateOnAnimation()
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

    private inner class NativeTab(private val source: View, description: String) : View(root.context) {
        init {
            contentDescription = description
            setOnClickListener {
                standard?.awaitNativeSelection(this)
                click(source)
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (source.width <= 0 || source.height <= 0 || source.visibility != View.VISIBLE) return
            val scale = minOf(1f, width.toFloat() / source.width, height.toFloat() / source.height)
            val save = canvas.save()
            try {
                canvas.translate((width - source.width * scale) / 2f, (height - source.height * scale) / 2f)
                canvas.scale(scale, scale)
                source.draw(canvas)
            } finally {
                canvas.restoreToCount(save)
            }
        }
    }

    private inner class TabLabel(private val source: View, label: String, description: String) : TextView(root.context) {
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
            val color = if (isSelected) accent
            else native?.currentTextColor ?: if (night) 0xFFF2F2F2.toInt() else 0xFF222222.toInt()
            if (currentTextColor != color) setTextColor(color)
            if (native != null) {
                if (textSize != native.textSize) setTextSize(TypedValue.COMPLEX_UNIT_PX, native.textSize)
                if (typeface !== native.typeface) typeface = native.typeface
            }
        }
    }
}
