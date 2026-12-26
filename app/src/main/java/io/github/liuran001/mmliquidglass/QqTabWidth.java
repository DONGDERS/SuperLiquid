package io.github.liuran001.mmliquidglass;

final class QqTabWidth {
    private final float sizingDensity;
    private int titleWidthPx;
    private int contentWidthPx;
    private String titleOrigin;
    private String lastSizing;
    private String lastRebind;
    private RenderedWidth lastRendered;

    QqTabWidth(float sizingDensity) {
        this.sizingDensity = sizingDensity;
    }

    float sizingDensity() {
        return sizingDensity;
    }

    boolean needsTitleMeasurement() {
        return titleWidthPx == 0;
    }

    int basisPx(boolean iconOnly, int measuredTitlePx) {
        if (!iconOnly && needsTitleMeasurement() && measuredTitlePx > 0) {
            titleWidthPx = measuredTitlePx;
        }
        int iconBasis = Math.round(sizingDensity * 24f);
        return iconOnly ? iconBasis : Math.max(iconBasis, titleWidthPx);
    }

    void setContentWidthPx(int width) {
        contentWidthPx = width;
    }

    int contentWidthPx() {
        return contentWidthPx;
    }

    void rememberTitleOrigin(int rowId, int slot, int titlePx, float textSizePx, float density) {
        titleOrigin = "row=" + rowId + " slot=" + slot + " titlePx=" + titlePx
                + " textSizePx=" + textSizePx + " density=" + density;
    }

    void traceSizing(Object host, String sizing) {
        if (sizing.equals(lastSizing)) return;
        trace(host, "sizing", lastSizing, sizing);
        lastSizing = sizing;
    }

    void traceRebind(Object host, String rebind) {
        if (rebind.equals(lastRebind)) return;
        trace(host, "rebind", null, rebind);
        lastRebind = rebind;
    }

    void traceRendered(Object host, RenderedWidth rendered) {
        if (rendered.equals(lastRendered)) return;
        trace(host, "render", lastRendered, rendered);
        lastRendered = rendered;
    }

    private void trace(Object host, String stage, Object before, Object after) {
        LiquidGlassModule.log(android.util.Log.INFO,
                "QQ_WIDTH host=" + System.identityHashCode(host) + " " + stage + " "
                        + (before == null ? "" : "[" + before + "] -> ") + "[" + after + "]"
                        + (titleOrigin == null ? "" : " titleOrigin=[" + titleOrigin + "]"));
    }

    record RenderedWidth(String mode, boolean extremeRequested, boolean shown,
                         boolean scaleAnimating, int hostLpPx, int hostPx, int availablePx,
                         int contentPx, int frameLpPx, int framePx, int surfacePx,
                         float hostScaleX, float surfaceScaleX) {
        @Override public String toString() {
            return "mode=" + mode + " extremeRequested=" + extremeRequested + " shown=" + shown
                    + " hostLpPx=" + hostLpPx + " hostPx=" + hostPx + " availablePx=" + availablePx
                    + " contentPx=" + contentPx + " frameLpPx=" + frameLpPx
                    + " framePx=" + framePx + " surfacePx=" + surfacePx + " scaleX=" + hostScaleX
                    + "*" + surfaceScaleX + (scaleAnimating ? " restingSurfacePx=" : " scaledSurfacePx=")
                    + Math.round(surfacePx * hostScaleX * surfaceScaleX);
        }
    }
}
