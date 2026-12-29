package io.github.liuran001.mmliquidglass

import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.ceil

internal class SpotifyMiniPlayer(
    private val stack: View,
    private val content: FrameLayout,
    private val foreground: View,
    private val page: ViewGroup,
    private val extreme: Boolean,
) {
    private var surface: GlassBackdropSurface? = null
    private var background: Drawable? = null
    private var nativeAlpha = 255
    private var baseline = stack.translationY
    private var offset = 0f
    private var deadline = 0L
    private var glassFailed = false
    private var announced = false

    fun matches(stack: View, foreground: View) = this.stack === stack && this.foreground === foreground && foreground.parent === content

    fun resume() {
        if (deadline != 0L) deadline = SystemClock.uptimeMillis() + 2000L
    }

    fun sync(glassTop: Float?) {
        if (glassTop == null || !foreground.isLaidOut || foreground.isLayoutRequested) return
        if (stack.translationY != baseline - offset) {
            baseline = stack.translationY
            offset = 0f
        }
        val scale = (stack.parent as? View)?.let(BottomClearance::scaleY) ?: 1f
        val naturalBottom = BottomClearance.edge(foreground, foreground.height) + offset * scale
        val extra = GlassConfig.spotifyPlayerLiftDp * stack.resources.displayMetrics.density
        offset = ceil(BottomClearance.lift(naturalBottom, glassTop, scale, extra))
        val translation = baseline - offset
        if (stack.translationY != translation) stack.translationY = translation
        if (glassFailed) return

        try {
            if (surface == null && foreground.background == null) return
            val glass = surface ?: GlassBackdropSurface(content, page, extreme, true).also {
                it.lockStandardTheme()
                surface = it
                val layoutSize = if (extreme) 1 else 0
                content.addView(it, content.indexOfChild(foreground), FrameLayout.LayoutParams(layoutSize, layoutSize))
                deadline = SystemClock.uptimeMillis() + 2000L
            }
            val drawn = if (extreme) {
                glass.place(foreground.left, foreground.top, foreground.width, foreground.height, true)
                glass.drawn()
            } else {
                glass.placeAfterLayout(foreground.left, foreground.top, foreground.width, foreground.height, true)
            }
            if (glass.failed() || (!drawn && deadline != 0L && SystemClock.uptimeMillis() >= deadline))
                error("player background did not render")
            if (!drawn) return
            deadline = 0L
            val native = checkNotNull(foreground.background)
            if (background !== native) {
                restoreBackground()
                background = native
                nativeAlpha = native.alpha
            } else if (native.alpha != 0) nativeAlpha = native.alpha
            if (native.alpha != 0) native.alpha = 0
            check(native.alpha == 0) { "player background did not become transparent" }
            if (!announced) {
                announced = true
                LiquidGlassModule.log(Log.INFO, "Spotify mini-player glass ready: extreme=$extreme " +
                    "stackHeight=${stack.height} controlsHeight=${foreground.height} bottom=$naturalBottom glassTop=$glassTop lift=$offset")
            }
        } catch (error: Throwable) {
            removeGlass()
            glassFailed = true
            LiquidGlassModule.logErr("Spotify mini-player native background retained", error)
        }
    }

    private fun restoreBackground() {
        background?.let { if (it.alpha == 0) it.alpha = nativeAlpha }
        background = null
    }

    private fun removeGlass() {
        surface?.close(); surface = null
        restoreBackground()
        deadline = 0L
    }

    fun close() {
        removeGlass()
        if (stack.translationY == baseline - offset) stack.translationY = baseline
        offset = 0f
    }
}
