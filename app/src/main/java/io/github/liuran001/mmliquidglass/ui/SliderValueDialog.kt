package io.github.liuran001.mmliquidglass.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioAlertFieldGroup
import io.github.neoruaa.glasmio.ui.GlasmioAlertTextField
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import java.math.RoundingMode

internal fun sliderInputText(value: Float): String = value.toString().toBigDecimalOrNull()
    ?.setScale(2, RoundingMode.HALF_UP)?.stripTrailingZeros()?.toPlainString() ?: value.toString()

private val decimalInput = Regex("-?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")

private fun parseSliderValue(text: String, wholeNumber: Boolean): Float? {
    val normalized = text.trim().replace(',', '.').replace('−', '-')
    if (!decimalInput.matches(normalized)) return null
    val decimal = normalized.toBigDecimalOrNull() ?: return null
    val precision = if (wholeNumber) 0 else 2
    if (decimal.stripTrailingZeros().scale() > precision) return null
    return decimal.toFloat().takeIf { it.isFinite() && (!wholeNumber ||
        decimal >= Int.MIN_VALUE.toBigDecimal() && decimal <= Int.MAX_VALUE.toBigDecimal()) }
}

@Composable
internal fun SliderValueDialog(
    visible: Boolean,
    title: String,
    minimumDraft: TextFieldValue,
    draft: TextFieldValue,
    maximumDraft: TextFieldValue,
    wholeNumber: Boolean,
    nonNegative: Boolean,
    onEditMinimum: (TextFieldValue) -> Unit,
    onEdit: (TextFieldValue) -> Unit,
    onEditMaximum: (TextFieldValue) -> Unit,
    onDismiss: () -> Unit,
    onSave: (Float, ClosedFloatingPointRange<Float>) -> Unit,
) {
    val mode = LocalUiMode.current
    fun parse(text: String) = parseSliderValue(text, wholeNumber)?.takeIf { !nonNegative || it >= 0f }
    val minimum = parse(minimumDraft.text)
    val maximum = parse(maximumDraft.text)
    val parsed = parse(draft.text)
    val validValue = parsed != null && (minimum == null || parsed >= minimum) && (maximum == null || parsed <= maximum)
    val invalidOrder = minimum != null && maximum != null && (minimum >= maximum || !(maximum - minimum).isFinite())
    val canSave = minimum != null && maximum != null && !invalidOrder && validValue
    val invalid = stringResource(when {
        nonNegative -> R.string.apps_slider_non_negative
        wholeNumber -> R.string.apps_slider_whole_number
        else -> R.string.apps_slider_decimal
    })
    val cancel = stringResource(android.R.string.cancel)
    val save = stringResource(R.string.apps_slider_save)
    val saveValue = {
        if (canSave && parsed != null && minimum != null && maximum != null) onSave(parsed, minimum..maximum)
    }
    val keyboardType = if (nonNegative && wholeNumber) KeyboardType.Number else KeyboardType.Ascii
    val fields: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SliderDialogInput(Modifier.weight(1f), stringResource(R.string.apps_slider_minimum),
                    minimumDraft, onEditMinimum, minimum == null || invalidOrder, keyboardType)
                SliderDialogInput(Modifier.weight(1f), stringResource(R.string.apps_slider_value),
                    draft, onEdit, !validValue, keyboardType)
                SliderDialogInput(Modifier.weight(1f), stringResource(R.string.apps_slider_maximum),
                    maximumDraft, onEditMaximum, maximum == null || invalidOrder, keyboardType, onDone = saveValue)
            }
            if (!canSave) SliderDialogLabel(if (invalidOrder) stringResource(R.string.apps_slider_limit_order) else invalid)
        }
    }
    when (mode) {
        UiMode.Material -> if (visible) AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = fields,
            dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
            confirmButton = { TextButton(onClick = saveValue, enabled = canSave) { Text(save) } },
        )
        UiMode.Miuix -> OverlayDialog(show = visible, title = title, onDismissRequest = onDismiss) {
            fields()
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MiuixTextButton(text = cancel, onClick = onDismiss, modifier = Modifier.weight(1f))
                MiuixTextButton(text = save, onClick = saveValue, modifier = Modifier.weight(1f),
                    enabled = canSave, colors = MiuixButtonDefaults.textButtonColorsPrimary())
            }
        }
        UiMode.LiquidGlass -> GlasmioAlertDialog(
            visible = visible, title = title, onDismissRequest = onDismiss,
            buttons = listOf(
                GlasmioAlertButtonSpec(cancel, onDismiss, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(save, saveValue, enabled = canSave),
            ),
        ) { fields() }
    }
}

@Composable
private fun SliderDialogInput(
    modifier: Modifier,
    label: String,
    value: TextFieldValue,
    onEdit: (TextFieldValue) -> Unit,
    invalid: Boolean,
    keyboardType: KeyboardType,
    onDone: (() -> Unit)? = null,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        SliderDialogLabel(label)
        val input = Modifier.fillMaxWidth().semantics { contentDescription = label }
        val updateValue: (TextFieldValue) -> Unit = { if (it.text.length <= 48) onEdit(it) }
        val options = KeyboardOptions(keyboardType = keyboardType, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done)
        val actions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { onDone() })
        when (LocalUiMode.current) {
            UiMode.Material -> OutlinedTextField(
                value, updateValue, modifier = input, singleLine = true, isError = invalid,
                textStyle = MaterialTheme.typography.bodyMedium, keyboardOptions = options, keyboardActions = actions,
            )
            UiMode.Miuix -> MiuixTextField(
                value, updateValue, modifier = input, singleLine = true, insideMargin = DpSize(8.dp, 12.dp),
                keyboardOptions = options, keyboardActions = actions,
            )
            UiMode.LiquidGlass -> GlasmioAlertFieldGroup {
                GlasmioAlertTextField(value, updateValue, modifier = input,
                    keyboardOptions = options, keyboardActions = actions)
            }
        }
    }
}

@Composable
private fun SliderDialogLabel(text: String) {
    if (LocalUiMode.current == UiMode.LiquidGlass) {
        Text(text, style = IosTypography.subheadline, color = LocalGlassColors.current.secondaryContent)
    } else {
        LText(text, subtitle = true)
    }
}
