package io.github.liuran001.mmliquidglass.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.LocalUiMode
import io.github.liuran001.mmliquidglass.ui.UiMode
import io.github.liuran001.mmliquidglass.ui.theme.isInDarkTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog

@Composable
internal fun ResetDefaultsDialog(visible: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val title = stringResource(R.string.settings_reset_confirm_title)
    val message = stringResource(R.string.settings_reset_warning)
    val cancel = stringResource(android.R.string.cancel)
    val confirm = stringResource(R.string.settings_reset_confirm)
    when (LocalUiMode.current) {
        UiMode.Material -> if (visible) {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(title) },
                text = { Text(message) },
                dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
                confirmButton = {
                    TextButton(onClick = onConfirm) {
                        Text(confirm, color = MaterialTheme.colorScheme.error)
                    }
                },
            )
        }
        UiMode.Miuix -> OverlayDialog(
            show = visible,
            title = title,
            summary = message,
            onDismissRequest = onDismiss,
        ) {
            val destructiveText = if (isInDarkTheme()) Color(0xFFFFB4AB) else Color(0xFFBA1A1A)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MiuixTextButton(text = cancel, onClick = onDismiss, modifier = Modifier.weight(1f))
                MiuixTextButton(
                    text = confirm,
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    enabled = visible,
                    colors = MiuixButtonDefaults.textButtonColors(textColor = destructiveText),
                )
            }
        }
        UiMode.LiquidGlass -> GlasmioAlertDialog(
            visible = visible,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            buttons = listOf(
                GlasmioAlertButtonSpec(cancel, onDismiss, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(
                    label = confirm,
                    onClick = onConfirm,
                    role = GlasmioAlertButtonRole.Destructive,
                    enabled = visible,
                ),
            ),
        )
    }
}
