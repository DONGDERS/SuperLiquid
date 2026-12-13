package io.github.liuran001.mmliquidglass.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackgroundImage
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedListPage
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderCollapse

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
    if (LocalCustomBackground.current == null) {
        GlasmioPinnedListPage(
            title, bottomPadding = bottomPadding, listState = list, verticalArrangement = verticalArrangement,
            onNavigateBack = onNavigateBack, navigateBackContentDescription = navigateBackContentDescription,
            actions = actions, backgroundColor = backgroundColor, content = content,
        )
        return
    }
    val collapse = rememberGlasmioHeaderCollapse(list)
    GlasmioPinnedPage(
        title = title, bottomPadding = bottomPadding, actions = actions,
        onNavigateBack = onNavigateBack, navigateBackContentDescription = navigateBackContentDescription,
        backgroundColor = null,
        background = { CustomBackgroundImage(Modifier.matchParentSize()) },
        collapseProgress = collapse, topBarBlurProgress = 0f,
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = padding,
            verticalArrangement = verticalArrangement) {
            item(key = "manager-large-title") {
                Text(title, Modifier.graphicsLayer { alpha = 1f - collapse }.padding(horizontal = 4.dp, vertical = 6.dp),
                    style = IosTypography.largeTitle, fontWeight = FontWeight.Bold, color = LocalGlassColors.current.content)
            }
            content()
        }
    }
}
