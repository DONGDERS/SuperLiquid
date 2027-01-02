package io.github.liuran001.mmliquidglass.ui.screen.settings

import io.github.liuran001.mmliquidglass.BuildConfig
import io.github.liuran001.mmliquidglass.ui.Config
import io.github.liuran001.mmliquidglass.ui.ModeProfiles
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackground
import org.json.JSONArray
import org.json.JSONObject

object ConfigBackup {
    private val appKeys: List<String> get() = Config.profileDefaults.keys
        .filter { it.endsWith("_enabled") }.map { it.removeSuffix("_enabled") }

    fun buildJson(): String = JSONObject().apply {
        put("app", "superliquid")
        put("schema", 2)
        put("version", BuildConfig.VERSION_NAME)
        put("shared", JSONObject(Config.exportSharedSettings()))
        put("modeProfiles", JSONObject().apply {
            for (mode in ModeProfiles.modes) put(mode, JSONObject(Config.exportModeProfile(mode)))
        })
        put("tabLayout", JSONObject().apply {
            for (key in appKeys) {
                val t = Config.tabLayout(key)
                put(key, JSONObject().apply {
                    if (t.isDefault) {
                        put("default", true)
                    } else {
                        put("order", JSONArray(t.order))
                        put("hidden", JSONArray(t.hidden))
                        put("catalogToken", t.catalogToken)
                        put("labels", JSONObject(t.labels))
                    }
                })
            }
        })
        put("ui", JSONObject().apply {
            put("uiMode", Config.uiMode)
            put("colorMode", Config.colorMode)
            put("interfaceTransparency", CustomBackground.transparency)
            put("customBackgroundBlur", CustomBackground.blurRadius)
        })
    }.toString(2)

    /** Missing or invalid fields do not overwrite existing settings. */
    fun applyJson(text: String): Int {
        val root = JSONObject(text)
        if (root.has("app") && root.optString("app") != "superliquid") return 0
        val schema = if (root.has("schema")) {
            readValue(root, "schema", 1) as? Int ?: return 0
        } else {
            1
        }
        val (shared, profiles) = when (schema) {
            1 -> legacyProfiles(root)
            2 -> {
                val stored = root.optJSONObject("modeProfiles")
                readValues(root.optJSONObject("shared"), scoped = false) to ModeProfiles.modes.associateWith {
                    readValues(stored?.optJSONObject(it), scoped = true)
                }
            }
            else -> return 0
        }
        val names = shared.keys + profiles.values.flatMap { it.keys }
        val sections = names.map { name ->
            name.substringBefore('_').takeIf { it in appKeys } ?: "global"
        }.toSet()
        var applied = sections.size
        if (names.isNotEmpty()) Config.importProfiles(shared, profiles)

        root.optJSONObject("tabLayout")?.let { tabs ->
            fun arr(o: JSONObject, key: String): List<String> = o.optJSONArray(key)?.let { a ->
                (0 until a.length()).mapNotNull { a.opt(it) as? String }
            }.orEmpty()
            for (key in appKeys) {
                val o = tabs.optJSONObject(key) ?: continue
                if (schema == 2 && o.opt("default") == true) {
                    Config.setTabLayout(key, Config.TabLayout())
                    continue
                }
                val token = (o.opt("catalogToken") as? String)?.takeIf { it.isNotEmpty() } ?: continue
                val labels = o.optJSONObject("labels")?.let { values ->
                    values.keys().asSequence().mapNotNull { id -> (values.opt(id) as? String)?.let { id to it } }.toMap()
                }.orEmpty()
                Config.setTabLayout(key, Config.TabLayout(arr(o, "order"), arr(o, "hidden"), token, labels))
            }
            applied++
        }
        root.optJSONObject("ui")?.let { u ->
            u.optString("uiMode").takeIf { it.isNotEmpty() }?.let(Config::setUiMode)
            (readValue(u, "colorMode", 0) as? Int)?.let(Config::setColorMode)
            (readValue(u, "interfaceTransparency", 0) as? Int)?.let(CustomBackground::updateTransparency)
            (readValue(u, "customBackgroundBlur", 0) as? Int)?.let(CustomBackground::updateBlur)
            applied++
        }
        return applied
    }

    private fun readValues(o: JSONObject?, scoped: Boolean): Map<String, Any> = buildMap {
        if (o == null) return@buildMap
        for ((key, fallback) in Config.profileDefaults) {
            if (ModeProfiles.isScoped(key) != scoped || key.contains("_tab_")) continue
            val value = readValue(o, key, fallback) ?: continue
            if (key == ModeProfiles.GLOBAL_MODE && (value as? String) !in ModeProfiles.modes) continue
            if (key.endsWith("_performance") && (value as? String) !in ModeProfiles.modes && value != "follow") continue
            put(key, value)
        }
    }

    private fun readValue(o: JSONObject, key: String, fallback: Any): Any? = when (fallback) {
        is Boolean -> runCatching { o.getBoolean(key) }.getOrNull()
        is String -> o.opt(key) as? String
        is Float, is Double -> o.optDouble(key).toFloat().takeIf { it.isFinite() }
        is Number -> o.optDouble(key).takeIf { it >= Int.MIN_VALUE && it <= Int.MAX_VALUE &&
            it == it.toInt().toDouble() }?.toInt()
        else -> null
    }

    /** A schema-1 backup has one profile; merge its supplied values into both new profiles. */
    private fun legacyProfiles(root: JSONObject): Pair<Map<String, Any>, Map<String, Map<String, Any>>> {
        val shared = mutableMapOf<String, Any>()
        val scoped = mutableMapOf<String, Any>()
        val defaults = Config.profileDefaults
        fun read(o: JSONObject, oldKey: String, flatKey: String) {
            val fallback = defaults[flatKey] ?: return
            val value = readValue(o, oldKey, fallback) ?: return
            if (flatKey == ModeProfiles.GLOBAL_MODE && (value as? String) !in ModeProfiles.modes) return
            if (flatKey.endsWith("_performance") && (value as? String) !in ModeProfiles.modes && value != "follow") return
            (if (ModeProfiles.isScoped(flatKey)) scoped else shared)[flatKey] = value
        }
        read(root, "performanceMode", ModeProfiles.GLOBAL_MODE)
        read(root, "globalCollapseOnScroll", "global_scroll_collapse")
        root.optJSONObject("ui")?.let { read(it, "globalSelectedIconColor", ModeProfiles.GLOBAL_COLOR) }
        val appFields = mapOf(
            "enabled" to "enabled", "widthScale" to "width_scale", "offsetDp" to "offset_dp",
            "offsetXdp" to "offsetx_dp", "blur" to "blur", "tint" to "tint", "pillScale" to "pill_scale",
            "saturation" to "saturation", "gloss" to "gloss", "border" to "border", "clarity" to "clarity",
            "performance" to "performance", "collapseOnScroll" to "collapse_on_scroll",
            "selectedIconColor" to "selected_icon_color", "pubScale" to "pub_scale",
            "pubBottomDp" to "pub_bottom_dp", "pubSideDp" to "pub_side_dp",
            "playerLiftDp" to "player_lift_dp", "videoLiftDp" to "video_lift_dp",
            "noticeLiftDp" to "notice_lift_dp", "grokLiftDp" to "grok_lift_dp",
        )
        for (key in appKeys) {
            val o = root.optJSONObject(key) ?: continue
            for ((old, field) in appFields) read(o, old, "${key}_$field")
        }
        return shared to ModeProfiles.modes.associateWith { scoped }
    }
}
