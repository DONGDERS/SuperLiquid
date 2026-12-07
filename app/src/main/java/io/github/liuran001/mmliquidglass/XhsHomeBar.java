package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;

/** Binds the shared publish button to the native five-cell bottom bar. */
final class XhsHomeBar {
    static final int THEME_ACCENT = 0xFFFF2442;
    private static WeakReference<Binding> current = new WeakReference<>(null);

    static void onHomeResume(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout root)) {
            LiquidGlassModule.log(Log.INFO, "xhs: unsupported content root");
            return;
        }
        Binding previous = current.get();
        if (previous != null && previous.root == root) {
            previous.refresh();
            return;
        }
        if (previous != null) previous.dispose();
        Binding binding = new Binding(root, activity);
        current = new WeakReference<>(binding);
        root.addOnAttachStateChangeListener(binding);
        binding.observer.addOnPreDrawListener(binding);
        binding.observer.addOnWindowFocusChangeListener(binding);
        binding.refresh();
    }

    static void refreshConfig() {
        Binding binding = current.get();
        if (binding != null) binding.refresh();
    }

    record Target(ViewGroup bar, ViewGroup row, View placeholder, View action, ViewGroup page) {}

    /** DrawerLayout marks a drawer visible from the first non-zero slide offset. */
    private static final class DrawerState {
        private final ViewGroup layout;
        private java.lang.reflect.Method isDrawerVisible;

        static DrawerState find(View bar) {
            for (View view = bar; view.getParent() instanceof ViewGroup parent; view = parent) {
                for (Class<?> type = parent.getClass(); type != null; type = type.getSuperclass()) {
                    if ("androidx.drawerlayout.widget.DrawerLayout".equals(type.getName())) {
                        return new DrawerState(parent, type);
                    }
                }
            }
            return null;
        }

        private DrawerState(ViewGroup layout, Class<?> type) {
            this.layout = layout;
            try {
                isDrawerVisible = type.getMethod("isDrawerVisible", int.class);
            } catch (NoSuchMethodException ignored) {
                // Obfuscated builds can rename the public method.
            }
        }

        boolean isVisible() {
            if (!layout.isShown()) return false;
            if (isDrawerVisible != null) {
                try {
                    return Boolean.TRUE.equals(isDrawerVisible.invoke(layout, Gravity.LEFT))
                            || Boolean.TRUE.equals(isDrawerVisible.invoke(layout, Gravity.RIGHT));
                } catch (ReflectiveOperationException ignored) {
                    isDrawerVisible = null;
                }
            }
            // The two content branches fill the drawer root; the side panel is
            // narrower and moves into its horizontal bounds from either edge.
            for (int i = 0; i < layout.getChildCount(); i++) {
                View child = layout.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE || child.getWidth() <= 0
                        || child.getWidth() >= layout.getWidth()
                        || child.getHeight() < layout.getHeight() * 0.9f) continue;
                if (child.getRight() > 0 && child.getLeft() < layout.getWidth()
                        && (child.getLeft() <= 0 || child.getRight() >= layout.getWidth())) return true;
            }
            return false;
        }
    }


    private static Target find(ViewGroup parent, Rect rootBounds, Rect bounds) {
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            if (!(parent.getChildAt(i) instanceof ViewGroup child) || !child.isShown()) continue;
            Target target = match(child, parent, rootBounds, bounds);
            if (target == null) target = find(child, rootBounds, bounds);
            if (target != null) return target;
        }
        return null;
    }

    private static Target match(ViewGroup bar, ViewGroup parent, Rect root, Rect bounds) {
        if (!isBottomBar(bar, root, bounds)) return null;
        View action = null;
        boolean hasHome = false;
        boolean hasProfile = false;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (!child.isShown() || !child.isClickable()) continue;
            CharSequence description = child.getContentDescription();
            hasHome |= TextUtils.equals(description, "首页");
            hasProfile |= TextUtils.equals(description, "我");
            if (TextUtils.equals(description, "发布")) {
                if (action != null) return null;
                action = child;
            }
        }
        if (action == null || !hasHome || !hasProfile || !action.isEnabled()
                || !action.getGlobalVisibleRect(bounds)) return null;
        return new Target(bar, bar, action, action, findPage(bar, parent, root, bounds));
    }

    private static ViewGroup findPage(View branch, ViewGroup parent, Rect root, Rect bounds) {
        // 9.56.0: the bar is in the overlay branch of the drawer. Only the
        // sibling content column owns the outer pager (not the floating widgets).
        while (parent != null) {
            ViewGroup page = null;
            for (int i = 0; i < parent.getChildCount(); i++) {
                if (!(parent.getChildAt(i) instanceof LinearLayout column) || column == branch
                        || column.getOrientation() != LinearLayout.VERTICAL || !column.isShown()) continue;
                for (int j = 0; j < column.getChildCount(); j++) {
                    if (!(column.getChildAt(j) instanceof ViewGroup pager) || !isViewPager(pager)
                            || !pager.isShown() || !pager.getGlobalVisibleRect(bounds)
                            || bounds.width() < root.width() * 0.9f
                            || bounds.top >= root.centerY() || bounds.bottom <= root.centerY()) continue;
                    if (page != null) return null;
                    page = pager;
                }
            }
            if (page != null) return page;
            if (parent.getId() == android.R.id.content) break;
            branch = parent;
            parent = parent.getParent() instanceof ViewGroup ancestor ? ancestor : null;
        }
        return null;
    }

    private static boolean isViewPager(View view) {
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            if ("androidx.viewpager.widget.ViewPager".equals(type.getName())) return true;
        }
        return false;
    }

    private static float boundedScale(float value, float min, float max) {
        return Float.isFinite(value) ? Math.max(min, Math.min(max, value)) : 1f;
    }

    private static boolean isBottomBar(ViewGroup bar, Rect root, Rect bounds) {
        return bar.getGlobalVisibleRect(bounds) && bounds.width() >= root.width() * 0.9f
                && bounds.top >= root.centerY()
                && bounds.bottom >= root.bottom - bounds.height();
    }

    private static final class Binding implements ViewTreeObserver.OnPreDrawListener,
            ViewTreeObserver.OnWindowFocusChangeListener,
            View.OnAttachStateChangeListener {
        private final FrameLayout root;
        private final ViewTreeObserver observer;
        private final XhsBottomCoverage coverage;
        private final IdlefishDock idlefish;
        private final Rect rootBounds = new Rect();
        private final Rect barBounds = new Rect();
        private final Rect actionBounds = new Rect();
        private final Point rootOrigin = new Point();
        private Target target;
        private XhsNativeTabs tabs;
        private DrawerState drawer;
        private boolean drawerSuppressed;
        private boolean drawerHidNative;
        private PublishGlassButton button;
        private XhsTabGlass tabGlass;
        private boolean publishReady;
        private boolean tabReady;
        private float buttonScale;
        private int buttonShortSide;
        private boolean extremeMode;
        private boolean rendererBlocked;
        private long mountedAt;
        private long coverageLostAt = -1;
        private long selectionLostAt = -1;
        private boolean hidden;
        private String lastStatus;
        private long nextSearch;
        private View lastIdlefishSelection;
        private boolean hiddenOnPage;
        private boolean messageViewportLogged;
        private final Runnable dockCheck = new Runnable() {
            @Override public void run() {
                if (!root.isAttachedToWindow() || !root.hasWindowFocus()) return;
                if (GlassConfig.enabled || hidden) root.invalidate();
                root.postDelayed(this, 350);
            }
        };

        Binding(FrameLayout root, Activity activity) {
            this.root = root;
            coverage = new XhsBottomCoverage(activity.getWindow());
            idlefish = LiquidGlassModule.app() == HostApp.IDLEFISH ? new IdlefishDock(activity, root) : null;
            observer = root.getViewTreeObserver();
        }

        void refresh() {
            if (idlefish != null) {
                root.removeCallbacks(dockCheck);
                if (root.hasWindowFocus()) root.postDelayed(dockCheck, 350);
            }
            nextSearch = 0;
            rendererBlocked = false;
            if (button != null) button.panel().invalidate();
            if (tabGlass != null) tabGlass.refresh();
            root.invalidate();
        }

        @Override public boolean onPreDraw() {
            try {
                sync();
            } catch (Throwable error) {
                clear();
                nextSearch = idlefish == null ? Long.MAX_VALUE : SystemClock.uptimeMillis() + 500;
                LiquidGlassModule.logErr((idlefish == null ? "xhs" : "idlefish") + ": publish button binding failed", error);
            }
            return true;
        }

        private void sync() {
            if (!GlassConfig.enabled || !root.isHardwareAccelerated()
                    || !root.getGlobalVisibleRect(rootBounds, rootOrigin)) {
                report("root not ready or glass disabled");
                clear();
                return;
            }
            if (target != null && ((idlefish == null && !hidden && !drawerHidNative && !target.action.isShown()) || !target.action.isEnabled()
                    || (target.bar.getParent() instanceof View parent && !parent.isShown())
                    || !tabs.isCurrent() || !target.bar.isAttachedToWindow()
                    || (idlefish != null && !idlefish.isCurrent(target)))) {
                if (idlefish != null) {
                    report("dock binding changed; rechecking native bar: attached=" + target.bar.isAttachedToWindow()
                            + " cellsCurrent=" + tabs.isCurrent() + " dockCurrent=" + idlefish.isCurrent(target)
                            + " publishEnabled=" + target.action.isEnabled());
                }
                clear();
                nextSearch = 0;
            }
            if (target == null) {
                long now = SystemClock.uptimeMillis();
                if (now < nextSearch) return;
                nextSearch = now + 500;
                target = idlefish == null ? find(root, rootBounds, barBounds) : idlefish.find();
                if (target == null) {
                    report("native publish slot not found");
                    return;
                }
                tabs = new XhsNativeTabs(idlefish == null ? "xhs" : "idlefish", target.row, target.placeholder);
                drawer = idlefish == null ? DrawerState.find(target.bar) : null;
                GlassConfig.ensureHostVersion(root.getContext());
            }
            if (drawer != null && drawer.isVisible()) {
                suppressForDrawer();
                return;
            }
            resumeAfterDrawer();
            float density = root.getResources().getDisplayMetrics().density;
            float pillScale = boundedScale(GlassConfig.pillScale, 0.1f, 3f);
            float widthScale = boundedScale(GlassConfig.widthScale, 0.5f, 1.2f);
            int horizontalOffset = Math.max(-120, Math.min(120, GlassConfig.barOffsetXDp));
            int verticalOffset = Math.max(0, Math.min(24, GlassConfig.barOffsetDp));
            boolean extreme = GlassConfig.extremePerformance;
            if (extremeMode != extreme) {
                removeButton();
                extremeMode = extreme;
                rendererBlocked = false;
            }
            java.util.List<View> cells = tabs.displayCells();
            if (rendererBlocked) return;
            View idlefishSelection = idlefish == null ? null : idlefish.selected(target, tabs);
            if (idlefish != null && idlefishSelection == null) {
                if (hidden) {
                    long now = SystemClock.uptimeMillis();
                    if (selectionLostAt < 0) {
                        selectionLostAt = now;
                        root.postInvalidateDelayed(NavigationSelectionHandoff.TIMEOUT_MS);
                    }
                    if (now - selectionLostAt < NavigationSelectionHandoff.TIMEOUT_MS) return;
                }
                if (button != null || hidden || coverageLostAt >= 0) removeButton();
                report("native selection unavailable; keeping native bar");
                return;
            }
            selectionLostAt = -1;
            if (idlefish != null && lastIdlefishSelection != idlefishSelection) {
                lastIdlefishSelection = idlefishSelection;
                hiddenOnPage = false;
                messageViewportLogged = false;
                coverageLostAt = -1;
                report("checking dock on page " + idlefishSelection.getClass().getSimpleName());
            }
            if (target.page == null || !target.page.isShown() || !target.page.isAttachedToWindow()) {
                if (button != null) removeButton();
                if (idlefish != null) { clear(); return; }
                ViewGroup parent = target.bar.getParent() instanceof ViewGroup group ? group : null;
                ViewGroup page = findPage(target.bar, parent, rootBounds, barBounds);
                if (page == null) {
                    report("publish backdrop not found");
                    return;
                }
                target = new Target(target.bar, target.row, target.placeholder, target.action, page);
            }
            if (idlefish == null && !hidden
                    && (!target.action.getGlobalVisibleRect(actionBounds) || !actionBounds.intersect(rootBounds))) {
                report("native publish slot not visible");
                removeButton();
                return;
            }
            float scale = boundedScale(GlassConfig.pubScale, 0.5f, 2f);
            int contentWidth = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
            int contentHeight = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
            WindowInsets insets = root.getRootWindowInsets();
            int navBottom = insets == null ? 0 : Math.max(0, insets.getInsets(
                    WindowInsets.Type.navigationBars()).bottom - root.getPaddingBottom());
            int tabBottom = Math.min(contentHeight - navBottom - 1, Math.round(verticalOffset * density));
            int availableHeight = contentHeight - navBottom - tabBottom;
            int nativeHeight = cells.stream().mapToInt(View::getHeight).max().orElse(1);
            int nominalTabHeight = XhsTabGlass.surfaceHeight(extreme, density, nativeHeight);
            int tabHeight = Math.max(1, Math.min(availableHeight, Math.round(nominalTabHeight * pillScale)));
            int width = Math.max(1, idlefish == null ? PublishGlassButton.width(density, scale, 0)
                    : Math.round(tabHeight * scale));
            int height = idlefish == null ? Math.max(1, PublishGlassButton.height(density, scale, 0)) : width;
            int shortSide = Math.min(width, height);
            if (contentWidth < width || contentHeight < height) {
                report("publish slot too small");
                removeButton();
                return;
            }
            if (button != null && (buttonScale != scale || extremeMode != extreme || buttonShortSide != shortSide)) {
                removeButton();
            }
            // Keep reading native label colours after this binding hides the bar.
            Boolean nativeNight = LiquidGlassHostLayout.detectDarkFromText(target.bar, hidden);
            boolean night = nativeNight != null ? nativeNight
                    : (root.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                            == Configuration.UI_MODE_NIGHT_YES;
            coverage.maintain(target.page, target.bar.getHeight());
            int rightInset = Math.round(Math.max(0, Math.min(64, GlassConfig.pubSideDp)) * density);
            int publishOffset = Math.max(0, Math.min(48, GlassConfig.pubBottomDp));
            int bottomInset = idlefish == null ? Math.round(publishOffset * density)
                    : tabBottom + Math.round((publishOffset - GlassConfig.DEFAULT_PUB_BOTTOM_DP) * density);
            int left = contentWidth - width - rightInset;
            int top = contentHeight - height - bottomInset - navBottom;
            int gap = Math.round(8 * density);
            int baselineLeft = Math.round(GlassConfig.DEFAULT_PUB_SIDE_DP * density);
            int tabSpace = left - gap - baselineLeft;
            int minTabWidth = cells.size() + (extreme ? 0 : 2 * LiquidGlassInstaller.standardTabSideInset(density));
            if (cells.isEmpty() || tabSpace < minTabWidth || contentHeight <= navBottom) {
                removeButton();
                report("Tab geometry unavailable; keeping native bar");
                return;
            }
            int tabWidth = Math.max(minTabWidth, Math.min(tabSpace, Math.round(contentWidth * widthScale * pillScale)));
            int tabLeft = Math.max(0, Math.min(left - gap - tabWidth, baselineLeft + Math.round(horizontalOffset * density)));
            int tabTop = availableHeight - tabHeight;
            int pubLeft = Math.max(0, Math.min(contentWidth - width, left));
            int pubTop = Math.max(0, Math.min(contentHeight - height, top));
            int originX = rootOrigin.x + root.getPaddingLeft();
            int originY = rootOrigin.y + root.getPaddingTop();
            boolean dockCovered = idlefish == null || idlefish.maintain(target, rootBounds.bottom,
                    idlefishSelection == tabs.pageCell(0), idlefishSelection == tabs.pageCell(3), hidden);
            boolean covered = dockCovered && coverage.hasContentAtBottom(target.page, rootBounds.bottom)
                    && coverage.covers(target.page, originX + tabLeft + tabWidth / 2,
                            originY + tabTop + tabHeight / 2)
                    && coverage.covers(target.page, originX + pubLeft + width / 2,
                            originY + pubTop + height / 2);
            if (idlefish != null && !covered && coverageLostAt < 0) {
                coverageLostAt = SystemClock.uptimeMillis();
                LiquidGlassModule.log(Log.INFO, "idlefish: bottom coverage incomplete on "
                        + idlefishSelection.getClass().getSimpleName());
            }
            if (!covered && idlefish == null) {
                if (coverageLostAt < 0) {
                    coverageLostAt = SystemClock.uptimeMillis();
                    report("waiting for content to cover glass and bottom strip");
                    root.postInvalidateDelayed(2000);
                }
                long remaining = 2000 - (SystemClock.uptimeMillis() - coverageLostAt);
                if (remaining <= 0) {
                    removeButton();
                    rendererBlocked = true;
                    report("content coverage unavailable; keeping native bar");
                }
                return;
            }
            if (covered) coverageLostAt = -1;
            int accent = idlefish == null ? THEME_ACCENT : IdlefishDock.THEME_ACCENT;
            View selected = idlefish == null ? cells.stream().filter(View::isSelected).findFirst().orElse(null)
                    : idlefishSelection;
            if (button == null) {
                View action = target.action;
                button = PublishGlassButton.create(root.getContext(), target.page, night, scale,
                        accent, true, shortSide, ignored -> action.performClick());
                if (button == null || button.panel() == null) {
                    report("glass host unavailable");
                    removeButton();
                    rendererBlocked = true;
                    return;
                }
                buttonScale = scale;
                buttonShortSide = shortSide;
                extremeMode = extreme;
            }
            LiquidGlassHostLayout host = button.host();
            host.syncExternalTheme(night);
            if (!extreme && !button.panel().isRenderingSupported()) {
                report("standard glass renderer unavailable");
                removeButton();
                rendererBlocked = true;
                return;
            }
            boolean newTab = tabGlass == null;
            if (newTab) tabGlass = new XhsTabGlass(root, target.page, night, extreme, accent);
            tabGlass.sync(cells, selected, night, tabLeft, tabTop, tabWidth, tabHeight);
            if (tabGlass.isFailed()) {
                removeButton();
                rendererBlocked = true;
                report("Tab renderer unavailable; keeping native bar");
                return;
            }
            if (newTab) report(extreme ? "extreme Tab glass attached" : "standard Tab glass attached");
            int pad = host.shadowPad();
            int leftMargin = pubLeft - pad;
            int topMargin = pubTop - pad;
            int frameWidth = width + 2 * pad;
            int frameHeight = height + 2 * pad;
            if (host.getParent() == null) {
                FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(
                        frameWidth, frameHeight, Gravity.TOP | Gravity.LEFT);
                layout.leftMargin = leftMargin;
                layout.topMargin = topMargin;
                // A regular child can handle taps even when adjusted outside the native slot.
                root.addView(host, layout);
                host.attach(false);
                mountedAt = SystemClock.uptimeMillis();
                root.postInvalidateDelayed(2000);
                report("publish glass attached");
                return;
            }
            FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) host.getLayoutParams();
            if (layout.leftMargin != leftMargin || layout.topMargin != topMargin
                    || layout.width != frameWidth || layout.height != frameHeight) {
                layout.width = frameWidth;
                layout.height = frameHeight;
                layout.leftMargin = leftMargin;
                layout.topMargin = topMargin;
                host.setLayoutParams(layout);
                return;
            }
            if (extreme && host.hasFailedExtremeAction()) {
                report("publish renderer failed; keeping native bar");
                removeButton();
                rendererBlocked = true;
                return;
            }
            boolean drawn = host.isLaidOut()
                    && (extreme ? host.hasDrawnExtremeAction() : button.panel().hasDrawnGlass());
            boolean navDrawn = tabGlass.hasDrawn();
            if (navDrawn && !tabReady) {
                tabReady = true;
                report(extreme ? "extreme Tab glass first frame" : "standard Tab glass first frame");
            }
            if (drawn && !publishReady) {
                publishReady = true;
                report(extreme ? "extreme publish glass first frame" : "standard publish glass first frame");
            }
            if (!tabReady || !publishReady) {
                if (SystemClock.uptimeMillis() - mountedAt >= 2000) {
                    report((!tabReady ? "Tab" : "publish") + " glass unavailable; keeping native bar");
                    removeButton();
                    rendererBlocked = true;
                } else {
                    root.postInvalidateOnAnimation();
                }
                return;
            }
            if (idlefish != null) {
                boolean wasVisible = idlefishDockVisible();
                idlefish.parkIndicator(target.bar);
                boolean nativeVisible = idlefishDockVisible();
                String pageName = idlefishSelection.getClass().getSimpleName();
                if (!hiddenOnPage && !nativeVisible) {
                    hiddenOnPage = true;
                    report("native dock hidden on " + pageName);
                } else if (hiddenOnPage && wasVisible && !nativeVisible) {
                    report("native dock became visible; hidden again on " + pageName);
                } else if (nativeVisible) {
                    report((hiddenOnPage ? "native dock visible again on " : "initial native dock hide failed on ")
                            + pageName);
                }
                hidden = !nativeVisible;
                if (hidden && !messageViewportLogged && idlefishSelection == tabs.pageCell(2)) {
                    messageViewportLogged = idlefish.logMessageViewport(target.page);
                }
                return;
            }
            if (!hidden || target.bar.getVisibility() == View.VISIBLE) {
                target.bar.setVisibility(View.INVISIBLE);
                hidden = true;
                report("left Tab and right publish glass ready");
            }
        }

        private boolean idlefishDockVisible() {
            return target.bar.isShown() && target.bar.getGlobalVisibleRect(barBounds)
                    && Rect.intersects(barBounds, rootBounds);
        }

        private void report(String status) {
            if (status.equals(lastStatus)) return;
            lastStatus = status;
            LiquidGlassModule.log(Log.INFO, (idlefish == null ? "xhs: " : "idlefish: ") + status);
        }

        private void suppressForDrawer() {
            if (!drawerSuppressed) {
                drawerSuppressed = true;
                if (tabGlass != null) tabGlass.setDrawerSuppressed(true);
                if (button != null) button.host().setVisibility(View.INVISIBLE);
                report("drawer visible; bottom glass hidden");
            }
            if (target.bar.getVisibility() == View.VISIBLE) {
                drawerHidNative = !hidden;
                target.bar.setVisibility(View.INVISIBLE);
            }
        }

        private void restoreDrawerNative() {
            if (drawerHidNative && target != null && target.bar.getVisibility() == View.INVISIBLE) {
                target.bar.setVisibility(View.VISIBLE);
            }
            drawerHidNative = false;
        }

        private void resumeAfterDrawer() {
            if (!drawerSuppressed) return;
            drawerSuppressed = false;
            restoreDrawerNative();
            if (tabGlass != null) tabGlass.setDrawerSuppressed(false);
            if (button != null) {
                button.host().setVisibility(View.VISIBLE);
                mountedAt = SystemClock.uptimeMillis();
            }
            if (coverageLostAt >= 0) coverageLostAt = -1;
        }

        private void removeButton() {
            messageViewportLogged = false;
            if (idlefish != null && hiddenOnPage) {
                report("previously hidden dock released");
                hiddenOnPage = false;
            }
            restoreDrawerNative();
            drawerSuppressed = false;
            if (idlefish == null && hidden && target != null && target.bar.getVisibility() == View.INVISIBLE) {
                target.bar.setVisibility(View.VISIBLE);
            }
            hidden = false;
            coverage.restore();
            if (idlefish != null) {
                idlefish.restoreIndicator();
                idlefish.restore();
            }
            coverageLostAt = -1;
            selectionLostAt = -1;
            tabReady = publishReady = false;
            if (tabGlass != null) {
                tabGlass.close();
                tabGlass = null;
            }
            if (button != null) {
                root.removeView(button.host());
                button = null;
            }
        }
        private void clear() {
            removeButton();
            rendererBlocked = false;
            tabs = null;
            drawer = null;
            target = null;
        }
        private void dispose() {
            root.removeCallbacks(dockCheck);
            ViewTreeObserver attached = root.getViewTreeObserver();
            removeListeners(attached);
            if (observer != attached) removeListeners(observer);
            root.removeOnAttachStateChangeListener(this);
            clear();
            if (current.get() == this) current.clear();
        }

        private void removeListeners(ViewTreeObserver tree) {
            if (!tree.isAlive()) return;
            tree.removeOnPreDrawListener(this);
            tree.removeOnWindowFocusChangeListener(this);
        }

        @Override public void onWindowFocusChanged(boolean hasFocus) {
            if (hasFocus) refresh();
            else root.removeCallbacks(dockCheck);
        }

        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) { dispose(); }
    }
}
