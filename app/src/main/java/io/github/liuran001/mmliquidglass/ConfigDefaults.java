package io.github.liuran001.mmliquidglass;

import org.json.JSONException;
import org.json.JSONObject;

public final class ConfigDefaults {
    public static final float GLASS_CLARITY = 50f;
    public static final int MIN_CAPSULE_SIZE_PERCENT = -50;
    public static final int MAX_CAPSULE_SIZE_PERCENT = 50;
    public static final int SPOTIFY_PLAYER_LIFT_DP = 7;
    public static final int DOUYIN_VIDEO_LIFT_DP = 32;
    public static final int TAOBAO_BANNER_LIFT_DP = 0;
    public static final int MAX_TAOBAO_BANNER_LIFT_DP = 48;

    public static float normalizeClarity(float percent) {
        return Float.isFinite(percent) ? Math.max(0f, Math.min(100f, percent)) : GLASS_CLARITY;
    }

    static float standardTintMultiplier(float percent) {
        return 2f * (1f - normalizeClarity(percent) / 100f);
    }

    public static int normalizeSizePercent(int percent) {
        return Math.max(MIN_CAPSULE_SIZE_PERCENT, Math.min(MAX_CAPSULE_SIZE_PERCENT, percent));
    }

    public static int normalizeTaobaoBannerLiftDp(int dp) {
        return Math.max(0, Math.min(MAX_TAOBAO_BANNER_LIFT_DP, dp));
    }

    public static final String PERFORMANCE = "extreme";

    private ConfigDefaults() {}

    public static String appPerformance(String key) {
        return "douyin".equals(key) ? "standard" : "follow";
    }

    static boolean isExtremePerformance(String appMode, String globalMode) {
        return switch (appMode) {
            case "standard" -> false;
            case "extreme" -> true;
            default -> "extreme".equals(globalMode);
        };
    }

    public static boolean hasTextOnlyTabs(String key) {
        return "xhs".equals(key) || "douyin".equals(key);
    }

    /** Host adapters that draw icon-only glass tabs in both performance modes. */
    public static boolean hasIconOnlyTabs(String key) {
        return switch (key) {
            case "twitter", "youtube", "spotify", "steam" -> true;
            default -> false;
        };
    }

    public static boolean supportsScrollCollapse(String key) {
        return switch (key) {
            case "bili", "heybox", "xhs", "idlefish", "twitter", "youtube", "spotify" -> true;
            default -> false;
        };
    }

    public static float width(String key) {
        return switch (key) {
            case "qq", "spotify" -> 0.9f;
            case "youtube" -> 0.8f;
            case "douyin" -> 0.85f;
            case "heybox" -> 0.75f;
            case "xhs", "idlefish" -> 0.7f;
            default -> 1f;
        };
    }

    public static float scale(String key) {
        return switch (key) {
            case "qq" -> 1.3f;
            case "bili", "heybox" -> 0.8f;
            case "spotify" -> 0.93f;
            case "douyin" -> 1.03f;
            default -> 1f;
        };
    }

    public static int offsetX(String key) {
        return switch (key) {
            case "bili" -> -13;
            case "heybox" -> -26;
            case "youtube" -> 9;
            case "spotify", "douyin" -> 10;
            default -> 0;
        };
    }

    public static float clarity(String key) {
        return "youtube".equals(key) ? 100f : GLASS_CLARITY;
    }

    public static float publishScale(String key) {
        return switch (key) {
            case "bili" -> 0.95f;
            case "youtube" -> 1.25f;
            case "spotify" -> 1.15f;
            case "douyin" -> 1.27f;
            default -> 1f;
        };
    }

    static boolean hasPublishGlass(String key) {
        return switch (key) {
            case "bili", "heybox", "xhs", "idlefish", "twitter", "youtube", "spotify", "douyin" -> true;
            default -> false;
        };
    }

    static int publishBottom(String key) { return "twitter".equals(key) ? 0 : 12; }
    static int publishSide(String key) { return "twitter".equals(key) ? 0 : 16; }

    public static JSONObject snapshot() {
        JSONObject defaults = new JSONObject();
        try {
            defaults.put("performance_mode", PERFORMANCE);
            defaults.put("selected_icon_color", 0);
            for (String key : new String[] {"mm", "qq", "bili", "heybox", "kugou", "qqmusic", "netease",
                    "pinduoduo", "taobao", "alipay", "xhs", "idlefish", "steam", "twitter", "railway", "youtube", "spotify", "douyin"}) {
                defaults.put(key + "_enabled", true);
                defaults.put(key + "_width_scale", width(key));
                defaults.put(key + "_pill_scale", scale(key));
                defaults.put(key + "_capsule_size_percent", 0);
                defaults.put(key + "_item_size_percent", 0);
                defaults.put(key + "_item_icon_size_percent", 0);
                defaults.put(key + "_item_text_size_percent", 0);
                defaults.put(key + "_offset_dp", key.equals("railway") ? 3 : 12);
                defaults.put(key + "_offsetx_dp", offsetX(key));
                defaults.put(key + "_blur", 1);
                defaults.put(key + "_clarity", clarity(key));
                for (String optic : new String[] {"tint", "saturation", "gloss", "border"}) {
                    defaults.put(key + "_" + optic, 1f);
                }
                defaults.put(key + "_performance", appPerformance(key));
                if (supportsScrollCollapse(key)) defaults.put(key + "_collapse_on_scroll", false);
                defaults.put(key + "_selected_icon_color", 0);
                defaults.put(key + "_tab_order", "[]");
                defaults.put(key + "_tab_hidden", "[]");
                defaults.put(key + "_tab_catalog", "");
                defaults.put(key + "_tab_labels", "{}");
                if (hasPublishGlass(key)) {
                    defaults.put(key + "_pub_scale", publishScale(key));
                    defaults.put(key + "_pub_bottom_dp", publishBottom(key));
                    defaults.put(key + "_pub_side_dp", publishSide(key));
                }
            }
            for (String key : new String[] {"kugou_player", "qqmusic_player", "qqmusic_video", "netease_player",
                    "railway_notice", "twitter_grok"}) {
                defaults.put(key + "_lift_dp", 0);
            }
            defaults.put("spotify_player_lift_dp", SPOTIFY_PLAYER_LIFT_DP);
            defaults.put("douyin_video_lift_dp", DOUYIN_VIDEO_LIFT_DP);
            defaults.put("taobao_banner_lift_dp", TAOBAO_BANNER_LIFT_DP);
            return defaults;
        } catch (JSONException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
