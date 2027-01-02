package io.github.liuran001.mmliquidglass

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

internal class StandardGlassAppearance(private val parent: FrameLayout, private val page: ViewGroup) {
    private var probe: GlasmioPanel? = null
    private var result: Boolean? = null
    private var failed = false

    fun resolve(left: Int, top: Int, width: Int, height: Int, night: Boolean, enabled: Boolean): Boolean {
        if (!enabled) { close(); return night }
        if (failed) return night
        try {
            val panel = probe ?: GlasmioPanel(parent.context, page, night, {}, ::fail, onProbedDark = { dark ->
                if (result != dark) {
                    result = dark
                    parent.postInvalidateOnAnimation()
                }
            }).also {
                probe = it
                it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                it.setAdaptiveAppearance(true)
            }
            val params = panel.layoutParams as? FrameLayout.LayoutParams
            if (params == null || params.width != width || params.height != height ||
                params.leftMargin != left || params.topMargin != top) {
                val next = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
                    leftMargin = left
                    topMargin = top
                }
                if (panel.parent == null) parent.addView(panel, next) else panel.layoutParams = next
            }
            panel.updateButton(night)
        } catch (error: Throwable) {
            fail(error)
        }
        return if (failed) night else result ?: night
    }

    private fun fail(error: Throwable) {
        if (failed) return
        failed = true
        LiquidGlassModule.logErr("Standard glass adaptive theme probe failed", error)
        val broken = probe
        parent.post { if (probe === broken) close() }
    }

    fun refreshBackdrop() { probe?.refreshBackdrop() }

    fun close() {
        probe?.let(parent::removeView)
        probe = null
        result = null
    }
}
