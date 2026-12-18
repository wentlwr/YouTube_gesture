package dev.ytgestures;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import static dev.ytgestures.GestureMath.Mode;

/** Settings shared from the module UI to the scoped YouTube process. */
final class SettingsStore {
    static final String PREFS = "gesture_settings";
    static final String KEY_BRIGHTNESS = "brightness_enabled";
    static final String KEY_VOLUME = "volume_enabled";
    static final String KEY_SEEK = "seek_enabled";
    static final String KEY_SPEED = "speed_enabled";
    static final String KEY_HIDE_RECOMMENDATIONS = "hide_fullscreen_recommendations_enabled";
    static final String KEY_DOUBLE_TAP = "double_tap_play_pause_enabled";
    static final String KEY_STOP_ON_EXIT = "stop_on_exit_enabled";
    static final String MODULE_PACKAGE = "dev.ytgestures";
    static final String AUTHORITY = "dev.ytgestures.settings";

    private SettingsStore() { }

    static boolean isEnabled(Context context, String key) {
        if (MODULE_PACKAGE.equals(context.getPackageName())) {
            return preferences(context).getBoolean(key, true);
        }
        try {
            Bundle result = context.getContentResolver().call(
                    Uri.parse("content://" + AUTHORITY), "get", key, null);
            return result == null || result.getBoolean("enabled", true);
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    static boolean isEnabled(Context context, Mode mode) {
        String key = SettingsKeys.forMode(mode);
        return key != null && isEnabled(context, key);
    }

    static void setEnabled(Context context, String key, boolean enabled) {
        preferences(context).edit().putBoolean(key, enabled).apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
