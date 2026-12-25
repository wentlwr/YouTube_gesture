package dev.ytgestures;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Lifecycle events are on main. MediaSession updates can arrive from any thread. */
final class PlaybackLifecycle {
    private final Set<Activity> started = Collections.newSetFromMap(new WeakHashMap<>());
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private volatile boolean background;
    private final Runnable stop = () -> {
        if (!started.isEmpty()) return;
        background = true;
        pause();
    };

    void start(Activity activity) {
        main.removeCallbacks(stop);
        background = false;
        started.add(activity);
    }

    void stop(Activity activity) {
        if (!started.remove(activity)) return;
        main.removeCallbacks(stop);
        if (started.isEmpty() && !activity.isChangingConfigurations()) main.postDelayed(stop, 200);
    }

    void playing() {
        if (!background || !scheduled.compareAndSet(false, true)) return;
        main.post(() -> {
            scheduled.set(false);
            if (background) pause();
        });
    }

    private static void pause() {
        try { PlaybackBridge.pauseLocal(); }
        catch (RuntimeException error) { Module.log(error); }
    }
}
