package io.github.liuran001.mmliquidglass.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import io.github.liuran001.mmliquidglass.RemoteConfigFile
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
    private val _globalSelectedIconColor = mutableIntStateOf(0)
    val globalSelectedIconColor: Int get() = _globalSelectedIconColor.intValue

    fun setGlobalSelectedIconColor(color: Int) {
        _globalSelectedIconColor.intValue = color
        hookPrefs?.edit()?.putInt("selected_icon_color", color)?.apply()
    }

    fun setPerformanceMode(value: String) {
        val mode = if (value == "extreme") "extreme" else "standard"
        _performanceMode.value = mode
        hookPrefs?.edit()?.putString("performance_mode", mode)?.apply()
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
    private val _twitterGrokLiftDp = mutableStateOf(0)
    val twitterGrokLiftDp: Int get() = _twitterGrokLiftDp.value
    private val _pinduoduo = mutableStateOf(AppCfg())
    val pinduoduo: AppCfg get() = _pinduoduo.value
    private val _taobao = mutableStateOf(AppCfg())
    private val _alipay = mutableStateOf(AppCfg())
    val taobao: AppCfg get() = _taobao.value
    val alipay: AppCfg get() = _alipay.value
    private val _xhs = mutableStateOf(AppCfg(widthScale = 0.7f))
    val xhs: AppCfg get() = _xhs.value
    private val _idlefish = mutableStateOf(AppCfg(widthScale = 0.7f))
    private val _twitter = mutableStateOf(AppCfg())
    private val _youtube = mutableStateOf(defaultApp("youtube"))
    private val _spotify = mutableStateOf(defaultApp("spotify"))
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
    private val _spotifyPlus = mutableStateOf(PlusCfg(scale = ConfigDefaults.publishScale("spotify")))
    val spotifyPlus: PlusCfg get() = _spotifyPlus.value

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
        _globalSelectedIconColor.intValue = hookPrefs?.getInt("selected_icon_color", 0) ?: 0
        _uiMode.value = uiPrefs.getString("ui_mode", UiMode.DEFAULT) ?: UiMode.DEFAULT
        _colorMode.value = uiPrefs.getInt("color_mode", 0)
        globalOptics = uiPrefs.readOptics(GLOBAL_OPTICS, AppCfg().optics)
        globalCollapseOnScroll = uiPrefs.getBoolean(GLOBAL_SCROLL_COLLAPSE, false)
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
        val config = JSONObject(prefs.all.toSortedMap())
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
            "idlefish" to _idlefish, "steam" to _steam, "twitter" to _twitter, "youtube" to _youtube, "spotify" to _spotify)
    }

    fun appConfig(key: String): AppCfg = if (key == "bili") bili.base else appStates.getValue(key).value

    fun setApp(key: String, cfg: AppCfg) {
        if (key == "bili") _bili.value = _bili.value.copy(base = cfg) else appStates[key]?.value = cfg
        write(key, cfg)
    }

    internal var globalOptics by mutableStateOf(AppCfg().optics)
        private set

    internal var globalCollapseOnScroll by mutableStateOf(false)
        private set

    internal fun applyGlobalOptics(optics: GlassOptics) {
        for (key in appStates.keys + "bili") {
            setApp(key, optics.applyTo(appConfig(key)))
        }
        saveGlobalOptics(optics)
    }

    internal fun applyGlobalColor(color: Int) {
        setGlobalSelectedIconColor(color)
        for (key in appStates.keys + "bili") {
            setApp(key, appConfig(key).copy(selectedIconColor = color))
        }
    }

    internal fun applyGlobalScrollCollapse(enabled: Boolean) {
        for (key in (appStates.keys + "bili").filter(ConfigDefaults::supportsScrollCollapse)) {
            setApp(key, appConfig(key).copy(collapseOnScroll = enabled))
        }
        saveGlobalScrollCollapse(enabled)
    }

    internal fun saveGlobalScrollCollapse(enabled: Boolean) {
        uiPrefs.edit().putBoolean(GLOBAL_SCROLL_COLLAPSE, enabled).apply()
        globalCollapseOnScroll = enabled
    }

    private fun saveGlobalOptics(optics: GlassOptics) {
        uiPrefs.edit().putOptics(GLOBAL_OPTICS, optics).apply()
        globalOptics = optics
    }

    fun setBili(cfg: BiliCfg) {
        _bili.value = cfg
        write("bili", cfg.base)
        writePlus("bili", cfg.plus)
    }

    fun setRailwayNoticeLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _railwayNoticeLiftDp.value = dp
        hookPrefs?.edit()?.putInt("railway_notice_lift_dp", dp)?.apply()
    }

    fun setKugouPlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _kugouPlayerLiftDp.value = dp
        hookPrefs?.edit()?.putInt("kugou_player_lift_dp", dp)?.apply()
    }
    fun setQqMusicPlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _qqMusicPlayerLiftDp.value = dp
        hookPrefs?.edit()?.putInt("qqmusic_player_lift_dp", dp)?.apply()
    }

    fun setNeteasePlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _neteasePlayerLiftDp.value = dp
        hookPrefs?.edit()?.putInt("netease_player_lift_dp", dp)?.apply()
    }

    fun setSpotifyPlayerLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _spotifyPlayerLiftDp.value = dp
        hookPrefs?.edit()?.putInt("spotify_player_lift_dp", dp)?.apply()
    }

    fun setQqMusicVideoLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _qqMusicVideoLiftDp.value = dp
        hookPrefs?.edit()?.putInt("qqmusic_video_lift_dp", dp)?.apply()
    }

    fun setTwitterGrokLiftDp(value: Int) {
        val dp = value.coerceAtLeast(0)
        _twitterGrokLiftDp.value = dp
        hookPrefs?.edit()?.putInt("twitter_grok_lift_dp", dp)?.apply()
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
        saveGlobalOptics(AppCfg().optics)
        saveGlobalScrollCollapse(false)
        writeDefaults(overwrite = true)
        _globalSelectedIconColor.intValue = 0
        hookPrefs?.let { readHook(it) }
    }

    private fun defaultApp(key: String) = AppCfg(
        widthScale = ConfigDefaults.width(key),
        pillScale = ConfigDefaults.scale(key),
        offsetXdp = ConfigDefaults.offsetX(key),
        offsetDp = if (key == "railway") DEFAULT_RAILWAY_OFFSET_DP else 12,
        clarity = ConfigDefaults.clarity(key),
    )

    private fun writeDefaults(overwrite: Boolean) {
        val prefs = hookPrefs ?: return
        val defaults = ConfigDefaults.snapshot()
        val editor = prefs.edit()
        for (key in defaults.keys()) {
            if (!overwrite && prefs.contains(key)) continue
            when (val value = defaults.get(key)) {
                is Boolean -> editor.putBoolean(key, value)
                is String -> editor.putString(key, value)
                is Float -> editor.putFloat(key, value)
                is Double -> editor.putFloat(key, value.toFloat())
                is Number -> editor.putInt(key, value.toInt())
            }
        }
        editor.apply()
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

    private fun write(key: String, cfg: AppCfg) {
        val editor = hookPrefs?.edit() ?: return
        fun android.content.SharedPreferences.Editor.putApp(k: String, c: AppCfg) {
            putBoolean("${k}_enabled", c.enabled)
            putFloat("${k}_width_scale", c.widthScale)
            putInt("${k}_offset_dp", c.offsetDp)
            putInt("${k}_offsetx_dp", c.offsetXdp)
            putOptics(k, c.optics)
            putFloat("${k}_pill_scale", c.pillScale)
            putString("${k}_performance", c.performance)
            if (ConfigDefaults.supportsScrollCollapse(k)) putBoolean("${k}_collapse_on_scroll", c.collapseOnScroll)
            putInt("${k}_selected_icon_color", c.selectedIconColor)
        }
        editor.putApp(key, cfg)
        editor.apply()
    }

    fun setYoutubePlus(cfg: PlusCfg) {
        _youtubePlus.value = cfg
        writePlus("youtube", cfg)
    }

    fun setSpotifyPlus(cfg: PlusCfg) {
        _spotifyPlus.value = cfg
        writePlus("spotify", cfg)
    }

    private fun writePlus(key: String, cfg: PlusCfg) {
        val editor = hookPrefs?.edit() ?: return
        fun SharedPreferences.Editor.putPlus() = apply {
            putFloat("${key}_pub_scale", cfg.scale)
            putInt("${key}_pub_bottom_dp", cfg.bottomDp)
            putInt("${key}_pub_side_dp", cfg.sideDp)
        }
        editor.putPlus().apply()
    }

    private fun readHook(p: SharedPreferences) {
        fun mode(key: String, default: String): String? = p.getString(key, default)
        _performanceMode.value = if (mode("performance_mode", ConfigDefaults.PERFORMANCE) == "extreme") "extreme" else "standard"
        fun app(key: String, def: AppCfg): AppCfg = AppCfg(
            enabled = p.getBoolean("${key}_enabled", def.enabled),
            widthScale = p.getFloat("${key}_width_scale", def.widthScale),
            offsetDp = p.getInt("${key}_offset_dp", def.offsetDp),
            offsetXdp = p.getInt("${key}_offsetx_dp", def.offsetXdp),
            blur = p.getInt("${key}_blur", def.blur),
            tint = p.getFloat("${key}_tint", def.tint),
            pillScale = p.getFloat("${key}_pill_scale", def.pillScale),
            saturation = p.getFloat("${key}_saturation", def.saturation),
            gloss = p.getFloat("${key}_gloss", def.gloss),
            border = p.getFloat("${key}_border", def.border),
            clarity = ConfigDefaults.normalizeClarity(p.getFloat("${key}_clarity", def.clarity)),
            selectedIconColor = p.getInt("${key}_selected_icon_color", 0),
            collapseOnScroll = ConfigDefaults.supportsScrollCollapse(key) &&
                p.getBoolean("${key}_collapse_on_scroll", false),
            performance = when (val mode = mode("${key}_performance", "follow")) {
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
        _alipay.value = app("alipay", AppCfg())
        _xhs.value = app("xhs", AppCfg(widthScale = 0.7f))
        _idlefish.value = app("idlefish", AppCfg(widthScale = 0.7f))
        _steam.value = app("steam", AppCfg())
        _twitter.value = app("twitter", AppCfg())
        _youtube.value = app("youtube", defaultApp("youtube"))
        _spotify.value = app("spotify", defaultApp("spotify"))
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
        _spotifyPlus.value = readPlus(p, "spotify", PlusCfg(scale = ConfigDefaults.publishScale("spotify")))
        _tabs.value = mapOf(
            "mm" to readTabLayout(p, "mm"), "qq" to readTabLayout(p, "qq"),
            "bili" to readTabLayout(p, "bili"), "xhs" to readTabLayout(p, "xhs"), "heybox" to readTabLayout(p, "heybox"),
            "idlefish" to readTabLayout(p, "idlefish"),
            "kugou" to readTabLayout(p, "kugou"),
            "qqmusic" to readTabLayout(p, "qqmusic"),
            "netease" to readTabLayout(p, "netease"),
            "pinduoduo" to readTabLayout(p, "pinduoduo"),
            "railway" to readTabLayout(p, "railway"),
            "steam" to readTabLayout(p, "steam"),
            "twitter" to readTabLayout(p, "twitter"),
            "youtube" to readTabLayout(p, "youtube"),
            "spotify" to readTabLayout(p, "spotify"),
            "alipay" to readTabLayout(p, "alipay"), "taobao" to readTabLayout(p, "taobao"),
        )
        _bili.value = BiliCfg(
            base = app("bili", defaultApp("bili")),
            plus = readPlus(p, "bili", PlusCfg(scale = 0.95f)),
        )
    }

    private fun readPlus(p: SharedPreferences, key: String, defaults: PlusCfg = PlusCfg()) = PlusCfg(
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
