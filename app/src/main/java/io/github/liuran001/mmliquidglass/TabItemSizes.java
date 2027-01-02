package io.github.liuran001.mmliquidglass;

/** User offsets from the host's own visual sizes. */
public record TabItemSizes(int item, int icon, int text) {
    public static final TabItemSizes DEFAULT = new TabItemSizes(0, 0, 0);

    public static TabItemSizes of(int item, int icon, int text) {
        if (item == 0 && icon == 0 && text == 0) return DEFAULT;
        return new TabItemSizes(ConfigDefaults.normalizeSizePercent(item),
                ConfigDefaults.normalizeSizePercent(icon), ConfigDefaults.normalizeSizePercent(text));
    }

    public boolean isDefault() { return item == 0 && icon == 0 && text == 0; }

    public float itemScale() { return factor(item); }
    public float iconScale() { return factor(icon); }
    public float textScale() { return factor(text); }

    public float textOnlyScale() { return itemScale() * textScale(); }

    private static float factor(int percent) { return 1f + percent / 100f; }
}
