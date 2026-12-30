package io.github.liuran001.mmliquidglass.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.IosPageHorizontalPadding
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.progressiveBlurBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.scrollEdgeContentFade
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioPageBody
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderCollapse
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderScrollEdgeState
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioTopBar

@Composable
internal fun ManagerPinnedListPage(
    title: String,
    bottomPadding: Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(10.dp),
    onNavigateBack: (() -> Unit)? = null,
    navigateBackContentDescription: String = "Back",
    actions: @Composable RowScope.() -> Unit = {},
    backgroundColor: Color? = null,
    list: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val collapse = rememberGlasmioHeaderCollapse(list)
    val scrollEdge = rememberGlasmioHeaderScrollEdgeState(list)
    val blurProgress = remember(scrollEdge) { { scrollEdge.value } }
    val blurActive by remember(scrollEdge) { derivedStateOf { scrollEdge.value > 0f } }
    val header = WindowInsets.statusBars.union(WindowInsets.captionBar.only(WindowInsetsSides.Top))
    val headerTop = header.asPaddingValues().calculateTopPadding()
    val headerHeight = headerTop + 62.dp
    val padding = PaddingValues(
        start = IosPageHorizontalPadding,
        end = IosPageHorizontalPadding,
        top = headerHeight + 10.dp,
        bottom = bottomPadding + 24.dp,
    )
    val colors = LocalGlassColors.current
    val pageColor = if (LocalCustomBackground.current != null) Color.Transparent
        else backgroundColor ?: colors.groupedBackground
    val pageBackdrop = rememberLayerBackdrop()
    val toolbarBackdrop = rememberCombinedBackdrop(LocalGlassBackdrop.current, pageBackdrop)
    Box(Modifier.fillMaxSize()) {
        GlasmioPageBody(contentPadding = padding, scrollBarState = list, backgroundColor = pageColor, backdrop = pageBackdrop) { insets ->
            CompositionLocalProvider(LocalContentColor provides colors.content) {
                LazyColumn(
                    Modifier.fillMaxSize().scrollEdgeContentFade(
                        blurProgress, headerHeight, headerTop,
                        solidBackgroundColor = pageColor.takeIf { it.alpha == 1f } ?: Color.Unspecified,
                    ),
                    state = list, contentPadding = insets, verticalArrangement = verticalArrangement,
                ) {
                    item(key = "manager-large-title") {
                        Text(title, Modifier.graphicsLayer { alpha = 1f - collapse }.padding(horizontal = 4.dp, vertical = 6.dp),
                            style = IosTypography.largeTitle, fontWeight = FontWeight.Bold, color = colors.content)
                    }
                    content()
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(headerHeight + 34.dp)
            .progressiveBlurBackdrop(toolbarBackdrop, active = blurActive, alpha = blurProgress))
        CompositionLocalProvider(LocalGlassBackdrop provides toolbarBackdrop) {
            GlasmioTopBar(
                title = title,
                modifier = Modifier.fillMaxWidth().windowInsetsPadding(header).align(Alignment.TopCenter),
                collapseProgress = collapse,
                navigation = onNavigateBack?.let { back ->
                    { GlasmioIconButton(back) { SfIcon(SfSymbol.ChevronBack, navigateBackContentDescription, mirrored = true) } }
                },
                actions = actions,
            )
        }
    }
}
