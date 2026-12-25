package io.github.liuran001.mmliquidglass.ui.update

import android.app.Application
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.liuran001.mmliquidglass.BuildConfig
import io.github.liuran001.mmliquidglass.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class AppRelease(
    val version: String,
    val name: String,
    val publishedAt: String,
    val notes: String,
    val githubUrl: String,
)

internal val LocalUpdateChecker = staticCompositionLocalOf<UpdateViewModel> {
    error("Update checker not provided")
}

internal class UpdateViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("release_updates", Application.MODE_PRIVATE)
    private var automaticCheckStarted = false
    var checking by mutableStateOf(false)
        private set
    var release by mutableStateOf<AppRelease?>(null)
        private set
    var choosingLink by mutableStateOf(false)
        private set
    var visible by mutableStateOf(false)
        private set

    fun checkAutomatically() {
        if (automaticCheckStarted) return
        automaticCheckStarted = true
        check(manual = false)
    }

    fun check(manual: Boolean = true) {
        if (checking) return
        checking = true
        viewModelScope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { fetchLatest() }
                val shown = preferences.getStringSet("shown_versions", emptySet()).orEmpty()
                if (latest != null && ReleaseVersion.shouldPrompt(latest.version, BuildConfig.VERSION_NAME, shown, manual)) {
                    choosingLink = false
                    release = latest
                    visible = true
                } else if (manual) {
                    Toast.makeText(getApplication<Application>(),
                        if (latest == null) R.string.update_no_release else R.string.update_latest,
                        Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (manual) Toast.makeText(getApplication<Application>(), R.string.update_failed, Toast.LENGTH_LONG).show()
            } finally {
                checking = false
            }
        }
    }

    fun markDisplayed(version: String) {
        val shown = preferences.getStringSet("shown_versions", emptySet()).orEmpty().toMutableSet()
        if (shown.add(ReleaseVersion.key(version))) preferences.edit().putStringSet("shown_versions", shown).apply()
    }

    fun chooseLink() { choosingLink = true }

    fun dismiss() {
        visible = false
        choosingLink = false
    }

    private fun fetchLatest(): AppRelease? {
        val connection = URL("https://api.github.com/repos/DONGDERS/SuperLiquid/releases/latest")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "SuperLiquid/${BuildConfig.VERSION_NAME}")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Release request failed")
            val bytes = connection.inputStream.use { it.readNBytes(1_048_577) }
            if (bytes.size > 1_048_576) throw IOException("Release response too large")
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
            val version = json.getString("tag_name")
            ReleaseVersion.key(version)
            return AppRelease(
                version = version,
                name = json.optString("name").takeUnless { it == "null" }.orEmpty(),
                publishedAt = json.optString("published_at").takeUnless { it == "null" }.orEmpty(),
                notes = json.optString("body").takeUnless { it == "null" }.orEmpty(),
                githubUrl = "https://github.com/DONGDERS/SuperLiquid/releases/tag/" + android.net.Uri.encode(version),
            )
        } finally {
            connection.disconnect()
        }
    }
}
