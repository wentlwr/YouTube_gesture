package dev.ytgestures;

import static android.media.session.PlaybackState.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.app.Activity;
import android.media.session.MediaController;
import android.os.Looper;
import android.view.View;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = MediaFixture.ControlsShadow.class)
public class PlaybackTest {
    private void advance(long ms) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    @Test public void playingSessionWinsAndReleasedSessionIsForgotten() {
        try (var paused = new MediaFixture(); var playing = new MediaFixture()) {
            paused.state(STATE_PAUSED, 1000, 0, ACTION_PLAY);
            PlaybackBridge.track(playing.session);
            assertTrue(PlaybackBridge.toggle());
            verify(playing.controls, only()).pause();
            verifyNoInteractions(paused.controls);
            PlaybackBridge.forget(playing.session);
            assertNull(PlaybackBridge.local(false));
            assertTrue(PlaybackBridge.toggle());
            verify(paused.controls, only()).play();
        }
    }

    @Test public void mostRecentlyUpdatedPlayingSessionWinsOverOlderPlayback() {
        try (var first = new MediaFixture(); var second = new MediaFixture()) {
            var fresh = new android.media.session.PlaybackState.Builder()
                    .setState(STATE_PLAYING, 1000, 1f, 1000).setActions(ACTION_PAUSE).build();
            when(second.controller.getPlaybackState()).thenReturn(fresh);
            assertTrue(PlaybackBridge.toggle());
            verify(second.controls, only()).pause();
            verifyNoInteractions(first.controls);
        }
    }

    @Test public void ignoresRemoteInactiveAndUnavailablePlayback() {
        try (var cast = new MediaFixture(); var stale = new MediaFixture(); var absent = new MediaFixture()) {
            cast.setRoute(MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE);
            when(stale.session.isActive()).thenReturn(false);
            when(absent.controller.getPlaybackState()).thenReturn(null);
            assertFalse(PlaybackBridge.toggle());
            PlaybackBridge.pauseLocal();
            verifyNoInteractions(cast.controls, stale.controls, absent.controls);
        }
    }

    @Test public void previousStopCannotPauseAfterConfigurationChange() {
        Activity a = mock(Activity.class), b = mock(Activity.class);
        when(b.isChangingConfigurations()).thenReturn(true);
        var lifecycle = new PlaybackLifecycle();
        try (var media = new MediaFixture()) {
            lifecycle.start(a);
            lifecycle.stop(a);
            advance(100);
            lifecycle.start(b);
            advance(80);
            lifecycle.stop(b);
            advance(21);
            lifecycle.playing();
            advance(300);
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void pauseOnlyAfterLastActivityAndCancelQueuedReplayOnReturn() {
        Activity a = mock(Activity.class), b = mock(Activity.class);
        var lifecycle = new PlaybackLifecycle();
        try (var media = new MediaFixture()) {
            lifecycle.start(a);
            lifecycle.start(b);
            lifecycle.stop(a);
            advance(300);
            lifecycle.stop(b);
            advance(199);
            verifyNoInteractions(media.controls);
            advance(1);
            verify(media.controls).pause();
            lifecycle.playing();
            lifecycle.playing();
            advance(1);
            verify(media.controls, times(2)).pause();
            lifecycle.playing();
            lifecycle.start(a);
            advance(1);
            verifyNoMoreInteractions(media.controls);
        }
    }

    private static class Player {
        int pauses, dismissals;
        private void c() { pauses++; }
        private void b() { dismissals++; }
    }
    private static class Controls {
        final Player a = new Player();
        boolean c = true;
        int pauses, resumes;
        private void a() { pauses++; }
        private void b() { resumes++; }
    }
    private enum State { PLAYING, PAUSED, BUFFERING }
    private static class StateHolder { State a = State.PLAYING; }
    private static class Overlay {
        final Controls ao = new Controls();
        final StateHolder ae = new StateHolder();
        final View t = mock(View.class);
        Overlay() {
            when(t.isAttachedToWindow()).thenReturn(true);
            when(t.getRootView()).thenReturn(t);
        }
    }

    @Test public void nativeToggleRequiresKnownStateAndEnabledControls() {
        List<WeakReference<Object>> overlays = ReflectionHelpers.getStaticField(NativePlaybackHooks.class, "overlays");
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        var overlay = new Overlay();
        when(overlay.t.getRootView()).thenReturn(host.getWindow().getDecorView());
        overlays.add(new WeakReference<>(overlay));
        overlays.add(new WeakReference<>(new Object())); // Incomplete overlay must not break others.
        try {
            assertTrue(NativePlaybackHooks.toggle(host));
            overlay.ae.a = State.PAUSED;
            assertTrue(NativePlaybackHooks.toggle(host));
            overlay.ao.c = false;
            assertFalse(NativePlaybackHooks.toggle(host));
            overlay.ao.c = true;
            overlay.ae.a = State.BUFFERING;
            assertFalse(NativePlaybackHooks.toggle(host));
            assertEquals(1, overlay.ao.pauses);
            assertEquals(1, overlay.ao.resumes);
        } finally { overlays.clear(); }
    }

    @Test public void nativeStopOnlyAffectsTheSameWindow() {
        List<WeakReference<Object>> overlays = ReflectionHelpers.getStaticField(NativePlaybackHooks.class, "overlays");
        Overlay a = new Overlay(), b = new Overlay();
        overlays.add(new WeakReference<>(a));
        overlays.add(new WeakReference<>(b));
        try {
            assertFalse(NativePlaybackHooks.stopPlayback(null));
            assertFalse(NativePlaybackHooks.stopPlayback(mock(View.class)));
            assertTrue(NativePlaybackHooks.stopPlayback(a.t));
            assertEquals(1, a.ao.a.pauses);
            assertEquals(1, a.ao.a.dismissals);
            assertEquals(0, b.ao.a.pauses);
            assertEquals(0, b.ao.a.dismissals);
        } finally { overlays.clear(); }
    }

    @Test public void mismatchedDismissCommandDoesNotEvenPausePlayback() {
        class UnrecognizedPlayer {
            int calls;
            private void c() { calls++; }
            private int b() { return ++calls; }
        }
        class PartialOverlay {
            final View t = mock(View.class);
            final UnrecognizedPlayer player = new UnrecognizedPlayer();
            final Object ao = new Object() { final UnrecognizedPlayer a = player; };
        }
        var overlay = new PartialOverlay();
        when(overlay.t.isAttachedToWindow()).thenReturn(true);
        when(overlay.t.getRootView()).thenReturn(overlay.t);
        List<WeakReference<Object>> overlays = ReflectionHelpers.getStaticField(NativePlaybackHooks.class, "overlays");
        overlays.add(new WeakReference<>(overlay));
        try {
            assertFalse(NativePlaybackHooks.stopPlayback(overlay.t));
            assertEquals(0, overlay.player.calls);
        } finally { overlays.clear(); }
    }
}
