package io.github.liuran001.mmliquidglass.ui.screen.colorpalette

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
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
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun ThemeBackgroundSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val material = LocalUiMode.current == UiMode.Material
    var pending by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            failed = false
            try {
                pending = CustomBackground.decode(context, uri)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    val choose = { if (!busy) picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    val toggle: (Boolean) -> Unit = { enabled ->
        if (enabled && CustomBackground.image == null) choose() else CustomBackground.updateEnabled(enabled)
    }
    val title = stringResource(R.string.settings_custom_background)
    val summary = stringResource(R.string.settings_custom_background_summary)
    val change = stringResource(R.string.settings_choose_background)
    val active = CustomBackground.enabled && CustomBackground.image != null
    val rows: @Composable () -> Unit = {
        if (material) {
            SegmentedSwitchItem(title = title, summary = summary, checked = active, onCheckedChange = toggle)
        } else {
            ManagerSwitch(title = title, summary = summary, checked = active, onCheckedChange = toggle)
        }
        AnimatedVisibility(active) {
            Column {
                if (material) SegmentedListItem(onClick = choose, headlineContent = { Text(change) })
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
            LText(stringResource(R.string.settings_interface_transparency_summary), subtitle = true)
            BackgroundSettingsSlider(transparency.toFloat(), 0f..100f, update)
            if (failed) LText(stringResource(R.string.settings_background_failed), subtitle = true)
        }
    }
    if (material) TonalCard(modifier, content = rows) else ManagerCard(modifier) { rows() }
    pending?.let { bitmap ->
        BackgroundCropDialog(bitmap, busy, onDismiss = { if (!busy) pending = null }) { left, top, width, height ->
            scope.launch {
                busy = true
                try {
                    CustomBackground.save(context, bitmap, left, top, width, height)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    failed = true
                } finally {
                    busy = false
                    pending = null
                }
            }
        }
    }
}

@Composable
private fun BackgroundSettingsSlider(value: Float, range: ClosedFloatingPointRange<Float>, update: (Float) -> Unit) {
    when (LocalUiMode.current) {
        UiMode.Material -> Slider(value, update, valueRange = range)
        UiMode.Miuix -> top.yukonga.miuix.kmp.basic.Slider(value, update, valueRange = range)
        UiMode.LiquidGlass -> io.github.neoruaa.glasmio.ui.GlasmioSlider(value, update, valueRange = range)
    }
}

@Composable
private fun BackgroundCropDialog(
    bitmap: Bitmap,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Int, Int, Int, Int) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val aspect = (configuration.screenWidthDp.toFloat() / configuration.screenHeightDp.coerceAtLeast(1))
        .coerceIn(0.42f, 2f)
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val scale = maxOf(viewport.width.toFloat() / bitmap.width, viewport.height.toFloat() / bitmap.height)
    val transform = rememberTransformableState { scaleChange, pan, _ ->
        val nextZoom = (zoom * scaleChange).coerceIn(1f, 5f)
        val rangeX = ((bitmap.width * scale * nextZoom - viewport.width) / 2).coerceAtLeast(0f)
        val rangeY = ((bitmap.height * scale * nextZoom - viewport.height) / 2).coerceAtLeast(0f)
        val nextOffset = offset * (nextZoom / zoom) + pan
        offset = Offset(nextOffset.x.coerceIn(-rangeX, rangeX), nextOffset.y.coerceIn(-rangeY, rangeY))
        zoom = nextZoom
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_crop_background)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_crop_background_summary))
                Box(Modifier.heightIn(max = 360.dp).aspectRatio(aspect, matchHeightConstraintsFirst = true)
                    .clipToBounds().onSizeChanged { viewport = it }.transformable(transform, enabled = !saving)) {
                    val artwork = remember(bitmap) { bitmap.asImageBitmap() }
                    Canvas(Modifier.fillMaxSize()) {
                        val factor = maxOf(size.width / artwork.width, size.height / artwork.height) * zoom
                        val width = artwork.width * factor
                        val height = artwork.height * factor
                        drawImage(artwork,
                            dstOffset = IntOffset(((size.width - width) / 2f + offset.x).roundToInt(),
                                ((size.height - height) / 2f + offset.y).roundToInt()),
                            dstSize = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)))
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = {
            TextButton(enabled = !saving && viewport.width > 0 && viewport.height > 0, onClick = {
                val factor = scale * zoom
                val width = (viewport.width / factor).roundToInt().coerceIn(1, bitmap.width)
                val height = (viewport.height / factor).roundToInt().coerceIn(1, bitmap.height)
                val left = ((bitmap.width - width) / 2f - offset.x / factor).roundToInt().coerceIn(0, bitmap.width - width)
                val top = ((bitmap.height - height) / 2f - offset.y / factor).roundToInt().coerceIn(0, bitmap.height - height)
                onSave(left, top, width, height)
            }) { Text(stringResource(R.string.apps_slider_save)) }
        },
    )
}
