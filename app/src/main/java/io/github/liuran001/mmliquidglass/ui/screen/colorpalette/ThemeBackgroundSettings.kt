package io.github.liuran001.mmliquidglass.ui.screen.colorpalette

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.LText
import io.github.liuran001.mmliquidglass.ui.LocalUiMode
import io.github.liuran001.mmliquidglass.ui.UiMode
import io.github.liuran001.mmliquidglass.ui.component.ManagerArrow
import io.github.liuran001.mmliquidglass.ui.component.ManagerCard
import io.github.liuran001.mmliquidglass.ui.component.ManagerSwitch
import io.github.liuran001.mmliquidglass.ui.component.material.SegmentedListItem
import io.github.liuran001.mmliquidglass.ui.component.material.SegmentedSwitchItem
import io.github.liuran001.mmliquidglass.ui.component.material.TonalCard
import io.github.liuran001.mmliquidglass.ui.component.material.embeddedSegmentedColors
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalGlobalShaderBg
import kotlin.math.roundToInt

@Composable
internal fun ThemeBackgroundSettings(modifier: Modifier = Modifier) {
    val material = LocalUiMode.current == UiMode.Material
    val openCrop = LocalOpenBackgroundCrop.current
    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
            }
            openCrop(uri)
        }
    }
    val choose = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    val toggle: (Boolean) -> Unit = { enabled ->
        if (enabled && CustomBackground.image == null) choose() else CustomBackground.updateEnabled(enabled)
    }
    val title = stringResource(R.string.settings_custom_background)
    val summary = stringResource(R.string.settings_custom_background_summary)
    val change = stringResource(R.string.settings_choose_background)
    val active = CustomBackground.enabled && CustomBackground.image != null
    val transparencyEnabled = active || LocalGlobalShaderBg.current
    val rows: @Composable () -> Unit = {
        if (material) {
            SegmentedSwitchItem(title = title, summary = summary, checked = active, onCheckedChange = toggle,
                colors = embeddedSegmentedColors())
        } else {
            ManagerSwitch(title = title, summary = summary, checked = active, onCheckedChange = toggle)
        }
        AnimatedVisibility(active) {
            Column {
                if (material) SegmentedListItem(onClick = choose, headlineContent = { Text(change) },
                    colors = embeddedSegmentedColors())
                else ManagerArrow(title = change, onClick = choose)
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    val blur = CustomBackground.blurRadius
                    LText(stringResource(R.string.settings_background_blur, blur))
                    BackgroundSettingsSlider(blur.toFloat(), 0f..CustomBackground.MAX_BLUR.toFloat()) {
                        CustomBackground.updateBlur(it.roundToInt())
                    }
                }
            }
        }
        val transparency = CustomBackground.transparency
        val update: (Float) -> Unit = { CustomBackground.updateTransparency(it.roundToInt()) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            LText(stringResource(R.string.settings_interface_transparency, transparency))
            LText(stringResource(if (transparencyEnabled) R.string.settings_interface_transparency_summary
                else R.string.settings_interface_transparency_unavailable), subtitle = true)
            BackgroundSettingsSlider(transparency.toFloat(), 0f..100f, enabled = transparencyEnabled, update = update)
        }
    }
    if (material) TonalCard(modifier, content = rows) else ManagerCard(modifier) { rows() }
}

@Composable
private fun BackgroundSettingsSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    update: (Float) -> Unit,
) {
    when (LocalUiMode.current) {
        UiMode.Material -> Slider(value, update, enabled = enabled, valueRange = range)
        UiMode.Miuix -> top.yukonga.miuix.kmp.basic.Slider(value, update, enabled = enabled, valueRange = range)
        UiMode.LiquidGlass -> io.github.neoruaa.glasmio.ui.GlasmioSlider(value, update, enabled = enabled, valueRange = range)
    }
}
