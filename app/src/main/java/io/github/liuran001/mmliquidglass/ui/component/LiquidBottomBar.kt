package io.github.liuran001.mmliquidglass.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBarWithTrailingItem
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.icons.SfSymbol

@Composable
internal fun LiquidBottomBar(
    selected: Int,
    select: (Int) -> Unit,
    backdrop: Backdrop,
    searchProgress: State<Float>,
    searchActive: Boolean,
    openSearch: () -> Unit,
    onSearchBounds: (Rect) -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val blocked = searchActive || searchProgress.value > 0f
    Box(Modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        .padding(start = 20.dp, end = 20.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        GlasmioNavigationBarWithTrailingItem(
            items = listOf(
                GlasmioTabItem(0, stringResource(R.string.nav_home), SfSymbol.House),
                GlasmioTabItem(1, stringResource(R.string.nav_apps), SfSymbol.Layers),
                GlasmioTabItem(2, stringResource(R.string.nav_settings), SfSymbol.Gearshape),
            ),
            trailingItem = GlasmioTabItem(3, stringResource(R.string.apps_search), SfSymbol.Search),
            selectedKey = selected,
            onSelected = { if (!blocked) { if (it == 3) openSearch() else select(it) } },
            onExpand = {},
            compactProgress = rememberUpdatedState(0f),
            onItemBoundsChanged = { key, bounds -> if (key == 3 && !blocked) onSearchBounds(bounds) },
            modifier = Modifier.fillMaxWidth()
                .then(if (blocked) Modifier.clearAndSetSemantics {} else Modifier)
                .graphicsLayer {
                    val progress = searchProgress.value.coerceIn(0f, 1f)
                    alpha = 1f - progress
                    val scale = 1f - 0.08f * progress
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 1f)
                },
            backdrop = backdrop,
        )
    }
}
