package io.github.liuran001.mmliquidglass.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.ui.GlasmioSearchToolbar
import kotlin.math.roundToInt

@Composable
internal fun liquidSearchBottomInset(): Dp = WindowInsets.navigationBars
    .union(WindowInsets(bottom = 20.dp))
    .union(WindowInsets.ime.add(WindowInsets(bottom = 8.dp)))
    .asPaddingValues().calculateBottomPadding()

@Composable
internal fun liquidSearchImeVisible(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    return remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }.value
}

@Composable
internal fun BoxScope.LiquidSearchToolbar(
    active: Boolean,
    progress: State<Float>,
    sourceBounds: Rect?,
    backdrop: Backdrop,
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val fraction = progress.value.coerceIn(0f, 1f)
    if (!active && fraction == 0f) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val source = sourceBounds?.takeIf {
        it.width > 0f && it.height > 0f &&
            it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite()
    }
    var origin by remember { mutableStateOf<Offset?>(null) }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(start = 8.dp, end = 8.dp, bottom = liquidSearchBottomInset())) {
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            GlasmioSearchToolbar(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = { onSubmit() },
                onCancel = onDismiss,
                cancelLabel = stringResource(android.R.string.cancel),
                placeholder = stringResource(R.string.apps_search_hint),
                autoFocus = active,
                enabled = active,
                morphProgress = fraction,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .onGloballyPositioned { origin = it.positionInWindow() }
                    .graphicsLayer { alpha = fraction }
                    .layout { measurable, constraints ->
                        val expandedHeight = 48.dp.roundToPx()
                        val maxWidth = constraints.maxWidth
                        val startWidth = source?.width ?: expandedHeight.toFloat()
                        val startHeight = source?.height ?: expandedHeight.toFloat()
                        val width = (startWidth + (maxWidth - startWidth) * fraction)
                            .roundToInt().coerceIn(1, maxWidth.coerceAtLeast(1))
                        val height = (startHeight + (expandedHeight - startHeight) * fraction)
                            .roundToInt().coerceAtLeast(1)
                        val envelopeHeight = maxOf(expandedHeight, startHeight.roundToInt())
                        val anchor = origin
                        val startX = if (source != null && anchor != null) source.left - anchor.x
                            else if (rtl) 0f else maxWidth - startWidth
                        val startBottom = if (source != null && anchor != null) source.bottom - anchor.y
                            else envelopeHeight.toFloat()
                        val x = (startX * (1f - fraction)).roundToInt()
                        val bottom = (startBottom + (envelopeHeight - startBottom) * fraction).roundToInt()
                        val child = measurable.measure(Constraints.fixed(width, height))
                        layout(maxWidth, envelopeHeight) { child.place(x, bottom - height) }
                    }
                    .fillMaxSize(),
            )
        }
    }
}
