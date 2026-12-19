package io.github.liuran001.mmliquidglass.ui.util

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import io.github.liuran001.mmliquidglass.ui.component.liquid.rememberCombinedBackdrop
import io.github.liuran001.mmliquidglass.ui.component.miuixWallpaperBarAlpha
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalWallpaperBackdrop
import io.github.liuran001.mmliquidglass.ui.theme.interfaceSurface
import io.github.liuran001.mmliquidglass.ui.theme.isInDarkTheme
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.shader.isRenderEffectSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun rememberBlurBackdrop(enableBlur: Boolean, surface: Color? = null): LayerBackdrop? {
    if (!enableBlur || !isRenderEffectSupported()) return null
    val surfaceColor = surface ?: MiuixTheme.colorScheme.surface
    return rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
}

@Composable
internal fun barBackdrop(content: LayerBackdrop?): Backdrop? {
    val wallpaper = LocalWallpaperBackdrop.current
    return if (content != null && wallpaper != null) rememberCombinedBackdrop(wallpaper, content) else content
}

@Composable
internal fun miuixBarSurface(color: Color = MiuixTheme.colorScheme.surfaceContainer): Color {
    val tint = if (LocalCustomBackground.current != null) {
        color.copy(alpha = miuixWallpaperBarAlpha(isInDarkTheme()))
    } else color
    return interfaceSurface(tint)
}

@Composable
internal fun isMiuixTopBarCollapsed(scrollBehavior: ScrollBehavior): Boolean =
    remember(scrollBehavior) {
        derivedStateOf { scrollBehavior.state.collapsedFraction > 0.01f }
    }.value

@Composable
internal fun MiuixTopBarSurface(
    contentBackdrop: LayerBackdrop?,
    collapsed: Boolean,
    content: @Composable (Color) -> Unit,
) {
    val backdrop = barBackdrop(contentBackdrop)
    val tint = miuixBarSurface()
    BlurredBar(backdrop = backdrop, blurActive = collapsed, surface = tint) {
        content(if (collapsed && backdrop == null) tint else Color.Transparent)
    }
}

@Composable
fun BlurredBar(
    backdrop: Backdrop?,
    blurActive: Boolean = true,
    surface: Color? = null,
    content: @Composable () -> Unit,
) {
    val tint = surface ?: MiuixTheme.colorScheme.surface
    Box(
        modifier = if (blurActive && backdrop != null) {
            Modifier.textureBlur(
                backdrop = backdrop,
                shape = RectangleShape,
                blurRadius = 25f,
                colors = BlurColors(
                    blendColors = listOf(
                        BlendColorEntry(color = tint.copy(alpha = tint.alpha * 0.87f)),
                    ),
                ),
            )
        } else {
            Modifier
        },
    ) {
        content()
    }
}
