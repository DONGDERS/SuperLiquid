package io.github.liuran001.mmliquidglass;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

public final class TabIconTint {
    private static final int SAMPLE_SIZE = 32;
    private static final float DEFAULT_LUMINANCE = 128f;
    private static final float RED_LUMA = 0.2126f;
    private static final float GREEN_LUMA = 0.7152f;
    private static final float BLUE_LUMA = 0.0722f;
    private static final float SHADE_GAIN = 0.75f;
    private static final WeakHashMap<View, TabIconTint> BINDINGS = new WeakHashMap<>();
    private static final WeakHashMap<Class<?>, Boolean> DRAW_CLASSES = new WeakHashMap<>();
    private static final HashSet<Method> DRAW_HOOKS = new HashSet<>();
    private static final WeakHashMap<View, DrawnArtwork> ACTIVE_DRAW_TINTS = new WeakHashMap<>();
    private final WeakHashMap<ImageView, Artwork> images = new WeakHashMap<>();
    private final WeakHashMap<Drawable, Artwork> compounds = new WeakHashMap<>();
    private final WeakHashMap<View, DrawnArtwork> custom = new WeakHashMap<>();
    private WeakReference<View> lastCell = new WeakReference<>(null);
    private WeakReference<TextView> lastLabel = new WeakReference<>(null);
    private ColorStateList originalLabel;
    private ColorStateList appliedLabel;
    private int seen;

    public interface Source {
        View tintSource();
    }

    static boolean update(View owner, View selected) {
        HostApp app = LiquidGlassModule.app();
        if (app == HostApp.BILIBILI || app == HostApp.TWITTER) return false;
        int color = GlassConfig.selectedIconColor(0);
        if (color == 0 || !GlassConfig.enabled || selected == null) {
            return clear(owner);
        }
        TabIconTint binding = BINDINGS.computeIfAbsent(owner, ignored -> new TabIconTint());
        return binding.apply(selected, color);
    }

    static boolean clear(View owner) {
        TabIconTint binding = BINDINGS.remove(owner);
        if (binding == null) return false;
        binding.restore();
        return true;
    }

    static boolean isAppliedTo(View owner, View tab) {
        TabIconTint binding = BINDINGS.get(owner);
        return GlassConfig.enabled && GlassConfig.selectedIconColor(0) != 0
                && binding != null && binding.lastCell.get() == tab
                && (!binding.custom.isEmpty() || !binding.images.isEmpty()
                    || !binding.compounds.isEmpty() || binding.appliedLabel != null);
    }

    private boolean apply(View selected, int color) {
        if (lastCell.get() != selected) {
            restore();
            lastCell = new WeakReference<>(selected);
        }
        View source = selected instanceof Source adapter ? adapter.tintSource() : selected;
        int current = ++seen;
        boolean changed = tintImages(source, color, current, true, LiquidGlassModule.app());
        TextView label = lastLabel.get();
        if (!isVisibleLabel(source, label)) {
            TextView resolved = RuntimeTabCatalog.titleView(source);
            if (resolved != label) {
                changed |= label != null;
                restoreLabel();
                label = resolved;
            }
        }
        if (label != null) {
            ColorStateList colors = label.getTextColors();
            if (colors != appliedLabel) originalLabel = colors;
            if (colors != appliedLabel || colors.getDefaultColor() != color) {
                lastLabel = new WeakReference<>(label);
                appliedLabel = ColorStateList.valueOf(color);
                label.setTextColor(appliedLabel);
                changed = true;
            }
            for (Drawable drawable : label.getCompoundDrawables()) {
                if (drawable == null) continue;
                Artwork binding = compounds.computeIfAbsent(drawable, ignored -> new Artwork());
                ColorFilter filter = binding.update(drawable, drawable.getColorFilter(), label.getResources(), color, current);
                if (filter != null) {
                    drawable.setColorFilter(filter);
                    label.invalidate();
                    changed = true;
                }
            }
        }
        boolean restored = restoreArtwork(current);
        if (changed || restored) selected.invalidate();
        return changed || restored;
    }

    private boolean isVisibleLabel(View cell, TextView label) {
        if (label == null || label.length() == 0) return false;
        for (View child = label; child != null; child = child.getParent() instanceof View parent ? parent : null) {
            if (child == cell) return true;
            if (child.getVisibility() != View.VISIBLE) return false;
        }
        return false;
    }

    private boolean tintImages(View view, int color, int current, boolean root, HostApp app) {
        if (view == null || (!root && view.getVisibility() != View.VISIBLE)
                || view.getAlpha() <= 0f || (!root && RuntimeTabCatalog.isTabDecoration(view))) return false;
        if (app != null && app.isTabIconClass(view.getClass().getName())
                && view.getWidth() > 0 && view.getHeight() > 0
                && DRAW_CLASSES.computeIfAbsent(view.getClass(), TabIconTint::installDrawHook)) {
            return tintDrawnArtwork(view, color, current);
        }
        boolean changed = false;
        if (view instanceof ImageView icon && icon.getDrawable() != null
                && !RuntimeTabCatalog.isIdlefishTabAnimation(icon)
                && Math.min(icon.getWidth(), icon.getHeight()) >= 12 * icon.getResources().getDisplayMetrics().density) {
            Artwork binding = images.computeIfAbsent(icon, ignored -> new Artwork());
            ColorFilter filter = binding.update(icon.getDrawable(), icon.getColorFilter(), icon.getResources(), color, current);
            if (filter != null) {
                icon.setColorFilter(filter);
                changed = true;
            }
        }
        if (view instanceof ViewGroup group) {
            for (int index = 0; index < group.getChildCount(); index++) {
                changed |= tintImages(group.getChildAt(index), color, current, false, app);
            }
        }
        return changed;
    }

    private boolean restoreArtwork(int retained) {
        boolean restored = false;
        for (Iterator<Map.Entry<View, DrawnArtwork>> iterator = custom.entrySet().iterator(); iterator.hasNext();) {
            Map.Entry<View, DrawnArtwork> entry = iterator.next();
            DrawnArtwork binding = entry.getValue();
            if (binding.seen == retained) continue;
            View icon = entry.getKey();
            if (icon != null && ACTIVE_DRAW_TINTS.get(icon) == binding) {
                ACTIVE_DRAW_TINTS.remove(icon);
                icon.invalidate();
            }
            iterator.remove();
            restored = true;
        }
        for (Iterator<Map.Entry<ImageView, Artwork>> iterator = images.entrySet().iterator(); iterator.hasNext();) {
            Map.Entry<ImageView, Artwork> entry = iterator.next();
            Artwork binding = entry.getValue();
            if (binding.seen == retained) continue;
            ImageView icon = entry.getKey();
            if (icon != null && icon.getColorFilter() == binding.applied) icon.setColorFilter(binding.original);
            iterator.remove();
            restored = true;
        }
        for (Iterator<Map.Entry<Drawable, Artwork>> iterator = compounds.entrySet().iterator(); iterator.hasNext();) {
            Map.Entry<Drawable, Artwork> entry = iterator.next();
            Artwork binding = entry.getValue();
            if (binding.seen == retained) continue;
            Drawable drawable = entry.getKey();
            if (drawable != null && drawable.getColorFilter() == binding.applied) drawable.setColorFilter(binding.original);
            iterator.remove();
            restored = true;
        }
        return restored;
    }

    private static boolean installDrawHook(Class<?> type) {
        try {
            Method method = null;
            for (Class<?> candidate = type; candidate != null && View.class.isAssignableFrom(candidate)
                    && !candidate.getName().startsWith("android."); candidate = candidate.getSuperclass()) {
                try {
                    method = candidate.getDeclaredMethod("onDraw", Canvas.class);
                    break;
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (method == null || java.lang.reflect.Modifier.isAbstract(method.getModifiers())) return false;
            if (DRAW_HOOKS.contains(method)) return true;
            int[] lastReportedTint = {0};
            LiquidGlassModule.hookIntercept(method, chain -> {
                if (!GlassConfig.enabled || !(chain.getThisObject() instanceof View icon)) return chain.proceed();
                DrawnArtwork binding = ACTIVE_DRAW_TINTS.get(icon);
                if (binding == null || !(chain.getArg(0) instanceof Canvas canvas)) return chain.proceed();
                int left = icon.getScrollX();
                int top = icon.getScrollY();
                int save = canvas.saveLayer(left, top, left + icon.getWidth(), top + icon.getHeight(), binding.paint);
                try {
                    Object result = chain.proceed();
                    if (lastReportedTint[0] != binding.color) {
                        lastReportedTint[0] = binding.color;
                        LiquidGlassModule.log(Log.INFO, "tab tint: native draw applied icon=" + icon.getClass().getName()
                                + " color=#" + Integer.toHexString(binding.color)
                                + " hw=" + canvas.isHardwareAccelerated());
                    }
                    return result;
                } finally {
                    canvas.restoreToCount(save);
                }
            });
            DRAW_HOOKS.add(method);
            LiquidGlassModule.log(Log.INFO, "tab tint: native draw adapter " + method.getDeclaringClass().getName());
            return true;
        } catch (Throwable failure) {
            LiquidGlassModule.logErr("tab tint: native draw adapter unavailable for " + type.getName(), failure);
            return false;
        }
    }

    private boolean tintDrawnArtwork(View icon, int color, int current) {
        DrawnArtwork binding = custom.get(icon);
        if (binding == null) {
            DrawnArtwork active = ACTIVE_DRAW_TINTS.get(icon);
            binding = new DrawnArtwork(active == null ? sampleViewLuminance(icon) : active.luminance);
            custom.put(icon, binding);
        }
        binding.seen = current;
        if (ACTIVE_DRAW_TINTS.get(icon) == binding && binding.color == color) return false;
        binding.paint.setColorFilter(new ColorMatrixColorFilter(tintMatrix(color, binding.luminance)));
        binding.color = color;
        ACTIVE_DRAW_TINTS.put(icon, binding);
        icon.invalidate();
        return true;
    }

    private static final class DrawnArtwork {
        final Paint paint = new Paint();
        final float luminance;
        int seen;
        int color;

        DrawnArtwork(float luminance) {
            this.luminance = luminance;
        }
    }

    private void restoreLabel() {
        TextView label = lastLabel.get();
        if (label != null && label.getTextColors() == appliedLabel) label.setTextColor(originalLabel);
        lastLabel.clear();
        appliedLabel = null;
        originalLabel = null;
    }

    private void restore() {
        restoreArtwork(0);
        restoreLabel();
        View previous = lastCell.get();
        if (previous != null) previous.invalidate();
        lastCell.clear();
    }

    private static final class Artwork {
        WeakReference<Drawable> source = new WeakReference<>(null);
        ColorFilter original;
        ColorFilter applied;
        float luminance;
        int color;
        int state;
        int seen;

        ColorFilter update(Drawable drawable, ColorFilter filter, Resources resources, int tint, int pass) {
            seen = pass;
            Drawable current = currentArtwork(drawable);
            int signature = Arrays.hashCode(current.getState());
            boolean same = source.get() == current && signature == state;
            if (same && color == tint && filter == applied) return null;
            if (filter != applied) original = filter;
            if (!same) {
                source = new WeakReference<>(current);
                state = signature;
                luminance = sampleLuminance(current, resources);
            }
            color = tint;
            applied = new ColorMatrixColorFilter(tintMatrix(tint, luminance));
            return applied;
        }
    }

    private static Drawable currentArtwork(Drawable artwork) {
        if (artwork != null && !(artwork instanceof Animatable)) {
            Drawable current = artwork.getCurrent();
            if (current != null) return current;
        }
        return artwork;
    }

    static ColorFilter artworkFilter(Drawable artwork, Resources resources, int color) {
        return new ColorMatrixColorFilter(tintMatrix(color, sampleLuminance(currentArtwork(artwork), resources)));
    }

    static ColorFilter renderedArtworkFilter(View artwork, int color) {
        return new ColorMatrixColorFilter(tintMatrix(color, sampleViewLuminance(artwork)));
    }

    private static float sampleViewLuminance(View artwork) {
        if (artwork.getWidth() > 0 && artwork.getHeight() > 0) {
            Bitmap bitmap = Bitmap.createBitmap(SAMPLE_SIZE, SAMPLE_SIZE, Bitmap.Config.ARGB_8888);
            try {
                Canvas canvas = new Canvas(bitmap);
                canvas.scale((float) SAMPLE_SIZE / artwork.getWidth(), (float) SAMPLE_SIZE / artwork.getHeight());
                artwork.draw(canvas);
                return bitmapLuminance(bitmap);
            } catch (RuntimeException unsupported) {
                return DEFAULT_LUMINANCE;
            } finally {
                bitmap.recycle();
            }
        }
        return DEFAULT_LUMINANCE;
    }

    private static float sampleLuminance(Drawable artwork, Resources resources) {
        if (artwork == null || artwork instanceof Animatable) return DEFAULT_LUMINANCE;
        Drawable.ConstantState state = artwork.getConstantState();
        if (state == null) return DEFAULT_LUMINANCE;
        Bitmap bitmap = Bitmap.createBitmap(SAMPLE_SIZE, SAMPLE_SIZE, Bitmap.Config.ARGB_8888);
        try {
            Drawable probe = state.newDrawable(resources).mutate();
            probe.setColorFilter(null);
            probe.setTintList(null);
            probe.setLevel(artwork.getLevel());
            probe.setState(artwork.getState());
            probe.setBounds(0, 0, SAMPLE_SIZE, SAMPLE_SIZE);
            probe.draw(new Canvas(bitmap));
            return bitmapLuminance(bitmap);
        } catch (RuntimeException unsupported) {
            return DEFAULT_LUMINANCE;
        } finally {
            bitmap.recycle();
        }
    }

    private static float bitmapLuminance(Bitmap bitmap) {
        int[] pixels = new int[SAMPLE_SIZE * SAMPLE_SIZE];
        bitmap.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE);
        return meanLuminance(pixels);
    }

    static float meanLuminance(int[] pixels) {
        float total = 0f;
        int samples = 0;
        for (int pixel : pixels) {
            if ((pixel >>> 24) < 128) continue;
            total += RED_LUMA * channel(pixel, 16) + GREEN_LUMA * channel(pixel, 8) + BLUE_LUMA * channel(pixel, 0);
            samples++;
        }
        return samples == 0 ? DEFAULT_LUMINANCE : total / samples;
    }

    static float[] tintMatrix(int color, float luminance) {
        float offset = luminance * SHADE_GAIN;
        float red = RED_LUMA * SHADE_GAIN;
        float green = GREEN_LUMA * SHADE_GAIN;
        float blue = BLUE_LUMA * SHADE_GAIN;
        return new float[] {
            red, green, blue, 0, channel(color, 16) - offset,
            red, green, blue, 0, channel(color, 8) - offset,
            red, green, blue, 0, channel(color, 0) - offset,
            0, 0, 0, 1, 0,
        };
    }

    private static int channel(int color, int shift) {
        return (color >>> shift) & 255;
    }
}
