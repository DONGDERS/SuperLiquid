package io.github.liuran001.mmliquidglass;

/**
 * Everything that differs between the apps this module can dress up.
 *
 * <p>The installer, the glass renderer and the droplet are entirely
 * app-agnostic — they work off view geometry. What is not portable is finding
 * the bar in the first place: both WeChat and QQ run their resource ids through
 * AndResGuard, so an id lookup by name is worthless in either, and the only
 * stable handles are the UI class names. Those are collected here so adding a
 * third app is a matter of one more entry rather than a sweep through the code.
 *
 * <p>Structurally the two are near twins, which is why one installer covers
 * both: a full-bleed content view with the tab bar floating over it inside a
 * FrameLayout, an opaque drawable behind the bar, and one method the app calls
 * on every page switch.
 */
final class HostApp {

    /**
     * WeChat, verified against 8.0.72 (3085) and 8.0.77 (3160).
     *
     * <p>Nothing here moved between the two: same launcher activity, same bar
     * class, and {@code setTo(int)} / {@code getCurIdx()} still declared on it.
     * The bar is still built in code — a horizontal LinearLayout of columns, each
     * tagged with its index — so the row lookup and the droplet's index mapping
     * hold as well.
     */
    static final HostApp WECHAT = new HostApp(
            "com.tencent.mm",
            "com.tencent.mm.ui.LauncherUI",
            new String[]{"com.tencent.mm.ui.LauncherUIBottomTabView"},
            new String[]{"setTo"},
            "getCurIdx",
            new String[0],
            new String[]{"TabIconView"},
            false,
            "com.tencent.mm.ui.");

    /**
     * QQ 9.2.85 (13860).
     *
     * <p>Two bars ship in the same build and a server switch
     * ({@code tab_layout_9065_116522266}, default off) picks between them:
     * {@code QQTabWidget} — a plain {@code android.widget.TabWidget} inside
     * {@code QQTabHost} — for everyone today, and {@code QQTabLayout} (a
     * material {@code TabLayout}) behind the flag. Both sit as a bottom-gravity
     * child of the same {@code DragFrameLayout}, over a full-screen content
     * view, and both take {@code setCurrentTab(int)} on every switch.
     *
     * <p>Rechecked against 9.3.55, 9.3.60 and 9.3.70: same classes, same
     * switch. The flag only applies to phones — {@code AppSetting.s()} keeps
     * tablets and unfolded foldables on {@code QQTabWidget} whatever the server
     * says. The Google Play build 8.2.11 ships {@code QQTabWidget} alone, and
     * without its own {@code setCurrentTab} (see
     * {@code TabBarBridge.switchMethod}).
     *
     * <p>{@code QQBlurViewWrapper} is QQ's own 54dp frosted strip behind the
     * bar. Left visible it would sit between the glass and the page it is
     * supposed to refract, so it is hidden on install.
     *
     * <p>{@code getCurrentTab()} only answers on one of the two. QQ's copy of
     * the material {@code TabLayout} has been patched to carry it, so
     * {@code QQTabLayout} inherits one; {@code QQTabWidget} declares no getter
     * and {@code android.widget.TabWidget} has none either. It is named here
     * for the bar that does answer — the other falls through to reading the
     * selection off the tabs, which is where it lives anyway.
     */
    static final HostApp QQ = new HostApp(
            "com.tencent.mobileqq",
            "com.tencent.mobileqq.activity.SplashActivity",
            new String[]{
                    "com.tencent.mobileqq.widget.QQTabWidget",
                    "com.tencent.mobileqq.widget.QQTabLayout",
            },
            new String[]{"setCurrentTab"},
            "getCurrentTab",
            new String[]{"com.tencent.qui.quiblurview.QQBlurViewWrapper"},
            new String[]{"TabDragAnimationView"},
            true,
            "com.tencent.mobileqq.");

    /**
     * Bilibili 9.13.0 (9130500).
     *
     * <p>Two homes ship in one build, server-switched: the legacy View bar
     * {@code com.bilibili.lib.homepage.widget.TabHost} (a TintFrameLayout with
     * SVGA icon views, {@code setCurrentItem}/{@code getCurrentItem} — the
     * interface the module expects verbatim) and a Compose bar
     * ({@code BottomTabComponent} in a WindowAwareComposeView behind
     * HomeTabServiceImplV2). The View bar goes through the ordinary locate
     * path; the Compose variant is {@link BiliHomeBar}'s business and is
     * deliberately absent from the class list — reparenting a live Compose
     * bar into the pill would be broken.
     */
    static final HostApp BILIBILI = new HostApp(
            "tv.danmaku.bili",
            "tv.danmaku.bili.MainActivityV2",
            // The real TabHost must NOT go through locate/install: bilibili's
            // home root is a CoordinatorLayout and the bar's own look would
            // survive inside the pill. BiliHomeBar hides the bar in place and
            // drives it, feeding its own drawn pill through the installer.
            new String[0],
            new String[0],
            "",
            new String[0],
            // Our own pill's icons are plain ImageViews; without this suffix
            // the droplet does not know they are icons and its accent
            // wash/repaint pass treats them like chrome.
            new String[]{"ImageView"},
            false,
            "tv.danmaku.bili.");

    /**
     * Heybox (小黑盒) 1.3.396 (1135).
     *
     * <p>View-system bar: a RadioGroup (id {@code rg_main}) of five
     * RadioButtons — the middle one is xml-GONE and the publish button is a
     * separate CardView ({@code vg_mid_tab}) shown at runtime over that slot.
     * Tab labels/icons are rewritten at runtime from server config
     * (NavBarCfgObj), so the static layout texts ("发现/游戏库/推荐/社区/我")
     * are NOT what the user sees (runtime reality: 首页/热点/游戏库/我) —
     * everything is captured from the live RadioButtons instead.
     * HeyboxHomeBar does the whole job (self-drawn triad); this entry only
     * needs the process gate and the resume dispatch.
     */
    static final HostApp HEYBOX = new HostApp(
            "com.max.xiaoheihe",
            "com.max.xiaoheihe.MainActivity",
            new String[0],          // self-drawn path: bar found by id, not class
            new String[0],          // switches driven via performClick on real tabs
            "",                     // current index read off RadioGroup's checked id
            new String[0],          // chrome hidden by HeyboxHomeBar directly
            new String[]{"ImageView"},   // self-drawn row icons
            false,
            "com.max.xiaoheihe.");

    static final HostApp KUGOU = new HostApp(
            "com.kugou.android", "com.kugou.android.app.MediaActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.kugou.android.");

    static final HostApp QQMUSIC = new HostApp(
            "com.tencent.qqmusic", "com.tencent.qqmusic.activity.AppStarterActivity",
            new String[0], new String[0], "", new String[0], new String[0], false, "com.tencent.qqmusic.");
    static final HostApp NETEASE = new HostApp(
            "com.netease.cloudmusic", "com.netease.cloudmusic.activity.MainActivity",
            new String[0], new String[0], "", new String[0], new String[0], false, "com.netease.cloudmusic.");
    static final HostApp PINDUODUO = new HostApp(
            "com.xunmeng.pinduoduo", "com.xunmeng.pinduoduo.ui.activity.HomeActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.xunmeng.pinduoduo.");
    static final HostApp TAOBAO = new HostApp(
            "com.taobao.taobao",
            "com.taobao.tao.TBMainActivity",
            new String[]{"com.taobao.tao.navigation.TBFragmentTabHost"},
            new String[]{"setCurrentTab"},
            "getCurrentTab",
            new String[0],
            new String[]{"TUrlImageView", "HImageView"},
            true,
            "com.taobao.");
    static final HostApp ALIPAY = new HostApp(
            "com.eg.android.AlipayGphone", "com.eg.android.AlipayGphone.AlipayLogin",
            new String[0], new String[0], "", new String[0], new String[0], true, "com.alipay.");
    static final HostApp RAILWAY = new HostApp(
            "com.MobileTicket", "com.MobileTicket.ui.activity.MainActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.MobileTicket.");
    static final HostApp XHS = new HostApp(
            "com.xingin.xhs", "com.xingin.xhs.index.v2.IndexActivityV2",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.xingin.");
    static final HostApp IDLEFISH = new HostApp(
            "com.taobao.idlefish", "com.taobao.idlefish.maincontainer.activity.MainActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.taobao.idlefish.");
    static final HostApp STEAM = new HostApp(
            "com.valvesoftware.android.steam.community", "com.valvesoftware.android.steam.community.MainActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.valvesoftware.");
    static final HostApp TWITTER = new HostApp(
            "com.twitter.android", "com.x.android.main.MainActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.x.");
    static final HostApp YOUTUBE = new HostApp(
            "com.google.android.youtube", "com.google.android.youtube.app.honeycomb.Shell$HomeActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.google.android.youtube.");
    static final HostApp SPOTIFY = new HostApp(
            "com.spotify.music", "com.spotify.music.SpotifyMainActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.spotify.");
    static final HostApp DOUYIN = new HostApp(
            "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.main.MainActivity",
            new String[0], new String[0], "", new String[0], new String[0],
            false, "com.ss.android.ugc.aweme.");
    private static final HostApp[] ALL = {WECHAT, QQ, BILIBILI, HEYBOX, KUGOU, QQMUSIC, NETEASE, PINDUODUO, TAOBAO, ALIPAY, RAILWAY, XHS, IDLEFISH, STEAM, TWITTER, YOUTUBE, SPOTIFY, DOUYIN};

    static {
        XHS.accentOverride = XhsHomeBar.THEME_ACCENT;
        IDLEFISH.accentOverride = IdlefishDock.THEME_ACCENT;
        IDLEFISH.allowShapeFallback = false;
        KUGOU.allowShapeFallback = false;
        QQMUSIC.allowShapeFallback = false;
        NETEASE.allowShapeFallback = false;
        PINDUODUO.allowShapeFallback = false;
        RAILWAY.allowShapeFallback = false;
        STEAM.allowShapeFallback = false;
        YOUTUBE.allowShapeFallback = false;
        SPOTIFY.allowShapeFallback = false;
        DOUYIN.allowShapeFallback = false;
        SPOTIFY.accentOverride = 0xFFFFFFFF;
        TAOBAO.allowShapeFallback = false;
        // Bilibili is full of tab-shaped rows (feed tabs, channel strips), so
        // the shape fallback would latch onto the wrong one. Its bar is found
        // by class name instead.
        BILIBILI.allowShapeFallback = false;
        BILIBILI.selfRow = true;
        BILIBILI.widthScale = 0.7f;
        // Heybox drives its whole bar through HeyboxHomeBar (self-drawn
        // triad); nothing here should ever see the shape fallback. The bar
        // is found by id ("rg_main") — its resources keep semantic names.
        HEYBOX.allowShapeFallback = false;
        HEYBOX.selfRow = true;
        // bili's pill geometry assumes the 0.7 shrink; heybox rides the same
        // installer path, so it inherits the same proportion.
        HEYBOX.widthScale = 0.7f;
    }

    /** Package name, which is also the name of the process the home screen lives in. */
    final String pkg;
    /**
     * Brand colour the droplet dyes swept tabs with, published live by the
     * self-drawn bridges (HeyboxHomeBar captures it off the native bar).
     * 0 = generic heuristic (reads the selected label, rejects neutrals,
     * falls back to WeChat green — wrong for hosts whose selected colour is
     * neutral, e.g. heybox).
     */
    volatile int accentOverride;
    /** Activity hosting the tab bar; the only one worth reacting to. */
    final String launcherActivity;
    /** Tab bar view classes, most likely first. */
    final String[] tabViewClasses;
    /** Methods called on the bar for every page switch, hooked as install triggers. */
    final String[] tabSwitchMethods;
    /**
     * Zero-arg method on the bar returning the selected index, if it has one.
     * A bar that does not is read through its tabs' selected state instead, so
     * this is an optimisation rather than a requirement.
     */
    final String currentIndexMethod;
    /** Sibling views to hide, so nothing is left between the glass and the page. */
    final String[] hiddenSiblings;
    /**
     * Class-name suffixes of the tab icon views.
     *
     * <p>Matched by suffix because neither app's icon class survives
     * obfuscation with its package intact. The droplet needs to know them:
     * the icon takes the accent tint along with the label, while everything
     * else in a tab (unread bubbles, red dots) keeps the colour it painted
     * itself. WeChat's icon is a custom view whose name ends in TabIconView;
     * QQ's is TabDragAnimationView, which is a bare {@code View} subclass and
     * would otherwise be mistaken for a badge.
     */
    final String[] iconClassSuffixes;
    /**
     * Whether the tab labels' own colour beats the activity uiMode when
     * deciding light or dark.
     *
     * <p>WeChat resolves day/night through standard {@code values-night}
     * qualifiers, so its uiMode is authoritative and the label probe is only
     * logged as a cross-check. QQ ships a skin engine with a night mode of its
     * own that the uiMode does not track — a user can run QQ dark on a light
     * system — so there the labels are what the glass has to match.
     */
    final boolean preferTextColorProbe;
    /** Package prefix used to summarise the view tree when the bar is not found. */
    final String uiPrefix;

    /**
     * Whether {@code findTabRowByShape} may run when the class list misses.
     * True for WeChat and QQ; off for bilibili, where tab-shaped rows grow
     * everywhere and a shape match would reparent the wrong thing.
     */
    boolean allowShapeFallback = true;

    /**
     * Column-width multiplier applied to the hug pass. bilibili's pill runs
     * at 0.7 of the computed column width; everyone else keeps 1.
     */
    float widthScale = 1f;

    /**
     * The bar itself is the row: its children ARE the tabs (bilibili's
     * TabHost holds five cells directly, no LinearLayout wrapper). Set for
     * bilibili; findTabRow then returns the bar itself.
     */
    boolean selfRow = false;

    private HostApp(String pkg, String launcherActivity, String[] tabViewClasses,
                    String[] tabSwitchMethods, String currentIndexMethod,
                    String[] hiddenSiblings, String[] iconClassSuffixes,
                    boolean preferTextColorProbe, String uiPrefix) {
        this.pkg = pkg;
        this.launcherActivity = launcherActivity;
        this.tabViewClasses = tabViewClasses;
        this.tabSwitchMethods = tabSwitchMethods;
        this.currentIndexMethod = currentIndexMethod;
        this.hiddenSiblings = hiddenSiblings;
        this.iconClassSuffixes = iconClassSuffixes;
        this.preferTextColorProbe = preferTextColorProbe;
        this.uiPrefix = uiPrefix;
    }

    /**
     * The app this process belongs to, or null for one we do not dress up.
     *
     * <p>Matched on the exact process name rather than the package: both apps
     * are heavily multi-process ({@code :push}, {@code :tools}, {@code :MSF},
     * {@code :appbrandX}), and the home screen only ever lives in the main
     * process, which is named after the package.
     */
    static HostApp forProcess(String processName) {
        for (HostApp app : ALL) {
            if (app.pkg.equals(processName)) {
                return app;
            }
        }
        return null;
    }

    /** The app owning {@code packageName}, or null. */
    static HostApp forPackage(String packageName) {
        for (HostApp app : ALL) {
            if (app.pkg.equals(packageName)) {
                return app;
            }
        }
        return null;
    }

    boolean isTabViewClass(String className) {
        for (String c : tabViewClasses) {
            if (c.equals(className)) {
                return true;
            }
        }
        return false;
    }

    boolean isHiddenSibling(String className) {
        for (String c : hiddenSiblings) {
            if (c.equals(className)) {
                return true;
            }
        }
        return false;
    }

    boolean isTabIconClass(String className) {
        for (String suffix : iconClassSuffixes) {
            if (className.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return pkg;
    }
}
