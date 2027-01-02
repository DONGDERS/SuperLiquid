package io.github.liuran001.mmliquidglass;

import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Scales bottom-tab artwork while leaving the measured cells and their touch targets alone. */
final class TabItemDisplay {
    private static final int MAX_DEPTH = 12;
    private static final Map<Class<?>, Boolean> DRAW_CLASSES = new HashMap<>();
    private static final Map<Class<?>, Boolean> DISPATCH_CLASSES = new HashMap<>();
    private static final Map<Class<?>, Boolean> CAPTURE_CLASSES = new HashMap<>();
    private static final Set<Method> HOOKED = new HashSet<>();
    private static final WeakHashMap<View, Float> STANDARD_DRAW = new WeakHashMap<>();
    private static final WeakHashMap<View, Float> STANDARD_CHILDREN = new WeakHashMap<>();
    // Only accessed on the UI thread. Mirrors never leave a transform on the native view.
    private static int manualDepth;
    private static Map<View, Float> capturedDraw;
    private static final WeakHashMap<View, Float> NEXT_DRAW = new WeakHashMap<>();
    private static final WeakHashMap<View, Float> NEXT_CHILDREN = new WeakHashMap<>();
    private static TabItemSizes lastSizes = TabItemSizes.DEFAULT;

    private TabItemDisplay() {}

    static boolean updateStandard(ViewGroup row) {
        if (ConfigDefaults.hasTextOnlyTabs(GlassConfig.key())) return false;
        TabItemSizes sizes = GlassConfig.tabItemSizes;
        if (sizes.isDefault() && lastSizes.isDefault()) return false;
        NEXT_DRAW.clear();
        NEXT_CHILDREN.clear();
        if (!sizes.isDefault()) {
            for (int index = 0; index < row.getChildCount(); index++) {
                View tab = row.getChildAt(index);
                if (tab.getVisibility() == View.GONE) continue;
                if (tab instanceof ViewGroup) {
                    register(tab, sizes.itemScale(), true, NEXT_CHILDREN);
                    if (!(tab instanceof HeyboxHomeBar.TabCopy)) {
                        collect(tab, tab, sizes, 0, NEXT_DRAW);
                    }
                } else {
                    register(tab, sizes.itemScale() * partScale(tab, sizes), false, NEXT_DRAW);
                }
            }
        }
        boolean changed = updateTransforms(STANDARD_DRAW, NEXT_DRAW);
        changed |= updateTransforms(STANDARD_CHILDREN, NEXT_CHILDREN);
        NEXT_DRAW.clear();
        NEXT_CHILDREN.clear();
        // Some cells draw from bitmaps or a separate, hidden source. Their own onDraw
        // reads the current sizes, so invalidate them when the preference changes.
        boolean redraw = changed || !sizes.equals(lastSizes);
        if (redraw) {
            for (int index = 0; index < row.getChildCount(); index++) row.getChildAt(index).invalidate();
        }
        lastSizes = sizes;
        return redraw;
    }

    static void clearStandard() {
        STANDARD_DRAW.keySet().forEach(view -> { if (view != null) view.invalidate(); });
        STANDARD_CHILDREN.keySet().forEach(view -> { if (view != null) view.invalidate(); });
        STANDARD_DRAW.clear();
        STANDARD_CHILDREN.clear();
        lastSizes = TabItemSizes.DEFAULT;
    }

    private static boolean updateTransforms(Map<View, Float> current, Map<View, Float> next) {
        boolean changed = !current.equals(next);
        if (!changed) return false;
        for (View view : current.keySet()) {
            if (view != null && !next.containsKey(view)) view.invalidate();
        }
        for (var entry : next.entrySet()) {
            View view = entry.getKey();
            if (view != null && !entry.getValue().equals(current.get(view))) view.invalidate();
        }
        current.clear();
        current.putAll(next);
        return true;
    }

    /** Suppress standard transforms while Compose records the same artwork. */
    static void drawUnbound(Canvas canvas, View source) {
        drawSource(canvas, source, TabItemSizes.DEFAULT);
    }

    static void drawSource(Canvas canvas, View source) {
        drawSource(canvas, source, GlassConfig.tabItemSizes);
    }

    static void drawSource(Canvas canvas, View source, TabItemSizes sizes) {
        Map<View, Float> parts = null;
        if (sizes.icon() != 0 || sizes.text() != 0) {
            parts = new HashMap<>();
            collect(source, source, sizes, 0, parts);
        }
        Map<View, Float> previous = capturedDraw;
        capturedDraw = parts;
        manualDepth++;
        try { source.draw(canvas); }
        finally {
            manualDepth--;
            capturedDraw = previous;
        }
    }

    private static void collect(View view, View root, TabItemSizes sizes, int depth, Map<View, Float> parts) {
        if (depth > MAX_DEPTH || (view != root && (view.getVisibility() == View.GONE
                || RuntimeTabCatalog.isTabDecoration(view)))) return;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), root, sizes, depth + 1, parts);
        } else {
            float scale = partScale(view, sizes);
            if (scale == 1f) return;
            if (parts != NEXT_DRAW && view != root && view.getParent() instanceof ViewGroup parent
                    && CAPTURE_CLASSES.computeIfAbsent(parent.getClass(), TabItemDisplay::hookCaptureChild)) {
                parts.put(view, scale);
            } else {
                register(view, scale, false, parts);
            }
        }
    }

    private static View capturedChild;

    /** Scale the recording canvas even when Android reuses a child's existing display list. */
    private static boolean hookCaptureChild(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod("drawChild", Canvas.class, View.class, long.class);
                if (Modifier.isAbstract(method.getModifiers())) return false;
                if (HOOKED.contains(method)) return true;
                LiquidGlassModule.hookIntercept(method, chain -> {
                    if (Looper.myLooper() != Looper.getMainLooper() || capturedDraw == null
                            || !(chain.getArg(0) instanceof Canvas canvas)
                            || !(chain.getArg(1) instanceof View child) || child == capturedChild) {
                        return chain.proceed();
                    }
                    Float scale = capturedDraw.get(child);
                    if (scale == null) return chain.proceed();
                    View previous = capturedChild;
                    int save = canvas.save();
                    capturedChild = child;
                    try {
                        canvas.scale(scale, scale, child.getX() + child.getWidth() * .5f,
                                child.getY() + child.getHeight() * .5f);
                        return chain.proceed();
                    } finally {
                        capturedChild = previous;
                        canvas.restoreToCount(save);
                    }
                });
                HOOKED.add(method);
                return true;
            } catch (NoSuchMethodException ignored) {
                // The framework implementation handles views without an override.
            } catch (Throwable failure) {
                LiquidGlassModule.logErr("Tab capture size adapter unavailable for " + type.getName(), failure);
                return false;
            }
        }
        return false;
    }

    private static float partScale(View view, TabItemSizes sizes) {
        if (view instanceof TextView label && label.length() > 0) return sizes.textScale();
        HostApp app = LiquidGlassModule.app();
        if (view instanceof ImageView || (app != null && app.isTabIconClass(view.getClass().getName()))) {
            return sizes.iconScale();
        }
        return 1f;
    }

    private static void register(View view, float scale, boolean children, Map<View, Float> out) {
        if (scale == 1f) return;
        Map<Class<?>, Boolean> types = children ? DISPATCH_CLASSES : DRAW_CLASSES;
        if (types.computeIfAbsent(view.getClass(), type -> hook(type, children))) out.put(view, scale);
    }

    private static boolean hook(Class<?> type, boolean children) {
        String name = children ? "dispatchDraw" : "onDraw";
        for (Class<?> current = type; current != null && current != View.class; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod(name, Canvas.class);
                if (Modifier.isAbstract(method.getModifiers())) return false;
                if (HOOKED.contains(method)) return true;
                LiquidGlassModule.hookIntercept(method, chain -> {
                    if (Looper.myLooper() != Looper.getMainLooper() || !GlassConfig.enabled
                            || !(chain.getThisObject() instanceof View view)
                            || !(chain.getArg(0) instanceof Canvas canvas)) return chain.proceed();
                    Float scale = manualDepth > 0
                            ? (children || capturedDraw == null || view == capturedChild ? null : capturedDraw.get(view))
                            : (children ? STANDARD_CHILDREN : STANDARD_DRAW).get(view);
                    if (scale == null) return chain.proceed();
                    // Several host classes call another intercepted superclass implementation.
                    View previous = activeView;
                    boolean previousChildren = activeChildren;
                    if (previous == view && previousChildren == children) return chain.proceed();
                    int save = canvas.save();
                    activeView = view;
                    activeChildren = children;
                    try {
                        canvas.scale(scale, scale, view.getScrollX() + view.getWidth() * .5f,
                                view.getScrollY() + view.getHeight() * .5f);
                        return chain.proceed();
                    } finally {
                        activeView = previous;
                        activeChildren = previousChildren;
                        canvas.restoreToCount(save);
                    }
                });
                HOOKED.add(method);
                return true;
            } catch (NoSuchMethodException ignored) {
                // Walk to the class which actually renders this view.
            } catch (Throwable failure) {
                LiquidGlassModule.logErr("Tab artwork size adapter unavailable for " + type.getName(), failure);
                return false;
            }
        }
        return false;
    }

    private static View activeView;
    private static boolean activeChildren;

    static void scaleAt(Canvas canvas, float scale, float centerX, float centerY) {
        if (scale != 1f) canvas.scale(scale, scale, centerX, centerY);
    }

    /** RadioButton snapshots carry icon and label in one native draw. Split at the actual label bounds. */
    static void drawCombined(Canvas canvas, TextView source) {
        TabItemSizes sizes = GlassConfig.tabItemSizes;
        if (sizes.icon() == 0 && sizes.text() == 0) {
            source.draw(canvas);
            return;
        }
        Layout layout = source.getLayout();
        if (layout == null || layout.getLineCount() == 0 || source.length() == 0) {
            drawPart(canvas, source, sizes.iconScale());
            return;
        }
        float labelLeft = Float.POSITIVE_INFINITY;
        float labelRight = Float.NEGATIVE_INFINITY;
        for (int line = 0; line < layout.getLineCount(); line++) {
            labelLeft = Math.min(labelLeft, layout.getLineLeft(line));
            labelRight = Math.max(labelRight, layout.getLineRight(line));
        }
        int textTop = source.getTotalPaddingTop() - source.getScrollY();
        int textLeft = source.getCompoundPaddingLeft() - source.getScrollX();
        float inkTop = layout.getLineBaseline(0) + layout.getPaint().ascent();
        float inkBottom = layout.getLineBaseline(layout.getLineCount() - 1) + layout.getPaint().descent();
        RectF text = new RectF(textLeft + labelLeft - 1f, textTop + inkTop,
                textLeft + labelRight + 1f, textTop + inkBottom);
        if (!text.intersect(0, 0, source.getWidth(), source.getHeight())) {
            source.draw(canvas);
            return;
        }
        int save = canvas.save();
        try {
            scaleAt(canvas, sizes.iconScale(), source.getWidth() * .5f,
                    text.top > source.getHeight() * .5f ? text.top * .5f : source.getHeight() * .5f);
            canvas.clipOutRect(text);
            drawUnbound(canvas, source);
        } finally { canvas.restoreToCount(save); }
        save = canvas.save();
        try {
            scaleAt(canvas, sizes.textScale(), text.centerX(), text.centerY());
            canvas.clipRect(text);
            drawUnbound(canvas, source);
        } finally { canvas.restoreToCount(save); }
    }

    static void drawPart(Canvas canvas, View view, float scale) {
        int save = canvas.save();
        try {
            scaleAt(canvas, scale, view.getWidth() * .5f, view.getHeight() * .5f);
            drawUnbound(canvas, view);
        } finally { canvas.restoreToCount(save); }
    }
}
