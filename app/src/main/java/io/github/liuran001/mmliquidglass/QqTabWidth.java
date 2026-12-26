package io.github.liuran001.mmliquidglass;

final class QqTabWidth {
    private float titleWidthDp;
    private int contentWidthPx;

    boolean needsTitleMeasurement() {
        return titleWidthDp == 0f;
    }

    int basisPx(float density, boolean iconOnly, int measuredTitlePx) {
        if (!iconOnly && needsTitleMeasurement() && measuredTitlePx > 0) {
            titleWidthDp = measuredTitlePx / density;
        }
        return Math.round(density * (iconOnly ? 24f : Math.max(24f, titleWidthDp)));
    }

    void setContentWidthPx(int width) {
        contentWidthPx = width;
    }

    int contentWidthPx() {
        return contentWidthPx;
    }
}
