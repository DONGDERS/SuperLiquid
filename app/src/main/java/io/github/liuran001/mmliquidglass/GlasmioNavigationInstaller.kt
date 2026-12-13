package io.github.liuran001.mmliquidglass

import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
import io.github.neoruaa.glasmio.icons.SfSymbol
import kotlin.math.roundToInt

/** Uses the same tab cells as the standard installer, without moving them. */
internal class GlasmioNavigationInstaller(
    private val container: FrameLayout,
    private val page: ViewGroup,
    private var row: ViewGroup,
) {
    private var panel: GlasmioPanel? = null
    private var failed = false
    private var items = emptyList<GlasmioTabItem<View>>()

    fun hasFailed(): Boolean = failed

    fun activePanel(): View? = panel?.takeIf { !failed && it.visibility == View.VISIBLE && it.isLaidOut && it.width > 0 && it.height > 0 }

    fun setSamplingEnabled(enabled: Boolean) { panel?.setSamplingEnabled(enabled) }

    fun bindRow(next: ViewGroup) {
        if (row !== next) TabIconTint.clear(row)
        row = next
    }

    @JvmOverloads
    fun show(
        requested: Boolean,
        active: Boolean,
        night: Boolean,
        bottom: Int,
        offsetX: Int,
        widthScale: Float,
        scale: Float,
        selection: Int = TabBarBridge.selectedIndex(row),
        fitHost: Boolean = false,
        adaptive: Boolean = false,
    ): Boolean {
        if (!requested || failed) {
            close()
            if (!requested) failed = false
            return false
        }
        if (!active || container.width <= 0) {
            panel?.visibility = View.INVISIBLE
            return false
        }
        val cells = (0 until TabBarBridge.tabCount(row)).mapNotNull { TabBarBridge.tabAt(row, it) }
        if (cells.isEmpty() || cells.any { it.width == 0 || it.height == 0 }) {
            panel?.visibility = View.INVISIBLE
            return false
        }
        if (cells.size != items.size || cells.indices.any { cells[it] !== items[it].key }) {
            items = cells.map { cell ->
                val label = cell.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: RuntimeTabCatalog.label(cell)
                GlasmioTabItem(cell, label, SfSymbol.House, label)
            }
        }
        val selected = if (selection >= 0) TabBarBridge.tabAt(row, selection) else null
        val accent = if (LiquidGlassModule.app() == HostApp.NETEASE) HostApp.NETEASE.accentOverride.takeIf { it != 0 }
            else selected?.let { RuntimeTabCatalog.titleView(it)?.currentTextColor }
        val content = cells.firstOrNull { it !== selected }?.let { RuntimeTabCatalog.titleView(it)?.currentTextColor }

        val density = container.resources.displayMetrics.density
        val qqHost = if (fitHost && LiquidGlassModule.app() == HostApp.QQ) container as? LiquidGlassHostLayout else null
        val fitQq = qqHost != null
        val reserve = if (fitHost) container.paddingLeft + container.paddingRight
            else (24 * density).roundToInt()
        val maxWidth = (container.width - reserve).coerceAtLeast(1)
        val width = if (qqHost != null) {
            // Use the width requested by hugContentWidth, not a transient
            // full-width host measurement during a native tab rebuild.
            val contentWidth = (qqHost.layoutParams?.width ?: 0) - qqHost.shadowPad() * 2
            if (contentWidth <= 0) {
                panel?.visibility = View.INVISIBLE
                return false
            }
            minOf(contentWidth, maxWidth)
        } else if (fitHost) maxWidth else
            ((82 * items.size + 8) * density * widthScale).roundToInt().coerceIn(1, maxWidth)
        val height = if (fitQq && row.height > 0) row.height
            else (NavigationBarSurfaceHeight.value * density).roundToInt().coerceAtLeast(1)
        // Match the resting bar to the row while leaving room for the lifted lens.
        val outset = if (fitQq) PublishGlassButton.dragOutset(container.context, minOf(width, height)) else 0
        val frameWidth = width + 2 * outset
        val frameHeight = height + 2 * outset
        // QQ's native Tab starts at the host's top padding. Let the animation
        // frame overhang both edges without contributing its outset to WRAP_CONTENT.
        val gravity = (if (fitQq) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
        val frameTopMargin = if (fitQq) -outset else 0
        val frameBottomMargin = if (fitQq) -outset else bottom - outset
        try {
            val view = panel ?: GlasmioPanel(container.context, page, night, { cell ->
                if (cell.parent === row && cell.visibility == View.VISIBLE && cell.isEnabled) {
                    NativeTabClick.forward(cell)
                    if (cell !is QqMusicTab) LiquidGlassInstaller.requestSelectionSync()
                }
            }, ::fail)
                .also {
                    panel = it
                    it.setAdaptiveAppearance(adaptive)
                    it.updateNavigationGeometry(height, outset)
                    it.update(items, selected, night, accent, content, tintOwner = row)
                    container.addView(it, FrameLayout.LayoutParams(frameWidth, frameHeight, gravity).apply {
                        topMargin = frameTopMargin
                        bottomMargin = frameBottomMargin
                    })
                    if (!failed) LiquidGlassModule.log(Log.INFO, "Glasmio navigation installed: surface=${width}x$height, outset=$outset")
                }
            if (failed) return false
            val lp = view.layoutParams as FrameLayout.LayoutParams
            if (lp.width != frameWidth || lp.height != frameHeight || lp.gravity != gravity ||
                lp.topMargin != frameTopMargin || lp.bottomMargin != frameBottomMargin) {
                lp.width = frameWidth
                lp.height = frameHeight
                lp.gravity = gravity
                lp.topMargin = frameTopMargin
                lp.bottomMargin = frameBottomMargin
                view.layoutParams = lp
            }
            view.pivotX = frameWidth / 2f
            view.pivotY = (height + outset).toFloat()
            view.translationX = offsetX.toFloat()
            view.scaleX = scale
            view.scaleY = scale
            view.updateNavigationGeometry(height, outset)
            view.setAdaptiveAppearance(adaptive)
            view.update(items, selected, night, accent, content, tintOwner = row)
            view.visibility = View.VISIBLE
            return true
        } catch (error: Throwable) {
            fail(error)
            return false
        }
    }

    private fun fail(error: Throwable) {
        if (failed) return
        failed = true
        LiquidGlassModule.logErr("Glasmio navigation failed; using full standard bar", error)
        container.post { if (failed) close() }
        container.invalidate()
    }

    fun close() {
        panel?.let {
            TabIconTint.clear(row)
            container.removeView(it)
        }
        panel = null
    }
}
