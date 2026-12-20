package io.github.liuran001.mmliquidglass.ui.component

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.LocalUiMode
import io.github.liuran001.mmliquidglass.ui.UiMode
import io.github.neoruaa.glasmio.core.LocalGlassColors
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun StartupTransition(ready: Boolean, content: @Composable () -> Unit) {
    val background = when (LocalUiMode.current) {
        UiMode.Miuix -> MiuixTheme.colorScheme.surface
        UiMode.Material -> MaterialTheme.colorScheme.background
        UiMode.LiquidGlass -> LocalGlassColors.current.groupedBackground
    }
    val foreground = when (LocalUiMode.current) {
        UiMode.Miuix -> MiuixTheme.colorScheme.onSurface
        UiMode.Material -> MaterialTheme.colorScheme.onBackground
        UiMode.LiquidGlass -> LocalGlassColors.current.content
    }
    Crossfade(
        targetState = ready,
        modifier = Modifier.fillMaxSize(),
        label = "startup",
    ) { loaded ->
        if (loaded) {
            content()
        } else {
            Column(
                modifier = Modifier.fillMaxSize().background(background),
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_logo),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(foreground),
                    modifier = Modifier.size(96.dp),
                )
                Text(
                    text = stringResource(R.string.app_name),
                    color = foreground,
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
    }
}
