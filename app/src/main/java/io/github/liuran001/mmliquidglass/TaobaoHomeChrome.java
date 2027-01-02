package io.github.liuran001.mmliquidglass;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TabHost;
import android.widget.TabWidget;
import android.widget.TextView;
import android.widget.ViewAnimator;

import java.lang.reflect.Method;

/** Keeps Taobao's native video promotion and homepage bottom pop clear of the glass. */
final class TaobaoHomeChrome {
    private static final int VIDEO_INDEX = 1; // Native TabHost index; reordering does not change it.
    private static final String PROMOTION_IMAGE = "com.taobao.uikit.extend.feature.view.TUrlImageView";
    private static final String SUB_POP = "com.taobao.homepage.pop.view.container.sub.SubHierarchyPopContainer";
    private static final String FLOAT_BANNER = "Page_Home@float_banner";

    private final int[] position = new int[2];
    private final float[] center = new float[2];
    private View promotion;
    private boolean promotionHidden;
    private float nativeX, nativeY, appliedX, appliedY;
    private FrameLayout pop;
    private int nativePadding, appliedPadding;
    private boolean ambiguousPromotionLogged;
    private boolean popCheckFailedLogged;
    private boolean ambiguousPopLogged;

    void layout(LiquidGlassHostLayout host, ViewGroup pager, TabHost tabs) {
        FrameLayout next = null;
        if (GlassConfig.enabled && tabs.getCurrentTab() == 0 && pager.isShown()) {
            int homeId = pager.getResources().getIdentifier("homepage_root_layout", "id",
                    pager.getContext().getPackageName());
            View home = homeId != 0 ? pager.findViewById(homeId) : null;
            if (home != null && home.isShown()) {
                FrameLayout[] match = new FrameLayout[1];
                if (findBannerContainer(home, home.getWidth(), home.getHeight() / 2, match)) {
                    next = match[0];
                } else if (!ambiguousPopLogged) {
                    ambiguousPopLogged = true;
                    LiquidGlassModule.log(android.util.Log.WARN, "Taobao bottom pop is ambiguous; leaving native layout");
                }
            }
        }
        if (pop != next) {
            restorePop();
            pop = next;
            if (next != null) nativePadding = appliedPadding = next.getPaddingBottom();
        }
        reserveBannerSpace(host, tabs);
    }

    void sync(LiquidGlassHostLayout host, TabHost tabs) {
        if (!GlassConfig.enabled) {
            restorePromotion();
            reserveBannerSpace(host, tabs);
            return;
        }
        reserveBannerSpace(host, tabs);
        if (!(host.getParent() instanceof FrameLayout parent)) {
            restorePromotion();
            return;
        }
        TabWidget row = tabs.getTabWidget();
        View video = row != null ? row.getChildAt(VIDEO_INDEX) : null;
        if (video == null) {
            restorePromotion();
            return;
        }
        if (row.isLayoutRequested()) return;
        ViewAnimator images = findPromotion(parent);
        View next = images == null ? null : (View) images.getParent();
        if (next != promotion) {
            restorePromotion();
            promotion = next;
            if (next != null) {
                nativeX = appliedX = next.getTranslationX();
                nativeY = appliedY = next.getTranslationY();
            }
        }
        if (promotion == null) return;
        if (promotion.getTranslationX() != appliedX) nativeX = promotion.getTranslationX();
        if (promotion.getTranslationY() != appliedY) nativeY = promotion.getTranslationY();
        View surface = host.tabSurfaceView();
        boolean barVisible = tabs.isShown() && tabs.getAlpha() > 0f;
        boolean hidden = !barVisible || row.getVisibility() != View.VISIBLE
                || video.getVisibility() != View.VISIBLE;
        if (hidden && promotion.getVisibility() == View.VISIBLE) {
            promotion.setVisibility(View.INVISIBLE);
            promotionHidden = true;
        } else if (!hidden && promotionHidden) {
            if (promotion.getVisibility() == View.INVISIBLE) promotion.setVisibility(View.VISIBLE);
            promotionHidden = false;
        }
        View image = images.getCurrentView();
        if (hidden || surface == null || !surface.isLaidOut() || video.getWidth() <= 0
                || image == null || !image.isLaidOut() || image.getWidth() <= 0 || image.getHeight() <= 0) return;

        // Move the original sibling overlay as one unit so its badge/animation stays with the icon.
        if (surface instanceof GlasmioPanel panel) {
            // Glasmio's visual slots can overlap; the tap bounds and native row are not its centres.
            if (!panel.copyArtworkCenterInWindow(video, center)) return;
        } else {
            video.getLocationInWindow(position);
            center[0] = position[0] + video.getWidth() * ViewGeom.cumulativeScale(video) * .5f;
            center[1] = BottomClearance.edge(surface, surface.getHeight() / 2);
        }
        if (!ViewGeom.positionIn(image, parent, position)) return;
        float imageX = position[0] + image.getWidth() * .5f;
        float imageY = position[1] + image.getHeight() * .5f;
        parent.getLocationInWindow(position);
        float scaleY = BottomClearance.scaleY(parent);
        if (scaleY <= 0f) return;
        // Derive the correction from layout bounds so native artwork transforms
        // and translations can still animate over the corrected position.
        appliedX = nativeX + Math.round((center[0] - position[0]) / ViewGeom.cumulativeScale(parent)
                + parent.getScrollX() - imageX);
        appliedY = nativeY + Math.round((center[1] - position[1]) / scaleY + parent.getScrollY() - imageY);
        if (promotion.getTranslationX() != appliedX) promotion.setTranslationX(appliedX);
        if (promotion.getTranslationY() != appliedY) promotion.setTranslationY(appliedY);
    }

    private ViewAnimator findPromotion(FrameLayout parent) {
        ViewAnimator match = null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getClass() != FrameLayout.class || child.getId() != View.NO_ID
                    || (child.getVisibility() != View.VISIBLE && !(child == promotion && promotionHidden))
                    || child.getTop() <= parent.getHeight() / 2 || child.getBottom() != parent.getHeight()) continue;
            FrameLayout overlay = (FrameLayout) child;
            if (overlay.getChildCount() != 2 || !(overlay.getChildAt(0) instanceof ViewAnimator images)
                    || overlay.getChildAt(1).getClass() != FrameLayout.class) continue;
            FrameLayout badge = (FrameLayout) overlay.getChildAt(1);
            View image = images.getCurrentView();
            if (image == null || !PROMOTION_IMAGE.equals(image.getClass().getName())
                    || badge.getChildCount() != 1 || !(badge.getChildAt(0) instanceof ViewAnimator labels)
                    || !(labels.getCurrentView() instanceof TextView)) continue;
            if (match != null) {
                if (!ambiguousPromotionLogged) {
                    ambiguousPromotionLogged = true;
                    LiquidGlassModule.log(android.util.Log.WARN, "Taobao video promotion is ambiguous; leaving native layout");
                }
                return null;
            }
            match = images;
        }
        return match;
    }

    private boolean findBannerContainer(View view, int width, int minHeight, FrameLayout[] match) {
        if (!(view instanceof ViewGroup group) || !view.isShown()
                || view.getWidth() != width || view.getHeight() < minHeight) return true;
        if (view instanceof FrameLayout frame && SUB_POP.equals(view.getClass().getName())) {
            if (!hasBottomBanner(frame)) return true;
            if (match[0] != null) return false;
            match[0] = frame;
            return true;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!findBannerContainer(group.getChildAt(i), width, minHeight, match)) return false;
        }
        return true;
    }

    private boolean hasBottomBanner(FrameLayout frame) {
        int bottomChildren = 0;
        boolean found = false;
        for (int i = 0; i < frame.getChildCount(); i++) {
            View child = frame.getChildAt(i);
            if (child.getVisibility() == View.GONE || !(child.getLayoutParams() instanceof FrameLayout.LayoutParams lp)
                    || (lp.gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.BOTTOM) continue;
            bottomChildren++;
            try {
                Method getData = child.getClass().getMethod("getPopData");
                Object data = getData.invoke(child);
                if (data != null && FLOAT_BANNER.equals(getData.getReturnType().getMethod("getBusinessID").invoke(data))) {
                    found = true;
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                if (!popCheckFailedLogged) {
                    popCheckFailedLogged = true;
                    LiquidGlassModule.logErr("Taobao bottom pop identity unavailable; leaving native layout", failure);
                }
                return false;
            }
        }
        if (found && bottomChildren > 1 && !ambiguousPopLogged) {
            ambiguousPopLogged = true;
            LiquidGlassModule.log(android.util.Log.WARN, "Taobao pop container shares its bottom edge; leaving native layout");
        }
        return found && bottomChildren == 1;
    }

    private void reserveBannerSpace(LiquidGlassHostLayout host, TabHost tabs) {
        if (pop == null) return;
        int reserve = 0;
        int extra = 0;
        View surface = host.tabSurfaceView();
        if (GlassConfig.enabled && tabs.getCurrentTab() == 0 && tabs.isShown() && tabs.getAlpha() > 0f
                && pop.isShown() && surface != null && surface.isLaidOut()
                && host.getParent() instanceof View parent) {
            // Use the resting geometry, not the drag spring or an in-flight translation.
            float parentScale = BottomClearance.scaleY(parent);
            float pivot = host.getHeight() - host.shadowPad();
            float top = BottomClearance.edge(parent, host.getTop())
                    + (pivot + (surface.getTop() - pivot) * GlassConfig.pillScale) * parentScale;
            float localScale = BottomClearance.scaleY(pop);
            if (localScale > 0f) {
                reserve = (int) Math.ceil((BottomClearance.edge(pop, pop.getHeight()) - top) / localScale);
                if (reserve >= pop.getHeight()) {
                    reserve = 0;
                } else {
                    extra = Math.round(GlassConfig.taobaoBannerLiftDp * pop.getResources().getDisplayMetrics().density);
                }
            }
        }
        // FrameLayout honours bottom padding for the host's Gravity.BOTTOM child.
        // Leave the banner's own LayoutParams, translation and animation untouched.
        if (pop.getPaddingBottom() != appliedPadding) nativePadding = pop.getPaddingBottom();
        int base = Math.max(nativePadding, reserve);
        appliedPadding = base + Math.min(extra, Math.max(0, pop.getHeight() - 1 - base));
        setBottomPadding(pop, appliedPadding);
    }

    private static void setBottomPadding(FrameLayout pop, int value) {
        if (pop.getPaddingBottom() == value) return;
        if (pop.isPaddingRelative()) {
            pop.setPaddingRelative(pop.getPaddingStart(), pop.getPaddingTop(), pop.getPaddingEnd(), value);
        } else {
            pop.setPadding(pop.getPaddingLeft(), pop.getPaddingTop(), pop.getPaddingRight(), value);
        }
    }

    private void restorePromotion() {
        if (promotion == null) return;
        if (promotion.getTranslationX() == appliedX) promotion.setTranslationX(nativeX);
        if (promotion.getTranslationY() == appliedY) promotion.setTranslationY(nativeY);
        if (promotionHidden && promotion.getVisibility() == View.INVISIBLE) promotion.setVisibility(View.VISIBLE);
        promotion = null;
        promotionHidden = false;
    }

    private void restorePop() {
        if (pop == null) return;
        if (pop.getPaddingBottom() == appliedPadding) setBottomPadding(pop, nativePadding);
        pop = null;
    }

    void clear() {
        restorePromotion();
        restorePop();
    }
}
