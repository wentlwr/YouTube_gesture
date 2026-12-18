package dev.ytgestures;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** Public read-only bridge for non-sensitive feature flags. */
public final class SettingsProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!"get".equals(method) || !knownKey(arg) || getContext() == null) return null;
        Bundle result = new Bundle();
        result.putBoolean("enabled", getContext()
                .getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
                .getBoolean(arg, true));
        return result;
    }

    private static boolean knownKey(String key) {
        return SettingsStore.KEY_BRIGHTNESS.equals(key) || SettingsStore.KEY_VOLUME.equals(key)
                || SettingsStore.KEY_SEEK.equals(key) || SettingsStore.KEY_SPEED.equals(key)
                || SettingsStore.KEY_HIDE_RECOMMENDATIONS.equals(key)
                || SettingsStore.KEY_DOUBLE_TAP.equals(key) || SettingsStore.KEY_STOP_ON_EXIT.equals(key);
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.ytgestures.setting"; }
    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only settings");
    }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only settings");
    }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only settings");
    }
}
