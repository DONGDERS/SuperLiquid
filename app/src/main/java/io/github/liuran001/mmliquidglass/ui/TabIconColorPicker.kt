package io.github.liuran001.mmliquidglass.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.skydoves.colorpicker.compose.BrightnessSlider
import com.github.skydoves.colorpicker.compose.HsvColorPicker
import com.github.skydoves.colorpicker.compose.rememberColorPickerController
import io.github.liuran001.mmliquidglass.GlassConfig
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.TabCatalogProvider
import io.github.liuran001.mmliquidglass.ui.component.LiquidPreference
import io.github.neoruaa.glasmio.ui.GlasmioColorPicker
import io.github.neoruaa.glasmio.ui.GlasmioColorPickerLabels
import top.yukonga.miuix.kmp.basic.ColorPicker as MiuixColorPicker
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import java.util.Locale

internal fun tabIconHex(color: Int): String = String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

@Composable
private fun effectiveTabIconColor(appKey: String?, configured: Int): Int {
    val inherited = if (appKey != null && configured == 0) Config.globalSelectedIconColorForApp(appKey) else configured
    if (inherited != 0) return inherited or 0xFF000000.toInt()
    if (appKey == "bili") return GlassConfig.BILI_SELECTED_ICON_DEFAULT
    if (appKey != "twitter") return 0
    val context = LocalContext.current
    val prefs = remember(context) { TabCatalogProvider.preferences(context) }
    val systemDark = isSystemInDarkTheme()
    val prefKey = TabCatalogProvider.TWITTER_NIGHT
    var night by remember(prefs, systemDark) { mutableStateOf(prefs.getBoolean(prefKey, systemDark)) }
    DisposableEffect(prefs, systemDark) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key == prefKey || key == null) night = changedPrefs.getBoolean(prefKey, systemDark)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        night = prefs.getBoolean(prefKey, systemDark)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return GlassConfig.twitterSelectedIconDefault(night)
}

@Composable
internal fun TabIconColorSwatch(color: Int) {
    Box(Modifier.padding(start = 8.dp).size(22.dp)
        .background(Color(color), CircleShape)
        .border(1.dp, Color.Gray.copy(alpha = 0.5f), CircleShape))
}

@Composable
internal fun TabIconColorPreference(appKey: String?, configured: Int, onSet: (Int) -> Unit) {
    var visible by rememberSaveable { mutableStateOf(false) }
    var initial by rememberSaveable { mutableIntStateOf(0) }
    val effective = effectiveTabIconColor(appKey, configured)
    val seed = if (effective != 0) effective else when (LocalUiMode.current) {
        UiMode.Material -> MaterialTheme.colorScheme.primary.toArgb()
        UiMode.Miuix -> top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.primary.toArgb()
        UiMode.LiquidGlass -> io.github.neoruaa.glasmio.core.LocalGlassColors.current.accent.toArgb()
    }
    val title = stringResource(if (appKey == null) R.string.apps_global_selected_icon_color else R.string.apps_selected_icon_color)
    val reset = stringResource(R.string.apps_icon_color_default)
    val usesGlobal = appKey != null && configured == 0 && Config.globalSelectedIconColorForApp(appKey) != 0
    val summary = when {
        configured != 0 -> tabIconHex(configured)
        usesGlobal -> stringResource(R.string.apps_icon_color_inherited, tabIconHex(effective))
        appKey == null -> stringResource(R.string.apps_global_icon_color_summary)
        else -> reset
    }
    val open = { initial = seed; visible = true }
    val trailing: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (configured != 0) {
                IconButton(onClick = { onSet(0) }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.apps_icon_color_reset))
                }
            }
            TabIconColorSwatch(effective)
        }
    }
    if (LocalUiMode.current == UiMode.LiquidGlass) LiquidPreference(
        title, summary, onClick = open, trailing = trailing, showDisclosure = true,
    ) else LActionRow(title, summary, trailing = trailing, onClick = open)
    TabIconColorPicker(visible, initial, { visible = false }) {
        onSet(it)
        visible = false
    }
}

@Composable
internal fun TabIconColorPicker(
    visible: Boolean,
    color: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    val initial = Color(color)
    val title = stringResource(R.string.apps_selected_icon_color)
    val cancel = stringResource(android.R.string.cancel)
    val save = stringResource(R.string.apps_slider_save)
    when (LocalUiMode.current) {
        UiMode.Material -> if (visible) {
            val controller = rememberColorPickerController()
            var draft by remember(initial) { mutableStateOf(initial) }
            AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    HsvColorPicker(
                        modifier = Modifier.fillMaxWidth().height(208.dp),
                        controller = controller,
                        initialColor = initial,
                        onColorChanged = { if (it.fromUser) draft = it.color },
                    )
                    BrightnessSlider(Modifier.fillMaxWidth().height(28.dp), controller = controller)
                    TabIconColorSwatch(draft.toArgb())
                }
            }, dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
                confirmButton = { TextButton(onClick = { onSave(draft.copy(alpha = 1f).toArgb()) }) { Text(save) } })
        }
        UiMode.Miuix -> OverlayDialog(show = visible, title = title, onDismissRequest = onDismiss) {
            var draft by remember(initial, visible) { mutableStateOf(initial) }
            MiuixColorPicker(color = draft, onColorChanged = { draft = it }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MiuixTextButton(cancel, onClick = onDismiss, modifier = Modifier.weight(1f))
                MiuixTextButton(save, onClick = { onSave(draft.copy(alpha = 1f).toArgb()) }, modifier = Modifier.weight(1f))
            }
        }
        UiMode.LiquidGlass -> {
            var picked by remember(initial, visible) { mutableStateOf<Int?>(null) }
            GlasmioColorPicker(
                visible = visible,
                selectedColor = initial,
                onColorSelected = { picked = it.copy(alpha = 1f).toArgb() },
                onDismiss = { picked?.let(onSave) ?: onDismiss() },
                title = title,
                labels = GlasmioColorPickerLabels(
                    grid = stringResource(R.string.apps_picker_grid),
                    spectrum = stringResource(R.string.apps_picker_spectrum),
                    sliders = stringResource(R.string.apps_picker_sliders),
                    opacity = stringResource(R.string.apps_picker_opacity),
                ),
            )
        }
    }
}
