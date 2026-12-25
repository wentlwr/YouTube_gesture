package dev.ytgestures;

import android.app.Activity;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/** Match known surfaces after layout changes, never on the video draw path. */
final class RecommendationPanelController {
    private static final long MIN_INTERVAL_MS = 120;
    private final WeakReference<Activity> owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<View> hidden = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<View> matches = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Integer, String> names = new HashMap<>();
    private View root;
    private ViewTreeObserver observer;
    private long nextScan;
    private boolean queued, fullscreen;
    private final Runnable scan = this::scanSafely;
    private final ViewTreeObserver.OnGlobalLayoutListener listener = this::schedule;

    RecommendationPanelController(Activity activity) { owner = new WeakReference<>(activity); }

    void start() {
        Activity activity = owner.get();
        if (activity == null || root != null) return;
        root = activity.getWindow().getDecorView();
        observer = root.getViewTreeObserver();
        observer.addOnGlobalLayoutListener(listener);
        schedule();
    }

    private void schedule() {
        if (root == null || queued) return;
        queued = true;
        main.postAtTime(scan, Math.max(nextScan, SystemClock.uptimeMillis()));
    }

    void stop() {
        main.removeCallbacks(scan);
        queued = false;
        nextScan = 0;
        if (root != null) {
            // The floating observer is merged into a different observer on first attach.
            ViewTreeObserver live = root.getViewTreeObserver();
            if (observer != null && observer != live && observer.isAlive())
                observer.removeOnGlobalLayoutListener(listener);
            if (live.isAlive()) live.removeOnGlobalLayoutListener(listener);
        }
        observer = null;
        root = null;
        matches.clear();
        restoreUnmatched();
    }

    private void scanSafely() {
        queued = false;
        nextScan = SystemClock.uptimeMillis() + MIN_INTERVAL_MS;
        Activity activity = owner.get();
        if (activity == null || root == null) return;
        try {
            fullscreen = false;
            if (!activity.isInPictureInPictureMode() && !activity.isInMultiWindowMode()) collect(root);
            if (!fullscreen) matches.clear();
            restoreUnmatched();
            for (View view : matches) {
                if (view.getVisibility() == View.VISIBLE) {
                    hidden.add(view);
                    view.setVisibility(View.INVISIBLE);
                }
            }
        } catch (RuntimeException error) {
            Module.log(error);
            stop();
        } finally {
            matches.clear();
        }
    }

    // A single postorder walk finds the marker and panels, protecting any video ancestor.
    private boolean collect(View view) {
        String name = resourceName(view);
        if (RecommendationPanelPolicy.isFullscreenMarkerName(name) && view.isShown()
                && view.getAlpha() > 0) fullscreen = true;
        boolean video = view instanceof SurfaceView || view instanceof TextureView;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) video |= collect(group.getChildAt(i));
        }
        if (!video && RecommendationPanelPolicy.isPanelName(name)) matches.add(view);
        return video;
    }

    private String resourceName(View view) {
        int id = view.getId();
        if (id == View.NO_ID) return "";
        String cached = names.get(id);
        if (cached != null) return cached;
        String name;
        try { name = view.getResources().getResourceEntryName(id); }
        catch (Resources.NotFoundException ignored) { name = ""; }
        if (names.size() >= 2048) names.clear();
        names.put(id, name);
        return name;
    }

    private void restoreUnmatched() {
        for (Iterator<View> it = hidden.iterator(); it.hasNext();) {
            View view = it.next();
            if (matches.contains(view) && view.getVisibility() != View.GONE) continue;
            it.remove();
            if (view.getVisibility() == View.INVISIBLE) view.setVisibility(View.VISIBLE);
        }
    }
}
