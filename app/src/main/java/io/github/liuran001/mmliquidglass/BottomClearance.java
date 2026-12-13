package io.github.liuran001.mmliquidglass;

import android.view.View;

final class BottomClearance {
    private static final int[] POSITION = new int[2];

    private BottomClearance() {}

    static float edge(View view, int localY) {
        view.getLocationInWindow(POSITION);
        return POSITION[1] + localY * scaleY(view);
    }

    static float scaleY(View view) {
        float scale = 1f;
        for (View current = view; current != null;
                current = current.getParent() instanceof View parent ? parent : null) {
            scale *= Math.abs(current.getScaleY());
        }
        return scale;
    }

    static float lift(float naturalBottom, Float glassTop, float pixelsPerLocalPixel, float customPx) {
        if (glassTop == null || pixelsPerLocalPixel <= 0f) return 0f;
        return Math.max(0f, naturalBottom - glassTop) / pixelsPerLocalPixel + Math.max(0f, customPx);
    }

    static Float standardTop(LiquidGlassHostLayout host) {
        return host.isShown() && host.isLaidOut() && host.getAlpha() > 0f
                ? edge(host, host.shadowPad()) : null;
    }
}
