package io.github.liuran001.mmliquidglass.ui.component.material

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.FabPosition
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalInterfaceOpacity

@Composable
fun ExpressiveScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = contentColorFor(containerColor),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        containerColor = if (LocalCustomBackground.current != null) Color.Transparent else containerColor,
        contentColor = contentColor,
        contentWindowInsets = contentWindowInsets,
        content = content,
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun expressiveTopAppBarColors(
    scrollBehavior: TopAppBarScrollBehavior,
): TopAppBarColors {
    val surface = materialTopBarContainerColor(scrollBehavior)
    return TopAppBarDefaults.topAppBarColors(
        containerColor = surface,
        scrolledContainerColor = surface,
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun materialTopBarContainerColor(
    scrollBehavior: TopAppBarScrollBehavior,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
): Color {
    val scrolled by remember(scrollBehavior) {
        derivedStateOf {
            scrollBehavior.state.collapsedFraction > 0.01f || scrollBehavior.state.overlappedFraction > 0.01f
        }
    }
    return materialTopBarSurfaceColor(
        color, scrolled, LocalCustomBackground.current != null, LocalInterfaceOpacity.current,
    )
}

internal fun materialTopBarSurfaceColor(
    color: Color,
    scrolled: Boolean,
    customBackground: Boolean,
    opacity: Float,
): Color = when {
    !scrolled -> Color.Transparent
    customBackground -> color.copy(alpha = color.alpha * opacity.coerceIn(0f, 1f))
    else -> color
}
