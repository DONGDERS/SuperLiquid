package io.github.liuran001.mmliquidglass;

import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Snapshot and order native cells without moving them. */
final class XhsNativeTabs {
    private final String key;
    private final ViewGroup row;
    private final View publish;
    private final List<View> views = new ArrayList<>();
    private final List<Integer> indices = new ArrayList<>();
    private RuntimeTabCatalog.Catalog catalog;
    private long nextReport;

    XhsNativeTabs(String key, ViewGroup row, View publish) {
        this.key = key;
        this.row = row;
        this.publish = publish;
        for (int i = 0; i < row.getChildCount(); i++) {
            View view = row.getChildAt(i);
            if (view == publish || view.getVisibility() != View.VISIBLE || !view.isClickable()) continue;
            views.add(view);
            indices.add(i);
        }
    }

    boolean isCurrent() {
        if (publish.getParent() != row) return false;
        for (int i = 0; i < views.size(); i++) {
            if (row.getChildAt(indices.get(i)) != views.get(i)) return false;
        }
        return true;
    }
    List<View> displayCells() {
        long now = android.os.SystemClock.uptimeMillis();
        if (views.size() >= 2 && now >= nextReport) {
            nextReport = now + 3000;
            catalog = RuntimeTabCatalog.reportCells(row.getContext(), key, views, indices);
        }
        List<View> visible = new ArrayList<>();
        if (catalog != null && catalog.keys.size() == views.size() && GlassConfig.matchesTabCatalog(catalog.keys)) {
            for (String cellKey : TabCatalogRules.candidateOrder(catalog.keys, Arrays.asList(GlassConfig.tabOrder))) {
                int index = catalog.keys.indexOf(cellKey);
                if (index >= 0 && (RuntimeTabCatalog.isLockedKey(key, cellKey)
                        || !Arrays.asList(GlassConfig.tabHidden).contains(cellKey))) visible.add(views.get(index));
            }
        } else visible.addAll(views);
        visible.removeIf(v -> v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0);
        return visible;
    }

    View pageCell(int index) { return index >= 0 && index < views.size() ? views.get(index) : null; }

}
