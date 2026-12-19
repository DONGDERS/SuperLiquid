package io.github.liuran001.mmliquidglass.ui.util

import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.nav.runtime.NavChange
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition

internal val WallpaperNavTransition = navGraphicsTransition(opaqueDepth = 1f) { page ->
    val progress = page.relativeDepth.coerceIn(-1f, 1f)
    val direction = if (page.layoutDirection == LayoutDirection.Rtl) -1 else 1
    val distance = if (progress <= 0f) -progress else -progress / 4f
    translationX = (direction * page.layoutSize.width * distance).roundToInt().toFloat()
    if (progress > 0f) {
        alpha = when {
            page.gesture == null && (page.change is NavChange.Push || page.change is NavChange.MultiPush) -> 0f
            else -> 1f - progress
        }
    }
}
