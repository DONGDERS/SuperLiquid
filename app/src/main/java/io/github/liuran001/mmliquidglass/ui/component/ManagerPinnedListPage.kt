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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalEnableBlur
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.IosPageHorizontalPadding
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioPageBody
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage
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
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState()
    val contentAppearance = LocalGlassAppearance.current
    val navigationAppearance = contentAppearance.copy(reduceTransparency = !LocalEnableBlur.current)
    if (LocalCustomBackground.current == null) {
        val collapse = rememberGlasmioHeaderCollapse(list)
        val edge = rememberGlasmioHeaderScrollEdgeState(list)
        CompositionLocalProvider(LocalGlassAppearance provides navigationAppearance) {
            GlasmioPinnedPage(
                title, bottomPadding = bottomPadding, scrollBarState = list,
                onNavigateBack = onNavigateBack, navigateBackContentDescription = navigateBackContentDescription,
                actions = actions, backgroundColor = backgroundColor,
                collapseProgressProvider = { collapse }, topBarBlurProgressProvider = { edge.value },
            ) { insets ->
                CompositionLocalProvider(LocalGlassAppearance provides contentAppearance) {
                    LazyColumn(
                        Modifier.fillMaxSize(), state = list, verticalArrangement = verticalArrangement,
                        contentPadding = PaddingValues(
                            start = IosPageHorizontalPadding, end = IosPageHorizontalPadding,
                            top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding(),
                        ),
                    ) {
                        item(key = "manager-large-title") {
                            Text(title, Modifier.graphicsLayer { alpha = 1f - collapse }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                                style = IosTypography.largeTitle, fontWeight = FontWeight.Bold,
                                color = LocalGlassColors.current.content)
                        }
                        content()
                    }
                }
            }
        }
        return
    }
    val collapse = rememberGlasmioHeaderCollapse(list)
    val header = WindowInsets.statusBars.union(WindowInsets.captionBar.only(WindowInsetsSides.Top))
    val padding = PaddingValues(
        start = IosPageHorizontalPadding,
        end = IosPageHorizontalPadding,
        top = header.asPaddingValues().calculateTopPadding() + 72.dp,
        bottom = bottomPadding + 24.dp,
    )
    val pageBackdrop = rememberLayerBackdrop()
    val toolbarBackdrop = rememberCombinedBackdrop(LocalGlassBackdrop.current, pageBackdrop)
    Box(Modifier.fillMaxSize()) {
        GlasmioPageBody(contentPadding = padding, backgroundColor = Color.Transparent, backdrop = pageBackdrop) { insets ->
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = insets,
                verticalArrangement = verticalArrangement) {
                item(key = "manager-large-title") {
                    Text(title, Modifier.graphicsLayer { alpha = 1f - collapse }.padding(horizontal = 4.dp, vertical = 6.dp),
                        style = IosTypography.largeTitle, fontWeight = FontWeight.Bold, color = LocalGlassColors.current.content)
                }
                content()
            }
        }
        CompositionLocalProvider(
            LocalGlassBackdrop provides toolbarBackdrop,
            LocalGlassAppearance provides navigationAppearance,
        ) {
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
