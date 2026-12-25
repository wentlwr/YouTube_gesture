package dev.ytgestures;

import android.app.Activity;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Optional player integration. Unrecognized signatures leave the original methods alone. */
final class NativePlaybackHooks {
    private static final String LAYOUT =
            "com.google.android.apps.youtube.app.watch.nextgenwatch.ui.NextGenWatchLayout";
    private static final List<WeakReference<Object>> overlays = new ArrayList<>();
    private static final List<WeakReference<View>> layouts = new ArrayList<>();
    private static boolean dismissing;
    private static WeakReference<View> blocked = new WeakReference<>(null);

    private NativePlaybackHooks() { }

    static void install(ClassLoader loader, Module module, boolean stop, boolean taps) {
        Class<?> layout;
        try {
            layout = Class.forName(LAYOUT, false, loader).asSubclass(View.class);
            XposedRef.field(layout, "a");
            for (var constructor : layout.getDeclaredConstructors()) {
                module.hookOnce(constructor, chain -> {
                    Object result = chain.proceed();
                    remember(layouts, (View) chain.getThisObject());
                    return result;
                });
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log("Watch layout unavailable");
            return;
        }
        try {
            Class<?> overlay = Class.forName("nzs", false, loader);
            XposedRef.field(overlay, "t");
            XposedRef.field(overlay, "ao");
            // A missing tap state must not disable independent stop controls.
            if (taps && !stop) XposedRef.field(overlay, "ae");
            for (var constructor : overlay.getDeclaredConstructors()) {
                module.hookOnce(constructor, chain -> {
                    Object result = chain.proceed();
                    remember(overlays, chain.getThisObject());
                    return result;
                });
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log("Player overlay unavailable");
            // The layout can still identify fullscreen taps for the MediaSession fallback.
            return;
        }
        if (!stop) return;
        try {
            Method set = XposedRef.method(layout, "A", void.class, int.class);
            Method enter = XposedRef.method(layout, "B", void.class, int.class);
            Method exit = XposedRef.method(layout, "v", void.class, int.class);
            module.hookOnce(set, chain -> {
                View view = (View) chain.getThisObject();
                if (!blocks(chain, 0) || !view.isAttachedToWindow()) return chain.proceed();
                int current = layoutState(view);
                if ((current == 0 || current == 4) && blocked.get() != view) return chain.proceed();
                if (blocked.get() != view && !stopPlayback(view.getRootView())) return chain.proceed();
                return chain.proceed(new Object[]{0});
            });
            XposedInterface.Hooker redirect = chain -> {
                View view = (View) chain.getThisObject();
                if (!blocks(chain, 0) || !view.isAttachedToWindow()) return chain.proceed();
                if (!stopPlayback(view.getRootView())) return chain.proceed();
                set.invoke(view, 0);
                return null;
            };
            module.hookOnce(enter, redirect);
            module.hookOnce(exit, redirect);
            installTransition(loader, module, layout, set);
            installController(loader, module);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log("Miniplayer layout controls unavailable");
        }
    }

    private static void installTransition(ClassLoader loader, Module module, Class<?> layout, Method set) {
        try {
            Class<?> transition = Class.forName("qlr", false, loader);
            Field owner = XposedRef.field(transition, "o");
            Method move = XposedRef.method(transition, "c", int.class,
                    int.class, int.class, int.class, int.class);
            module.hookOnce(move, chain -> {
                if (!blocks(chain, 2)) return chain.proceed();
                Object target = owner.get(chain.getThisObject());
                if (!layout.isInstance(target)) return chain.proceed();
                View view = (View) target;
                if (!view.isAttachedToWindow()) return chain.proceed();
                if (!stopPlayback(view.getRootView())) return chain.proceed();
                WeakReference<View> token = new WeakReference<>(view);
                blocked = token;
                if (!view.post(() -> { if (blocked == token) token.clear(); })) token.clear();
                set.invoke(view, 0);
                return 2;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log("Miniplayer transition unavailable");
        }
    }

    private static void installController(ClassLoader loader, Module module) {
        try {
            Class<?> controller = Class.forName("qzx", false, loader);
            Method request = XposedRef.method(controller, "k", void.class, int.class, boolean.class);
            module.hookOnce(request, chain -> {
                if (!blocks(chain, 0)) return chain.proceed();
                View root = onlyRoot();
                if (!stopPlayback(root)) return chain.proceed();
                return chain.proceed(new Object[]{0, false});
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log("Miniplayer controller unavailable");
        }
    }

    private static boolean blocks(XposedInterface.Chain chain, int index) {
        int request = (Integer) chain.getArg(index);
        return !dismissing && NativePlaybackPolicy.destination(true, request) != request;
    }

    private static synchronized <T> void remember(List<WeakReference<T>> list, T value) {
        list.removeIf(ref -> ref.get() == null);
        for (WeakReference<T> ref : list) if (ref.get() == value) return;
        list.add(new WeakReference<>(value));
    }

    private static int layoutState(View view) throws ReflectiveOperationException {
        Object state = XposedRef.get(XposedRef.get(view, "a"), "b");
        return (Integer) XposedRef.get(state, "b");
    }

    static synchronized boolean isFullscreen(View root) {
        for (WeakReference<View> ref : layouts) {
            View view = ref.get();
            if (view == null || view.getRootView() != root || !view.isShown()) continue;
            try {
                if (NativePlaybackPolicy.isFullscreen(layoutState(view))) return true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        }
        return false;
    }

    // The controller itself exposes no reliable window. Never guess between two roots.
    private static synchronized View onlyRoot() {
        View root = null;
        for (WeakReference<View> ref : layouts) {
            View view = ref.get();
            if (view == null || !view.isAttachedToWindow()) continue;
            if (root != null && root != view.getRootView()) return null;
            root = view.getRootView();
        }
        return root;
    }

    private static synchronized Object overlayFor(View root) {
        for (int i = overlays.size() - 1; i >= 0; i--) {
            Object overlay = overlays.get(i).get();
            try {
                Object owner = XposedRef.get(overlay, "t");
                if (!(owner instanceof View)) continue;
                View view = (View) owner;
                if (view.getRootView() == root && view.isAttachedToWindow()) return overlay;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        }
        return null;
    }

    static boolean toggle(Activity activity) {
        try {
            Object overlay = overlayFor(activity.getWindow().getDecorView());
            Object state = XposedRef.get(XposedRef.get(overlay, "ae"), "a");
            if (!(state instanceof Enum<?>)) return false;
            int action = NativePlaybackPolicy.toggleAction(((Enum<?>) state).name());
            Object controls = XposedRef.get(overlay, "ao");
            if (action == 0 || !Boolean.TRUE.equals(XposedRef.get(controls, "c"))) return false;
            XposedRef.command(controls, action < 0 ? "a" : "b").invoke(controls);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log(error);
            return false;
        }
    }

    // Redirect a transition only after both player commands succeeded in this window.
    static boolean stopPlayback(View root) {
        if (root == null || dismissing) return false;
        dismissing = true;
        try {
            Object player = XposedRef.get(XposedRef.get(overlayFor(root), "ao"), "a");
            if (player == null) return false;
            Method pause = XposedRef.command(player, "c");
            Method dismiss = XposedRef.command(player, "b");
            pause.invoke(player);
            dismiss.invoke(player);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Module.log(error);
            return false;
        }
        finally { dismissing = false; }
    }
}
