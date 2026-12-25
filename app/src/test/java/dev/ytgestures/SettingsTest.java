package dev.ytgestures;

import static dev.ytgestures.SettingsStore.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Looper;
import android.os.RemoteException;
import android.widget.Switch;
import io.github.libxposed.service.IXposedService;
import io.github.libxposed.service.XposedProvider;
import io.github.libxposed.service.XposedService;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SettingsTest {
    private SettingsApplication app;
    private SharedPreferences remote, local;
    private XposedService service;
    private SettingsStore snapshot;
    private int status;

    @Before public void setUp() {
        app = (SettingsApplication) RuntimeEnvironment.getApplication();
        local = app.getSharedPreferences(PREFS, 0);
        remote = app.getSharedPreferences("server", 0);
        service = mock(XposedService.class);
        when(service.getRemotePreferences(PREFS)).thenReturn(remote);
        app.subscribe((settings, state) -> {
            snapshot = settings;
            status = state;
        });
    }

    private void flush() throws Exception {
        var main = Shadows.shadowOf(Looper.getMainLooper());
        main.idle();
        ExecutorService worker = ReflectionHelpers.getField(app, "worker");
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        main.idle();
    }

    @Config(sdk = {26, 35})
    @Test public void switchesDisabledUntilServiceIsConnectedAndAfterBinderDeath() throws Exception {
        var activity = Robolectric.buildActivity(MainActivity.class).setup();
        Map<String, Switch> toggles = ReflectionHelpers.getField(activity.get(), "toggles");
        assertEquals(KEYS.size(), toggles.size());
        for (String key : KEYS) assertFalse(toggles.get(key).isEnabled());
        app.onServiceBind(service);
        flush();
        assertEquals(R.string.connected, status);
        for (String key : KEYS) {
            assertTrue(toggles.get(key).isEnabled());
            assertTrue(toggles.get(key).isChecked());
        }
        toggles.get(KEY_STOP_ON_EXIT).performClick();
        flush();
        assertFalse(remote.getBoolean(KEY_STOP_ON_EXIT, true));
        assertFalse(local.getBoolean(KEY_STOP_ON_EXIT, true));
        assertEquals(6, snapshot.count());
        app.onServiceDied(service);
        flush();
        assertEquals(R.string.disconnected, status);
        for (Switch toggle : toggles.values()) assertFalse(toggle.isEnabled());
        activity.pause().stop().destroy();
    }

    @Test public void firstConnectMigratesPreferencesAndReconnectRespectsNewChoices() throws Exception {
        local.edit().putBoolean(KEY_SPEED, false).commit();
        app.onServiceBind(service);
        flush();
        assertEquals(7, remote.getAll().size());
        assertFalse(snapshot.enabled(KEY_SPEED));
        app.change(KEY_VOLUME, false);
        flush();
        app.onServiceDied(service);
        remote.edit().clear().commit();
        app.onServiceBind(service);
        flush();
        assertFalse(remote.getBoolean(KEY_SPEED, true));
        assertFalse(remote.getBoolean(KEY_VOLUME, true));
        assertEquals(5, snapshot.count());
    }

    @Test public void missingMalformedAndUnknownKeysAreNeverEnabled() throws Exception {
        assertEquals(0, SettingsStore.remote(null).count());
        assertEquals(0, SettingsStore.remote(Map.of()).count());
        remote.edit().putBoolean(KEY_VOLUME, true).putBoolean("unknown", true)
                .putString(KEY_SPEED, "true").commit();
        app.onServiceBind(service);
        flush();
        assertEquals(1, snapshot.count());
        assertTrue(snapshot.enabled(KEY_VOLUME));
        assertFalse(snapshot.enabled(KEY_STOP_ON_EXIT));
        assertFalse(snapshot.enabled(KEY_SPEED));
        assertFalse(snapshot.enabled("unknown"));
        assertThrows(IllegalArgumentException.class, () -> snapshot.with("unknown", true));
    }

    @Test public void serviceExceptionRequiresRetry() throws Exception {
        when(service.getRemotePreferences(PREFS)).thenThrow(new SecurityException()).thenReturn(remote);
        app.onServiceBind(service);
        flush();
        assertEquals(R.string.sync_error, status);
        assertNull(snapshot);
        assertTrue(remote.getAll().isEmpty());
        app.retry();
        flush();
        assertEquals(R.string.connected, status);
    }

    @Test public void failedCommitKeepsConfirmedStateAndRetriesRequestedChange() throws Exception {
        remote.edit().putBoolean(KEY_VOLUME, true).commit();
        app.onServiceBind(service);
        flush();
        var failure = mock(SharedPreferences.class);
        var editor = mock(SharedPreferences.Editor.class);
        when(failure.edit()).thenReturn(editor);
        when(editor.commit()).thenReturn(false);
        when(service.getRemotePreferences(PREFS)).thenReturn(failure).thenReturn(remote);
        app.change(KEY_VOLUME, false);
        flush();
        assertEquals(R.string.sync_error, status);
        assertTrue(snapshot.enabled(KEY_VOLUME));
        assertTrue(local.getBoolean(KEY_VOLUME, false));
        app.retry();
        flush();
        assertEquals(R.string.connected, status);
        assertFalse(snapshot.enabled(KEY_VOLUME));
        assertFalse(remote.getBoolean(KEY_VOLUME, true));
    }

    @Config(sdk = {26, 35})
    @SuppressWarnings("deprecation") // Bundle.getSerializable(String) also runs on older Android.
    @Test public void realServiceEditorRetriesEvenWhenFailedCommitUpdatedItsCache() throws Exception {
        local.edit().putBoolean(KEY_SPEED, false).commit();
        IXposedService endpoint = mock(IXposedService.class);
        Binder binder = new Binder();
        binder.attachInterface(endpoint, IXposedService.DESCRIPTOR);
        Bundle empty = new Bundle();
        empty.putSerializable("map", new HashMap<>());
        when(endpoint.requestRemotePreferences(PREFS)).thenReturn(empty);
        doThrow(new RemoteException()).doNothing().when(endpoint).updateRemotePreferences(eq(PREFS), any());
        Bundle delivery = new Bundle();
        delivery.putBinder("binder", binder);
        assertNotNull(new XposedProvider().call(IXposedService.SEND_BINDER, null, delivery));
        flush();
        assertEquals(R.string.sync_error, status);
        assertNull(snapshot);
        app.retry();
        flush();
        var writes = org.mockito.ArgumentCaptor.forClass(Bundle.class);
        verify(endpoint, times(2)).updateRemotePreferences(eq(PREFS), writes.capture());
        for (Bundle payload : writes.getAllValues()) {
            Map<?, ?> values = (Map<?, ?>) payload.getSerializable("put");
            assertEquals(KEYS.size(), values.size());
            assertEquals(Boolean.FALSE, values.get(KEY_SPEED));
        }
        assertEquals(R.string.connected, status);
        assertFalse(snapshot.enabled(KEY_SPEED));
    }

    @Test public void providerOnlyAcceptsPrivilegedBinderDelivery() throws Exception {
        PackageManager pm = app.getPackageManager();
        assertNull(pm.resolveContentProvider(app.getPackageName() + ".settings", 0));
        var provider = pm.resolveContentProvider(app.getPackageName() + ".XposedService", 0);
        assertNotNull(provider);
        assertFalse(provider.grantUriPermissions);
        assertNotNull(provider.readPermission);
        assertEquals(provider.readPermission, provider.writePermission);
        var permission = pm.getPermissionInfo(provider.readPermission, 0);
        assertEquals(PermissionInfo.PROTECTION_SIGNATURE, permission.getProtection());
    }
}
