package dev.ytgestures;

import android.app.Activity;
import android.app.Application;
import android.view.MotionEvent;
import android.view.View;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Version-pinned entry points verified against official 21.35.442 dex. No delayed UI closing. */
final class NativePlaybackHooks {
    private static final String LAYOUT = "com.google.android.apps.youtube.app.watch.nextgenwatch.ui.NextGenWatchLayout";
    private static final List<WeakReference<Object>> overlays = new ArrayList<>();
    private static final List<WeakReference<View>> layouts = new ArrayList<>();
    private static boolean stopOnExit, doubleTap, dismissing, blockedTransition;

    private NativePlaybackHooks() { }

    static void install(Application app) throws Exception {
        String version = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName;
        if (!"21.35.442".equals(version)) {
            Module.log("native playback hooks skipped: unsupported YouTube " + version);
            return;
        }
        stopOnExit = SettingsStore.isEnabled(app, SettingsStore.KEY_STOP_ON_EXIT);
        doubleTap = SettingsStore.isEnabled(app, SettingsStore.KEY_DOUBLE_TAP);
        ClassLoader loader = app.getClassLoader();
        Class<?> layout = XposedHelpers.findClass(LAYOUT, loader);
        Class<?> overlay = XposedHelpers.findClass("nzs", loader);
        // Resolve all required signatures before registering any hook.
        XposedHelpers.findMethodExact(overlay, "kB", MotionEvent.class, boolean.class);
        XposedHelpers.findMethodExact(layout, "B", int.class);
        XposedHelpers.findMethodExact(layout, "v", int.class);
        Class<?> controller = XposedHelpers.findClass("qzx", loader);
        XposedHelpers.findMethodExact(controller, "k", int.class, boolean.class);
        Class<?> transition = XposedHelpers.findClass("qlr", loader);
        XposedHelpers.findMethodExact(transition, "c", int.class, int.class, int.class, int.class);

        XposedBridge.hookAllConstructors(layout, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!param.hasThrowable()) layouts.add(new WeakReference<>((View) param.thisObject));
            }
        });
        XposedBridge.hookAllConstructors(overlay, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!param.hasThrowable()) overlays.add(new WeakReference<>(param.thisObject));
            }
        });
        XposedHelpers.findAndHookMethod(overlay, "kB", MotionEvent.class, boolean.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                View view = overlayView(param.thisObject);
                if (!doubleTap || view == null || !isFullscreen(view.getRootView())) return;
                if (toggleOverlay(param.thisObject)) {
                    param.setResult(null);
                    Module.log("native double tap replaced with play/pause");
                }
            }
        });
        XposedHelpers.findAndHookMethod(controller, "k", int.class, boolean.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                int requested = (Integer) param.args[0];
                if (!blocks(requested)) return;
                stopPlayback();
                param.args[0] = NativePlaybackPolicy.destination(true, requested);
                param.args[1] = false;
                Module.log("miniplayer request replaced with immediate dismissal");
            }
        });
        XC_MethodHook layoutTransition = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!blocks((Integer) param.args[0])) return;
                stopPlayback();
                XposedHelpers.callMethod(param.thisObject, "A", 0);
                param.setResult(null);
            }
        };
        XposedHelpers.findAndHookMethod(layout, "B", int.class, layoutTransition);
        XposedHelpers.findAndHookMethod(layout, "v", int.class, layoutTransition);
        XposedHelpers.findAndHookMethod(transition, "c", int.class, int.class, int.class, int.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        // c(fromState, gestureType, destinationState, direction): before qlv creation.
                        if (!blocks((Integer) param.args[2])) return;
                        blockedTransition = true;
                        View layoutView = (View) XposedHelpers.getObjectField(param.thisObject, "o");
                        layoutView.post(() -> blockedTransition = false);
                        stopPlayback();
                        Object watchLayout = XposedHelpers.getObjectField(param.thisObject, "o");
                        XposedHelpers.callMethod(watchLayout, "A", 0);
                        param.setResult(2); // Native caller's "no transition" result; no animator installed.
                        Module.log("miniplayer gesture blocked before animation creation");
                    }
                });
        XposedHelpers.findAndHookMethod(layout, "A", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!blocks((Integer) param.args[0])) return;
                Object geometry = XposedHelpers.getObjectField(param.thisObject, "a");
                Object state = XposedHelpers.getObjectField(geometry, "b");
                int current = XposedHelpers.getIntField(state, "b");
                if ((current == 0 || current == 4) && !blockedTransition) return;
                stopPlayback();
                param.args[0] = 0;
            }
        });
        Module.log("native playback hooks installed for 21.35.442");
    }

    private static boolean blocks(int requested) {
        return NativePlaybackPolicy.destination(stopOnExit, requested) != requested;
    }

    static boolean isFullscreen(View root) {
        for (WeakReference<View> ref : new ArrayList<>(layouts)) {
            View layout = ref.get();
            if (layout == null) { layouts.remove(ref); continue; }
            if (layout.getRootView() != root || !layout.isShown()) continue;
            Object geometry = XposedHelpers.getObjectField(layout, "a");
            Object state = XposedHelpers.getObjectField(geometry, "b");
            return NativePlaybackPolicy.isFullscreen(XposedHelpers.getIntField(state, "b"));
        }
        return false;
    }

    static boolean toggle(Activity activity) {
        View root = activity.getWindow().getDecorView();
        for (WeakReference<Object> ref : new ArrayList<>(overlays)) {
            Object overlay = ref.get();
            if (overlay == null) { overlays.remove(ref); continue; }
            View view = overlayView(overlay);
            if (view != null && view.getRootView() == root && view.isAttachedToWindow()
                    && toggleOverlay(overlay)) return true;
        }
        return false;
    }

    private static View overlayView(Object overlay) {
        return (View) XposedHelpers.getObjectField(overlay, "t");
    }

    private static boolean toggleOverlay(Object overlay) {
        Object state = XposedHelpers.getObjectField(XposedHelpers.getObjectField(overlay, "ae"), "a");
        int action = NativePlaybackPolicy.toggleAction(((Enum<?>) state).name());
        Object controls = XposedHelpers.getObjectField(overlay, "ao");
        if (action == 0 || controls == null || !XposedHelpers.getBooleanField(controls, "c")) return false;
        // Same aqla.a()/b() used by the center play/pause button (ntt case 18).
        XposedHelpers.callMethod(controls, action < 0 ? "a" : "b");
        return true;
    }

    private static void stopPlayback() {
        if (dismissing) return;
        dismissing = true;
        try {
            for (WeakReference<Object> ref : new ArrayList<>(overlays)) {
                Object overlay = ref.get();
                if (overlay == null) { overlays.remove(ref); continue; }
                View view = overlayView(overlay);
                if (view == null || !view.isAttachedToWindow()) continue;
                Object controls = XposedHelpers.getObjectField(overlay, "ao");
                if (controls == null) continue;
                Object player = XposedHelpers.getObjectField(controls, "a");
                XposedHelpers.callMethod(player, "c"); // PLAYER_CONTROL_PAUSE
                XposedHelpers.callMethod(player, "b"); // PLAYER_CONTROL_DISMISS
            }
        } finally { dismissing = false; }
    }
}
