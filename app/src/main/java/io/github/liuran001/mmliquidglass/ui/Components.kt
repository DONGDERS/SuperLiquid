package io.github.liuran001.mmliquidglass.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Color
import io.github.liuran001.mmliquidglass.ui.component.ManagerPinnedListPage
import io.github.liuran001.mmliquidglass.ui.component.LiquidSwitchPreference
import io.github.liuran001.mmliquidglass.ui.theme.LocalGlobalShaderBg
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import io.github.neoruaa.glasmio.ui.glasmioGroupedListSeparator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.liuran001.mmliquidglass.ui.component.MainTabScaffold
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun miuixColors() = MiuixTheme.colorScheme

internal val LocalSliderTouch = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

@Composable
fun stringResourceCompat(res: Int): String = androidx.compose.ui.res.stringResource(res)

@Composable
fun LScreen(
    title: String,
    bottomOverlay: Dp = 0.dp,
    actions: @Composable RowScope.() -> Unit = {},
    belowTopBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalUiMode.current == UiMode.LiquidGlass) {
        ManagerPinnedListPage(
            title = title,
            bottomPadding = bottomOverlay,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            backgroundColor = if (LocalGlobalShaderBg.current || LocalCustomBackground.current != null) Color.Transparent else null,
            actions = actions,
        ) {
            item(key = "page-content") {
                // Let the scroll item measure all sections, including those below the viewport.
                Column(Modifier.fillMaxWidth()) {
                    belowTopBar()
                    content()
                }
            }
        }
        return
    }
    MainTabScaffold(title, actions, belowTopBar) { modifier, spacing ->
        Column(
            modifier = modifier
                .verticalScroll(rememberScrollState())
                .padding(
                    start = if (LocalUiMode.current == UiMode.Miuix) 12.dp else 16.dp,
                    end = if (LocalUiMode.current == UiMode.Miuix) 12.dp else 16.dp,
                    top = spacing.calculateTopPadding(),
                    bottom = 24.dp + bottomOverlay,
                ),
            content = content,
        )
    }
}

@Composable
fun LCard(content: @Composable ColumnScope.() -> Unit) {
    when (LocalUiMode.current) {
        UiMode.Material -> androidx.compose.material3.Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
        ) { Column(Modifier.padding(16.dp)) { content() } }

        UiMode.Miuix, UiMode.LiquidGlass -> io.github.liuran001.mmliquidglass.ui.component.miuix.ShaderCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
        ) { Column(Modifier.padding(16.dp)) { content() } }
    }
}

@Composable
fun LText(text: String, subtitle: Boolean = false) {
    when (LocalUiMode.current) {
        UiMode.Material -> Text(
            text,
            fontSize = if (subtitle) 14.sp else 16.sp,
            color = if (subtitle) {
                androidx.compose.material3.MaterialTheme.colorScheme.onBackground
            } else {
                androidx.compose.material3.MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(vertical = 2.dp)
        )

        UiMode.Miuix, UiMode.LiquidGlass -> MiuixText(
            text,
            fontSize = if (subtitle) 14.sp else 16.sp,
            color = if (subtitle) miuixColors().onBackground else miuixColors().onSurface,
            modifier = Modifier.padding(vertical = 2.dp)
        )
    }
}

@Composable
fun LSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val mode = LocalUiMode.current
    if (mode == UiMode.LiquidGlass) {
        LiquidSwitchPreference(title, checked, onChange, summary = subtitle)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp, horizontal = if (mode == UiMode.Miuix) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            LText(title)
            if (subtitle != null) LText(subtitle, subtitle = true)
        }
        if (mode == UiMode.Miuix) MiuixSwitch(checked = checked, onCheckedChange = onChange)
        else Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Tappable row (title + summary), used for "open editor" entries. */
@Composable
fun LActionRow(title: String, subtitle: String, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = if (LocalUiMode.current == UiMode.Miuix) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            LText(title)
            LText(subtitle, subtitle = true)
        }
        trailing?.invoke()
    }
}

@Composable
fun LSliderRow(
    scope: String,
    @StringRes titleRes: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    format: (Float) -> String = { v ->
        if (v == v.toInt().toFloat()) v.toInt().toString() else String.format("%.2f", v)
    },
    grouped: Boolean = false,
    wholeNumber: Boolean = steps > 0,
    nonNegative: Boolean = false,
    onChange: (Float) -> Unit
) {
    val context = LocalContext.current
    val title = stringResourceCompat(titleRes)
    val preferenceKey = "$scope.${context.resources.getResourceEntryName(titleRes)}"
    val prefs = remember(context) { context.getSharedPreferences("slider_limits", Context.MODE_PRIVATE) }
    var sliderRange by remember(prefs, preferenceKey, range, nonNegative) {
        val minimum = prefs.getFloat("$preferenceKey.min", range.start)
        val maximum = prefs.getFloat("$preferenceKey.max", range.endInclusive)
        mutableStateOf(if (minimum < maximum && (maximum - minimum).isFinite() &&
            (!nonNegative || minimum >= 0f)) minimum..maximum else range)
    }
    var editorVisible by rememberSaveable { mutableStateOf(false) }
    var editorMounted by remember { mutableStateOf(false) }
    var minimumDraft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var maximumDraft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val openEditor: () -> Unit = {
        val text = sliderInputText(value)
        minimumDraft = TextFieldValue(sliderInputText(sliderRange.start))
        draft = TextFieldValue(text, TextRange(0, text.length))
        maximumDraft = TextFieldValue(sliderInputText(sliderRange.endInclusive))
        editorMounted = true
        editorVisible = true
    }
    if (editorMounted || editorVisible) {
        SliderValueDialog(
            editorVisible, title, minimumDraft, draft, maximumDraft, wholeNumber, nonNegative,
            onEditMinimum = { minimumDraft = it }, onEdit = { draft = it }, onEditMaximum = { maximumDraft = it },
            onDismiss = { editorVisible = false },
            onSave = { newValue, newRange ->
                prefs.edit()
                    .putFloat("$preferenceKey.min", newRange.start)
                    .putFloat("$preferenceKey.max", newRange.endInclusive)
                    .apply()
                sliderRange = newRange
                if (newValue != value) onChange(newValue)
                editorVisible = false
            },
        )
    }
    val sliderValue = value.coerceIn(sliderRange.start, sliderRange.endInclusive)
    val applySliderValue: (Float) -> Unit = { onChange(if (wholeNumber) kotlin.math.round(it) else it) }
    val onSliderTouch = LocalSliderTouch.current
    val sliderModifier = Modifier.fillMaxWidth().then(
        if (onSliderTouch == null) Modifier else Modifier.pointerInput(onSliderTouch) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                onSliderTouch(true)
                try {
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                    } while (event.changes.any { it.pressed })
                } finally {
                    onSliderTouch(false)
                }
            }
        },
    )
    val editLabel = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = openEditor)
    if (LocalUiMode.current == UiMode.LiquidGlass) {
        val colors = io.github.neoruaa.glasmio.core.LocalGlassColors.current
        val typography = io.github.neoruaa.glasmio.core.IosTypography
        val slider: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth()
                .glasmioGroupedListSeparator(colors.separator, visible = grouped, horizontalInset = 16.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(editLabel, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(title, Modifier.weight(1f), color = colors.content, style = typography.headline)
                    Text(format(value), color = colors.secondaryContent, style = typography.body)
                }
                io.github.neoruaa.glasmio.ui.GlasmioSlider(
                    sliderValue, applySliderValue, sliderModifier, valueRange = sliderRange,
                )
            }
        }
        if (grouped) slider()
        else io.github.neoruaa.glasmio.ui.GlasmioCard(Modifier.fillMaxWidth()) { slider() }
        return
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            modifier = editLabel
                .padding(horizontal = if (LocalUiMode.current == UiMode.Miuix) 12.dp else 0.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LText(title)
            LText(format(value))
        }
        when (LocalUiMode.current) {
            UiMode.LiquidGlass -> Unit
            UiMode.Material -> Slider(
                value = sliderValue,
                onValueChange = applySliderValue,
                valueRange = sliderRange,
                modifier = sliderModifier
            )

            UiMode.Miuix -> MiuixSlider(
                value = sliderValue,
                onValueChange = applySliderValue,
                valueRange = sliderRange,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp, start = 12.dp, end = 12.dp)
                    .then(sliderModifier)
            )
        }
    }
}
