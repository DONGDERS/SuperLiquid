package io.github.liuran001.mmliquidglass;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import java.io.InputStream;

/** Shared Bilibili publish button, including both existing glass renderers. */
record PublishGlassButton(LiquidGlassHostLayout host, LiquidGlassPanel panel, ImageView icon) {
    private static Bitmap glyph;

    static int width(float density, float scale, int shadowPad) {
        return Math.round(56 * density * scale) + shadowPad * 2;
    }

    static int height(float density, float scale, int shadowPad) {
        return Math.round(52 * density * scale) + shadowPad * 2;
    }

    static int glyphSize(float density, float scale) {
        return Math.round(26 * density * scale);
    }

    static int dragOutset(Context context, int shortSide) {
        var metrics = context.getResources().getDisplayMetrics();
        int travel = Math.max(metrics.widthPixels, metrics.heightPixels);
        int surface = Math.max(1, shortSide);
        // Reserve the drag translation, press lift, stretch, and shadow.
        return (int) Math.ceil(Math.min(surface, 0.05f * travel)
                + metrics.density * (22f + 2f * travel / surface));
    }

    static PublishGlassButton create(Context context, ViewGroup page, boolean night,
                                     float scale, int color, View.OnClickListener click) {
        return create(context, page, night, scale, color, false, click);
    }

    static PublishGlassButton create(Context context, ViewGroup page, boolean night,
                                     float scale, int color, boolean fillSurface,
                                     View.OnClickListener click) {
        float density = context.getResources().getDisplayMetrics().density;
        return create(context, page, night, scale, color, fillSurface,
                Math.min(width(density, scale, 0), height(density, scale, 0)), click);
    }

    static PublishGlassButton create(Context context, ViewGroup page, boolean night,
                                     float scale, int color, boolean fillSurface, int shortSide,
                                     View.OnClickListener click) {
        return create(context, page, night, scale, color, fillSurface, shortSide,
                true, null, "发布", click, null);
    }

    static PublishGlassButton createStandard(Context context, ViewGroup page, boolean night,
                                             int color, Drawable artwork, String label,
                                             View.OnClickListener click, View.OnLongClickListener longClick) {
        return create(context, page, night, 1f, color, true, 0, false, artwork, label, click, longClick);
    }

    private static PublishGlassButton create(Context context, ViewGroup page, boolean night,
                                             float scale, int color, boolean fillSurface, int shortSide,
                                             boolean allowExtreme, Drawable artwork, String label,
                                             View.OnClickListener click, View.OnLongClickListener longClick) {
        if (artwork == null && glyph == null) {
            try {
                try (InputStream stream = LiquidGlassModule.moduleResources(context)
                        .getAssets().open("tab_publish.png")) {
                    glyph = BitmapFactory.decodeStream(stream);
                }
            } catch (Exception error) {
                LiquidGlassModule.logErr("publish glyph load failed", error);
                return null;
            }
        }
        if (artwork == null && glyph == null) return null;

        float density = context.getResources().getDisplayMetrics().density;
        LiquidGlassHostLayout host = new LiquidGlassHostLayout(context, page, null);
        boolean reserveDragSpace = fillSurface && allowExtreme && GlassConfig.extremePerformance;
        int drawPad = reserveDragSpace ? dragOutset(context, shortSide) : 0;
        host.setupShadow(density, night, drawPad);
        host.setClipChildren(false);
        host.setClipToPadding(false);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        if (!fillSurface) {
            int horizontal = Math.round(15 * density);
            int vertical = Math.round(13 * density);
            row.setPadding(horizontal, vertical, horizontal, vertical);
        }
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(artwork == null ? new BitmapDrawable(context.getResources(), glyph) : artwork);
        icon.setColorFilter(GlassConfig.selectedIconColor(color), PorterDuff.Mode.SRC_ATOP);
        host.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            private int appliedColor = GlassConfig.selectedIconColor(color);

            @Override public boolean onPreDraw() {
                int currentColor = GlassConfig.selectedIconColor(color);
                if (currentColor != appliedColor) {
                    appliedColor = currentColor;
                    icon.setColorFilter(currentColor, PorterDuff.Mode.SRC_ATOP);
                }
                return true;
            }
        });
        int side = glyphSize(density, scale);
        row.addView(icon, new LinearLayout.LayoutParams(side, side));
        if (fillSurface) row.setContentDescription(label);
        row.setOnClickListener(click);
        if (longClick != null) row.setOnLongClickListener(longClick);
        int rowSize = fillSurface ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        host.addView(row, new FrameLayout.LayoutParams(rowSize, rowSize, Gravity.CENTER));

        LiquidGlassPanel panel = null;
        if (Build.VERSION.SDK_INT >= LiquidGlassPanel.MIN_SDK) {
            LiquidGlassPanel glass = new LiquidGlassPanel(context, page, density, night);
            glass.useAppTuning();
            host.addView(glass, 0, new FrameLayout.LayoutParams(-1, -1));
            host.setGlassTuner(new LiquidGlassHostLayout.GlassTuner() {
                @Override public void onSize(int width, int height, float radius) {
                    glass.invalidate();
                }

                @Override public void onTheme(boolean dark) {
                    glass.setTheme(dark);
                }
            });
            panel = glass;
        }
        if (allowExtreme) GlasmioActionInstaller.install(host, page, row, color, reserveDragSpace ? host.shadowPad() : 0);
        return new PublishGlassButton(host, panel, icon);
    }
}
