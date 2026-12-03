package io.github.liuran001.mmliquidglass

import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Host geometry only; both modes use the existing shared renderers. */
internal class QqMusicGlass(private val root: FrameLayout, dock: QqMusicDock, val extremeMode: Boolean) {
    private val layer = FrameLayout(root.context).apply { clipChildren = false; clipToPadding = false }
    private val strip = LinearLayout(root.context).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
    private val stockPosition = IntArray(2)
    private val rootPosition = IntArray(2)
    private var standard: LiquidGlassInstaller.StandardTabBinding? = null
    private var extreme: GlasmioNavigationInstaller? = null
    private val player = QqMusicPlayerGlass(dock, extremeMode)
    private val video = QqMusicVideoLayout(root, dock)
    private var barTopInWindow = 0
    private var reportedGeometry = ""
    private val density = root.resources.displayMetrics.density

    init {
        root.addView(layer, FrameLayout.LayoutParams(-1, -1))
        try {
            if (extremeMode) extreme = LiquidGlassInstaller.installGlasmio(layer, dock.page, strip)
            else standard = LiquidGlassInstaller.installStandardTabs(layer, strip, dock.page)
                ?: error("standard installer unavailable")
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    fun replace(tabs: List<QqMusicTab>) {
        strip.removeAllViews()
        tabs.forEach { strip.addView(it, LinearLayout.LayoutParams(0, -1, 1f)) }
        standard?.onTabsChanged()
    }

    private fun offset(dp: Int): Int = (dp.coerceIn(-120, 120) * density).roundToInt()
    fun update(dock: QqMusicDock, count: Int, selection: Int) {
        try { player.update() }
        catch (failure: Throwable) {
            player.close()
            throw failure
        }
        dock.row.getLocationInWindow(stockPosition)
        root.getLocationInWindow(rootPosition)
        val insets = root.rootWindowInsets
        val nav = insets?.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars() or
            android.view.WindowInsets.Type.mandatorySystemGestures())?.bottom ?: 0
        val safeBottom = (root.height - nav).coerceAtLeast(1)
        val stockBottom = (stockPosition[1] - rootPosition[1] + dock.row.height + dock.appliedLift)
            .coerceAtMost(safeBottom)
        val bottom = (stockBottom - offset(GlassConfig.barOffsetDp)).coerceIn(1, safeBottom)
        val offsetX = offset(GlassConfig.barOffsetXDp)
        val scale = GlassConfig.pillScale.takeIf { it.isFinite() }?.coerceIn(.1f, 3f) ?: 1f
        val widthScale = GlassConfig.widthScale.takeIf { it.isFinite() }?.coerceIn(.5f, 1.2f) ?: 1f
        val night = root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val reserve = if (extremeMode) (24f * density).roundToInt()
            else 2 * LiquidGlassInstaller.standardTabSideInset(density)
        val maxWidth = (root.width - reserve).coerceAtLeast(1)
        val width = ((82f * count + 8f) * density * scale * widthScale).roundToInt().coerceIn(1, maxWidth)
        val height = (dock.row.height * scale).roundToInt().coerceIn(1, bottom)
        barTopInWindow = rootPosition[1] + bottom - height
        val geometry = "mode=${if (extremeMode) "extreme" else "standard"} " +
            "size=${width}x$height top=${bottom - height} bottom=$bottom " +
            "stockBottom=$stockBottom nav=$nav offset=${GlassConfig.barOffsetDp}"
        if (reportedGeometry != geometry) {
            reportedGeometry = geometry
            LiquidGlassModule.log(android.util.Log.INFO, "QQMusicNav geometry $geometry")
        }
        standard?.layout(((root.width - width) / 2 + offsetX).coerceIn(0, root.width - width),
            bottom - height, width, height, night)
        extreme?.let {
            // Glasmio records these cells directly; no second visible Android strip.
            if (strip.width != width || strip.height != height || strip.isLayoutRequested) {
                strip.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                strip.layout(0, 0, width, height)
            }
            it.show(true, true, night, root.height - bottom, offsetX, widthScale, scale, selection)
            it.activePanel()?.let { panel ->
                panel.getLocationInWindow(stockPosition)
                barTopInWindow = stockPosition[1]
            }
        }
    }

    fun adjustVideo() { video.update(barTopInWindow) }

    fun diagnostics(): String = standard?.diagnostics()
        ?: "extreme failed=${failed()} drawn=${drawn()} top=$barTopInWindow"

    fun awaitNative(tab: QqMusicTab) { standard?.awaitNativeSelection(tab) }
    fun failed(): Boolean = standard?.isFailed() == true || extreme?.hasFailed() == true
    fun drawn(): Boolean = standard?.hasDrawn() == true ||
        (extreme?.activePanel() as? GlasmioPanel)?.hasDrawnNavigation == true
    fun close() {
        video.close()
        player.close()
        standard?.close()
        extreme?.close()
        root.removeView(layer)
    }
}
