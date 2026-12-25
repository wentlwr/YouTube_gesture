package dev.ytgestures;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.PictureInPictureParams;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.MotionEvent;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

public final class Module extends XposedModule {
    private static final String YOUTUBE = "com.google.android.youtube";
    private static volatile Module active;
    private final Set<Executable> hooked = new HashSet<>();
    private final WeakHashMap<Activity, GestureController> controllers = new WeakHashMap<>();
    private final WeakHashMap<Activity, RecommendationPanelController> panels = new WeakHashMap<>();
    private final WeakHashMap<Activity, Method> dispatchMethods = new WeakHashMap<>();
    private boolean mainProcess, installed;
    private SettingsStore settings = SettingsStore.OFF;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        mainProcess = !param.isSystemServer() && YOUTUBE.equals(param.getProcessName());
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!mainProcess || !param.isFirstPackage() || !YOUTUBE.equals(param.getPackageName())) return;
        active = this;
        try {
            var prefs = getRemotePreferences(SettingsStore.PREFS);
            settings = prefs == null ? SettingsStore.OFF : SettingsStore.remote(prefs.getAll());
        } catch (RuntimeException error) {
            log("Could not read preferences, leaving playback unchanged");
            return;
        }
        if (settings.count() == 0) return;
        try {
            // The application context is ready here. Avoid intercepting every ContextWrapper.
            Method create = Instrumentation.class.getMethod("callApplicationOnCreate", Application.class);
            hookOnce(create, chain -> {
                installApplication((Application) chain.getArg(0));
                return chain.proceed();
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log(error);
            return;
        }
        if (!needsTouch() && !settings.enabled(SettingsStore.KEY_STOP_ON_EXIT)) return;
        for (var constructor : MediaSession.class.getConstructors()) {
            try {
                hookOnce(constructor, chain -> {
                    Object result = chain.proceed();
                    PlaybackBridge.track((MediaSession) chain.getThisObject());
                    return result;
                });
            } catch (RuntimeException | LinkageError error) { log(error); }
        }
        try {
            hookOnce(MediaSession.class.getMethod("release"), chain -> {
                Object result = chain.proceed();
                PlaybackBridge.forget((MediaSession) chain.getThisObject());
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { log(error); }
    }

    private boolean needsTouch() {
        return settings.enabled(SettingsStore.KEY_BRIGHTNESS) || settings.enabled(SettingsStore.KEY_VOLUME)
                || settings.enabled(SettingsStore.KEY_SEEK) || settings.enabled(SettingsStore.KEY_SPEED)
                || settings.enabled(SettingsStore.KEY_DOUBLE_TAP);
    }

    private void installApplication(Application app) {
        if (installed || !YOUTUBE.equals(app.getPackageName())) return;
        installed = true;
        boolean stop = settings.enabled(SettingsStore.KEY_STOP_ON_EXIT);
        PlaybackLifecycle playback = stop ? new PlaybackLifecycle() : null;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {
                if (settings.enabled(SettingsStore.KEY_HIDE_RECOMMENDATIONS))
                    panels.put(activity, new RecommendationPanelController(activity));
                if (needsTouch()) installTouch(activity);
            }
            @Override public void onActivityResumed(Activity activity) {
                RecommendationPanelController panel = panels.get(activity);
                try { if (panel != null) panel.start(); }
                catch (RuntimeException error) { log(error); }
            }
            @Override public void onActivityPaused(Activity activity) { clean(activity, false); }
            @Override public void onActivityDestroyed(Activity activity) { clean(activity, true); }
            @Override public void onActivityStarted(Activity activity) {
                if (playback != null) playback.start(activity);
            }
            @Override public void onActivityStopped(Activity activity) {
                if (playback != null) playback.stop(activity);
            }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
        });
        if (playback != null) installExitHooks(playback);
        if (stop || settings.enabled(SettingsStore.KEY_DOUBLE_TAP))
            NativePlaybackHooks.install(app.getClassLoader(), this, stop, settings.enabled(SettingsStore.KEY_DOUBLE_TAP));
    }

    private void installTouch(Activity activity) {
        try {
            Method method = activity.getClass().getMethod("dispatchTouchEvent", MotionEvent.class);
            hookOnce(method, chain -> {
                Activity target = (Activity) chain.getThisObject();
                // A separately hooked superclass may be reached via super.dispatchTouchEvent.
                if (!method.equals(dispatchMethods.get(target))) return chain.proceed();
                GestureController controller = controllers.get(target);
                if (controller == null) return chain.proceed();
                MotionEvent event = (MotionEvent) chain.getArg(0);
                try {
                    if (controller.touch(event)) return true;
                } catch (RuntimeException error) {
                    log(error);
                    int action = event.getActionMasked();
                    if (controller.abort(action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP))
                        return true;
                }
                return chain.proceed();
            });
            controllers.put(activity, new GestureController(activity, settings));
            dispatchMethods.put(activity, method);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { log(error); }
    }

    private void clean(Activity activity, boolean destroy) {
        if (destroy) dispatchMethods.remove(activity);
        GestureController controller = destroy ? controllers.remove(activity) : controllers.get(activity);
        RecommendationPanelController panel = destroy ? panels.remove(activity) : panels.get(activity);
        try {
            if (controller != null) {
                if (destroy) controller.destroy(); else controller.pause();
            }
        } catch (RuntimeException error) { log(error); }
        try { if (panel != null) panel.stop(); }
        catch (RuntimeException error) { log(error); }
    }

    private void installExitHooks(PlaybackLifecycle playback) {
        try {
            hookOnce(MediaSession.class.getMethod("setPlaybackState", PlaybackState.class), chain -> {
                Object result = chain.proceed();
                PlaybackState state = (PlaybackState) chain.getArg(0);
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) playback.playing();
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { log(error); }
        for (Method method : Activity.class.getDeclaredMethods()) {
            if (!method.getName().equals("enterPictureInPictureMode")) continue;
            try {
                hookOnce(method, chain -> {
                    try { PlaybackBridge.pauseLocal(); }
                    catch (RuntimeException error) { log(error); }
                    return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
                });
            } catch (RuntimeException | LinkageError error) { log(error); }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Method auto = PictureInPictureParams.Builder.class.getMethod("setAutoEnterEnabled", boolean.class);
                hookOnce(auto, chain -> chain.proceed(new Object[]{false}));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { log(error); }
        }
    }

    void hookOnce(Executable executable, XposedInterface.Hooker hooker) {
        if (hooked.contains(executable)) return;
        hook(executable).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(hooker);
        hooked.add(executable);
    }

    static void log(Throwable error) { log(error.getClass().getSimpleName()); }
    static void log(String message) {
        Module current = active;
        if (current != null) current.log(Log.WARN, "YTGestures", message);
    }
}
