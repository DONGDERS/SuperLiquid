package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Locates Kugou's native bottom stack and hands it to the shared glass installer. */
final class KugouHomeBar implements ViewTreeObserver.OnGlobalLayoutListener,
        ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private static final String PREFIX = "com.kugou.android.app.additionalui.";
    private static final String BAR = PREFIX + "playingbar.BottomTabView";
    private static final String ROW = PREFIX + "playingbar.BottomMainTabLayout";
    private static final String BOTTOM_BACKGROUND = PREFIX + "playingbar.BottomBackgroundView";
    private static final String PLAYER = PREFIX + "playingbar.PlayingBarRootLayout";
    private static final String SECTION = PREFIX + "AdditionalLayout";
    private static final String PAGER = "com.kugou.common.base.MainFragmentViewPage";
    private static final WeakHashMap<View, Boolean> WATCHED = new WeakHashMap<>();
    private static Method currentType;

    private final View root;
    private ViewTreeObserver observer;
    private View hiddenBackground;
    private View player;
    private ViewGroup playerPage;
    private GlassBackdropSurface playerGlass;
    private Drawable nativePlayerBackground;
    private boolean playerGlassExtreme;
    private boolean playerGlassFailed;
    private long playerGlassDeadline;
    private LinearLayout.LayoutParams liftedParams;
    private int nativeMargin;
    private int appliedMargin;

    private KugouHomeBar(View root) {
        this.root = root;
    }

    static void onHomeResume(Activity activity) {
        if (!GlassConfig.enabled) return;
        View root = activity.findViewById(android.R.id.content);
        if (root == null || WATCHED.put(root, true) != null) return;
        KugouHomeBar bridge = new KugouHomeBar(root);
        root.addOnAttachStateChangeListener(bridge);
        if (root.isAttachedToWindow()) bridge.onViewAttachedToWindow(root);
    }

    @Override public void onViewAttachedToWindow(View view) {
        observer = view.getViewTreeObserver();
        observer.addOnGlobalLayoutListener(this);
        observer.addOnPreDrawListener(this);
        view.post(this::onGlobalLayout);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        if (observer != null && observer.isAlive()) {
            observer.removeOnGlobalLayoutListener(this);
            observer.removeOnPreDrawListener(this);
        }
        observer = null;
        restoreBottomBackground();
        restorePlayer();
        bindPlayer(null, null);
        player = null;
    }

    @Override public void onGlobalLayout() {
        if (observer == null) return;
        try {
            update();
        } catch (RuntimeException e) {
            onViewDetachedFromWindow(root);
            LiquidGlassModule.logErr("kugou bottom bar", e);
        }
    }

    private void update() {
        if (!GlassConfig.enabled) {
            restoreBottomBackground();
            restorePlayer();
            bindPlayer(null, null);
            return;
        }
        View section = findShown(root, SECTION);
        View bar = findShown(section, BAR);
        if (!(bar instanceof ViewGroup) || bar.getWidth() <= 0 || bar.getHeight() <= 0) {
            restoreBottomBackground();
            restorePlayer();
            bindPlayer(null, null);
            return;
        }
        ViewGroup row = tabRow((ViewGroup) bar);
        if (!(row instanceof LinearLayout) || row.getHeight() <= 0
                || ((LinearLayout) row).getOrientation() != LinearLayout.HORIZONTAL
                || TabBarBridge.tabCount(row) < 2) {
            restoreBottomBackground();
            restorePlayer();
            bindPlayer(null, null);
            return;
        }
        View pager = findShown(root, PAGER);
        if (bar.getParent() instanceof LinearLayout
                && ((LinearLayout) bar.getParent()).getOrientation() == LinearLayout.VERTICAL) {
            if (pager instanceof ViewGroup && pager.getWidth() > 0 && pager.getHeight() > 0) {
                LiquidGlassInstaller.install((ViewGroup) bar, (ViewGroup) pager);
            }
        }
        if (!(bar.getParent() instanceof LiquidGlassHostLayout)) {
            restoreBottomBackground();
            restorePlayer();
            bindPlayer(null, null);
            return;
        }
        hideBottomBackground((ViewGroup) section);
        View nextPlayer = findShown(section, PLAYER);
        bindPlayer(nextPlayer, pager instanceof ViewGroup page ? page : null);
        float density = root.getResources().getDisplayMetrics().density;
        updatePlayer((View) bar.getParent(), Math.round(GlassConfig.kugouPlayerLiftDp * density));
    }

    private void bindPlayer(View nextPlayer, ViewGroup nextPage) {
        if (player == nextPlayer && playerPage == nextPage) return;
        restorePlayer();
        closePlayerGlass();
        player = nextPlayer;
        playerPage = nextPage;
        playerGlassFailed = false;
    }

    @Override public boolean onPreDraw() {
        try {
            updatePlayerGlass();
        } catch (RuntimeException error) {
            closePlayerGlass();
            playerGlassFailed = true;
            LiquidGlassModule.logErr("Kugou mini-player glass", error);
        }
        return true;
    }

    private void updatePlayerGlass() {
        if (!GlassConfig.enabled || !(player instanceof RelativeLayout frame) || !frame.isShown()
                || playerPage == null || !playerPage.isShown() || frame.getWidth() <= 0 || frame.getHeight() <= 0) {
            closePlayerGlass();
            return;
        }
        for (View ancestor = frame; ancestor != null;
                ancestor = ancestor.getParent() instanceof View parent ? parent : null) {
            if (ancestor == playerPage) {
                closePlayerGlass();
                return;
            }
        }
        boolean extreme = GlassConfig.extremePerformance;
        if (playerGlassExtreme != extreme) {
            closePlayerGlass();
            playerGlassExtreme = extreme;
            playerGlassFailed = false;
        }
        if (playerGlassFailed) return;
        boolean night = (frame.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (playerGlass == null) {
            playerGlass = new GlassBackdropSurface(frame, playerPage, extreme, night);
            frame.addView(playerGlass, 0, new RelativeLayout.LayoutParams(1, 1));
            playerGlassDeadline = SystemClock.uptimeMillis() + 1800;
        }
        playerGlass.place(0, 0, frame.getWidth(), frame.getHeight(), night);
        if (playerGlass.failed() || !playerGlass.drawn() && SystemClock.uptimeMillis() > playerGlassDeadline) {
            closePlayerGlass();
            playerGlassFailed = true;
        } else if (playerGlass.drawn()) {
            Drawable current = frame.getBackground();
            if (current != null) {
                nativePlayerBackground = current;
                setPlayerBackground(frame, null);
            }
        } else {
            root.postInvalidateOnAnimation();
        }
    }

    private void closePlayerGlass() {
        if (playerGlass != null) playerGlass.close();
        playerGlass = null;
        if (nativePlayerBackground != null && player != null && player.getBackground() == null) {
            setPlayerBackground(player, nativePlayerBackground);
        }
        nativePlayerBackground = null;
    }

    private static void setPlayerBackground(View view, Drawable background) {
        int start = view.getPaddingStart();
        int top = view.getPaddingTop();
        int end = view.getPaddingEnd();
        int bottom = view.getPaddingBottom();
        view.setBackground(background);
        if (view.getPaddingStart() != start || view.getPaddingTop() != top
                || view.getPaddingEnd() != end || view.getPaddingBottom() != bottom) {
            view.setPaddingRelative(start, top, end, bottom);
        }
    }

    private void hideBottomBackground(ViewGroup section) {
        View background = null;
        for (int i = 0; i < section.getChildCount(); i++) {
            View child = section.getChildAt(i);
            if (BOTTOM_BACKGROUND.equals(child.getClass().getName())) {
                background = child;
                break;
            }
        }
        if (background != hiddenBackground) restoreBottomBackground();
        if (background != null && background.getVisibility() == View.VISIBLE) {
            // This layer contains both the fade and the opaque fill. Keep its
            // layout slot while removing its drawing and touch targets.
            background.setVisibility(View.INVISIBLE);
            if (background.getVisibility() == View.INVISIBLE) hiddenBackground = background;
        }
    }

    private void restoreBottomBackground() {
        View background = hiddenBackground;
        hiddenBackground = null;
        if (background != null && background.getVisibility() == View.INVISIBLE) {
            background.setVisibility(View.VISIBLE);
        }
    }

    static ViewGroup tabRow(ViewGroup bar) {
        View row = findShown(bar, ROW);
        return row instanceof ViewGroup && row.getParent() == bar ? (ViewGroup) row : null;
    }

    static int selectedSlot(ViewGroup row) {
        if (!(row.getParent() instanceof View)) return -1;
        View bar = (View) row.getParent();
        try {
            if (currentType == null || !currentType.getDeclaringClass().isInstance(bar)) {
                currentType = bar.getClass().getMethod("getCurrentType");
            }
            Object type = currentType.invoke(bar);
            if (type == null) return -1;
            for (int i = 0, n = TabBarBridge.tabCount(row); i < n; i++) {
                View tab = TabBarBridge.tabAt(row, i);
                if (tab != null && tab.getVisibility() == View.VISIBLE && type.equals(tab.getTag())) {
                    return i;
                }
            }
        } catch (ReflectiveOperationException ignored) { }
        return -1;
    }

    private void updatePlayer(View host, int lift) {
        if (lift <= 0 || player == null || !(player.getParent() instanceof LinearLayout)
                || !(player.getLayoutParams() instanceof LinearLayout.LayoutParams)) {
            restorePlayer();
            return;
        }
        LinearLayout stack = (LinearLayout) player.getParent();
        if (host.getParent() != stack || stack.getOrientation() != LinearLayout.VERTICAL
                || stack.indexOfChild(player) >= stack.indexOfChild(host)) {
            restorePlayer();
            return;
        }
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) player.getLayoutParams();
        if (lp != liftedParams || lp.bottomMargin != appliedMargin) nativeMargin = lp.bottomMargin;
        liftedParams = lp;
        appliedMargin = nativeMargin + lift;
        if (lp.bottomMargin != appliedMargin) {
            lp.bottomMargin = appliedMargin;
            player.setLayoutParams(lp);
        }
    }

    private void restorePlayer() {
        if (player != null && liftedParams != null && player.getLayoutParams() == liftedParams
                && liftedParams.bottomMargin == appliedMargin && appliedMargin != nativeMargin) {
            liftedParams.bottomMargin = nativeMargin;
            player.setLayoutParams(liftedParams);
        }
        liftedParams = null;
    }

    private static View findShown(View view, String className) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (className.equals(view.getClass().getName())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findShown(group.getChildAt(i), className);
                if (match != null) return match;
            }
        }
        return null;
    }
}
