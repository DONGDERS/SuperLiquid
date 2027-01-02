package io.github.liuran001.mmliquidglass.ui

/** Mode overrides are local to the manager. The hook still receives one effective flat snapshot. */
internal object ModeProfiles {
    const val STANDARD = "standard"
    const val EXTREME = "extreme"
    const val GLOBAL_MODE = "performance_mode"
    const val GLOBAL_COLOR = "selected_icon_color"
    private const val PREFIX = "mode_profile_"
    val modes = listOf(STANDARD, EXTREME)

    fun effectiveMode(appMode: String?, globalMode: String): String =
        when (appMode) {
            STANDARD -> STANDARD
            EXTREME -> EXTREME
            else -> if (globalMode == EXTREME) EXTREME else STANDARD
        }

    fun key(mode: String, flatKey: String): String = "${PREFIX}${mode}_$flatKey"

    fun isProfileKey(name: String): Boolean = name.startsWith(PREFIX)

    private fun isManagerOnly(flatKey: String): Boolean = flatKey.startsWith("global_")

    fun isScoped(flatKey: String): Boolean = flatKey != GLOBAL_MODE &&
        !flatKey.endsWith("_enabled") && !flatKey.endsWith("_performance") && !flatKey.contains("_tab_")

    fun globalMode(raw: Map<String, *>, defaults: Map<String, Any>): String =
        effectiveMode(null, (raw[GLOBAL_MODE] ?: defaults[GLOBAL_MODE]) as? String ?: STANDARD)

    private fun modeForKey(flatKey: String, raw: Map<String, *>, defaults: Map<String, Any>): String {
        val global = globalMode(raw, defaults)
        if (flatKey == GLOBAL_COLOR || isManagerOnly(flatKey)) return global
        val selector = "${flatKey.substringBefore('_')}_performance"
        return effectiveMode((raw[selector] ?: defaults[selector]) as? String, global)
    }

    // Untouched profiles inherit the old flat preset, rather than overwriting it during upgrade.
    fun value(raw: Map<String, *>, mode: String, flatKey: String, default: Any): Any =
        raw[key(mode, flatKey)] ?: raw[flatKey] ?: default

    fun defaultFor(mode: String, name: String, fallback: Any, standard: Map<String, Any>): Any =
        if (mode == STANDARD) standard[name] ?: fallback else fallback

    fun export(raw: Map<String, *>, defaults: Map<String, Any>, mode: String,
               standard: Map<String, Any> = emptyMap()): Map<String, Any> =
        defaults.filterKeys(::isScoped).mapValues { (name, fallback) ->
            value(raw, mode, name, defaultFor(mode, name, fallback, standard))
        }

    fun project(raw: Map<String, *>, defaults: Map<String, Any>, forHook: Boolean = false,
                standard: Map<String, Any> = emptyMap()): Map<String, Any> {
        val projected = mutableMapOf<String, Any>()
        for ((name, v) in raw) if (!isProfileKey(name) && (!forHook || !isManagerOnly(name)) && v != null) projected[name] = v
        for ((name, fallback) in defaults) {
            if (forHook && isManagerOnly(name)) continue
            projected[name] = if (isScoped(name)) {
                val mode = modeForKey(name, raw, defaults)
                value(raw, mode, name, defaultFor(mode, name, fallback, standard))
            } else raw[name] ?: fallback
        }
        if (forHook) {
            // Resolve inheritance per host, including hosts explicitly set to the opposite mode.
            // The receiving hook can keep its existing flat-key protocol and fallback behaviour.
            for (name in defaults.keys.filter { it.endsWith("_selected_icon_color") }) {
                if (projected[name] == 0) {
                    val mode = modeForKey(name, raw, defaults)
                    projected[name] = value(raw, mode, GLOBAL_COLOR, defaultFor(mode, GLOBAL_COLOR, 0, standard))
                }
            }
            projected[GLOBAL_COLOR] = 0
        }
        return projected
    }
}
