package io.github.liuran001.mmliquidglass

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import org.json.JSONObject

internal data class GlassPreviewConfig(
    val packageName: String,
    val activity: String,
    val targetId: String,
    val sampleId: String,
    val backgroundId: String?,
    val renderer: String,
    val appearance: String,
) {
    companion object {
        const val ENABLED = "enabled"
        private const val LEGACY_DIRECTORY = "directory"
        private const val PREVIEW_PATH = "superliquid/glass-preview/preview.json"
        private const val MAX_BYTES = 4096
        private val resourceName = Regex("[a-zA-Z][a-zA-Z0-9_]{0,127}")

        fun preferences(context: Context) = context.getSharedPreferences("glass_preview", Context.MODE_PRIVATE)

        fun releaseLegacyDirectory(context: Context) {
            val preferences = preferences(context)
            val previous = preferences.getString(LEGACY_DIRECTORY, null) ?: return
            runCatching {
                context.contentResolver.releasePersistableUriPermission(Uri.parse(previous),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            preferences.edit().remove(LEGACY_DIRECTORY).apply()
        }

        fun parse(text: String): GlassPreviewConfig? {
            if (text.length > MAX_BYTES) return null
            return runCatching {
                val json = JSONObject(text)
                require(json.opt(ENABLED) == true)
                val packageName = json.get("package") as String
                val activity = json.get("activity") as String
                val target = json.get("target_id") as String
                val sample = json.get("sample_id") as String
                val background = if (json.has("background_id")) json.get("background_id") as String else null
                val renderer = if (json.has("renderer")) json.get("renderer") as String else "standard"
                val appearance = if (json.has("appearance")) json.get("appearance") as String else "follow"
                require(HostApp.forPackage(packageName) != null && activity.isNotBlank() && activity.length <= 256)
                require(target.matches(resourceName) && sample.matches(resourceName) && target != sample)
                require(background == null || (background.matches(resourceName) && background != target && background != sample))
                require(renderer in setOf("standard", "extreme"))
                require(appearance in setOf("follow", "light", "dark", "adaptive"))
                GlassPreviewConfig(packageName, activity, target, sample, background, renderer, appearance)
            }.getOrNull()
        }

        fun read(context: Context): String? {
            val preferences = preferences(context)
            if (!preferences.getBoolean(ENABLED, false)) return null
            @Suppress("DEPRECATION")
            val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PREVIEW_PATH)
            val bytes = try {
                Files.newInputStream(file.toPath()).use { it.readNBytes(MAX_BYTES + 1) }
            } catch (_: NoSuchFileException) {
                return null
            } catch (failure: IOException) {
                Log.w(LiquidGlassModule.TAG, "glass preview: cannot read Download/$PREVIEW_PATH", failure)
                return null
            } catch (failure: SecurityException) {
                Log.w(LiquidGlassModule.TAG, "glass preview: Downloads access denied", failure)
                return null
            }
            if (bytes.size > MAX_BYTES) {
                Log.w(LiquidGlassModule.TAG, "glass preview: preview.json exceeds $MAX_BYTES bytes")
                return null
            }
            if (!preferences.getBoolean(ENABLED, false)) return null
            val text = String(bytes, Charsets.UTF_8)
            return text.takeIf { parse(it) != null }
        }
    }
}
