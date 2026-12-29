package io.github.liuran001.mmliquidglass

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RelativeLayout

internal class GlassBackdropSurface(
    parent: ViewGroup, page: ViewGroup, extremeMode: Boolean, night: Boolean,
) : FrameLayout(parent.context) {
    private val relativeParent = parent is RelativeLayout
    private var failure = false
    private val standard: LiquidGlassPanel?
    private val host: LiquidGlassHostLayout?
    private val extreme: GlasmioPanel?
    private val appearance = if (extremeMode) null else StandardGlassAppearance(this, page)
    private var dark = night

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        clipChildren = false
        clipToPadding = false
        if (extremeMode) {
            standard = null
            host = null
            extreme = GlasmioPanel(context, page, night, {}, {
                failure = true
                LiquidGlassModule.logErr("Glass background failed", it)
            }, backgroundOnly = true)
            addView(extreme, LayoutParams(-1, -1))
        } else {
            extreme = null
            val panel = LiquidGlassPanel(context, page, resources.displayMetrics.density, night).apply {
                useAppTuning()
            }
            standard = panel
            host = LiquidGlassHostLayout(context, page, null).apply {
                setupShadow(resources.displayMetrics.density, night)
                clipChildren = false
                clipToPadding = false
                addView(panel, LayoutParams(-1, -1))
                setGlassTuner(object : LiquidGlassHostLayout.GlassTuner {
                    override fun onSize(width: Int, height: Int, radius: Float) { panel.invalidate() }
                    override fun onTheme(dark: Boolean) { panel.setTheme(dark) }
                })
            }
            addView(host, LayoutParams(-1, -1))
        }
    }

    @JvmOverloads
    fun place(left: Int, top: Int, width: Int, height: Int, night: Boolean, adaptive: Boolean = false) {
        val pad = host?.shadowPad() ?: 0
        val nextWidth = width + 2 * pad
        val nextHeight = height + 2 * pad
        val current = layoutParams as? ViewGroup.MarginLayoutParams
        if (current == null || current.width != nextWidth || current.height != nextHeight ||
            current.leftMargin != left - pad || current.topMargin != top - pad) {
            val params = if (relativeParent) RelativeLayout.LayoutParams(nextWidth, nextHeight).apply {
                addRule(RelativeLayout.ALIGN_PARENT_LEFT)
                addRule(RelativeLayout.ALIGN_PARENT_TOP)
            } else LayoutParams(nextWidth, nextHeight)
            layoutParams = params.apply {
                leftMargin = left - pad
                topMargin = top - pad
            }
        }
        updateAppearance(pad, width, height, night, adaptive)
    }

    fun placeAfterLayout(left: Int, top: Int, width: Int, height: Int, night: Boolean): Boolean {
        val pad = host?.shadowPad() ?: 0
        val drawLeft = left - pad
        val drawTop = top - pad
        val drawWidth = width + 2 * pad
        val drawHeight = height + 2 * pad
        if (isLayoutRequested || measuredWidth != drawWidth || measuredHeight != drawHeight) {
            measure(View.MeasureSpec.makeMeasureSpec(drawWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(drawHeight, View.MeasureSpec.EXACTLY))
        }
        if (isLayoutRequested || this.left != drawLeft || this.top != drawTop ||
            this.width != drawWidth || this.height != drawHeight) {
            layout(drawLeft, drawTop, drawLeft + drawWidth, drawTop + drawHeight)
        }
        updateAppearance(pad, width, height, night, false)
        return drawnAtSize(drawWidth, drawHeight)
    }

    private fun updateAppearance(pad: Int, width: Int, height: Int, night: Boolean, adaptive: Boolean) {
        val resolved = appearance?.resolve(pad, pad, width, height, night, adaptive) ?: night
        if (dark != resolved) {
            dark = resolved
            standard?.setTheme(resolved)
            host?.syncExternalTheme(resolved)
        }
        extreme?.setAdaptiveAppearance(adaptive)
        extreme?.updateButton(night)
    }

    fun drawn(): Boolean = drawnAtSize(layoutParams?.width, layoutParams?.height)

    private fun drawnAtSize(expectedWidth: Int?, expectedHeight: Int?): Boolean = isLaidOut && !isLayoutRequested &&
        width == expectedWidth && height == expectedHeight &&
        (standard?.hasDrawnGlass() == true || extreme?.hasDrawnSurface == true)
    fun failed(): Boolean = failure || standard?.isRenderingSupported() == false
    fun lockStandardTheme() { host?.syncExternalTheme(dark) }
    fun setSamplingEnabled(enabled: Boolean) {
        standard?.setSamplingEnabled(enabled)
        extreme?.setSamplingEnabled(enabled)
    }
    fun close() { appearance?.close(); (parent as? ViewGroup)?.removeView(this) }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = false
}
