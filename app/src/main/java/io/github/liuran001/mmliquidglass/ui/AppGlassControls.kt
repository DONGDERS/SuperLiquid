package io.github.liuran001.mmliquidglass.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.component.ManagerCard
import io.github.liuran001.mmliquidglass.ui.component.ManagerSwitch
import io.github.liuran001.mmliquidglass.ui.component.material.SegmentedSwitchItem
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog

@Composable
internal fun AppGlassControls(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val title = stringResource(R.string.apps_glass_switch)
    val summary = stringResource(R.string.apps_glass_restart_required)
    when (LocalUiMode.current) {
        UiMode.Material -> SegmentedSwitchItem(
            title = title,
            summary = summary,
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
        UiMode.Miuix -> ManagerCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            ManagerSwitch(title, checked, onCheckedChange, summary = summary)
        }
        UiMode.LiquidGlass -> ManagerCard(Modifier.fillMaxWidth()) {
            ManagerSwitch(title, checked, onCheckedChange, summary = summary)
        }
    }
}

@Composable
internal fun AppConfigConfirmationDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val cancel = stringResource(android.R.string.cancel)
    when (LocalUiMode.current) {
        UiMode.Material -> if (visible) {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(title) },
                text = { Text(message) },
                dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
                confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
            )
        }
        UiMode.Miuix -> OverlayDialog(show = visible, title = title, summary = message, onDismissRequest = onDismiss) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MiuixTextButton(text = cancel, onClick = onDismiss, modifier = Modifier.weight(1f))
                MiuixTextButton(text = confirm, onClick = onConfirm, enabled = visible, modifier = Modifier.weight(1f))
            }
        }
        UiMode.LiquidGlass -> GlasmioAlertDialog(
            visible = visible, onDismissRequest = onDismiss, title = title, message = message,
            buttons = listOf(
                GlasmioAlertButtonSpec(cancel, onDismiss, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(confirm, onConfirm, GlasmioAlertButtonRole.Destructive, enabled = visible),
            ),
        )
    }
}
