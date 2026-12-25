package dev.ytgestures;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.PictureInPictureParams;
import android.content.SharedPreferences;
import android.media.session.MediaSession;
import android.view.MotionEvent;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;
import java.lang.reflect.Executable;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ModuleTest {
    private static final String TARGET = "com.google.android.youtube";
    private final Map<Executable, XposedInterface.Hooker> hooks = new LinkedHashMap<>();
    private final XposedInterface framework = mock(XposedInterface.class);
    private final PackageReadyParam ready = mock(PackageReadyParam.class);
    private final ModuleLoadedParam loaded = mock(ModuleLoadedParam.class);
    private final Module module = new Module();
    private SharedPreferences prefs;

    @Before public void prepare() {
        module.attachFramework(framework);
        when(loaded.getProcessName()).thenReturn(TARGET);
        when(ready.isFirstPackage()).thenReturn(true);
        when(ready.getPackageName()).thenReturn(TARGET);
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences("test", 0);
        when(framework.getRemotePreferences(SettingsStore.PREFS)).thenReturn(prefs);
        when(framework.hook(any())).thenAnswer(call -> {
            Executable member = call.getArgument(0);
            var builder = mock(XposedInterface.HookBuilder.class);
            when(builder.setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)).thenReturn(builder);
            when(builder.intercept(any())).thenAnswer(inv -> {
                assertNull("duplicate hook " + member, hooks.put(member, inv.getArgument(0)));
                return mock(XposedInterface.HookHandle.class);
            });
            return builder;
        });
    }

    @After public void reset() { ReflectionHelpers.setStaticField(Module.class, "active", null); }

    @Test public void unrelatedProcessesAndPackagesAreIgnored() {
        when(loaded.getProcessName()).thenReturn(TARGET + ":worker");
        module.onModuleLoaded(loaded);
        module.onPackageReady(ready);
        when(loaded.getProcessName()).thenReturn(TARGET);
        module.onModuleLoaded(loaded);
        when(ready.getPackageName()).thenReturn("example.other");
        module.onPackageReady(ready);
        when(ready.getPackageName()).thenReturn(TARGET);
        when(ready.isFirstPackage()).thenReturn(false);
        module.onPackageReady(ready);
        verify(framework, never()).getRemotePreferences(anyString());
        assertTrue(hooks.isEmpty());
    }

    @Test public void remoteFailureOrNoEnabledFeaturesInstallNothing() {
        var invalid = mock(SharedPreferences.class);
        when(invalid.getAll()).thenReturn(null);
        when(framework.getRemotePreferences(SettingsStore.PREFS))
                .thenThrow(new SecurityException()).thenReturn(null).thenReturn(invalid).thenReturn(prefs);
        module.onModuleLoaded(loaded);
        for (int i = 0; i < 4; i++) module.onPackageReady(ready);
        SettingsStore.OFF.save(prefs);
        module.onPackageReady(ready);
        assertTrue(hooks.isEmpty());
    }

    private Application.ActivityLifecycleCallbacks attach() throws Throwable {
        module.onModuleLoaded(loaded);
        module.onPackageReady(ready);
        var method = Instrumentation.class.getMethod("callApplicationOnCreate", Application.class);
        var app = mock(Application.class);
        when(app.getPackageName()).thenReturn(TARGET);
        when(app.getClassLoader()).thenReturn(getClass().getClassLoader());
        var chain = mock(XposedInterface.Chain.class);
        when(chain.getArg(0)).thenReturn(app);
        hooks.get(method).intercept(chain);
        hooks.get(method).intercept(chain);
        verify(chain, times(2)).proceed();
        var registered = ArgumentCaptor.forClass(Application.ActivityLifecycleCallbacks.class);
        verify(app).registerActivityLifecycleCallbacks(registered.capture());
        return registered.getValue();
    }

    @Test public void recommendationOnlyAvoidsPlaybackAndTouchHooks() throws Throwable {
        prefs.edit().putBoolean(SettingsStore.KEY_HIDE_RECOMMENDATIONS, true).commit();
        var callbacks = attach();
        var activity = Robolectric.buildActivity(Activity.class).setup().get();
        callbacks.onActivityCreated(activity, null);
        callbacks.onActivityResumed(activity);
        callbacks.onActivityPaused(activity);
        callbacks.onActivityDestroyed(activity);
        assertEquals(1, hooks.size());
    }

    @Test public void autoPipUsesReplacementArgsAndNoTouchHookWhenOnlyExitEnabled() throws Throwable {
        prefs.edit().putBoolean(SettingsStore.KEY_STOP_ON_EXIT, true).commit();
        var callbacks = attach();
        var activity = Robolectric.buildActivity(Activity.class).setup().get();
        callbacks.onActivityCreated(activity, null);
        assertFalse(hooks.containsKey(Activity.class.getMethod("dispatchTouchEvent", MotionEvent.class)));
        var auto = PictureInPictureParams.Builder.class.getMethod("setAutoEnterEnabled", boolean.class);
        var chain = mock(XposedInterface.Chain.class);
        hooks.get(auto).intercept(chain);
        verify(chain).proceed(new Object[]{false});
        verify(chain, never()).getArgs();
        var pip = Activity.class.getMethod("enterPictureInPictureMode", PictureInPictureParams.class);
        assertEquals(false, hooks.get(pip).intercept(chain));
        verify(chain, never()).proceed();
    }

    @Test public void sameActivityTypeRegistersOnlyOnceAndDispatchesHostOnce() throws Throwable {
        prefs.edit().putBoolean(SettingsStore.KEY_VOLUME, true).commit();
        var callbacks = attach();
        Activity one = Robolectric.buildActivity(Activity.class).setup().get();
        Activity two = Robolectric.buildActivity(Activity.class).setup().get();
        callbacks.onActivityCreated(one, null);
        callbacks.onActivityCreated(two, null);
        var dispatch = Activity.class.getMethod("dispatchTouchEvent", MotionEvent.class);
        var chain = mock(XposedInterface.Chain.class);
        when(chain.getThisObject()).thenReturn(one);
        when(chain.proceed()).thenReturn(true);
        var event = MotionEvent.obtain(100, 100, MotionEvent.ACTION_DOWN, 10, 10, 0);
        try {
            when(chain.getArg(0)).thenReturn(event);
            assertEquals(true, hooks.get(dispatch).intercept(chain));
            verify(chain).proceed();
            verify(framework).getRemotePreferences(SettingsStore.PREFS);
            assertTrue(hooks.containsKey(MediaSession.class.getMethod("release")));
            assertFalse(hooks.containsKey(Activity.class.getMethod("enterPictureInPictureMode", PictureInPictureParams.class)));
        } finally { event.recycle(); }
    }

    @Test public void inheritedDispatchIsSkippedWhenAnOverrideWasAlreadyHooked() throws Throwable {
        prefs.edit().putBoolean(SettingsStore.KEY_VOLUME, true).commit();
        var callbacks = attach();
        Activity base = Robolectric.buildActivity(Activity.class).setup().get();
        var child = Robolectric.buildActivity(InteractionTest.Host.class).setup().get();
        callbacks.onActivityCreated(base, null);
        callbacks.onActivityCreated(child, null);
        var parentHook = hooks.get(Activity.class.getMethod("dispatchTouchEvent", MotionEvent.class));
        var childHook = hooks.get(child.getClass().getMethod("dispatchTouchEvent", MotionEvent.class));
        var chain = mock(XposedInterface.Chain.class);
        when(chain.getThisObject()).thenReturn(child);
        when(chain.proceed()).thenReturn(true);
        var event = MotionEvent.obtain(100, 100, MotionEvent.ACTION_DOWN, 10, 10, 0);
        try {
            when(chain.getArg(0)).thenReturn(event);
            assertEquals(true, childHook.intercept(chain));
            assertEquals(true, parentHook.intercept(chain));
            callbacks.onActivityDestroyed(child);
            assertEquals(true, childHook.intercept(chain));
            verify(chain).getArg(0);
            verify(chain, times(3)).proceed();
        } finally { event.recycle(); }
    }
}
