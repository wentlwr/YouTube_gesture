package dev.ytgestures;

import static dev.ytgestures.GestureMath.Mode;

/** Pure mapping used by the runtime. */
final class SettingsKeys {
    private SettingsKeys() { }

    static String forMode(Mode mode) {
        if (mode == null) return null;
        switch (mode) {
            case BRIGHTNESS: return SettingsStore.KEY_BRIGHTNESS;
            case VOLUME: return SettingsStore.KEY_VOLUME;
            case SEEK: return SettingsStore.KEY_SEEK;
            case HOLD: return SettingsStore.KEY_SPEED;
            default: return null;
        }
    }
}
