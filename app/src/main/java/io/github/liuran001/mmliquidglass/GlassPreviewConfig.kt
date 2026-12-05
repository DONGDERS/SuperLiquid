package io.github.liuran001.mmliquidglass

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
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
        const val METHOD = "read_glass_preview"
        const val FILE_NAME = "preview.json"
        const val ENABLED = "enabled"
        const val DIRECTORY = "directory"
        private const val MAX_BYTES = 4096
        private val resourceName = Regex("[a-zA-Z][a-zA-Z0-9_]{0,127}")

        fun preferences(context: Context) = context.getSharedPreferences("glass_preview", Context.MODE_PRIVATE)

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

        fun read(context: Context, packageName: String): String? {
            val preferences = preferences(context)
            if (!preferences.getBoolean(ENABLED, false)) return null
            val tree = preferences.getString(DIRECTORY, null)?.let(Uri::parse) ?: return null
            val resolver = context.contentResolver
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val document = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME),
                null, null, null)?.use { cursor ->
                var documentId: String? = null
                while (cursor.moveToNext()) {
                    if (cursor.getString(1) == FILE_NAME) {
                        if (documentId != null) return null
                        documentId = cursor.getString(0)
                    }
                }
                documentId
            } ?: return null
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, document)
            val bytes = ByteArray(MAX_BYTES + 1)
            val size = resolver.openInputStream(uri)?.use { input ->
                var total = 0
                while (total < bytes.size) {
                    val count = input.read(bytes, total, bytes.size - total)
                    if (count <= 0) break
                    total += count
                }
                total
            } ?: return null
            if (size > MAX_BYTES) {
                Log.w(LiquidGlassModule.TAG, "glass preview: preview.json exceeds $MAX_BYTES bytes")
                return null
            }
            if (!preferences.getBoolean(ENABLED, false) || preferences.getString(DIRECTORY, null) != tree.toString()) return null
            val text = String(bytes, 0, size, Charsets.UTF_8)
            return text.takeIf { parse(it)?.packageName == packageName }
        }
    }
}
