package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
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
    private static final String PLAYER_MENU = "com.kugou.android.app.playbar.PlayingBarMenu";
    private static final String PLAYER_BACKGROUND = PREFIX + "playingbar.KG12PlayingBarBackgroundV2";
    private static final int PLAYER_HEIGHT_DP = 45;
    private static final String SECTION = PREFIX + "AdditionalLayout";
    private static final String PAGER = "com.kugou.common.base.MainFragmentViewPage";
    private static final WeakHashMap<View, Boolean> WATCHED = new WeakHashMap<>();
    private static Method currentType;

    private final View root;
    private final int playerUnderlayId;
    private ViewTreeObserver observer;
    private View hiddenBackground;
    private View player;
    private ViewGroup playerPage;
    private GlassBackdropSurface playerGlass;
    private View playerMenu;
    private View hiddenMenuBackground;
    private View hiddenPlayerUnderlay;
    private final Rect playerBounds = new Rect();
    private final Rect placedPlayerBounds = new Rect();
    private boolean playerGlassExtreme;
    private boolean playerGlassFailed;
    private boolean reportedPlayer;
    private long playerGlassDeadline;
    private LiquidGlassHostLayout playerTab;
    private float nativePlayerY;
    private float playerLift;

    private KugouHomeBar(View root) {
        this.root = root;
        playerUnderlayId = root.getResources().getIdentifier("ef51", "id", "com.kugou.android");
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
        playerTab = (LiquidGlassHostLayout) bar.getParent();
    }

    private void bindPlayer(View nextPlayer, ViewGroup nextPage) {
        if (player == nextPlayer && playerPage == nextPage) return;
        restorePlayer();
        closePlayerGlass();
        player = nextPlayer;
        playerPage = nextPage;
        playerMenu = null;
        playerGlassFailed = false;
    }

    @Override public boolean onPreDraw() {
        try {
            updatePlayer();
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
        View menu = directChild(frame, PLAYER_MENU);
        if (playerGlassExtreme != extreme || playerMenu != menu) {
            closePlayerGlass();
            playerGlassExtreme = extreme;
            playerMenu = menu;
            playerGlassFailed = false;
        }
        if (playerGlassFailed) return;
        View menuBackground = directChild(menu, PLAYER_BACKGROUND);
        if (!hasVisibleBounds(menu) || menuBackground == null) {
            closePlayerGlass();
            return;
        }
        View underlay = findPlayerUnderlay(frame, menu);
        int menuLeft = Math.round(menu.getX());
        int menuBottom = Math.round(menu.getY()) + menu.getHeight();
        int height = Math.round(PLAYER_HEIGHT_DP * frame.getResources().getDisplayMetrics().density);
        playerBounds.set(menuLeft, menuBottom - height, menuLeft + menu.getWidth(), menuBottom);
        boolean night = (frame.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (playerGlass == null) {
            playerGlass = new GlassBackdropSurface(frame, playerPage, extreme, night);
            int layoutSize = extreme ? 1 : 0;
            frame.addView(playerGlass, frame.indexOfChild(menu),
                    new RelativeLayout.LayoutParams(layoutSize, layoutSize));
        }
        if (!placedPlayerBounds.equals(playerBounds)) {
            placedPlayerBounds.set(playerBounds);
            playerGlassDeadline = SystemClock.uptimeMillis() + 1800;
        }
        boolean drawn;
        if (extreme) {
            playerGlass.place(playerBounds.left - frame.getPaddingLeft(), playerBounds.top - frame.getPaddingTop(),
                    playerBounds.width(), playerBounds.height(), night);
            drawn = playerGlass.drawn();
        } else {
            // Like Spotify, size the standard surface after layout, in parent coordinates.
            drawn = playerGlass.placeAfterLayout(playerBounds.left, playerBounds.top,
                    playerBounds.width(), playerBounds.height(), night);
        }
        if (hiddenMenuBackground != menuBackground) restoreMenuBackground();
        if (hiddenPlayerUnderlay != underlay) restorePlayerUnderlay();
        if (playerGlass.failed() || (!drawn && playerGlassDeadline != 0
                && SystemClock.uptimeMillis() > playerGlassDeadline)) {
            LiquidGlassModule.log(Log.INFO, "KugouPlayer glass not ready; keeping native background, mode="
                    + (extreme ? "extreme" : "standard"));
            closePlayerGlass();
            playerGlassFailed = true;
        } else if (drawn) {
            playerGlassDeadline = 0;
            if (menuBackground.getVisibility() == View.VISIBLE) {
                menuBackground.setVisibility(View.INVISIBLE);
                hiddenMenuBackground = menuBackground;
            }
            if (underlay != null && underlay.getVisibility() == View.VISIBLE) {
                underlay.setVisibility(View.INVISIBLE);
                hiddenPlayerUnderlay = underlay;
            }
            if (!reportedPlayer) {
                reportedPlayer = true;
                LiquidGlassModule.log(Log.INFO, "KugouPlayer glass drawn bounds=" + playerBounds
                        + " nativeBackgroundHidden=" + (menuBackground.getVisibility() != View.VISIBLE)
                        + " underlayHidden=" + (underlay != null && underlay.getVisibility() != View.VISIBLE));
            }
        } else {
            root.postInvalidateOnAnimation();
        }
    }

    private void closePlayerGlass() {
        if (playerGlass != null) playerGlass.close();
        playerGlass = null;
        placedPlayerBounds.setEmpty();
        playerGlassDeadline = 0;
        reportedPlayer = false;
        restoreMenuBackground();
        restorePlayerUnderlay();
    }

    private View findPlayerUnderlay(RelativeLayout frame, View menu) {
        if (playerUnderlayId == 0) return null;
        for (int index = frame.indexOfChild(menu) - 1; index >= 0; index--) {
            View child = frame.getChildAt(index);
            if (child.getId() == playerUnderlayId && child.getClass() == View.class && !child.isClickable()
                    && child.getTop() == menu.getTop() && child.getBottom() == menu.getBottom()) return child;
        }
        return null;
    }

    private void restoreMenuBackground() {
        if (hiddenMenuBackground != null && hiddenMenuBackground.getVisibility() == View.INVISIBLE) {
            hiddenMenuBackground.setVisibility(View.VISIBLE);
        }
        hiddenMenuBackground = null;
    }

    private void restorePlayerUnderlay() {
        if (hiddenPlayerUnderlay != null && hiddenPlayerUnderlay.getVisibility() == View.INVISIBLE) {
            hiddenPlayerUnderlay.setVisibility(View.VISIBLE);
        }
        hiddenPlayerUnderlay = null;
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

    private void updatePlayer() {
        if (!GlassConfig.enabled || player == null || !player.isShown() || playerTab == null
                || !(player.getParent() instanceof LinearLayout stack) || playerTab.getParent() != stack
                || stack.getOrientation() != LinearLayout.VERTICAL
                || stack.indexOfChild(player) >= stack.indexOfChild(playerTab)
                || root.getRootWindowInsets() != null && root.getRootWindowInsets().isVisible(android.view.WindowInsets.Type.ime())) {
            restorePlayer();
            return;
        }
        float currentY = player.getTranslationY();
        if (currentY != nativePlayerY - playerLift) {
            nativePlayerY = currentY;
            playerLift = 0f;
        }
        float scale = BottomClearance.scaleY(stack);
        float naturalBottom = BottomClearance.edge(player, player.getHeight()) + playerLift * scale;
        float extra = GlassConfig.kugouPlayerLiftDp * root.getResources().getDisplayMetrics().density;
        playerLift = (float) Math.ceil(BottomClearance.lift(naturalBottom, playerTab.tabTopInWindow(), scale, extra));
        float targetY = nativePlayerY - playerLift;
        if (currentY != targetY) player.setTranslationY(targetY);
    }

    private void restorePlayer() {
        if (player != null && player.getTranslationY() == nativePlayerY - playerLift && playerLift != 0f) {
            player.setTranslationY(nativePlayerY);
        }
        playerLift = 0f;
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

    private static boolean hasVisibleBounds(View view) {
        return view != null && view.isShown() && view.getAlpha() > 0 && view.getWidth() > 0 && view.getHeight() > 0;
    }

    private static View directChild(View parent, String className) {
        if (!(parent instanceof ViewGroup group)) return null;
        for (int index = 0; index < group.getChildCount(); index++) {
            View child = group.getChildAt(index);
            if (className.equals(child.getClass().getName())) return child;
        }
        return null;
    }
}
