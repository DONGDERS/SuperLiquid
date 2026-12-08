package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.content.res.Resources;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import java.lang.reflect.Method;

final class IdlefishDock {
    static final int THEME_ACCENT = 0xFFFFE000;
    static final long CHECK_INTERVAL_MS = 350;
    private static final String PLACEHOLDER = "com.taobao.idlefish.mine.provider.ThirdMainTabView";

    private final Activity activity;
    private final FrameLayout root;
    private final int indicatorId;
    private final int pagerId;
    private final int rowId;
    private final int postId;
    private final int homeId;
    private final int contentId;
    private final int homeScrollId;
    private final int homeTabParentId;
    private final int homeRecyclerParentId;
    private final int cityId;
    private final int cityFeedId;
    private final int personalRefreshId;
    private final Rect bounds = new Rect();
    private final FeedHeight homeTabHeight = new FeedHeight();
    private final FeedHeight homeRecyclerHeight = new FeedHeight();
    private final FeedHeight messageHeight = new FeedHeight();
    private Method currentItem;
    private Object fragments;
    private Method findFragment;
    private Method fragmentView;
    private boolean fragmentLookupResolved;
    private View extendedViewport;
    private FrameLayout.LayoutParams original;
    private FrameLayout.LayoutParams applied;
    private View personalRoot;
    private int personalBottomPadding;
    private View parkedIndicator;
    private float originalTranslation;
    private float parkedTranslation;

    IdlefishDock(Activity activity, FrameLayout root) {
        this.activity = activity;
        this.root = root;
        Resources resources = root.getResources();
        String pkg = HostApp.IDLEFISH.pkg;
        indicatorId = resources.getIdentifier("id_indicator", "id", pkg);
        pagerId = resources.getIdentifier("id_pager", "id", pkg);
        rowId = resources.getIdentifier("indicator_itmes", "id", pkg);
        postId = resources.getIdentifier("post_wrapper", "id", pkg);
        homeId = resources.getIdentifier("home_container", "id", pkg);
        contentId = resources.getIdentifier("content_container", "id", pkg);
        homeScrollId = resources.getIdentifier("outer_nested_scroll_view", "id", pkg);
        homeTabParentId = resources.getIdentifier("tab_parent", "id", pkg);
        homeRecyclerParentId = resources.getIdentifier("recycler_parent_view", "id", pkg);
        cityId = resources.getIdentifier("intercept_main_layout", "id", pkg);
        cityFeedId = resources.getIdentifier("home_swipe_refresh", "id", pkg);
        personalRefreshId = resources.getIdentifier("personal_refresh_layout", "id", pkg);
    }

    XhsHomeBar.Target find() {
        for (int index = 0; index < root.getChildCount(); index++) {
            if (!(root.getChildAt(index) instanceof FrameLayout parent)) continue;
            if (!(direct(parent, indicatorId) instanceof ViewGroup bar)
                    || !(direct(parent, pagerId) instanceof ViewGroup page) || !page.isShown()
                    || !(bar.findViewById(rowId) instanceof ViewGroup row)
                    || !(bar.findViewById(postId) instanceof ViewGroup post)) continue;
            View action = post.getChildAt(0);
            View placeholder = row.getChildAt(2);
            if (!(action instanceof FrameLayout) || !action.isEnabled() || !action.isClickable()
                    || placeholder == null || !PLACEHOLDER.equals(placeholder.getClass().getName())) continue;
            XhsHomeBar.Target target = new XhsHomeBar.Target(bar, row, placeholder, action, page);
            if (!isCurrent(target)) continue;
            try {
                currentItem = page.getClass().getMethod("getCurrentItem");
            } catch (NoSuchMethodException ignored) {
                currentItem = null;
            }
            return target;
        }
        return null;
    }

    boolean isCurrent(XhsHomeBar.Target target) {
        ViewGroup row = target.row();
        if (target.bar().getParent() != target.page().getParent()
                || row != target.bar().findViewById(rowId)
                || target.action().getParent() == null
                || target.action().getParent() != target.bar().findViewById(postId)
                || target.action().getVisibility() != View.VISIBLE || !target.action().isClickable()
                || row.getChildCount() != 5 || row.getChildAt(2) != target.placeholder()) return false;
        for (int index = 0; index < row.getChildCount(); index++) {
            View cell = row.getChildAt(index);
            if (cell != target.placeholder() && (cell.getVisibility() != View.VISIBLE || !cell.isClickable())) {
                return false;
            }
        }
        return true;
    }

    View selected(XhsHomeBar.Target target, XhsNativeTabs tabs) {
        if (currentItem != null) {
            try {
                if (currentItem.invoke(target.page()) instanceof Integer index) {
                    View selected = tabs.pageCell(index);
                    if (selected != null) return selected;
                }
            } catch (ReflectiveOperationException ignored) {
                currentItem = null;
            }
        }
        View selected = null;
        for (int index = 0; index < 4; index++) {
            View cell = tabs.pageCell(index);
            if (cell == null || !cell.isSelected()) continue;
            if (selected != null) return selectedFragment(target.page(), tabs);
            selected = cell;
        }
        return selected != null ? selected : selectedFragment(target.page(), tabs);
    }

    private View selectedFragment(ViewGroup page, XhsNativeTabs tabs) {
        try {
            if (!fragmentLookupResolved) {
                fragmentLookupResolved = true;
                fragments = activity.getClass().getMethod("getSupportFragmentManager").invoke(activity);
                if (fragments == null) return null;
                fragmentView = Class.forName("androidx.fragment.app.Fragment", false, activity.getClassLoader())
                        .getMethod("getView");
                findFragment = Class.forName("androidx.fragment.app.FragmentManager", false, activity.getClassLoader())
                        .getMethod("findFragmentByTag", String.class);
            }
            if (findFragment == null) return null;
            View selected = null;
            for (int index = 0; index < 4; index++) {
                Object fragment = findFragment.invoke(fragments, "android:switcher:main_navigate:" + index);
                if (fragment != null && fragmentView.invoke(fragment) instanceof View view
                        && view.getParent() == page && view.isShown() && view.getGlobalVisibleRect(bounds)) {
                    if (selected != null) return null;
                    selected = tabs.pageCell(index);
                }
            }
            return selected;
        } catch (ReflectiveOperationException ignored) {
            findFragment = null;
            return null;
        }
    }

    boolean maintain(XhsHomeBar.Target target, int bottom, boolean homeSelected,
            boolean messageSelected, boolean personalSelected, boolean dockHidden) {
        ViewGroup page = target.page();
        if (messageSelected) {
            restoreHomeFeed();
            restorePersonalPadding();
            restoreViewport();
            maintainMessage(page, bottom, target.row().getHeight(), dockHidden);
            return true;
        }
        messageHeight.restore();
        View city = direct(page, cityId);
        boolean cityVisible = city instanceof ViewGroup && city.isShown()
                && city.getGlobalVisibleRect(bounds) && bounds.width() >= page.getWidth() * .9f;
        boolean extendHome = homeSelected && !cityVisible && dockHidden;
        if (!extendHome) restoreHomeFeed();
        View personal = personalSelected ? visibleViewport(page, personalRefreshId) : null;
        if (personalRoot != null && (personal == null || personal.getParent() != personalRoot || !dockHidden)) {
            restorePersonalPadding();
        }
        if (personal != null) {
            restoreViewport();
            if (dockHidden && personal.getParent() instanceof FrameLayout container) {
                int bottomPadding = container.getPaddingBottom();
                if (bottomPadding > 0 && bottomPadding == target.row().getHeight()) {
                    personalRoot = container;
                    personalBottomPadding = bottomPadding;
                    container.setPaddingRelative(container.getPaddingStart(), container.getPaddingTop(),
                            container.getPaddingEnd(), 0);
                    LiquidGlassModule.log(Log.INFO, "idlefish: removed personal root bottom padding: " + bottomPadding);
                }
            }
            return personal.getGlobalVisibleRect(bounds) && bounds.bottom >= bottom;
        }
        if (personalSelected) {
            restoreViewport();
            return false;
        }
        View viewport = cityVisible ? direct((ViewGroup) city, cityFeedId)
                : visibleViewport(page, homeId);
        if (!(viewport instanceof ViewGroup container) || !viewport.isShown()) {
            restore();
            return !cityVisible;
        }
        if (extendedViewport != null && extendedViewport != viewport) restore();
        View content = cityVisible ? direct(container, homeId) : container.findViewById(contentId);
        if (content == null || !viewport.getGlobalVisibleRect(bounds)) return false;
        int gap = bottom - bounds.bottom;
        if (gap <= 0) {
            boolean feedCovered = !extendHome || maintainHomeFeed(container, bottom, target.row().getHeight());
            return feedCovered && content.getGlobalVisibleRect(bounds) && bounds.bottom >= bottom;
        }
        if (viewport.isLayoutRequested() || gap != target.row().getHeight()
                || !(viewport.getParent() instanceof ViewGroup parent) || parent.getParent() != page
                || !(viewport.getLayoutParams() instanceof FrameLayout.LayoutParams params)
                || !parent.getGlobalVisibleRect(bounds) || bounds.bottom != bottom) return false;
        if (params != applied) original = new FrameLayout.LayoutParams(params);
        applied = new FrameLayout.LayoutParams(params);
        applied.height = viewport.getHeight() + gap;
        applied.bottomMargin = 0;
        extendedViewport = viewport;
        if (params.height == applied.height && params.bottomMargin == applied.bottomMargin) {
            applied = params;
            return false;
        }
        viewport.setLayoutParams(applied);
        if (cityVisible) {
            LiquidGlassModule.log(Log.INFO, "idlefish: extending city feed by " + gap + "px");
        }
        return false;
    }

    private boolean maintainHomeFeed(ViewGroup home, int bottom, int dockHeight) {
        View scroll = home.findViewById(homeScrollId);
        View tabs = scroll == null ? null : scroll.findViewById(homeTabParentId);
        if (!(tabs instanceof ViewGroup tabParent) || !tabParent.isShown()) {
            restoreHomeFeed();
            return true;
        }
        if (!coverHomeBottom(tabParent, homeTabHeight, bottom, dockHeight)) return false;
        View recycler = tabParent.findViewById(homeRecyclerParentId);
        if (recycler == null || !recycler.isShown()) {
            homeRecyclerHeight.restore();
            return true;
        }
        return coverHomeBottom(recycler, homeRecyclerHeight, bottom, dockHeight);
    }

    private boolean coverHomeBottom(View view, FeedHeight height, int bottom, int dockHeight) {
        if (height.view != null && height.view != view) height.restore();
        if (!view.getGlobalVisibleRect(bounds) || bounds.width() < root.getWidth() * .9f) {
            return height.blocked(view, "container not fully visible across the screen");
        }
        int missing = bottom - bounds.bottom;
        if (missing <= 0) {
            height.confirmHomeCoverage(view);
            return true;
        }
        if (missing != dockHeight) {
            return height.blocked(view, "gap=" + missing + "px dock=" + dockHeight + "px");
        }
        if (!(view.getParent() instanceof View parent) || !parent.getGlobalVisibleRect(bounds)
                || bounds.bottom < bottom) return height.blocked(view, "parent does not reach window bottom");
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null) return height.blocked(view, "no layout params");
        int desiredHeight = view.getHeight() + missing;
        if (height.isApplied(view) && params.height != desiredHeight) {
            return height.blocked(view, "explicit height applied but visible coverage is still short");
        }
        if (!view.isLayoutRequested()) height.requestHomeLayout(view, params, desiredHeight);
        return false;
    }

    private void maintainMessage(ViewGroup page, int bottom, int dockHeight, boolean dockHidden) {
        WindowInsets insets = root.getRootWindowInsets();
        if (!dockHidden || dockHeight <= 0
                || (insets != null && insets.isVisible(WindowInsets.Type.ime()))) {
            messageHeight.restore();
            return;
        }
        for (int index = 0; index < page.getChildCount(); index++) {
            if (!(page.getChildAt(index) instanceof FrameLayout splash) || !splash.isShown()
                    || !"io.flutter.embedding.android.FlutterSplashView".equals(splash.getClass().getName())
                    || !splash.getGlobalVisibleRect(bounds) || bounds.bottom != bottom
                    || bounds.width() < root.getWidth() * .9f) continue;
            for (int childIndex = 0; childIndex < splash.getChildCount(); childIndex++) {
                View flutter = splash.getChildAt(childIndex);
                if (!"io.flutter.embedding.android.FlutterView".equals(flutter.getClass().getName())
                        || !flutter.isShown() || !flutter.isLaidOut() || flutter.getTop() != 0
                        || flutter.getWidth() != splash.getWidth()) continue;
                if (messageHeight.view != flutter) messageHeight.restore();
                int height = splash.getHeight();
                if ((messageHeight.view == flutter || flutter.getHeight() == height)
                        && messageHeight.setHeight(flutter, height + dockHeight)) {
                    LiquidGlassModule.log(Log.INFO, "idlefish: extended message Flutter viewport by "
                            + dockHeight + "px");
                }
                return;
            }
        }
        messageHeight.restore();
    }

    private View visibleViewport(ViewGroup page, int viewportId) {
        for (int index = 0; index < page.getChildCount(); index++) {
            if (!(page.getChildAt(index) instanceof FrameLayout parent) || !parent.isShown()) continue;
            View viewport = direct(parent, viewportId);
            if (viewport != null && viewport.isShown() && viewport.getGlobalVisibleRect(bounds)
                    && bounds.width() >= page.getWidth() * .9f) return viewport;
        }
        return null;
    }

    void parkIndicator(View indicator) {
        if (parkedIndicator != indicator) restoreIndicator();
        float current = indicator.getTranslationX();
        if (parkedIndicator == null || current != parkedTranslation) originalTranslation = current;
        parkedIndicator = indicator;
        parkedTranslation = Math.min(originalTranslation, 0f) - root.getWidth() - indicator.getWidth();
        if (current != parkedTranslation) indicator.setTranslationX(parkedTranslation);
    }

    void restoreIndicator() {
        if (parkedIndicator != null && parkedIndicator.getTranslationX() == parkedTranslation) {
            parkedIndicator.setTranslationX(originalTranslation);
        }
        parkedIndicator = null;
    }

    void restore() {
        messageHeight.restore();
        restoreHomeFeed();
        restorePersonalPadding();
        restoreViewport();
    }

    private void restoreHomeFeed() {
        homeRecyclerHeight.restore();
        homeTabHeight.restore();
    }

    private void restorePersonalPadding() {
        if (personalRoot != null && personalRoot.getPaddingBottom() == 0) {
            personalRoot.setPaddingRelative(personalRoot.getPaddingStart(), personalRoot.getPaddingTop(),
                    personalRoot.getPaddingEnd(), personalBottomPadding);
        }
        personalRoot = null;
    }

    private void restoreViewport() {
        if (extendedViewport != null && extendedViewport.getLayoutParams() == applied) {
            extendedViewport.setLayoutParams(original);
        }
        extendedViewport = null;
        original = applied = null;
    }

    private static final class FeedHeight {
        private View view;
        private ViewGroup.LayoutParams params;
        private int originalHeight;
        private int appliedHeight;
        private String lastBlock;
        private View homeLayoutView;
        private long nextHomeLayoutAt;

        void requestHomeLayout(View target, ViewGroup.LayoutParams params, int desiredHeight) {
            long now = SystemClock.uptimeMillis();
            boolean firstRequest = homeLayoutView != target;
            if (!firstRequest && now < nextHomeLayoutAt) return;
            homeLayoutView = target;
            nextHomeLayoutAt = now + CHECK_INTERVAL_MS;
            if (firstRequest) {
                LiquidGlassModule.log(Log.INFO, "idlefish: requesting home layout for "
                        + target.getResources().getResourceEntryName(target.getId()) + ": actual="
                        + target.getHeight() + "px params=" + params.height + "px target=" + desiredHeight + "px");
            }
            if (params.height == desiredHeight) target.requestLayout();
            else setHeight(target, desiredHeight);
        }

        void confirmHomeCoverage(View target) {
            if (homeLayoutView == target) {
                LiquidGlassModule.log(Log.INFO, "idlefish: home "
                        + target.getResources().getResourceEntryName(target.getId()) + " reaches window bottom");
            }
            homeLayoutView = null;
            lastBlock = null;
        }

        boolean blocked(View view, String reason) {
            if (!reason.equals(lastBlock)) {
                lastBlock = reason;
                LiquidGlassModule.log(Log.INFO, "idlefish: home "
                        + view.getResources().getResourceEntryName(view.getId()) + " extension skipped: " + reason);
            }
            return false;
        }

        boolean isApplied(View target) {
            return view == target && params != null && target.getLayoutParams() == params
                    && params.height == appliedHeight;
        }

        boolean setHeight(View view, int height) {
            ViewGroup.LayoutParams current = view.getLayoutParams();
            if (current == null || current.height == height) return false;
            if (!isApplied(view)) originalHeight = current.height;
            this.view = view;
            params = current;
            appliedHeight = height;
            current.height = appliedHeight;
            view.requestLayout();
            return true;
        }

        void restore() {
            if (view != null && view.getLayoutParams() == params && params.height == appliedHeight) {
                params.height = originalHeight;
                view.requestLayout();
            }
            view = null;
            params = null;
            homeLayoutView = null;
            lastBlock = null;
        }
    }

    private static View direct(ViewGroup parent, int id) {
        if (id == 0) return null;
        for (int index = 0; index < parent.getChildCount(); index++) {
            View child = parent.getChildAt(index);
            if (child.getId() == id) return child;
        }
        return null;
    }
}
