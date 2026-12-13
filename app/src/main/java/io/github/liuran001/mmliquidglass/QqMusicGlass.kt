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
    private val rootPosition = IntArray(2)
    private var standard: LiquidGlassInstaller.StandardTabBinding? = null
    private var extreme: GlasmioNavigationInstaller? = null
    private val player = QqMusicPlayerGlass(dock, extremeMode)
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
    fun update(dock: QqMusicDock, count: Int, selection: Int, videoPage: Boolean) {
        try { player.update(videoPage) }
        catch (failure: Throwable) {
            player.close()
            throw failure
        }
        root.getLocationInWindow(rootPosition)
        val insets = root.rootWindowInsets
        val nav = insets?.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.navigationBars() or
            android.view.WindowInsets.Type.mandatorySystemGestures())?.bottom ?: 0
        val safeBottom = (root.height - nav).coerceAtLeast(1)
        val stockBottom = (BottomClearance.edge(dock.row, dock.row.height) - rootPosition[1] + dock.liftInWindow())
            .roundToInt().coerceAtMost(safeBottom)
        val bottom = (stockBottom - offset(GlassConfig.barOffsetDp)).coerceIn(1, safeBottom)
        val offsetX = offset(GlassConfig.barOffsetXDp)
        val scale = GlassConfig.pillScale.takeIf { it.isFinite() }?.coerceIn(.1f, 3f) ?: 1f
        val widthScale = GlassConfig.widthScale.takeIf { it.isFinite() }?.coerceIn(.5f, 1.2f) ?: 1f
        val night = videoPage || root.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val reserve = if (extremeMode) (24f * density).roundToInt()
            else 2 * LiquidGlassInstaller.standardTabSideInset(density)
        val maxWidth = (root.width - reserve).coerceAtLeast(1)
        val width = ((82f * count + 8f) * density * scale * widthScale).roundToInt().coerceIn(1, maxWidth)
        val height = (dock.row.height * scale).roundToInt().coerceIn(1, bottom)
        val geometry = "mode=${if (extremeMode) "extreme" else "standard"} " +
            "size=${width}x$height top=${bottom - height} bottom=$bottom " +
            "stockBottom=$stockBottom nav=$nav offset=${GlassConfig.barOffsetDp} video=$videoPage dark=$night"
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
        }
    }

    fun diagnostics(): String = standard?.diagnostics()
        ?: "extreme failed=${failed()} drawn=${drawn()}"

    fun awaitNative(tab: QqMusicTab) { standard?.awaitNativeSelection(tab) }
    fun failed(): Boolean = standard?.isFailed() == true || extreme?.hasFailed() == true
    fun drawn(): Boolean = standard?.hasDrawn() == true ||
        (extreme?.activePanel() as? GlasmioPanel)?.hasDrawnNavigation == true
    fun topInWindow(): Float? = standard?.topInWindow()
        ?: (extreme?.activePanel() as? GlasmioPanel)?.navigationTopInWindow()
    fun close() {
        player.close()
        standard?.close()
        extreme?.close()
        root.removeView(layer)
    }
}
