package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import io.github.libxposed.api.XposedInterface;

/**
 * Per-host settings read from the module's LSPosed Remote File.
 */
public final class GlassConfig {

    /** Named before QQ was a target; kept so existing WeChat setups still read. */
    private static final String PREFS = "wx_liquid_glass_cfg";

    /** Distance between the bottom of the glass pill and the screen edge, dp. */
    static volatile int barOffsetDp = 12;
    static volatile boolean extremePerformance = false;
    static volatile boolean collapseOnScroll;
    static volatile int selectedIconColor = 0;
    public static final int BILI_SELECTED_ICON_DEFAULT = 0xFFFB7299;

    public static int twitterSelectedIconDefault(boolean night) {
        return night ? 0xFFEFF3F4 : 0xFF0F1419;
    }

    static int selectedIconColor(int fallback) {
        int color = selectedIconColor;
        return color == 0 ? fallback : color | 0xFF000000;
    }
    /** Horizontal offset of the glass pill from screen centre, dp (negative = left). */
    static volatile int barOffsetXDp = 0;
    /** Pill width multiplier, per app (bili default 0.7, others 1.0). */
    static volatile float widthScale = 1f;
    /** Region-buffer stack-blur radius for the glass sampling. */
    static volatile int blurRadius = 3;
    /** Whole-tab-bar scale (height+width+glyphs), applied to the host view. */
    static volatile float pillScale = 1f;
    static volatile int capsuleSizePercent;
    static volatile TabItemSizes tabItemSizes = TabItemSizes.DEFAULT;
    /** Multiplier over the built-in glass tint alphas (0.2 – 2.0). */
    static volatile float tintStrength = 1f;
    static volatile float clarity = ConfigDefaults.GLASS_CLARITY;
    /** Extra saturation on the sampled backdrop (refraction feel, 1.0 – 1.3). */
    static volatile float saturationBoost = 1f;
    /** Gloss highlight strength multiplier (0 – 2). */
    static volatile float glossStrength = 1f;
    /** Border stroke width multiplier (0.5 – 2). */
    static volatile float borderWidthScale = 1f;
    /** Whether the real Bilibili bottom bar is kept hidden under the glass. */
    /** Publish-pill size multiplier and bottom/right margins, dp. */
    static final int DEFAULT_PUB_BOTTOM_DP = 12;
    static final int DEFAULT_PUB_SIDE_DP = 16;
    static volatile float pubScale = 1f;
    static volatile int pubBottomDp = DEFAULT_PUB_BOTTOM_DP;
    static volatile int pubSideDp = DEFAULT_PUB_SIDE_DP;
    /** Fallback route when no live publish route was learned. */
    static volatile String biliPublishFallback = "bilibili://uper/center_plus";

    /** Floating-bar tab layout (ALL hosts): display order (titles) and hidden
     *  set, matched against each bar's tab titles. The manager writes these as
     *  JSON string arrays under <app>_tab_order / <app>_tab_hidden. */
    static volatile String[] tabOrder = new String[0];
    static volatile String[] tabHidden = new String[0];
    private static volatile String tabCatalogToken = "";
    private static volatile org.json.JSONObject tabLabels = new org.json.JSONObject();

    static String tabLabelsRevision() {
        return tabLabels.toString();
    }

    static String tabLabel(String key, String fallback) {
        String label = tabLabels.optString(key, fallback);
        return TabCatalogRules.validText(label) ? label : fallback;
    }
    private static volatile long hostVersionCode = -1;
    private static volatile long hostUpdatedAt;

    static boolean matchesTabCatalog(java.util.List<String> keys) {
        return TabCatalogRules.matchesCatalog(tabCatalogToken, hostVersionCode, hostUpdatedAt, keys);
    }
    static boolean matchesTabCatalog(String[] keys) {
        return matchesTabCatalog(java.util.Arrays.asList(keys));
    }

    static volatile boolean enabled = true;
    public static final int DEFAULT_KUGOU_PLAYER_LIFT_DP = 0;
    public static final int DEFAULT_QQMUSIC_PLAYER_LIFT_DP = 0;
    public static final int DEFAULT_QQMUSIC_VIDEO_LIFT_DP = 0;
    public static final int DEFAULT_NETEASE_PLAYER_LIFT_DP = 0;
    public static final int DEFAULT_RAILWAY_OFFSET_DP = 3;
    public static final int DEFAULT_RAILWAY_NOTICE_LIFT_DP = 0;
    static volatile int twitterGrokLiftDp;
    static volatile int railwayNoticeLiftDp = DEFAULT_RAILWAY_NOTICE_LIFT_DP;
    static volatile int kugouPlayerLiftDp = DEFAULT_KUGOU_PLAYER_LIFT_DP;
    static volatile int qqMusicPlayerLiftDp = DEFAULT_QQMUSIC_PLAYER_LIFT_DP;
    static volatile int qqMusicVideoLiftDp = DEFAULT_QQMUSIC_VIDEO_LIFT_DP;
    static volatile int neteasePlayerLiftDp = DEFAULT_NETEASE_PLAYER_LIFT_DP;
    static volatile int spotifyPlayerLiftDp;
    static volatile int douyinVideoLiftDp;
    static volatile int taobaoBannerLiftDp = ConfigDefaults.TAOBAO_BANNER_LIFT_DP;

    private static volatile String keyPrefix = "";
    private static volatile boolean moduleLayerRead = false;

    /** App key ("mm"/"qq"/"bili"/"heybox"), "" when unknown. */
    static String key() {
        return keyPrefix;
    }

    private static String hostPackage;
    private static XposedInterface module;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private static final LinkedHashSet<Activity> FOREGROUND = new LinkedHashSet<>();
    private static final Runnable CHECK = GlassConfig::checkRemoteFile;
    private static final long CHECK_INTERVAL_MS = 2000;
    private static boolean checking;
    private static boolean readFailed;
    private static String lastText;
    private static Map<String, Object> lastParams;
    private static String preview;

    static void onResume(Activity activity) {
        FOREGROUND.remove(activity);
        FOREGROUND.add(activity);
        MAIN.removeCallbacks(CHECK);
        checkRemoteFile();
        GlassPreview.onResume(activity, preview);
    }

    static void onPause(Activity activity) {
        FOREGROUND.remove(activity);
        GlassPreview.onPause(activity);
        if (FOREGROUND.isEmpty()) MAIN.removeCallbacks(CHECK);
    }

    private static void checkRemoteFile() {
        if (module == null || checking || FOREGROUND.isEmpty()) return;
        checking = true;
        IO.execute(() -> {
            String text = readRemoteFile();
            MAIN.post(() -> {
                checking = false;
                if (FOREGROUND.isEmpty()) return;
                try {
                    String oldPreview = preview;
                    if (applySnapshot(text, false)) LiquidGlassInstaller.refreshConfig();
                    if (!Objects.equals(oldPreview, preview)) {
                        Activity latest = null;
                        for (Activity candidate : FOREGROUND) latest = candidate;
                        if (latest != null) GlassPreview.onResume(latest, preview);
                    }
                } catch (RuntimeException failure) {
                    LiquidGlassModule.logErr("config: refreshing host after snapshot failed", failure);
                } finally {
                    MAIN.postDelayed(CHECK, CHECK_INTERVAL_MS);
                }
            });
        });
    }

    private static String readRemoteFile() {
        try {
            String text = RemoteConfigFile.read(module.openRemoteFile(RemoteConfigFile.NAME));
            if (readFailed) LiquidGlassModule.log(android.util.Log.INFO, "config: LSPosed Remote File readable again");
            readFailed = false;
            return text;
        } catch (Exception failure) {
            if (!readFailed) LiquidGlassModule.logErr("config: LSPosed Remote File unavailable; keeping current values", failure);
            readFailed = true;
            return null;
        }
    }

    private static boolean applySnapshot(String text, boolean initial) {
        if (text == null || text.equals(lastText)) return false;
        JSONObject config;
        try {
            config = new JSONObject(text);
        } catch (org.json.JSONException invalid) {
            LiquidGlassModule.logErr("config: invalid LSPosed Remote File JSON", invalid);
            return false;
        }
        lastText = text;
        preview = config.optString(RemoteConfigFile.PREVIEW, null);
        String enabledKey = k("enabled");
        if (initial) enabled = config.optBoolean(enabledKey, true);
        Map<String, Object> params = new HashMap<>();
        config.keys().forEachRemaining(key -> {
            if (key.equals(enabledKey)) return;
            if (key.startsWith(keyPrefix + "_") || "performance_mode".equals(key)
                    || "selected_icon_color".equals(key)) {
                params.put(key, config.opt(key));
            }
        });
        if (params.equals(lastParams)) return false;
        lastParams = params;
        resetValues();
        if (!isExtreme(config)) apply(StandardGlassPreset.snapshot());
        apply(config);
        applyMode(config);
        HostApp app = HostApp.forPackage(hostPackage);
        if (app != null) app.widthScale = widthScale;
        return true;
    }

    private GlassConfig() {
    }

    /** App key for a package, or "" when unknown. */
    private static String prefixFor(String pkg) {
        if (HostApp.BILIBILI.pkg.equals(pkg)) return "bili";
        if (HostApp.XHS.pkg.equals(pkg)) return "xhs";
        if (HostApp.IDLEFISH.pkg.equals(pkg)) return "idlefish";
        if (HostApp.STEAM.pkg.equals(pkg)) return "steam";
        if (HostApp.TWITTER.pkg.equals(pkg)) return "twitter";
        if (HostApp.YOUTUBE.pkg.equals(pkg)) return "youtube";
        if (HostApp.SPOTIFY.pkg.equals(pkg)) return "spotify";
        if (HostApp.DOUYIN.pkg.equals(pkg)) return "douyin";
        if (HostApp.WECHAT.pkg.equals(pkg)) return "mm";
        if (HostApp.QQ.pkg.equals(pkg)) return "qq";
        if (HostApp.HEYBOX.pkg.equals(pkg)) return "heybox";
        if (HostApp.KUGOU.pkg.equals(pkg)) return "kugou";
        if (HostApp.QQMUSIC.pkg.equals(pkg)) return "qqmusic";
        if (HostApp.NETEASE.pkg.equals(pkg)) return "netease";
        if (HostApp.PINDUODUO.pkg.equals(pkg)) return "pinduoduo";
        if (HostApp.TAOBAO.pkg.equals(pkg)) return "taobao";
        if (HostApp.ALIPAY.pkg.equals(pkg)) return "alipay";
        if (HostApp.RAILWAY.pkg.equals(pkg)) return RailwayHomeBar.KEY;
        return "";
    }

    private static String k(String name) {
        String p = keyPrefix;
        return p.isEmpty() ? name : p + "_" + name;
    }

    /**
     * Read the initial snapshot before installing hooks that consume it.
     */
    static void setModule(XposedInterface xp, String pkg) {
        keyPrefix = prefixFor(pkg);
        hostPackage = pkg;
        module = xp;
        enabled = true;
        lastText = null;
        lastParams = null;
        resetValues();
        if (applySnapshot(readRemoteFile(), true)) return;
        if (!extremePerformance) {
            JSONObject preset = StandardGlassPreset.snapshot();
            apply(preset);
            applyMode(preset);
        }
        HostApp app = HostApp.forPackage(pkg);
        if (app != null) app.widthScale = widthScale;
    }

    private static void resetValues() {
        // Reset to per-app defaults before layering, so a prefix switch in a
        // long-lived process cannot inherit another app's values.
        extremePerformance = ConfigDefaults.isExtremePerformance(
                ConfigDefaults.appPerformance(keyPrefix), ConfigDefaults.PERFORMANCE);
        collapseOnScroll = false;
        selectedIconColor = 0;
        kugouPlayerLiftDp = DEFAULT_KUGOU_PLAYER_LIFT_DP;
        qqMusicPlayerLiftDp = DEFAULT_QQMUSIC_PLAYER_LIFT_DP;
        qqMusicVideoLiftDp = DEFAULT_QQMUSIC_VIDEO_LIFT_DP;
        neteasePlayerLiftDp = DEFAULT_NETEASE_PLAYER_LIFT_DP;
        spotifyPlayerLiftDp = ConfigDefaults.SPOTIFY_PLAYER_LIFT_DP;
        douyinVideoLiftDp = ConfigDefaults.DOUYIN_VIDEO_LIFT_DP;
        taobaoBannerLiftDp = ConfigDefaults.TAOBAO_BANNER_LIFT_DP;
        railwayNoticeLiftDp = DEFAULT_RAILWAY_NOTICE_LIFT_DP;
        twitterGrokLiftDp = 0;
        barOffsetDp = RailwayHomeBar.KEY.equals(keyPrefix) ? DEFAULT_RAILWAY_OFFSET_DP : 12;
        barOffsetXDp = ConfigDefaults.offsetX(keyPrefix);
        widthScale = ConfigDefaults.width(keyPrefix);
        blurRadius = 1;
        tintStrength = 1f;
        clarity = ConfigDefaults.clarity(keyPrefix);
        // These six were missing from the reset and would have survived a
        // prefix switch in a long-lived process, contradicting the contract
        // stated above (and the comment claiming a complete reset).
        pillScale = ConfigDefaults.scale(keyPrefix);
        capsuleSizePercent = 0;
        tabItemSizes = TabItemSizes.DEFAULT;
        saturationBoost = 1f;
        glossStrength = 1f;
        borderWidthScale = 1f;
        tabOrder = new String[0];
        tabHidden = new String[0];
        tabCatalogToken = "";
        tabLabels = new org.json.JSONObject();
        pubScale = ConfigDefaults.publishScale(keyPrefix);
        pubBottomDp = ConfigDefaults.publishBottom(keyPrefix);
        pubSideDp = ConfigDefaults.publishSide(keyPrefix);
        biliPublishFallback = "bilibili://uper/center_plus";
        moduleLayerRead = false;

    }

    static void ensureHostVersion(Context ctx) {
        if (hostVersionCode >= 0 && hostUpdatedAt > 0) return;
        try {
            android.content.pm.PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            hostUpdatedAt = info.lastUpdateTime;
            hostVersionCode = info.getLongVersionCode();
        } catch (Exception failure) {
            LiquidGlassModule.logErr("tab layout: host version unavailable", failure);
        }
    }

    static void load(Context ctx) {
        ensureHostVersion(ctx);
        try {
            SharedPreferences p = ctx.getSharedPreferences(PREFS, 0);
            if (!moduleLayerRead) {
                barOffsetDp = p.getInt("barOffsetDp", barOffsetDp);
            }
        } catch (Throwable t) {
            LiquidGlassModule.logErr("config load failed", t);
        }
    }

    private static boolean isExtreme(JSONObject config) {
        String appMode = config.optString(k("performance"), ConfigDefaults.appPerformance(keyPrefix));
        String globalMode = config.optString("performance_mode", ConfigDefaults.PERFORMANCE);
        return ConfigDefaults.isExtremePerformance(appMode, globalMode);
    }

    private static void applyMode(JSONObject config) {
        selectedIconColor = config.optInt(k("selected_icon_color"), 0);
        if (selectedIconColor == 0) selectedIconColor = config.optInt("selected_icon_color", 0);
        String appMode = config.optString(k("performance"), ConfigDefaults.appPerformance(keyPrefix));
        String globalMode = config.optString("performance_mode", ConfigDefaults.PERFORMANCE);
        extremePerformance = isExtreme(config);
        collapseOnScroll = extremePerformance && ConfigDefaults.supportsScrollCollapse(keyPrefix)
                && config.optBoolean(k("collapse_on_scroll"), false);
        LiquidGlassModule.log(android.util.Log.INFO, "glass mode: app=" + keyPrefix
                + " effective=" + (extremePerformance ? "extreme" : "standard")
                + " override=" + appMode + " global=" + globalMode);
    }

    static boolean usesGestureScrollCollapse() {
        return ConfigDefaults.supportsScrollCollapse(keyPrefix)
                && !"twitter".equals(keyPrefix) && !"youtube".equals(keyPrefix);
    }

    private static void apply(JSONObject p) {
        barOffsetDp = p.optInt(k("offset_dp"), barOffsetDp);
        barOffsetXDp = p.optInt(k("offsetx_dp"), barOffsetXDp);
        widthScale = (float) p.optDouble(k("width_scale"), widthScale);
        pillScale = (float) p.optDouble(k("pill_scale"), pillScale);
        capsuleSizePercent = ConfigDefaults.normalizeSizePercent(
                p.optInt(k("capsule_size_percent"), capsuleSizePercent));
        tabItemSizes = TabItemSizes.of(
                p.optInt(k("item_size_percent"), tabItemSizes.item()),
                p.optInt(k("item_icon_size_percent"), tabItemSizes.icon()),
                p.optInt(k("item_text_size_percent"), tabItemSizes.text()));
        blurRadius = p.optInt(k("blur"), blurRadius);
        tintStrength = (float) p.optDouble(k("tint"), tintStrength);
        clarity = ConfigDefaults.normalizeClarity((float) p.optDouble(k("clarity"), clarity));
        saturationBoost = (float) p.optDouble(k("saturation"), saturationBoost);
        glossStrength = (float) p.optDouble(k("gloss"), glossStrength);
        borderWidthScale = (float) p.optDouble(k("border"), borderWidthScale);
        if (RailwayHomeBar.KEY.equals(keyPrefix)) {
            railwayNoticeLiftDp = Math.max(0, p.optInt(k("notice_lift_dp"), DEFAULT_RAILWAY_NOTICE_LIFT_DP));
        }
        if ("qqmusic".equals(keyPrefix)) {
            qqMusicPlayerLiftDp = Math.max(0, p.optInt(k("player_lift_dp"), DEFAULT_QQMUSIC_PLAYER_LIFT_DP));
            qqMusicVideoLiftDp = Math.max(0, p.optInt(k("video_lift_dp"), DEFAULT_QQMUSIC_VIDEO_LIFT_DP));
        }
        if ("kugou".equals(keyPrefix)) {
            kugouPlayerLiftDp = Math.max(0, p.optInt(k("player_lift_dp"), DEFAULT_KUGOU_PLAYER_LIFT_DP));
        }
        if ("netease".equals(keyPrefix)) {
            neteasePlayerLiftDp = Math.max(0, p.optInt(k("player_lift_dp"), DEFAULT_NETEASE_PLAYER_LIFT_DP));
        }
        if ("spotify".equals(keyPrefix)) {
            spotifyPlayerLiftDp = Math.max(0, p.optInt(k("player_lift_dp"), ConfigDefaults.SPOTIFY_PLAYER_LIFT_DP));
        }
        if ("twitter".equals(keyPrefix)) {
            twitterGrokLiftDp = Math.max(0, p.optInt(k("grok_lift_dp"), 0));
        }
        if ("douyin".equals(keyPrefix)) {
            douyinVideoLiftDp = Math.max(0, p.optInt(
                    k("video_lift_dp"), ConfigDefaults.DOUYIN_VIDEO_LIFT_DP));
        }
        if ("taobao".equals(keyPrefix)) {
            taobaoBannerLiftDp = ConfigDefaults.normalizeTaobaoBannerLiftDp(
                    p.optInt(k("banner_lift_dp"), ConfigDefaults.TAOBAO_BANNER_LIFT_DP));
        }
        if (ConfigDefaults.hasPublishGlass(keyPrefix)) {
            pubScale = (float) p.optDouble(k("pub_scale"), pubScale);
            pubBottomDp = p.optInt(k("pub_bottom_dp"), pubBottomDp);
            pubSideDp = p.optInt(k("pub_side_dp"), pubSideDp);
        }
        if ("bili".equals(keyPrefix)) {
            biliPublishFallback = p.optString(
                    "bili_publish_fallback", biliPublishFallback);
        }
        if (!keyPrefix.isEmpty()) {
            tabOrder = readStrArray(p, keyPrefix + "_tab_order");
            tabHidden = readStrArray(p, keyPrefix + "_tab_hidden");
            tabCatalogToken = p.optString(keyPrefix + "_tab_catalog", "");
            try { tabLabels = new org.json.JSONObject(p.optString(keyPrefix + "_tab_labels", "{}")); }
            catch (org.json.JSONException invalid) { tabLabels = new org.json.JSONObject(); }
        }
        moduleLayerRead = true;
        // Full applied-config snapshot: one log line answers "why does the
        // glass look wrong" without guessing (adb logcat -s SuperLiquid).
        LiquidGlassModule.log(android.util.Log.INFO,
                "glass config applied: app=" + keyPrefix
                        + " enabled=" + enabled
                        + " width=" + widthScale + " pill=" + pillScale
                        + " offset=" + barOffsetDp + " offsetX=" + barOffsetXDp + " blur=" + blurRadius
                        + " tint=" + tintStrength + " clarity=" + clarity + " sat=" + saturationBoost
                        + " gloss=" + glossStrength + " border=" + borderWidthScale
                        + " tabs(order=" + tabOrder.length + " hidden=" + tabHidden.length + ")");
    }

    /** Tolerant JSON string-array read: corrupt/missing/absent value → empty
     *  array (native order / nothing hidden). Never throws. */
    private static String[] readStrArray(JSONObject p, String key) {
        try {
            String s = p.optString(key, null);
            if (s == null || s.isEmpty()) return new String[0];
            org.json.JSONArray arr = new org.json.JSONArray(s);
            String[] out = new String[arr.length()];
            for (int i = 0; i < arr.length(); i++) out[i] = arr.getString(i);
            return out;
        } catch (Throwable t) {
            LiquidGlassModule.log(android.util.Log.WARN,
                    "config: " + key + " unreadable, keeping defaults");
            return new String[0];
        }
    }
}
