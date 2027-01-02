package io.github.liuran001.mmliquidglass;

import android.app.Activity;
import android.app.Instrumentation;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;

public class LiquidGlassModule extends XposedModule {

    static final String TAG = "LiquidGlass";

    /** The app this process belongs to; null until onModuleLoaded resolves it. */
    private static volatile HostApp sApp;

    private static volatile int sResumeHits;
    private static volatile int sResumeSeen;
    private static volatile LiquidGlassModule sSelf;

    static android.content.res.Resources moduleResources(android.content.Context host)
            throws android.content.pm.PackageManager.NameNotFoundException {
        if (BuildConfig.APPLICATION_ID.equals(host.getPackageName())) return host.getResources();
        LiquidGlassModule self = sSelf;
        if (self == null) throw new IllegalStateException("SuperLiquid module is not attached");
        // Already resolved by libxposed; this overload does not query by package name.
        return host.getPackageManager().getResourcesForApplication(self.getModuleApplicationInfo());
    }

    public LiquidGlassModule() {
        super();
        sSelf = this;
    }

    static HostApp app() {
        return sApp;
    }

    /** Hooks an executable, running fn AFTER the original and ignoring its result. */
    static void hookAfter(java.lang.reflect.Executable ex, AfterCallback fn) {
        LiquidGlassModule self = sSelf;
        if (self == null) {
            throw new IllegalStateException("module instance not attached yet");
        }
        self.hook(ex)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        fn.after(chain);
                    } catch (Throwable t) {
                        logErr("after-hook failed", t);
                    }
                    return result;
                });
    }

    /**
     * Hooks an executable, handing the callback the whole call chain so it can
     * rewrite arguments, substitute a result, or drop the call outright.
     *
     * <p>PROTECTIVE like {@link #hookAfter}: a throw out of the callback must
     * never surface in the host's own frame. The chain here wraps app calls
     * that legitimately throw — ViewPager2 rejects setCurrentItem mid
     * fake-drag — and reflection would repackage that as an
     * InvocationTargetException the app has no catch for.
     */
    static void hookIntercept(java.lang.reflect.Executable ex, InterceptCallback fn) {
        LiquidGlassModule self = sSelf;
        if (self == null) {
            throw new IllegalStateException("module instance not attached yet");
        }
        self.hook(ex)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(fn::intercept);
    }

    interface InterceptCallback {
        Object intercept(XposedInterface.Chain chain) throws Throwable;
    }

    interface AfterCallback {
        void after(XposedInterface.Chain chain) throws Throwable;
    }

    public static final String BUILD = "0.4.8-r20";

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        String proc = param.getProcessName();
        log(android.util.Log.INFO, "onModuleLoaded BUILD=" + BUILD + " process=" + proc
                + " api=" + getApiVersion()
                + " framework=" + getFrameworkName() + " " + getFrameworkVersion());
        // Both targets are heavily multi-process (:push, :tools, :MSF,
        // :appbrandX, ...). The home screen lives in the main process only,
        // whose name is the package name; everything else detaches.
        HostApp app = HostApp.forProcess(proc);
        if (app == null) {
            log(android.util.Log.INFO, "not a main process we dress up, detach");
            detach();
            return;
        }
        sApp = app;
        try {
            Method callOnPause = Instrumentation.class.getMethod(
                    "callActivityOnPause", Activity.class);
            hookAfter(callOnPause, chain -> {
                if (chain.getArg(0) instanceof Activity activity) {
                    if (app == HostApp.SPOTIFY) SpotifyHomeBar.onPause(activity);
                    if (app == HostApp.DOUYIN) DouyinHomeBar.onPause(activity);
                    if (!GlassConfig.enabled) return;
                    GlassConfig.onPause(activity);
                    if (app == HostApp.TWITTER) TwitterHomeBar.onPause(activity);
                }
            });
        } catch (Throwable t) {
            logErr("install glass preview pause hook failed", t);
        }
        if (app == HostApp.TWITTER || app == HostApp.SPOTIFY || app == HostApp.DOUYIN) {
            try {
                Method callOnDestroy = Instrumentation.class.getMethod(
                        "callActivityOnDestroy", Activity.class);
                hookAfter(callOnDestroy, chain -> {
                    if (chain.getArg(0) instanceof Activity activity) {
                        if (app == HostApp.SPOTIFY) SpotifyHomeBar.onDestroy(activity);
                        if (app == HostApp.DOUYIN) DouyinHomeBar.onDestroy(activity);
                        if (app == HostApp.TWITTER && GlassConfig.enabled) TwitterHomeBar.onDestroy(activity);
                    }
                });
            } catch (Throwable t) {
                logErr("install home activity destroy hook failed", t);
            }
        }
        try {
            Method callOnResume = Instrumentation.class.getMethod(
                    "callActivityOnResume", Activity.class);
            hook(callOnResume)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (!GlassConfig.enabled) {
                            if (app == HostApp.SPOTIFY && chain.getArg(0) instanceof Activity activity) {
                                SpotifyHomeBar.onDestroy(activity);
                            }
                            return result;
                        }
                        try {
                            Object arg0 = chain.getArg(0);
                            if (arg0 instanceof Activity) {
                                Activity activity = (Activity) arg0;
                                String name = arg0.getClass().getName();
                                if (sResumeSeen < 10) {
                                    sResumeSeen++;
                                    log(android.util.Log.WARN,
                                            "resume seen: " + name);
                                }
                                try {
                                    GlassConfig.onResume(activity);
                                } catch (Throwable t) {
                                    logErr("glass preview resume failed", t);
                                }
                                // Both Pinduoduo activities can host the same native tab bar.
                                if (app == HostApp.NETEASE || app.launcherActivity.equals(name)
                                        || (app == HostApp.SPOTIFY && "com.spotify.music.MainActivity".equals(name))
                                        || (app == HostApp.DOUYIN
                                        && "com.ss.android.ugc.aweme.splash.SplashActivity".equals(name))
                                        || (app == HostApp.YOUTUBE
                                        && "com.google.android.apps.youtube.app.watchwhile.MainActivity".equals(name))
                                        || (app == HostApp.PINDUODUO
                                        && "com.xunmeng.pinduoduo.ui.activity.MainFrameActivity"
                                                .equals(name))) {
                                    // All dispatch probes at ERROR: INFO/WARN
                                    // lines after the first class-init call
                                    // vanish on this device (see r1/r2 logs)
                                    // while ERROR passes through reliably.
                                    log(android.util.Log.ERROR, "resume match hit");
                                    LiquidGlassInstaller.refreshConfig();
                                    GlassConfig.load(activity);
                                    log(android.util.Log.ERROR, "resume config loaded");
                                    sResumeHits++;
                                    if (sResumeHits <= 3 || sResumeHits % 20 == 0) {
                                        log(android.util.Log.ERROR,
                                                "home activity onResume #" + sResumeHits);
                                    }
                                    if (app == HostApp.YOUTUBE) {
                                        YoutubeHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.SPOTIFY) {
                                        SpotifyHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.DOUYIN) {
                                        DouyinHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.STEAM) {
                                        SteamHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.TWITTER) {
                                        TwitterHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.XHS || app == HostApp.IDLEFISH) {
                                        XhsHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.NETEASE) {
                                        NeteaseHomeBar.onActivityResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.QQMUSIC) {
                                        QqMusicHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.KUGOU) {
                                        // Resolve the real page and bottom bar in separate branches.
                                        KugouHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.RAILWAY) {
                                        RailwayHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if (app == HostApp.PINDUODUO) {
                                        PinduoduoHomeBar.onHomeResume(activity);
                                        return result;
                                    }
                                    if ((app == HostApp.TAOBAO || app == HostApp.ALIPAY)
                                            && !GlassConfig.enabled) {
                                        return result;
                                    }
                                    LiquidGlassInstaller.scheduleInstall(activity);
                                    log(android.util.Log.ERROR, "resume dispatch step2");
                                    if (app == HostApp.BILIBILI) {
                                        // The service may only be reachable
                                        // through the live view tree (Tinker
                                        // loader); hand the hook the activity.
                                        BiliHomeBar.onHomeResume(activity);
                                    } else if (app == HostApp.HEYBOX) {
                                        // Same shape as bili: the self-drawn
                                        // row finds the native bar in the live
                                        // tree; nothing resolves at package
                                        // load that a resume can't redo.
                                        HeyboxHomeBar.onHomeResume(activity);
                                    }
                                }
                            }
                        } catch (Throwable t) {
                            logErr("resume hook error", t);
                        }
                        return result;
                    });
            log(android.util.Log.INFO, "hooked Instrumentation.callActivityOnResume for "
                    + app + " (" + app.launcherActivity + ")");
        } catch (Throwable t) {
            logErr("install resume hook failed", t);
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        HostApp app = HostApp.forPackage(param.getPackageName());
        // Subprocesses detach in onModuleLoaded; without this gate the package
        // hook fires there too (:ijkservice ran our service hook once), and a
        // second LiquidGlass instance would watch routers it must never touch.
        if (app == null || sApp == null || !param.isFirstPackage()) {
            return;
        }
        sApp = app;
        log(android.util.Log.INFO, "target package loaded: " + app
                + " classLoader=" + param.getDefaultClassLoader());
        GlassConfig.setModule(this, param.getPackageName());
        log(android.util.Log.INFO, "glass dispatch: " + app
                + " enabled=" + GlassConfig.enabled);
        if (!GlassConfig.enabled) {
            log(android.util.Log.INFO,
                    "manager config: disabled for " + app + ", skipping install");
            return;
        }
        // The tab bar bridge needs the app's own classes, so it can only be
        // wired once the app class loader exists.
        if (app == HostApp.TWITTER) {
            TwitterHomeBar.install(param.getDefaultClassLoader(), param.getApplicationInfo());
        } else if (app == HostApp.BILIBILI) {
            // Compose bar: the service bridge does its own hooking and later
            // feeds a self-built row through the ordinary installer entry.
            BiliHomeBar.install(app, param.getDefaultClassLoader());
        } else if (app == HostApp.HEYBOX) {
            // Self-drawn triad; probing starts on the first home resume.
            log(android.util.Log.ERROR, "heybox dispatch reached");
            try {
                HeyboxHomeBar.install(app, param.getDefaultClassLoader());
                log(android.util.Log.ERROR, "heybox install returned");
            } catch (Throwable t) {
                // The framework swallows dispatch throws without a logcat
                // trace (r1/r2: everything after the first class-init call
                // went dark); surface clinit/whatever under our own tag.
                logErr("heybox install threw", t);
            }
        } else if (app != HostApp.KUGOU && app != HostApp.QQMUSIC && app != HostApp.PINDUODUO && app != HostApp.ALIPAY
                && app != HostApp.RAILWAY && app != HostApp.XHS && app != HostApp.IDLEFISH
                && app != HostApp.STEAM && app != HostApp.NETEASE && app != HostApp.YOUTUBE
                && app != HostApp.SPOTIFY && app != HostApp.DOUYIN) {
            TabBarBridge.install(app, param.getDefaultClassLoader());
        }
    }

    static void log(int prio, String msg) {
        android.util.Log.println(prio, TAG, msg);
    }

    static void logErr(String msg, Throwable t) {
        android.util.Log.e(TAG, msg, t);
    }
}
