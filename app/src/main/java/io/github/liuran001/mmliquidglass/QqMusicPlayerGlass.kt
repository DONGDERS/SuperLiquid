package io.github.liuran001.mmliquidglass

import android.content.res.Configuration
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

internal class QqMusicPlayerGlass(private val dock: QqMusicDock, private val extreme: Boolean) {
    private var surface: GlassBackdropSurface? = null
    private var background: View? = null
    private var hidden = false
    private var disabled = false
    private var deadline = 0L
    private val playerPosition = IntArray(2)
    private val artPosition = IntArray(2)
    private val contentPosition = IntArray(2)

    fun update(forceDark: Boolean) {
        if (disabled) return
        val player = dock.player as? FrameLayout ?: return
        if (!player.isShown) { reset(); return }
        val art = find(player, "gc3") ?: run { reset(); return }
        val content = find(player, "gce") ?: run { reset(); return }
        if (background !== art) reset()
        if (surface != null && surface?.parent !== player) reset()
        if (!content.isShown) { reset(); return }
        if (art.visibility != View.VISIBLE && !(hidden && art.visibility == View.INVISIBLE)) {
            reset()
            return
        }
        if (art.width <= 0 || art.height <= 0 || content.width <= 0) return
        background = art
        val night = forceDark || player.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val glass = surface ?: GlassBackdropSurface(player, dock.page, extreme, night).also {
            surface = it
            deadline = SystemClock.uptimeMillis() + 1800L
            player.addView(it, 0, FrameLayout.LayoutParams(1, 1))
        }
        player.getLocationInWindow(playerPosition)
        art.getLocationInWindow(artPosition)
        content.getLocationInWindow(contentPosition)
        val left = maxOf(artPosition[0], contentPosition[0])
        val right = minOf(artPosition[0] + art.width, contentPosition[0] + content.width)
        if (right <= left) { reset(); return }
        glass.place(left - playerPosition[0], artPosition[1] - playerPosition[1], right - left, art.height, night)
        if (glass.failed() || (!glass.drawn() && SystemClock.uptimeMillis() > deadline)) {
            reset()
            disabled = true
            return
        }
        if (glass.drawn()) {
            if (art.visibility == View.VISIBLE) {
                art.visibility = View.INVISIBLE
                hidden = true
            }
        } else player.postInvalidateOnAnimation()
    }

    private fun reset() {
        surface?.close()
        surface = null
        if (hidden && background?.visibility == View.INVISIBLE) background?.visibility = View.VISIBLE
        background = null
        hidden = false
    }

    fun close() { reset() }

    private fun find(parent: ViewGroup, name: String): View? {
        val resource = parent.resources.getIdentifier(name, "id", "com.tencent.qqmusic")
        return if (resource == 0) null else parent.findViewById(resource)
    }
}
