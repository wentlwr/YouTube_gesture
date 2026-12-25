package dev.ytgestures;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Immutable process snapshot. No preference or Binder reads during touch handling. */
final class SettingsStore {
    static final String PREFS = "gesture_settings";
    static final String KEY_BRIGHTNESS = "brightness_enabled";
    static final String KEY_VOLUME = "volume_enabled";
    static final String KEY_SEEK = "seek_enabled";
    static final String KEY_SPEED = "speed_enabled";
    static final String KEY_HIDE_RECOMMENDATIONS = "hide_fullscreen_recommendations_enabled";
    static final String KEY_DOUBLE_TAP = "double_tap_play_pause_enabled";
    static final String KEY_STOP_ON_EXIT = "stop_on_exit_enabled";
    static final List<String> KEYS = Collections.unmodifiableList(Arrays.asList(
            KEY_BRIGHTNESS, KEY_VOLUME, KEY_SEEK, KEY_SPEED, KEY_HIDE_RECOMMENDATIONS,
            KEY_DOUBLE_TAP, KEY_STOP_ON_EXIT));
    static final SettingsStore OFF = new SettingsStore(Collections.emptySet());
    private final Set<String> enabled;

    private SettingsStore(Set<String> enabled) { this.enabled = enabled; }

    // Only the settings UI may seed a new group, preserving existing private preferences.
    static SettingsStore initial(SharedPreferences local) {
        return read(local.getAll(), true);
    }

    static SettingsStore remote(Map<String, ?> values) {
        return values == null ? OFF : read(values, false);
    }

    private static SettingsStore read(Map<String, ?> values, boolean fresh) {
        Set<String> on = new HashSet<>();
        for (String key : KEYS) {
            if (Boolean.TRUE.equals(values.get(key)) || (fresh && !values.containsKey(key))) on.add(key);
        }
        return new SettingsStore(on);
    }

    boolean enabled(String key) { return enabled.contains(key); }
    int count() { return enabled.size(); }

    SettingsStore with(String key, boolean on) {
        if (!KEYS.contains(key)) throw new IllegalArgumentException("Unknown setting");
        Set<String> next = new HashSet<>(enabled);
        if (on) next.add(key); else next.remove(key);
        return new SettingsStore(next);
    }

    boolean save(SharedPreferences prefs) {
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : KEYS) editor.putBoolean(key, enabled(key));
        return editor.commit();
    }
}
