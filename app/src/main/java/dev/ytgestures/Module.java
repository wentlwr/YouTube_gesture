package dev.ytgestures;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.media.session.MediaSession;
import android.os.Bundle;
import android.view.MotionEvent;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class Module implements IXposedHookLoadPackage {
    private final Set<Activity> started = java.util.Collections.newSetFromMap(new WeakHashMap<Activity, Boolean>());
    private android.os.Handler main;
    private Application application;
    private boolean stopOnExit, background;
    private final WeakHashMap<Activity, RecommendationPanelController> recommendationControllers = new WeakHashMap<>();
    private final WeakHashMap<Activity, GestureController> controllers = new WeakHashMap<>();
    private final Set<Method> hooked = new HashSet<>();
    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam pkg) {
        if (!"com.google.android.youtube".equals(pkg.packageName) || !pkg.packageName.equals(pkg.processName)) return;
        XposedBridge.hookAllConstructors(MediaSession.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!param.hasThrowable()) PlaybackBridge.track((MediaSession)param.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                Application app = (Application)param.thisObject;
                main = new android.os.Handler(app.getMainLooper());
                application = app;
                stopOnExit = SettingsStore.isEnabled(app, SettingsStore.KEY_STOP_ON_EXIT);
                app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                    public void onActivityCreated(Activity activity, Bundle state) { install(activity); }
                    public void onActivityPaused(Activity activity) { clean(activity, false); }
                    public void onActivityDestroyed(Activity activity) { clean(activity, true); }
                    public void onActivityResumed(Activity activity) {
                        RecommendationPanelController controller = recommendationControllers.get(activity);
                        try { if (controller != null) controller.start(); }
                        catch (RuntimeException error) { log(error); }
                    }
                    public void onActivityStarted(Activity activity) {
                        started.add(activity);
                        background = false;
                    }
                    public void onActivityStopped(Activity activity) {
                        started.remove(activity);
                        if (!PlaybackInteractionPolicy.stopInBackground(stopOnExit, activity.isChangingConfigurations())) return;
                        main.postDelayed(() -> {
                            if (started.isEmpty()) {
                                background = true;
                                try { PlaybackBridge.pauseLocal(app); }
                                catch (RuntimeException error) { log(error); }
                            }
                        }, 200);
                    }
                    public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
                });
                installOptionalHooks();
                XposedBridge.log("YTGestures: attached; YouTube " + app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName);
            }
        });
    }
    private void install(Activity activity) {
        controllers.put(activity, new GestureController(activity));
        recommendationControllers.put(activity, new RecommendationPanelController(activity));
        try {
            Method method = XposedHelpers.findMethodBestMatch(activity.getClass(), "dispatchTouchEvent", MotionEvent.class);
            if (!hooked.add(method)) return;
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    GestureController controller = controllers.get((Activity)param.thisObject);
                    if (controller == null) return;
                    try {
                        if (controller.touch((MotionEvent)param.args[0])) param.setResult(true);
                    } catch (RuntimeException error) {
                        log(error);
                        try { controller.finish(false); } catch (RuntimeException cleanup) { log(cleanup); }
                    }
                }
            });
        } catch (RuntimeException error) { log(error); }
    }
    private void clean(Activity activity, boolean destroy) {
        GestureController controller = destroy ? controllers.remove(activity) : controllers.get(activity);
        RecommendationPanelController recommendation = destroy
                ? recommendationControllers.remove(activity) : recommendationControllers.get(activity);
        try {
            if (controller != null) {
                controller.resetTaps();
                if (destroy) controller.destroy(); else controller.finish(false);
            }
        } catch (RuntimeException error) { log(error); }
        try {
            if (recommendation != null) recommendation.stop();
        } catch (RuntimeException error) { log(error); }
    }
    private void installOptionalHooks() {
        try { NativePlaybackHooks.install(application); }
        catch (Throwable error) { log("native playback hook failed: " + error); }
        try {
            installPictureInPictureHooks();
            log("picture-in-picture hooks installed");
        } catch (Throwable error) { log("optional picture-in-picture hook failed: " + error); }
        try {
            XposedHelpers.findAndHookMethod(MediaSession.class, "setPlaybackState",
                    android.media.session.PlaybackState.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            android.media.session.PlaybackState state = (android.media.session.PlaybackState) param.args[0];
                            if (stopOnExit && background && application != null && main != null && state != null
                                    && state.getState() == android.media.session.PlaybackState.STATE_PLAYING) {
                                main.post(() -> {
                                    if (background) try { PlaybackBridge.pauseLocal(application); }
                                    catch (RuntimeException error) { log(error); }
                                });
                            }
                        }
                    });
            log("background playback hook installed");
        } catch (Throwable error) { log("optional background playback hook failed: " + error); }
    }
    private void installPictureInPictureHooks() {
        XC_MethodHook reject = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!stopOnExit) return;
                try { PlaybackBridge.pauseLocal((Activity) param.thisObject); }
                catch (RuntimeException error) { log(error); }
                param.setResult(((Method) param.method).getReturnType() == boolean.class ? false : null);
            }
        };
        XposedBridge.hookAllMethods(Activity.class, "enterPictureInPictureMode", reject);
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            XposedBridge.hookAllMethods(android.app.PictureInPictureParams.Builder.class,
                    "setAutoEnterEnabled", new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            if (stopOnExit) param.args[0] = false;
                        }
                    });
        }
    }
    static void log(Throwable error) { XposedBridge.log("YTGestures: " + error); }
    static void log(String message) { XposedBridge.log("YTGestures: " + message); }
}
