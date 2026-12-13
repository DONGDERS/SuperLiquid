package io.github.liuran001.mmliquidglass.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.liuran001.mmliquidglass.ui.Config
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object CustomBackground {
    private const val ENABLED = "custom_background_enabled"
    private const val TRANSPARENCY = "interface_transparency"
    private const val BLUR = "custom_background_blur"
    const val MAX_BLUR = 32
    private const val MAX_SIDE = 2560

    var image by mutableStateOf<Bitmap?>(null)
        private set
    var enabled by mutableStateOf(false)
        private set
    var transparency by mutableIntStateOf(0)
        private set
    var blurRadius by mutableIntStateOf(0)
        private set

    fun readSettings() {
        enabled = Config.uiPrefs.getBoolean(ENABLED, false)
        transparency = Config.uiPrefs.getInt(TRANSPARENCY, 0).coerceIn(0, 100)
        blurRadius = Config.uiPrefs.getInt(BLUR, 0).coerceIn(0, MAX_BLUR)
    }

    private fun file(context: Context) =
        AtomicFile(File(context.filesDir, "manager-background"))

    suspend fun restore(context: Context) {
        if (image != null) return
        val saved = withContext(Dispatchers.IO) {
            try {
                file(context).openRead().use { BitmapFactory.decodeStream(it) }
            } catch (_: IOException) {
                null
            }
        }
        if (image == null) image = saved
    }

    suspend fun decode(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val size = info.size
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(size.width, size.height))
            decoder.setTargetSize((size.width * scale).roundToInt().coerceAtLeast(1),
                (size.height * scale).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    suspend fun save(context: Context, source: Bitmap, left: Int, top: Int, width: Int, height: Int) {
        image = withContext(Dispatchers.IO) {
            val cropped = Bitmap.createBitmap(source, left, top, width, height)
            val output = file(context)
            val stream = output.startWrite()
            try {
                val format = if (cropped.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!cropped.compress(format, 94, stream)) throw IOException("Could not encode background")
                output.finishWrite(stream)
            } catch (error: Exception) {
                output.failWrite(stream)
                throw error
            }
            cropped
        }
        updateEnabled(true)
    }

    fun updateEnabled(value: Boolean) {
        enabled = value
        Config.uiPrefs.edit().putBoolean(ENABLED, value).apply()
    }

    fun updateTransparency(value: Int) {
        val next = value.coerceIn(0, 100)
        if (transparency == next) return
        transparency = next
        Config.uiPrefs.edit().putInt(TRANSPARENCY, transparency).apply()
    }

    fun updateBlur(value: Int) {
        val next = value.coerceIn(0, MAX_BLUR)
        if (blurRadius == next) return
        blurRadius = next
        Config.uiPrefs.edit().putInt(BLUR, next).apply()
    }
}

internal val LocalCustomBackground = staticCompositionLocalOf<Bitmap?> { null }
internal val LocalInterfaceOpacity = staticCompositionLocalOf { 1f }

@Composable
internal fun transparentTopBar() = LocalCustomBackground.current != null || LocalInterfaceOpacity.current < 1f

@Composable
internal fun interfaceSurface(color: Color): Color =
    if (color == Color.Unspecified) color else color.copy(alpha = color.alpha * LocalInterfaceOpacity.current)

@Composable
internal fun CustomBackgroundImage(modifier: Modifier) {
    val bitmap = LocalCustomBackground.current ?: return
    val blur = CustomBackground.blurRadius
    Image(remember(bitmap) { bitmap.asImageBitmap() }, contentDescription = null,
        modifier = if (blur > 0) modifier.blur(blur.dp, BlurredEdgeTreatment.Rectangle) else modifier,
        contentScale = ContentScale.Crop)
}
