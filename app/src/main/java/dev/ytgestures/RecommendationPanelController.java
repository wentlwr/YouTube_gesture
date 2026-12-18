package dev.ytgestures;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Hides YouTube 21.35.442 recommendation surfaces while its fullscreen layout is active. */
final class RecommendationPanelController {
    private final WeakReference<Activity> owner;
    private final Map<View, Integer> hidden = new IdentityHashMap<>();
    private final Map<Integer, String> names = new HashMap<>();
    private final Set<String> logged = new HashSet<>();
    private View root;
    private ViewTreeObserver observer;
    private final ViewTreeObserver.OnPreDrawListener listener = () -> {
        try { scan(); }
        catch (RuntimeException error) {
            Module.log(error);
            stop();
        }
        return true;
    };

    RecommendationPanelController(Activity activity) { owner = new WeakReference<>(activity); }

    void start() {
        Activity activity = owner.get();
        if (activity == null) return;
        stop();
        // Settings changes follow the existing force-stop/restart contract.
        if (!SettingsStore.isEnabled(activity, SettingsStore.KEY_HIDE_RECOMMENDATIONS)) return;
        root = activity.getWindow().getDecorView();
        observer = root.getViewTreeObserver();
        observer.addOnPreDrawListener(listener);
        Module.log("recommendation monitor active for YouTube 21.35.442-compatible resource IDs");
    }

    void stop() {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(listener);
        observer = null;
        root = null;
        for (View view : new ArrayList<>(hidden.keySet())) restore(view);
    }

    private void scan() {
        Activity activity = owner.get();
        if (activity == null || root == null) return;
        if (activity.isInPictureInPictureMode() || activity.isInMultiWindowMode()
                || !hasFullscreenMarker(root)) {
            restoreAll();
            return;
        }
        Map<View, Boolean> matches = new IdentityHashMap<>();
        collect(root, matches);
        for (View view : new ArrayList<>(hidden.keySet())) {
            if (!matches.containsKey(view)) restore(view);
        }
        for (View view : matches.keySet()) {
            if (view.getVisibility() == View.VISIBLE) {
                if (!hidden.containsKey(view)) hidden.put(view, View.VISIBLE);
                view.setVisibility(View.INVISIBLE);
                String name = resourceName(view);
                if (logged.add(name)) Module.log("hid fullscreen recommendation surface: " + name);
            }
        }
    }

    private boolean hasFullscreenMarker(View view) {
        if (RecommendationPanelPolicy.isFullscreenMarkerName(resourceName(view))
                && view.getVisibility() == View.VISIBLE && view.isShown()) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                if (hasFullscreenMarker(group.getChildAt(i))) return true;
        }
        return false;
    }

    private void collect(View view, Map<View, Boolean> matches) {
        if (RecommendationPanelPolicy.isPanelName(resourceName(view)) && !containsVideo(view)) {
            matches.put(view, true);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), matches);
        }
    }

    private boolean containsVideo(View view) {
        if (view instanceof android.view.SurfaceView || view instanceof android.view.TextureView) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                if (containsVideo(group.getChildAt(i))) return true;
        }
        return false;
    }

    private String resourceName(View view) {
        int id = view.getId();
        if (id == View.NO_ID) return "";
        String cached = names.get(id);
        if (cached != null) return cached;
        String value;
        try { value = view.getResources().getResourceEntryName(id); }
        catch (android.content.res.Resources.NotFoundException ignored) { value = ""; }
        names.put(id, value);
        return value;
    }

    private void restore(View view) {
        Integer visibility = hidden.remove(view);
        if (visibility != null && view.getVisibility() == View.INVISIBLE) view.setVisibility(visibility);
    }

    private void restoreAll() {
        for (View view : new ArrayList<>(hidden.keySet())) restore(view);
    }
}
