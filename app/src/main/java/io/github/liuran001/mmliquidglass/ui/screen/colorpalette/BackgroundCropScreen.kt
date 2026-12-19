package io.github.liuran001.mmliquidglass.ui.screen.colorpalette

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.LocalUiMode
import io.github.liuran001.mmliquidglass.ui.UiMode
import io.github.liuran001.mmliquidglass.ui.component.material.TonalCard
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalInterfaceOpacity
import io.github.liuran001.mmliquidglass.ui.theme.isInDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator as MiuixCircularProgressIndicator
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator as MiuixLinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalOpenBackgroundCrop = staticCompositionLocalOf<(Uri) -> Unit> { {} }

private enum class CropRatio(val label: String, val width: Int, val height: Int) {
    Screen("", 0, 0), Square("1:1", 1, 1), Portrait("3:4", 3, 4),
    Landscape("4:3", 4, 3), Tall("9:16", 9, 16), Wide("16:9", 16, 9),
}

@Composable
internal fun BackgroundCropScreen(uri: Uri, registerBack: ((() -> Unit)?) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val screen = remember(context, configuration) {
        context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds
    }
    var ratio by rememberSaveable(uri.toString()) { mutableStateOf(CropRatio.Screen) }
    val aspectWidth = if (ratio == CropRatio.Screen) (screen?.width() ?: configuration.screenWidthDp).coerceAtLeast(1) else ratio.width
    val aspectHeight = if (ratio == CropRatio.Screen) (screen?.height() ?: configuration.screenHeightDp).coerceAtLeast(1) else ratio.height
    val crop = remember(uri) { WallpaperCropState() }
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(uri) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var gallerySession by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = saving || gallerySession != null
    val galleryAvailable = remember(context) { WallpaperGalleryCrop.available(context) }
    val close = {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
        onBack()
    }
    val currentBack by rememberUpdatedState<() -> Unit> { if (!busy) close() }
    DisposableEffect(uri) {
        registerBack { currentBack() }
        onDispose { registerBack(null) }
    }

    suspend fun applyWallpaper(image: Bitmap) {
        CustomBackground.save(context, image)
        close()
    }

    LaunchedEffect(uri) {
        try {
            bitmap = CustomBackground.decode(context, uri)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = R.string.settings_background_failed
        } finally {
            loading = false
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val session = gallerySession ?: return@rememberLauncherForActivityResult
        val files = WallpaperGalleryCrop(context, session)
        scope.launch {
            try {
                if (result.resultCode == Activity.RESULT_OK || files.output.length() > 0) {
                    applyWallpaper(files.readResult(result.data))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.background_crop_gallery_failed
            } finally {
                files.cleanUp()
                gallerySession = null
            }
        }
    }

    fun save(original: Boolean) {
        val source = bitmap ?: return
        val frame = crop.frame
        val transform = crop.transform
        if (busy || (!original && frame.isEmpty())) return
        saving = true
        error = 0
        scope.launch {
            try {
                val output = if (original) source else withContext(Dispatchers.Default) { transform.render(source, frame) }
                applyWallpaper(output)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = R.string.settings_background_failed
            } finally {
                saving = false
            }
        }
    }

    CompositionLocalProvider(LocalCustomBackground provides null, LocalInterfaceOpacity provides 1f) {
        CropLayout(
            close = close,
            enabled = !busy,
            hasImage = bitmap != null,
            onOriginal = { save(true) },
            onDone = { save(false) },
        ) { padding, miuix ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = if (miuix) 12.dp else 16.dp)) {
                if (busy) {
                    if (miuix) MiuixLinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    val source = bitmap
                    if (source != null) {
                        WallpaperCropViewport(source, aspectWidth.toFloat() / aspectHeight, crop, !busy,
                            if (miuix) 20.dp else 28.dp, Modifier.fillMaxSize())
                    } else if (loading) {
                        if (miuix) MiuixCircularProgressIndicator() else CircularProgressIndicator()
                    }
                }
                if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
                CropOptions(
                    miuix = miuix,
                    chosen = ratio,
                    enabled = !busy,
                    hasImage = bitmap != null,
                    galleryAvailable = galleryAvailable,
                    onRatio = {
                        if (ratio != it) {
                            ratio = it
                            crop.recenter()
                        }
                    },
                    onRotate = { crop.recenter((crop.transform.turns + 1) % 4) },
                    onReset = {
                        ratio = CropRatio.Screen
                        crop.recenter(0)
                    },
                    onGallery = {
                        val source = bitmap
                        if (!busy && source != null) {
                            val files = WallpaperGalleryCrop.newSession(context)
                            saving = true
                            error = 0
                            scope.launch {
                                var launched = false
                                try {
                                    val request = withContext(Dispatchers.IO) { files.prepare(source, aspectWidth, aspectHeight) }
                                    gallerySession = files.session
                                    gallery.launch(request)
                                    launched = true
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    error = R.string.background_crop_gallery_failed
                                } finally {
                                    saving = false
                                    if (!launched) {
                                        files.cleanUp()
                                        gallerySession = null
                                    }
                                }
                            }
                        }
                    },
                )
                Spacer(Modifier.height(if (miuix) 12.dp else 16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CropLayout(
    close: () -> Unit,
    enabled: Boolean,
    hasImage: Boolean,
    onOriginal: () -> Unit,
    onDone: () -> Unit,
    content: @Composable (PaddingValues, Boolean) -> Unit,
) {
    val title = stringResource(R.string.settings_crop_background)
    val cancel = stringResource(android.R.string.cancel)
    val original = stringResource(R.string.background_crop_original)
    val done = stringResource(R.string.background_crop_done)
    if (LocalUiMode.current == UiMode.Miuix) {
        val colors = MiuixTheme.colorScheme
        MiuixScaffold(
            containerColor = colors.surface,
            topBar = {
                SmallTopAppBar(
                    title = title,
                    color = colors.surface,
                    navigationIcon = {
                        MiuixIconButton(onClick = close, enabled = enabled) {
                            Icon(Icons.Rounded.Close, cancel, tint = colors.onSurface)
                        }
                    },
                    actions = {
                        MiuixIconButton(onClick = onOriginal, enabled = enabled && hasImage) {
                            Icon(Icons.Rounded.Image, original, tint = colors.onSurface)
                        }
                        MiuixTextButton(done, onDone, enabled = enabled && hasImage,
                            colors = MiuixButtonDefaults.textButtonColorsPrimary())
                    },
                )
            },
            popupHost = {},
        ) { content(it, true) }
    } else {
        val scheme = if (LocalUiMode.current == UiMode.LiquidGlass) {
            if (isInDarkTheme()) darkColorScheme() else lightColorScheme()
        } else MaterialTheme.colorScheme
        MaterialTheme(colorScheme = scheme) {
            val surface = scheme.surface
            Scaffold(
                containerColor = surface,
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    TopAppBar(
                        title = { Text(title) },
                        navigationIcon = { IconButton(close, enabled = enabled) { Icon(Icons.Rounded.Close, cancel) } },
                        actions = {
                            IconButton(onOriginal, enabled = enabled && hasImage) { Icon(Icons.Rounded.Image, original) }
                            Button(onDone, Modifier.padding(start = 4.dp, end = 12.dp), enabled = enabled && hasImage,
                                contentPadding = PaddingValues(horizontal = 20.dp)) { Text(done) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = surface),
                        windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                    )
                },
            ) { content(it, false) }
        }
    }
}

@Composable
private fun CropOptions(
    miuix: Boolean,
    chosen: CropRatio,
    enabled: Boolean,
    hasImage: Boolean,
    galleryAvailable: Boolean,
    onRatio: (CropRatio) -> Unit,
    onRotate: () -> Unit,
    onReset: () -> Unit,
    onGallery: () -> Unit,
) {
    val controls: @Composable () -> Unit = {
        Column(Modifier.padding(if (miuix) 14.dp else 16.dp)) {
            val hint = stringResource(R.string.settings_crop_background_summary)
            if (miuix) MiuixText(hint, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            else Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(CropRatio.entries) { ratio ->
                    val label = if (ratio == CropRatio.Screen) stringResource(R.string.background_crop_screen) else ratio.label
                    val selected = ratio == chosen
                    if (miuix) {
                        val colors = MiuixTheme.colorScheme
                        val haptic = LocalHapticFeedback.current
                        Box(
                            Modifier.height(36.dp).clip(CircleShape)
                                .background(if (selected) colors.primary else colors.secondaryContainer.copy(alpha = 0.7f))
                                .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                                    haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
                                    onRatio(ratio)
                                }.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MiuixText(label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                color = if (selected) colors.onPrimary else colors.onSecondaryContainer)
                        }
                    } else {
                        FilterChip(selected, { onRatio(ratio) }, { Text(label) }, enabled = enabled, shape = CircleShape,
                            leadingIcon = if (selected) {
                                { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }
                            } else null)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CropAction(Icons.AutoMirrored.Rounded.RotateRight, stringResource(R.string.background_crop_rotate), enabled, miuix, onRotate)
                Spacer(Modifier.width(8.dp))
                CropAction(Icons.Rounded.RestartAlt, stringResource(R.string.background_crop_reset), enabled, miuix, onReset)
                Spacer(Modifier.weight(1f))
                if (galleryAvailable) {
                    val label = stringResource(R.string.background_crop_gallery)
                    if (miuix) {
                        val colors = MiuixTheme.colorScheme
                        MiuixButton(onGallery, enabled = enabled && hasImage, minHeight = 40.dp,
                            colors = MiuixButtonDefaults.buttonColors(
                                color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer,
                            )) {
                            Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp), tint = colors.onSecondaryContainer)
                            Spacer(Modifier.width(6.dp))
                            MiuixText(label, fontSize = 15.sp, color = colors.onSecondaryContainer)
                        }
                    } else {
                        FilledTonalButton(onGallery, enabled = enabled && hasImage) {
                            Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            }
        }
    }
    if (miuix) MiuixCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) { controls() }
    else TonalCard(Modifier.fillMaxWidth(), content = controls)
}

@Composable
private fun CropAction(icon: ImageVector, label: String, enabled: Boolean, miuix: Boolean, onClick: () -> Unit) {
    if (miuix) {
        val colors = MiuixTheme.colorScheme
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(colors.secondaryContainer.copy(alpha = 0.7f))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, Modifier.size(20.dp),
                tint = colors.onSecondaryContainer.copy(alpha = if (enabled) 1f else 0.4f))
        }
    } else FilledTonalIconButton(onClick, enabled = enabled) { Icon(icon, label) }
}
