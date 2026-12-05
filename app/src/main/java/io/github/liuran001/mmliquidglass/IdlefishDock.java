package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.content.res.Resources;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.lang.reflect.Method;

final class IdlefishDock {
    static final int THEME_ACCENT = 0xFFFFE000;
    private static final String PLACEHOLDER = "com.taobao.idlefish.mine.provider.ThirdMainTabView";

    private final Activity activity;
    private final FrameLayout root;
    private final int indicatorId;
    private final int pagerId;
    private final int rowId;
    private final int postId;
    private final int homeId;
    private final int contentId;
    private final Rect bounds = new Rect();
    private Method currentItem;
    private Object fragments;
    private Method findFragment;
    private Method fragmentView;
    private boolean fragmentLookupResolved;
    private View extendedHome;
    private FrameLayout.LayoutParams original;
    private FrameLayout.LayoutParams applied;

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
    }

    XhsHomeBar.Target find() {
        for (int index = 0; index < root.getChildCount(); index++) {
            if (!(root.getChildAt(index) instanceof FrameLayout parent)) continue;
            if (!(direct(parent, indicatorId) instanceof ViewGroup bar) || !bar.isShown()
                    || !(direct(parent, pagerId) instanceof ViewGroup page) || !page.isShown()
                    || !(bar.findViewById(rowId) instanceof ViewGroup row) || !row.isShown()
                    || !(bar.findViewById(postId) instanceof ViewGroup post)) continue;
            View action = post.getChildAt(0);
            View placeholder = row.getChildAt(2);
            if (!(action instanceof FrameLayout) || !action.isShown() || !action.isClickable()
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

    boolean maintain(XhsHomeBar.Target target, int bottom) {
        View home = target.page().findViewById(homeId);
        if (!(home instanceof ViewGroup container) || !home.isShown()) {
            restore();
            return true;
        }
        if (extendedHome != null && extendedHome != home) restore();
        View content = container.findViewById(contentId);
        if (content == null || !home.getGlobalVisibleRect(bounds)) return false;
        int gap = bottom - bounds.bottom;
        if (gap <= 0) return content.getGlobalVisibleRect(bounds) && bounds.bottom >= bottom;
        if (home.isLayoutRequested() || gap != target.row().getHeight()
                || !(home.getParent() instanceof FrameLayout parent) || parent.getParent() != target.page()
                || !(home.getLayoutParams() instanceof FrameLayout.LayoutParams params)
                || !parent.getGlobalVisibleRect(bounds) || bounds.bottom != bottom) return false;
        if (params != applied) original = new FrameLayout.LayoutParams(params);
        applied = new FrameLayout.LayoutParams(params);
        applied.height = home.getHeight() + gap;
        applied.bottomMargin = 0;
        extendedHome = home;
        home.setLayoutParams(applied);
        return false;
    }

    void restore() {
        if (extendedHome != null && extendedHome.getLayoutParams() == applied) {
            extendedHome.setLayoutParams(original);
        }
        extendedHome = null;
        original = applied = null;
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
