package io.github.liuran001.mmliquidglass.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.liuran001.mmliquidglass.GlassConfig.DEFAULT_KUGOU_PLAYER_LIFT_DP
import io.github.liuran001.mmliquidglass.GlassConfig.DEFAULT_QQMUSIC_PLAYER_LIFT_DP
import io.github.liuran001.mmliquidglass.GlassConfig.DEFAULT_QQMUSIC_VIDEO_LIFT_DP
import io.github.liuran001.mmliquidglass.GlassConfig.DEFAULT_NETEASE_PLAYER_LIFT_DP
import io.github.liuran001.mmliquidglass.GlassConfig.DEFAULT_RAILWAY_OFFSET_DP
import io.github.liuran001.mmliquidglass.GlassConfig.DEFAULT_RAILWAY_NOTICE_LIFT_DP
import io.github.liuran001.mmliquidglass.GlassPreviewConfig
import io.github.liuran001.mmliquidglass.ConfigDefaults
import io.github.liuran001.mmliquidglass.TabItemSizes
import io.github.liuran001.mmliquidglass.RemoteConfigFile
import io.github.liuran001.mmliquidglass.StandardGlassPreset
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Config store for the manager.
 *
 * Settings are saved privately first, then published as an LSPosed Remote File.
 *
 * Keys are shared with GlassConfig (hook side) — keep both in sync.
 */
object Config {
    private const val GLOBAL_OPTICS = "global_optics"
    private const val GLOBAL_LEGACY_MIGRATED = "global_legacy_defaults_migrated"
    private const val GLOBAL_SCROLL_COLLAPSE = "global_scroll_collapse"

    data class AppCfg(
        val enabled: Boolean = true,
        val widthScale: Float = 1.0f,
        val offsetDp: Int = 12,
        val offsetXdp: Int = 0,
        val blur: Int = 1,
        val tint: Float = 1.0f,
        val pillScale: Float = 1.0f,
        val saturation: Float = 1.0f,
        val gloss: Float = 1.0f,
        val border: Float = 1.0f,
        val performance: String = "follow",
        val selectedIconColor: Int = 0,
        val clarity: Float = ConfigDefaults.GLASS_CLARITY,
        val collapseOnScroll: Boolean = false,
        val capsuleSizePercent: Int = 0,
        val itemSizes: TabItemSizes = TabItemSizes.DEFAULT,
    ) {
        internal val optics get() = GlassOptics(blur, tint, saturation, gloss, border, clarity)
    }

    internal data class GlassOptics(
        val blur: Int, val tint: Float, val saturation: Float, val gloss: Float, val border: Float, val clarity: Float,
    ) {
        fun applyTo(cfg: AppCfg) = cfg.copy(
            blur = blur, tint = tint, saturation = saturation, gloss = gloss, border = border, clarity = clarity,
        )
    }

    data class BiliCfg(
        val base: AppCfg = defaultApp("bili"),
        val plus: PlusCfg = PlusCfg(scale = 0.95f),
    )

    data class PlusCfg(
        val scale: Float = 1f,
        val bottomDp: Int = 12,
        val sideDp: Int = 16,
    )

    /**
     * Display order + hidden keys bound to a runtime catalog of an installed app.
     * Empty order uses the native order; a stale catalog never applies to a host.
     */
    data class TabLayout(
        val order: List<String> = emptyList(),
        val hidden: List<String> = emptyList(),
        val catalogToken: String = "",
        val labels: Map<String, String> = emptyMap(),
    ) {
        val isDefault: Boolean get() = order.isEmpty() && hidden.isEmpty() && labels.isEmpty()
    }

    private val _performanceMode = mutableStateOf(ConfigDefaults.PERFORMANCE)
    val performanceMode: String get() = _performanceMode.value
    private var globalColors by mutableStateOf(emptyMap<String, Int>())
    val globalSelectedIconColor: Int get() = globalColors[performanceMode] ?: 0

    internal fun effectiveMode(appKey: String): String =
        ModeProfiles.effectiveMode(appConfig(appKey).performance, performanceMode)

    internal fun globalSelectedIconColorForApp(appKey: String): Int =
        globalColors[effectiveMode(appKey)] ?: 0

    fun setPerformanceMode(value: String) = updateSelector(ModeProfiles.GLOBAL_MODE,
        ModeProfiles.effectiveMode(null, value))

    fun setAppPerformance(appKey: String, value: String) = updateSelector("${appKey}_performance",
        value.takeIf { it in ModeProfiles.modes } ?: "follow")

    private fun updateSelector(key: String, value: String) {
        val prefs = hookPrefs ?: return
        prefs.edit().putString(key, value).apply()
        readHook(prefs)
    }

    lateinit var uiPrefs: SharedPreferences
    private var hookPrefs: SharedPreferences? = null
    private lateinit var appContext: Context
    private val main = Handler(Looper.getMainLooper())
    private val publisher = Executors.newSingleThreadExecutor()
    private var publishedService: XposedService? = null
    private var publishedBytes: ByteArray? = null
    private var publishFailed = false
    private val publish = Runnable { publishSnapshot() }
    private val hookChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> requestPublish() }

    private val _uiMode = mutableStateOf(UiMode.DEFAULT)
    val uiMode: String get() = _uiMode.value
    val uiModeEnum: UiMode get() = UiMode.fromValue(_uiMode.value)

    var appParamsCollapsed: Boolean
        get() = uiPrefs.getBoolean("apps_params_collapsed", false)
        set(v) {
            uiPrefs.edit().putBoolean("apps_params_collapsed", v).apply()
            appParamsCollapsedState.value = v
        }
    val appParamsCollapsedState by lazy { mutableStateOf(appParamsCollapsedField()) }
    private fun appParamsCollapsedField(): Boolean =
        runCatching { uiPrefs.getBoolean("apps_params_collapsed", false) }.getOrDefault(false)

    private val _colorMode = mutableStateOf(0) // 0 system / 1 light / 2 dark
    val colorMode: Int get() = _colorMode.value

    private val _serviceConnected = mutableStateOf(false)
    val serviceConnected: Boolean get() = _serviceConnected.value

    internal var frameworkService by mutableStateOf<XposedService?>(null)
        private set

    private val _mm = mutableStateOf(AppCfg())
    val mm: AppCfg get() = _mm.value

    private val _qq = mutableStateOf(defaultApp("qq"))
    val qq: AppCfg get() = _qq.value

    private val _bili = mutableStateOf(BiliCfg())
    val bili: BiliCfg get() = _bili.value

    private val _kugou = mutableStateOf(AppCfg())
    private val _qqmusic = mutableStateOf(AppCfg())
    val kugou: AppCfg get() = _kugou.value
    val qqmusic: AppCfg get() = _qqmusic.value
    private val _netease = mutableStateOf(AppCfg())
    val netease: AppCfg get() = _netease.value
    private val _neteasePlayerLiftDp = mutableStateOf(DEFAULT_NETEASE_PLAYER_LIFT_DP)
    val neteasePlayerLiftDp: Int get() = _neteasePlayerLiftDp.value
    private val _spotifyPlayerLiftDp = mutableStateOf(ConfigDefaults.SPOTIFY_PLAYER_LIFT_DP)
    val spotifyPlayerLiftDp: Int get() = _spotifyPlayerLiftDp.value
    private val _douyinVideoLiftDp = mutableStateOf(ConfigDefaults.DOUYIN_VIDEO_LIFT_DP)
    val douyinVideoLiftDp: Int get() = _douyinVideoLiftDp.value
    private val _twitterGrokLiftDp = mutableStateOf(0)
    val twitterGrokLiftDp: Int get() = _twitterGrokLiftDp.value
    private val _pinduoduo = mutableStateOf(AppCfg())
    val pinduoduo: AppCfg get() = _pinduoduo.value
    private val _taobao = mutableStateOf(AppCfg())
    private val _taobaoBannerLiftDp = mutableStateOf(ConfigDefaults.TAOBAO_BANNER_LIFT_DP)
    val taobaoBannerLiftDp: Int get() = _taobaoBannerLiftDp.value
    private val _alipay = mutableStateOf(AppCfg())
    val taobao: AppCfg get() = _taobao.value
    val alipay: AppCfg get() = _alipay.value
    private val _xhs = mutableStateOf(AppCfg(widthScale = 0.7f))
    val xhs: AppCfg get() = _xhs.value
    private val _idlefish = mutableStateOf(AppCfg(widthScale = 0.7f))
    private val _twitter = mutableStateOf(AppCfg())
    private val _youtube = mutableStateOf(defaultApp("youtube"))
    private val _spotify = mutableStateOf(defaultApp("spotify"))
    private val _douyin = mutableStateOf(defaultApp("douyin"))
    private val _steam = mutableStateOf(AppCfg())
    val steam: AppCfg get() = _steam.value
    private val _railway = mutableStateOf(AppCfg(offsetDp = DEFAULT_RAILWAY_OFFSET_DP))
    val railway: AppCfg get() = _railway.value
    private val _railwayNoticeLiftDp = mutableStateOf(DEFAULT_RAILWAY_NOTICE_LIFT_DP)
    val railwayNoticeLiftDp: Int get() = _railwayNoticeLiftDp.value
    private val _kugouPlayerLiftDp = mutableStateOf(DEFAULT_KUGOU_PLAYER_LIFT_DP)
    private val _qqMusicPlayerLiftDp = mutableStateOf(DEFAULT_QQMUSIC_PLAYER_LIFT_DP)
    val kugouPlayerLiftDp: Int get() = _kugouPlayerLiftDp.value
    val qqMusicPlayerLiftDp: Int get() = _qqMusicPlayerLiftDp.value
    private val _qqMusicVideoLiftDp = mutableStateOf(DEFAULT_QQMUSIC_VIDEO_LIFT_DP)
    val qqMusicVideoLiftDp: Int get() = _qqMusicVideoLiftDp.value
    private val _heybox = mutableStateOf(defaultApp("heybox"))
    val heybox: AppCfg get() = _heybox.value

    private val _xhsPlus = mutableStateOf(PlusCfg())
    val xhsPlus: PlusCfg get() = _xhsPlus.value
    private val _idlefishPlus = mutableStateOf(PlusCfg())
    val idlefishPlus: PlusCfg get() = _idlefishPlus.value
    private val _heyboxPlus = mutableStateOf(PlusCfg())
    val heyboxPlus: PlusCfg get() = _heyboxPlus.value
    private val _youtubePlus = mutableStateOf(PlusCfg(scale = ConfigDefaults.publishScale("youtube")))
    val youtubePlus: PlusCfg get() = _youtubePlus.value
    private val _twitterPlus = mutableStateOf(PlusCfg(bottomDp = 0, sideDp = 0))
    val twitterPlus: PlusCfg get() = _twitterPlus.value
    private val _spotifyPlus = mutableStateOf(PlusCfg(scale = ConfigDefaults.publishScale("spotify")))
    val spotifyPlus: PlusCfg get() = _spotifyPlus.value
    private val _douyinPlus = mutableStateOf(PlusCfg(scale = ConfigDefaults.publishScale("douyin")))
    val douyinPlus: PlusCfg get() = _douyinPlus.value

    private val _tabs = mutableStateOf(mapOf(
        "mm" to TabLayout(), "qq" to TabLayout(),
        "bili" to TabLayout(), "xhs" to TabLayout(), "heybox" to TabLayout(),
        "idlefish" to TabLayout(),
        "kugou" to TabLayout(),
        "qqmusic" to TabLayout(),
        "netease" to TabLayout(),
        "pinduoduo" to TabLayout(),
        "railway" to TabLayout(),
        "steam" to TabLayout(),
        "twitter" to TabLayout(),
        "youtube" to TabLayout(),
        "spotify" to TabLayout(),
        "douyin" to TabLayout(),
        "alipay" to TabLayout(), "taobao" to TabLayout(),
    ))
    fun tabLayout(key: String): TabLayout = _tabs.value[key] ?: TabLayout()

    fun setTabLayout(key: String, t: TabLayout) {
        val snapshot = RuntimeTabs.snapshot(key)
        if (!t.isDefault && (!snapshot.current || t.catalogToken != snapshot.token)) return
        val byKey = snapshot.items.associateBy { it.key }
        val bound = t.copy(
            order = t.order.filter { it in byKey }.distinct(),
            hidden = t.hidden.filter { byKey[it]?.locked == false }.distinct(),
            labels = t.labels.filter { (id, label) -> byKey[id]?.candidates?.contains(label) == true },
        )
        _tabs.value = _tabs.value + (key to bound)
        val json = org.json.JSONArray(bound.order).toString()
        val jsonH = org.json.JSONArray(bound.hidden).toString()
        val jsonLabels = org.json.JSONObject(bound.labels).toString()
        val editor = hookPrefs?.edit() ?: return
        editor.putString("${key}_tab_order", json)
        editor.putString("${key}_tab_hidden", jsonH)
        editor.putString("${key}_tab_catalog", bound.catalogToken)
        editor.putString("${key}_tab_labels", jsonLabels)
        editor.apply()
    }

    fun init(ctx: Context) {
        if (hookPrefs != null) return
        appContext = ctx.applicationContext
        RuntimeTabs.init(ctx)
        uiPrefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        hookPrefs = ctx.getSharedPreferences("superliquid", Context.MODE_PRIVATE)
        writeDefaults(overwrite = false)
        _uiMode.value = uiPrefs.getString("ui_mode", UiMode.DEFAULT) ?: UiMode.DEFAULT
        _colorMode.value = uiPrefs.getInt("color_mode", 0)
        hookPrefs?.let { readHook(it) }
        hookPrefs?.registerOnSharedPreferenceChangeListener(hookChanged)

        try {
            XposedServiceHelper.registerListener(object :
                XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    main.post {
                        frameworkService = service
                        _serviceConnected.value = true
                        requestPublish()
                    }
                }

                override fun onServiceDied(service: XposedService) {
                    main.post {
                        if (frameworkService !== service) return@post
                        frameworkService = null
                        _serviceConnected.value = false
                        main.removeCallbacks(publish)
                    }
                }
            })
        } catch (failure: Exception) {
            Log.w("LiquidGlass", "config: LSPosed service unavailable", failure)
        }
    }

    fun requestPublish() {
        main.removeCallbacks(publish)
        main.postDelayed(publish, 100)
    }

    private fun publishSnapshot() {
        val service = frameworkService ?: return
        val prefs = hookPrefs ?: return
        publisher.execute {
            try {
                writeSnapshot(service, prefs)
                publishFailed = false
            } catch (failure: Exception) {
                if (!publishFailed) Log.w("LiquidGlass", "config: LSPosed Remote File publish failed", failure)
                publishFailed = true
                main.post {
                    if (frameworkService === service && !main.hasCallbacks(publish)) {
                        main.postDelayed(publish, 3000)
                    }
                }
            }
        }
    }

    private fun writeSnapshot(service: XposedService, prefs: SharedPreferences) {
        val config = JSONObject(ModeProfiles.project(prefs.all, profileDefaults, forHook = true, standard = standardDefaults).toSortedMap())
        GlassPreviewConfig.read(appContext)?.let { config.put(RemoteConfigFile.PREVIEW, it) }
        val bytes = RemoteConfigFile.encode(config)
        if (publishedService === service && bytes.contentEquals(publishedBytes)) return
        publishedBytes = null
        RemoteConfigFile.write(service.openRemoteFile(RemoteConfigFile.NAME), bytes)
        publishedService = service
        publishedBytes = bytes
        Log.i("LiquidGlass", "config: published LSPosed Remote File (${bytes.size} bytes)")
    }

    fun setUiMode(v: String) {
        io.github.liuran001.mmliquidglass.data.repository.SettingsRepositoryImpl().uiMode = v
        _uiMode.value = v
        AppSettingsStore.reload()
    }

    fun setColorMode(v: Int) {
        _colorMode.value = v
        uiPrefs.edit().putInt("color_mode", v).apply()
        AppSettingsStore.reload()
    }

    // ------------------------------------------------------------ hook params

    private val appStates by lazy {
        mapOf("mm" to _mm, "qq" to _qq, "heybox" to _heybox, "kugou" to _kugou,
            "qqmusic" to _qqmusic, "netease" to _netease, "pinduoduo" to _pinduoduo,
            "taobao" to _taobao, "alipay" to _alipay, "railway" to _railway, "xhs" to _xhs,
            "idlefish" to _idlefish, "steam" to _steam, "twitter" to _twitter, "youtube" to _youtube,
            "spotify" to _spotify, "douyin" to _douyin)
    }

    fun appConfig(key: String): AppCfg = if (key == "bili") bili.base else appStates.getValue(key).value

    fun setAppEnabled(key: String, enabled: Boolean) {
        val prefs = hookPrefs ?: return
        prefs.edit().putBoolean("${key}_enabled", enabled).apply()
        setAppState(key, appConfig(key).copy(enabled = enabled))
    }

    private fun setAppState(key: String, cfg: AppCfg) {
        if (key == "bili") _bili.value = _bili.value.copy(base = cfg)
        else appStates.getValue(key).value = cfg
    }

    fun setApp(key: String, cfg: AppCfg) {
        val prefs = hookPrefs ?: return
        val current = appConfig(key)
        // The selector is stored independently; switching never copies values between profiles.
        val updated = cfg.copy(
            enabled = current.enabled,
            performance = current.performance,
            capsuleSizePercent = ConfigDefaults.normalizeSizePercent(cfg.capsuleSizePercent),
            itemSizes = TabItemSizes.of(cfg.itemSizes.item(), cfg.itemSizes.icon(), cfg.itemSizes.text()),
        )
        val stored = ModeProfiles.key(effectiveMode(key), key)
        prefs.edit().apply {
            putFloat("${stored}_width_scale", updated.widthScale)
            putInt("${stored}_offset_dp", updated.offsetDp)
            putInt("${stored}_offsetx_dp", updated.offsetXdp)
            putOptics(stored, updated.optics)
            putFloat("${stored}_pill_scale", updated.pillScale)
            putInt("${stored}_capsule_size_percent", updated.capsuleSizePercent)
            putItemSizes(stored, updated.itemSizes)
            if (ConfigDefaults.supportsScrollCollapse(key)) {
                putBoolean("${stored}_collapse_on_scroll", updated.collapseOnScroll)
            }
            putInt("${stored}_selected_icon_color", updated.selectedIconColor)
        }.apply()
        setAppState(key, updated)
    }

    internal var globalOptics by mutableStateOf(AppCfg().optics)
        private set

    internal var globalCapsuleSize by mutableStateOf(0)
        private set

    internal var globalItemSizes by mutableStateOf(TabItemSizes.DEFAULT)
        private set

    internal var globalCollapseOnScroll by mutableStateOf(false)
        private set

    // A bulk edit changes only the selected global profile, even for apps using the other one.
    private fun editGlobalProfile(edit: SharedPreferences.Editor.(String) -> Unit) {
        val prefs = hookPrefs ?: return
        val editor = prefs.edit()
        editor.edit(performanceMode)
        editor.apply()
        readHook(prefs)
    }

    internal fun applyGlobalOptics(optics: GlassOptics) = editGlobalProfile { mode ->
        for (key in appStates.keys + "bili") putOptics(ModeProfiles.key(mode, key), optics)
        putOptics(ModeProfiles.key(mode, GLOBAL_OPTICS), optics)
    }

    internal fun applyGlobalColor(color: Int) = editGlobalProfile { mode ->
        for (key in appStates.keys + "bili") putInt(ModeProfiles.key(mode, "${key}_selected_icon_color"), color)
        putInt(ModeProfiles.key(mode, ModeProfiles.GLOBAL_COLOR), color)
    }

    internal fun applyGlobalCapsuleSize(percent: Int) = editGlobalProfile { mode ->
        val value = ConfigDefaults.normalizeSizePercent(percent)
        for (key in appStates.keys + "bili" + "global") {
            putInt(ModeProfiles.key(mode, "${key}_capsule_size_percent"), value)
        }
    }

    internal fun applyGlobalItemSizes(sizes: TabItemSizes) = editGlobalProfile { mode ->
        val value = TabItemSizes.of(sizes.item(), sizes.icon(), sizes.text())
        for (key in appStates.keys + "bili" + "global") putItemSizes(ModeProfiles.key(mode, key), value)
    }

    private fun SharedPreferences.Editor.putItemSizes(key: String, sizes: TabItemSizes) {
        putInt("${key}_item_size_percent", sizes.item())
        putInt("${key}_item_icon_size_percent", sizes.icon())
        putInt("${key}_item_text_size_percent", sizes.text())
    }

    internal fun applyGlobalScrollCollapse(enabled: Boolean) = editGlobalProfile { mode ->
        for (key in (appStates.keys + "bili").filter(ConfigDefaults::supportsScrollCollapse)) {
            putBoolean(ModeProfiles.key(mode, "${key}_collapse_on_scroll"), enabled)
        }
        putBoolean(ModeProfiles.key(mode, GLOBAL_SCROLL_COLLAPSE), enabled)
    }

    fun setBiliPlus(cfg: PlusCfg) {
        _bili.value = _bili.value.copy(plus = cfg)
        writePlus("bili", cfg)
    }

    private fun writeLift(appKey: String, name: String, dp: Int) {
        hookPrefs?.edit()?.putInt(ModeProfiles.key(effectiveMode(appKey), "${appKey}_$name"), dp)?.apply()
    }

    fun setTaobaoBannerLiftDp(value: Int) {
        val dp = ConfigDefaults.normalizeTaobaoBannerLiftDp(value)
        _taobaoBannerLiftDp.value = dp
        writeLift("taobao", "banner_lift_dp", dp)
    }

    fun setRailwayNoticeLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _railwayNoticeLiftDp.value = dp
        writeLift("railway", "notice_lift_dp", dp)
    }

    fun setKugouPlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _kugouPlayerLiftDp.value = dp
        writeLift("kugou", "player_lift_dp", dp)
    }
    fun setQqMusicPlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _qqMusicPlayerLiftDp.value = dp
        writeLift("qqmusic", "player_lift_dp", dp)
    }

    fun setNeteasePlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _neteasePlayerLiftDp.value = dp
        writeLift("netease", "player_lift_dp", dp)
    }

    fun setSpotifyPlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _spotifyPlayerLiftDp.value = dp
        writeLift("spotify", "player_lift_dp", dp)
    }

    fun setDouyinVideoLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _douyinVideoLiftDp.value = dp
        writeLift("douyin", "video_lift_dp", dp)
    }

    fun setQqMusicVideoLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _qqMusicVideoLiftDp.value = dp
        writeLift("qqmusic", "video_lift_dp", dp)
    }

    fun setTwitterGrokLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _twitterGrokLiftDp.value = dp
        writeLift("twitter", "grok_lift_dp", dp)
    }

    fun setXhsPlus(cfg: PlusCfg) {
        _xhsPlus.value = cfg
        writePlus("xhs", cfg)
    }
    fun setIdlefishPlus(cfg: PlusCfg) {
        _idlefishPlus.value = cfg
        writePlus("idlefish", cfg)
    }

    fun setHeyboxPlus(cfg: PlusCfg) {
        _heyboxPlus.value = cfg
        writePlus("heybox", cfg)
    }

    /**
     * Back to built-in defaults. The tab layout is part of what the settings
     * copy promises ("clear all tab-bar glass parameters"), and an empty order /
     * hidden set is exactly the native order — leaving them behind made the
     * button look half-broken.
     */
    fun resetDefaults() {
        writeDefaults(overwrite = true)
        hookPrefs?.let { readHook(it) }
    }

    private fun defaultApp(key: String) = AppCfg(
        widthScale = ConfigDefaults.width(key),
        pillScale = ConfigDefaults.scale(key),
        offsetXdp = ConfigDefaults.offsetX(key),
        offsetDp = if (key == "railway") DEFAULT_RAILWAY_OFFSET_DP else 12,
        clarity = ConfigDefaults.clarity(key),
        performance = ConfigDefaults.appPerformance(key),
    )

    internal val profileDefaults: Map<String, Any> by lazy {
        val defaults = ConfigDefaults.snapshot()
        defaults.keys().asSequence().associateWith { defaults.get(it) }.toMutableMap().apply {
            putAll(opticsValues(AppCfg().optics))
            put(GLOBAL_SCROLL_COLLAPSE, false)
            put("global_capsule_size_percent", 0)
            put("global_item_size_percent", 0)
            put("global_item_icon_size_percent", 0)
            put("global_item_text_size_percent", 0)
        }
    }

    private val standardDefaults: Map<String, Any> by lazy {
        val preset = StandardGlassPreset.snapshot()
        profileDefaults.filterKeys { ModeProfiles.isScoped(it) && preset.has(it) }.mapValues { (key, fallback) ->
            when (fallback) {
                is Float, is Double -> preset.getDouble(key).toFloat()
                is Int -> preset.getInt(key)
                is Boolean -> preset.getBoolean(key)
                else -> fallback
            }
        }
    }

    private fun opticsValues(optics: GlassOptics): Map<String, Any> = mapOf(
        "${GLOBAL_OPTICS}_blur" to optics.blur, "${GLOBAL_OPTICS}_tint" to optics.tint,
        "${GLOBAL_OPTICS}_saturation" to optics.saturation, "${GLOBAL_OPTICS}_gloss" to optics.gloss,
        "${GLOBAL_OPTICS}_border" to optics.border, "${GLOBAL_OPTICS}_clarity" to optics.clarity,
    )

    private fun writeDefaults(overwrite: Boolean) {
        val prefs = hookPrefs ?: return
        val editor = prefs.edit()
        if (overwrite) {
            prefs.all.keys.filter { ModeProfiles.isProfileKey(it) ||
                (profileDefaults.containsKey(it) && ModeProfiles.isScoped(it)) }.forEach { editor.remove(it) }
        } else if (!prefs.getBoolean(GLOBAL_LEGACY_MIGRATED, false)) {
            // Preserve settings from older managers without seeding mode-scoped defaults as flat overrides.
            val oldGlobal = opticsValues(uiPrefs.readOptics(GLOBAL_OPTICS, AppCfg().optics)) +
                (GLOBAL_SCROLL_COLLAPSE to uiPrefs.getBoolean(GLOBAL_SCROLL_COLLAPSE, false))
            for ((key, value) in oldGlobal) {
                if (uiPrefs.contains(key) && !prefs.contains(key)) editor.putValue(key, value)
            }
        }
        editor.putBoolean(GLOBAL_LEGACY_MIGRATED, true)
        for ((key, value) in profileDefaults) {
            if (!ModeProfiles.isScoped(key) && (overwrite || !prefs.contains(key))) editor.putValue(key, value)
        }
        editor.apply()
    }

    private fun SharedPreferences.Editor.putValue(key: String, value: Any) {
        when (value) {
            is Boolean -> putBoolean(key, value)
            is String -> putString(key, value)
            is Float -> putFloat(key, value)
            is Double -> putFloat(key, value.toFloat())
            is Number -> putInt(key, value.toInt())
        }
    }

    internal fun exportSharedSettings(): Map<String, Any> {
        val raw = hookPrefs?.all.orEmpty()
        return profileDefaults.filterKeys { !ModeProfiles.isScoped(it) && !it.contains("_tab_") }
            .mapValues { (key, fallback) -> raw[key] ?: fallback }
    }

    internal fun exportModeProfile(mode: String): Map<String, Any> =
        ModeProfiles.export(hookPrefs?.all.orEmpty(), profileDefaults, mode, standardDefaults)

    internal fun importProfiles(shared: Map<String, Any>, profiles: Map<String, Map<String, Any>>) {
        val prefs = hookPrefs ?: return
        val editor = prefs.edit()
        for ((key, value) in shared) editor.putValue(key, value)
        for ((mode, values) in profiles) {
            for ((key, value) in values) editor.putValue(ModeProfiles.key(mode, key), value)
        }
        editor.apply()
        readHook(prefs)
    }

    private fun SharedPreferences.Editor.putOptics(key: String, optics: GlassOptics) = apply {
        putInt("${key}_blur", optics.blur)
        putFloat("${key}_tint", optics.tint)
        putFloat("${key}_saturation", optics.saturation)
        putFloat("${key}_gloss", optics.gloss)
        putFloat("${key}_border", optics.border)
        putFloat("${key}_clarity", optics.clarity)
    }

    private fun SharedPreferences.readOptics(key: String, defaults: GlassOptics) = GlassOptics(
        getInt("${key}_blur", defaults.blur),
        getFloat("${key}_tint", defaults.tint),
        getFloat("${key}_saturation", defaults.saturation),
        getFloat("${key}_gloss", defaults.gloss),
        getFloat("${key}_border", defaults.border),
        ConfigDefaults.normalizeClarity(getFloat("${key}_clarity", defaults.clarity)),
    )

    fun setYoutubePlus(cfg: PlusCfg) {
        _youtubePlus.value = cfg
        writePlus("youtube", cfg)
    }

    fun setTwitterPlus(cfg: PlusCfg) {
        _twitterPlus.value = cfg
        writePlus("twitter", cfg)
    }

    fun setSpotifyPlus(cfg: PlusCfg) {
        _spotifyPlus.value = cfg
        writePlus("spotify", cfg)
    }

    fun setDouyinPlus(cfg: PlusCfg) {
        _douyinPlus.value = cfg
        writePlus("douyin", cfg)
    }

    private fun writePlus(key: String, cfg: PlusCfg) {
        val stored = ModeProfiles.key(effectiveMode(key), key)
        hookPrefs?.edit()?.putFloat("${stored}_pub_scale", cfg.scale)
            ?.putInt("${stored}_pub_bottom_dp", cfg.bottomDp)
            ?.putInt("${stored}_pub_side_dp", cfg.sideDp)?.apply()
    }

    private class EffectiveValues(private val values: Map<String, Any>) {
        fun getBoolean(key: String, fallback: Boolean) = values[key] as? Boolean ?: fallback
        fun getFloat(key: String, fallback: Float) = (values[key] as? Number)?.toFloat() ?: fallback
        fun getInt(key: String, fallback: Int) = (values[key] as? Number)?.toInt() ?: fallback
        fun getString(key: String, fallback: String) = values[key] as? String ?: fallback
    }

    private fun readHook(prefs: SharedPreferences) {
        val raw = prefs.all
        val p = EffectiveValues(ModeProfiles.project(raw, profileDefaults, standard = standardDefaults))
        _performanceMode.value = ModeProfiles.globalMode(raw, profileDefaults)
        globalColors = ModeProfiles.modes.associateWith {
            val fallback = ModeProfiles.defaultFor(it, ModeProfiles.GLOBAL_COLOR, 0, standardDefaults)
            (ModeProfiles.value(raw, it, ModeProfiles.GLOBAL_COLOR, fallback) as? Number)?.toInt() ?: 0
        }
        globalOptics = GlassOptics(
            p.getInt("${GLOBAL_OPTICS}_blur", 1), p.getFloat("${GLOBAL_OPTICS}_tint", 1f),
            p.getFloat("${GLOBAL_OPTICS}_saturation", 1f), p.getFloat("${GLOBAL_OPTICS}_gloss", 1f),
            p.getFloat("${GLOBAL_OPTICS}_border", 1f),
            ConfigDefaults.normalizeClarity(p.getFloat("${GLOBAL_OPTICS}_clarity", ConfigDefaults.GLASS_CLARITY)),
        )
        globalCollapseOnScroll = p.getBoolean(GLOBAL_SCROLL_COLLAPSE, false)
        fun itemSizes(key: String) = TabItemSizes.of(
            p.getInt("${key}_item_size_percent", 0),
            p.getInt("${key}_item_icon_size_percent", 0),
            p.getInt("${key}_item_text_size_percent", 0),
        )
        globalCapsuleSize = ConfigDefaults.normalizeSizePercent(p.getInt("global_capsule_size_percent", 0))
        globalItemSizes = itemSizes("global")
        fun app(key: String, def: AppCfg): AppCfg = AppCfg(
            enabled = p.getBoolean("${key}_enabled", def.enabled),
            widthScale = p.getFloat("${key}_width_scale", def.widthScale),
            offsetDp = p.getInt("${key}_offset_dp", def.offsetDp),
            offsetXdp = p.getInt("${key}_offsetx_dp", def.offsetXdp),
            blur = p.getInt("${key}_blur", def.blur),
            tint = p.getFloat("${key}_tint", def.tint),
            pillScale = p.getFloat("${key}_pill_scale", def.pillScale),
            capsuleSizePercent = ConfigDefaults.normalizeSizePercent(
                p.getInt("${key}_capsule_size_percent", def.capsuleSizePercent),
            ),
            itemSizes = itemSizes(key),
            saturation = p.getFloat("${key}_saturation", def.saturation),
            gloss = p.getFloat("${key}_gloss", def.gloss),
            border = p.getFloat("${key}_border", def.border),
            clarity = ConfigDefaults.normalizeClarity(p.getFloat("${key}_clarity", def.clarity)),
            selectedIconColor = p.getInt("${key}_selected_icon_color", 0),
            collapseOnScroll = ConfigDefaults.supportsScrollCollapse(key) &&
                p.getBoolean("${key}_collapse_on_scroll", false),
            performance = when (val mode = p.getString("${key}_performance", def.performance)) {
                "standard", "extreme" -> mode
                else -> "follow"
            },
        )
        _mm.value = app("mm", AppCfg())
        _qq.value = app("qq", defaultApp("qq"))
        _heybox.value = app("heybox", defaultApp("heybox"))
        _kugou.value = app("kugou", AppCfg())
        _qqmusic.value = app("qqmusic", AppCfg())
        _netease.value = app("netease", AppCfg())
        _neteasePlayerLiftDp.value = p.getInt("netease_player_lift_dp", DEFAULT_NETEASE_PLAYER_LIFT_DP).coerceAtLeast(0)
        _pinduoduo.value = app("pinduoduo", AppCfg())
        _taobao.value = app("taobao", AppCfg())
        _taobaoBannerLiftDp.value = ConfigDefaults.normalizeTaobaoBannerLiftDp(
            p.getInt("taobao_banner_lift_dp", ConfigDefaults.TAOBAO_BANNER_LIFT_DP),
        )
        _alipay.value = app("alipay", AppCfg())
        _xhs.value = app("xhs", AppCfg(widthScale = 0.7f))
        _idlefish.value = app("idlefish", AppCfg(widthScale = 0.7f))
        _steam.value = app("steam", AppCfg())
        _twitter.value = app("twitter", AppCfg())
        _youtube.value = app("youtube", defaultApp("youtube"))
        _spotify.value = app("spotify", defaultApp("spotify"))
        _douyin.value = app("douyin", defaultApp("douyin"))
        _douyinVideoLiftDp.value = p.getInt(
            "douyin_video_lift_dp", ConfigDefaults.DOUYIN_VIDEO_LIFT_DP,
        ).coerceAtLeast(0)
        _spotifyPlayerLiftDp.value = p.getInt("spotify_player_lift_dp", ConfigDefaults.SPOTIFY_PLAYER_LIFT_DP).coerceAtLeast(0)
        _twitterGrokLiftDp.value = p.getInt("twitter_grok_lift_dp", 0).coerceAtLeast(0)
        _railway.value = app("railway", AppCfg(offsetDp = DEFAULT_RAILWAY_OFFSET_DP))
        _railwayNoticeLiftDp.value = p.getInt("railway_notice_lift_dp", DEFAULT_RAILWAY_NOTICE_LIFT_DP).coerceAtLeast(0)
        _kugouPlayerLiftDp.value = p.getInt("kugou_player_lift_dp", DEFAULT_KUGOU_PLAYER_LIFT_DP).coerceAtLeast(0)
        _qqMusicPlayerLiftDp.value = p.getInt("qqmusic_player_lift_dp", DEFAULT_QQMUSIC_PLAYER_LIFT_DP).coerceAtLeast(0)
        _qqMusicVideoLiftDp.value = p.getInt("qqmusic_video_lift_dp", DEFAULT_QQMUSIC_VIDEO_LIFT_DP).coerceAtLeast(0)
        _xhsPlus.value = readPlus(p, "xhs")
        _idlefishPlus.value = readPlus(p, "idlefish")
        _heyboxPlus.value = readPlus(p, "heybox")
        _youtubePlus.value = readPlus(p, "youtube", PlusCfg(scale = ConfigDefaults.publishScale("youtube")))
        _twitterPlus.value = readPlus(p, "twitter", PlusCfg(bottomDp = 0, sideDp = 0))
        _spotifyPlus.value = readPlus(p, "spotify", PlusCfg(scale = ConfigDefaults.publishScale("spotify")))
        _douyinPlus.value = readPlus(p, "douyin", PlusCfg(scale = ConfigDefaults.publishScale("douyin")))
        _tabs.value = mapOf(
            "mm" to readTabLayout(prefs, "mm"), "qq" to readTabLayout(prefs, "qq"),
            "bili" to readTabLayout(prefs, "bili"), "xhs" to readTabLayout(prefs, "xhs"), "heybox" to readTabLayout(prefs, "heybox"),
            "idlefish" to readTabLayout(prefs, "idlefish"),
            "kugou" to readTabLayout(prefs, "kugou"),
            "qqmusic" to readTabLayout(prefs, "qqmusic"),
            "netease" to readTabLayout(prefs, "netease"),
            "pinduoduo" to readTabLayout(prefs, "pinduoduo"),
            "railway" to readTabLayout(prefs, "railway"),
            "steam" to readTabLayout(prefs, "steam"),
            "twitter" to readTabLayout(prefs, "twitter"),
            "youtube" to readTabLayout(prefs, "youtube"),
            "spotify" to readTabLayout(prefs, "spotify"),
            "douyin" to readTabLayout(prefs, "douyin"),
            "alipay" to readTabLayout(prefs, "alipay"), "taobao" to readTabLayout(prefs, "taobao"),
        )
        _bili.value = BiliCfg(
            base = app("bili", defaultApp("bili")),
            plus = readPlus(p, "bili", PlusCfg(scale = 0.95f)),
        )
    }

    private fun readPlus(p: EffectiveValues, key: String, defaults: PlusCfg = PlusCfg()) = PlusCfg(
        scale = p.getFloat("${key}_pub_scale", defaults.scale),
        bottomDp = p.getInt("${key}_pub_bottom_dp", defaults.bottomDp),
        sideDp = p.getInt("${key}_pub_side_dp", defaults.sideDp),
    )

    /** Tolerant <key>_tab_* read: corrupt JSON → default (native order). */
    private fun readTabLayout(p: SharedPreferences, key: String): TabLayout {
        fun arr(name: String): List<String> = runCatching {
            val s = p.getString(name, null) ?: return emptyList()
            if (s.isEmpty()) return emptyList()
            val a = org.json.JSONArray(s)
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
        return TabLayout(order = arr("${key}_tab_order"), hidden = arr("${key}_tab_hidden"),
            catalogToken = p.getString("${key}_tab_catalog", "").orEmpty(),
            labels = runCatching {
                val json = org.json.JSONObject(p.getString("${key}_tab_labels", "{}") ?: "{}")
                json.keys().asSequence().associateWith { json.getString(it) }
            }.getOrDefault(emptyMap()))
    }
}
