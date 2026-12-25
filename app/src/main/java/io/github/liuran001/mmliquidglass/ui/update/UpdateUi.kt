package io.github.liuran001.mmliquidglass.ui.update

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.LocalUiMode
import io.github.liuran001.mmliquidglass.ui.UiMode
import io.github.liuran001.mmliquidglass.ui.component.LiquidPreference
import io.github.liuran001.mmliquidglass.ui.component.ManagerArrow
import io.github.liuran001.mmliquidglass.ui.component.ManagerCard
import io.github.liuran001.mmliquidglass.ui.component.material.SegmentedColumn
import io.github.liuran001.mmliquidglass.ui.component.material.SegmentedListItem
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun UpdateCheckSection(modifier: Modifier = Modifier) {
    val checker = LocalUpdateChecker.current
    val title = stringResource(if (checker.checking) R.string.update_checking else R.string.update_check)
    val check = { if (!checker.checking) checker.check() }
    when (LocalUiMode.current) {
        UiMode.Material -> SegmentedColumn(modifier = modifier, content = listOf({
            SegmentedListItem(onClick = check, enabled = !checker.checking, headlineContent = { Text(title) })
        }))
        UiMode.Miuix -> ManagerCard(modifier = modifier) {
            ManagerArrow(title = title, onClick = check)
        }
        UiMode.LiquidGlass -> GlasmioGroupedList(modifier = modifier) {
            LiquidPreference(title, showTopSeparator = false, onClick = check)
        }
    }
}

@Composable
internal fun UpdateDialogs(checker: UpdateViewModel) {
    val release = checker.release ?: return
    val choosing = checker.choosingLink
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openFailed = stringResource(R.string.update_open_failed)
    val open: (String) -> Unit = { url ->
        try {
            uriHandler.openUri(url)
            checker.dismiss()
        } catch (_: Exception) {
            Toast.makeText(context, openFailed, Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(release.version, checker.visible) {
        if (checker.visible) checker.markDisplayed(release.version)
    }
    val title = stringResource(if (choosing) R.string.update_open else R.string.update_available)
    val firstLabel = stringResource(if (choosing) R.string.update_github else R.string.update_acknowledge)
    val secondLabel = stringResource(if (choosing) R.string.update_feishu else R.string.update_open)
    val firstAction: () -> Unit = {
        if (choosing) open(release.githubUrl) else checker.dismiss()
    }
    val secondAction: () -> Unit = {
        if (choosing) open("https://my.feishu.cn/docx/BNFrdoSo3oEjCOxuMpCcE711nch") else checker.chooseLink()
    }
    UpdateDialog(checker.visible, title, firstLabel, secondLabel, firstAction, secondAction, checker::dismiss) {
        if (choosing) {
            UpdateText(stringResource(R.string.update_choose_source))
        } else {
            SelectionContainer {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    UpdateText(release.version, bold = true)
                    if (release.name.isNotBlank() && release.name != release.version) UpdateText(release.name)
                    val date = runCatching {
                        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())
                            .format(Instant.parse(release.publishedAt))
                    }.getOrDefault(release.publishedAt)
                    if (date.isNotBlank()) UpdateText(stringResource(R.string.update_published, date))
                    UpdateText(release.notes.ifBlank { stringResource(R.string.update_no_notes) })
                }
            }
        }
    }
}

@Composable
private fun UpdateText(text: String, bold: Boolean = false) {
    val color = when (LocalUiMode.current) {
        UiMode.Material -> MaterialTheme.colorScheme.onSurface
        UiMode.Miuix -> MiuixTheme.colorScheme.onSurface
        UiMode.LiquidGlass -> LocalGlassColors.current.content
    }
    Text(text, color = color, fontSize = if (bold) 18.sp else 14.sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.fillMaxWidth())
}

@Composable
private fun UpdateDialog(
    visible: Boolean,
    title: String,
    firstLabel: String,
    secondLabel: String,
    firstAction: () -> Unit,
    secondAction: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    when (LocalUiMode.current) {
        UiMode.Material -> if (visible) AlertDialog(
            onDismissRequest = onDismiss,
            title = { UpdateText(title, bold = true) },
            text = content,
            dismissButton = { TextButton(onClick = firstAction) { Text(firstLabel) } },
            confirmButton = { TextButton(onClick = secondAction) { Text(secondLabel) } },
        )
        UiMode.Miuix -> OverlayDialog(show = visible, onDismissRequest = onDismiss, renderInRootScaffold = false) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                UpdateText(title, bold = true)
                content()
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MiuixTextButton(text = firstLabel, onClick = firstAction, modifier = Modifier.weight(1f))
                    MiuixTextButton(text = secondLabel, onClick = secondAction, modifier = Modifier.weight(1f))
                }
            }
        }
        UiMode.LiquidGlass -> GlasmioAlertDialog(
            visible = visible,
            title = title,
            titleContent = { UpdateText(title, bold = true) },
            onDismissRequest = onDismiss,
            buttons = listOf(
                GlasmioAlertButtonSpec(firstLabel, firstAction, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(secondLabel, secondAction),
            ),
        ) { content() }
    }
}
