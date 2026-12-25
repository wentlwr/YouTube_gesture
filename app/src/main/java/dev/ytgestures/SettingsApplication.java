package dev.ytgestures;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Module UI process only. The framework's hook API is absent from this class loader. */
public final class SettingsApplication extends Application
        implements XposedServiceHelper.OnServiceListener {
    interface Listener { void render(SettingsStore settings, int status); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<Listener> listeners = new HashSet<>();
    private XposedService service;
    private SettingsStore settings;
    private SettingsStore pending;
    private int status = R.string.disconnected;

    @Override public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(this);
    }

    @Override public void onServiceBind(XposedService connected) {
        main.post(() -> {
            if (service == connected) return;
            service = connected;
            settings = pending = null;
            sync();
        });
    }

    @Override public void onServiceDied(XposedService disconnected) {
        main.post(() -> {
            if (service != disconnected) return;
            service = null;
            settings = pending = null;
            publish(R.string.disconnected);
        });
    }

    void subscribe(Listener listener) {
        listeners.add(listener);
        listener.render(settings, status);
    }

    void unsubscribe(Listener listener) { listeners.remove(listener); }

    private void publish(int next) {
        status = next;
        for (Listener listener : listeners) listener.render(settings, status);
    }

    void change(String key, boolean enabled) {
        if (status != R.string.connected) return;
        pending = settings.with(key, enabled);
        sync();
    }

    void retry() {
        if (status == R.string.sync_error) sync();
    }

    private void sync() {
        XposedService current = service;
        SettingsStore requested = pending;
        publish(R.string.syncing);
        worker.execute(() -> {
            SettingsStore value = requested;
            try {
                SharedPreferences remote = current.getRemotePreferences(SettingsStore.PREFS);
                SharedPreferences local = getSharedPreferences(SettingsStore.PREFS, MODE_PRIVATE);
                if (value == null) {
                    Map<String, ?> existing = remote.getAll();
                    if (!existing.isEmpty()) {
                        confirm(current, SettingsStore.remote(existing), local);
                        return;
                    }
                    value = SettingsStore.initial(local);
                }
                // A failed remote commit may still mutate the library's in-memory map.
                // Always retry the original write, including first-run initialization.
                if (value.save(remote)) {
                    confirm(current, value, local);
                    return;
                }
            } catch (RuntimeException ignored) {
                // A disconnected or unsupported service must never look like a successful save.
            }
            SettingsStore attempted = value;
            main.post(() -> failed(current, attempted));
        });
    }

    private void confirm(XposedService current, SettingsStore confirmed, SharedPreferences local) {
        // Keep the last confirmed values for a later empty group or framework reinstall.
        if (!confirmed.save(local)) {
            main.post(() -> failed(current, confirmed));
            return;
        }
        main.post(() -> {
            if (current != service) return;
            settings = confirmed;
            pending = null;
            publish(R.string.connected);
        });
    }

    private void failed(XposedService current, SettingsStore attempted) {
        if (current != service) return;
        pending = attempted;
        publish(R.string.sync_error);
    }
}
