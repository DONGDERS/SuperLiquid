package io.github.liuran001.mmliquidglass.ui.screen.colorpalette

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackground
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

internal class WallpaperGalleryCrop(context: Context, val session: String) {
    private val context = context.applicationContext
    private val directory = File(context.cacheDir, "wallpaper-crop/$session")
    private val input = File(directory, "input.png")
    val output = File(directory, "output.png")
    private val authority = "${context.packageName}.wallpaper_crop"

    private val inputUri get() = FileProvider.getUriForFile(context, authority, input)
    private val outputUri get() = FileProvider.getUriForFile(context, authority, output)

    fun prepare(bitmap: Bitmap, aspectWidth: Int, aspectHeight: Int): Intent {
        directory.parentFile?.listFiles()?.forEach { stale ->
            if (stale != directory && System.currentTimeMillis() - stale.lastModified() > 86_400_000L) {
                stale.deleteRecursively()
            }
        }
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Could not create crop cache")
        input.outputStream().use { stream ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("Could not stage wallpaper")
        }
        if (!output.createNewFile()) throw IOException("Could not stage crop output")
        val source = inputUri
        val destination = outputUri
        val size = 2560f / maxOf(aspectWidth, aspectHeight)
        return cropIntent().apply {
            setDataAndType(source, "image/*")
            putExtra("crop", "true")
            putExtra("aspectX", aspectWidth)
            putExtra("aspectY", aspectHeight)
            putExtra("outputX", (aspectWidth * size).roundToInt().coerceAtLeast(1))
            putExtra("outputY", (aspectHeight * size).roundToInt().coerceAtLeast(1))
            putExtra("scale", true)
            putExtra("return-data", false)
            putExtra("outputFormat", "PNG")
            putExtra(android.provider.MediaStore.EXTRA_OUTPUT, destination)
            val candidates = cropHandlers(context)
            val preferred = resolveActivity(context.packageManager)
            val handler = preferred?.takeIf { it in candidates } ?: candidates.firstOrNull()
                ?: throw IOException("No gallery crop activity")
            component = handler
            clipData = ClipData.newRawUri("wallpaper", source)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.grantUriPermission(
                handler.packageName, destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    suspend fun readResult(data: Intent?): Bitmap {
        if (output.length() > 0) {
            try {
                return CustomBackground.decode(context, outputUri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
            }
        }
        data?.data?.takeIf { it.scheme == "content" }?.let { return CustomBackground.decode(context, it) }
        return data?.getParcelableExtra("data", Bitmap::class.java) ?: throw IOException("No gallery crop output")
    }

    fun cleanUp() {
        if (directory.exists()) {
            context.revokeUriPermission(inputUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.revokeUriPermission(outputUri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            directory.deleteRecursively()
        }
    }

    companion object {
        fun newSession(context: Context) = WallpaperGalleryCrop(context, UUID.randomUUID().toString())
        fun available(context: Context) = cropHandlers(context).isNotEmpty()

        private fun cropIntent() = Intent("com.android.camera.action.CROP").setType("image/*")

        private fun cropHandlers(context: Context): List<ComponentName> =
            context.packageManager.queryIntentActivities(
                cropIntent(), PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            ).map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
    }
}
