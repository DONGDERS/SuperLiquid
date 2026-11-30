package io.github.liuran001.mmliquidglass;

import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;

/** Reclaims the dock's former space only for the identified XHS content column. */
final class XhsBottomCoverage {
    private static final int UNDER_NAV = View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
    private final Window window;
    private final Rect bounds = new Rect();
    private ViewGroup pager;
    private LinearLayout.LayoutParams original;
    private LinearLayout.LayoutParams applied;
    private int appliedHeight;
    private LinearLayout paddedColumn;
    private int originalBottomPadding;
    private boolean windowChanged;
    private int navColor;
    private boolean navContrast;
    private boolean underNav;

    XhsBottomCoverage(Window window) { this.window = window; }

    void maintain(ViewGroup page, int dockHeight) {
        if (pager != page) {
            restore();
            pager = page;
        }
        View decor = window.getDecorView();
        if (!windowChanged) {
            windowChanged = true;
            navColor = window.getNavigationBarColor();
            navContrast = window.isNavigationBarContrastEnforced();
            underNav = (decor.getSystemUiVisibility() & UNDER_NAV) != 0;
        }
        if (window.getNavigationBarColor() != Color.TRANSPARENT) window.setNavigationBarColor(Color.TRANSPARENT);
        if (window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(false);
        if ((decor.getSystemUiVisibility() & UNDER_NAV) == 0) {
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | UNDER_NAV);
        }
        if (!(page.getParent() instanceof LinearLayout column)
                || !(page.getLayoutParams() instanceof LinearLayout.LayoutParams lp)) return;
        // Don't override tabs that have a separate native footer beneath the pager.
        for (int i = column.indexOfChild(page) + 1; i < column.getChildCount(); i++) {
            if (column.getChildAt(i).getVisibility() != View.GONE) return;
        }
        int padding = column.getPaddingBottom();
        if (padding > 0 && padding <= dockHeight) {
            paddedColumn = column;
            originalBottomPadding = padding;
            column.setPaddingRelative(column.getPaddingStart(), column.getPaddingTop(), column.getPaddingEnd(), 0);
        }
        boolean ours = owns(lp);
        int height = column.getHeight() - column.getPaddingBottom() - page.getTop();
        if (height <= 0 || (ours && appliedHeight == height)
                || (!ours && page.getHeight() >= height && !page.isLayoutRequested())) return;
        if (!ours) original = new LinearLayout.LayoutParams(lp);
        applied = new LinearLayout.LayoutParams(lp);
        applied.height = appliedHeight = height;
        applied.weight = 0;
        applied.bottomMargin = 0;
        page.setLayoutParams(applied);
    }

    boolean hasContentAtBottom(ViewGroup page, int bottom) {
        return page.getGlobalVisibleRect(bounds) && bounds.bottom >= bottom
                && covers(page, bounds.centerX(), bottom - 1);
    }

    boolean covers(ViewGroup page, int x, int y) {
        for (int i = 0; i < page.getChildCount(); i++) {
            View child = page.getChildAt(i);
            if (child.isShown() && child.getAlpha() > 0f && child.getWidth() >= page.getWidth() * .9f
                    && child.getGlobalVisibleRect(bounds) && bounds.contains(x, y)) return true;
        }
        return false;
    }

    private boolean owns(ViewGroup.LayoutParams lp) {
        return lp == applied && applied != null && applied.height == appliedHeight
                && applied.weight == 0 && applied.bottomMargin == 0;
    }

    void restore() {
        if (pager != null && owns(pager.getLayoutParams())) pager.setLayoutParams(original);
        pager = null;
        applied = original = null;
        if (paddedColumn != null && paddedColumn.getPaddingBottom() == 0) {
            paddedColumn.setPaddingRelative(paddedColumn.getPaddingStart(), paddedColumn.getPaddingTop(),
                    paddedColumn.getPaddingEnd(), originalBottomPadding);
        }
        paddedColumn = null;
        if (!windowChanged) return;
        windowChanged = false;
        View decor = window.getDecorView();
        if (window.getNavigationBarColor() == Color.TRANSPARENT) window.setNavigationBarColor(navColor);
        if (!window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(navContrast);
        int flags = decor.getSystemUiVisibility();
        if (!underNav && (flags & UNDER_NAV) != 0) decor.setSystemUiVisibility(flags & ~UNDER_NAV);
    }
}
