package dev.ytgestures;

import static android.view.MotionEvent.*;
import static android.media.session.PlaybackState.*;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.TextureView;
import android.widget.Button;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, shadows = MediaFixture.ControlsShadow.class, qualifiers = "land")
public class InteractionTest {
    public static class Host extends Activity {
        final List<Integer> received = new ArrayList<>();
        AudioManager audio;
        boolean rejectDown;
        @Override public Object getSystemService(String name) {
            return AUDIO_SERVICE.equals(name) && audio != null ? audio : super.getSystemService(name);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (rejectDown && event.getActionMasked() == ACTION_DOWN) throw new IllegalStateException();
            received.add(event.getActionMasked());
            return true;
        }
    }

    private Host host;
    private GestureController gestures;
    private MediaFixture media;
    private FrameLayout parent;
    private int x, y;
    private long down;

    @Before public void setUp() {
        var activity = Robolectric.buildActivity(Host.class).create().start().resume();
        host = activity.get();
        parent = new FrameLayout(host);
        host.setContentView(parent);
        parent.addView(new TextureView(host));
        activity.visible();
        host.audio = mock(AudioManager.class);
        when(host.audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(15);
        when(host.audio.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(8);
        Rect rect = new VideoHitTest().area(host.getWindow().getDecorView());
        assertNotNull(rect);
        x = rect.centerX() + 10;
        y = rect.centerY();
        media = new MediaFixture();
        gestures = new GestureController(host, SettingsStore.initial(host.getPreferences(0)));
    }

    @After public void cleanup() {
        if (gestures != null) gestures.destroy();
        if (media != null) media.close();
    }

    private boolean touch(long time, int action, int px, int py) {
        if (action == ACTION_DOWN) down = time;
        MotionEvent event = MotionEvent.obtain(down, time, action, px, py, 0);
        try {
            boolean consumed = gestures.touch(event);
            if (!consumed) host.dispatchTouchEvent(event);
            return consumed;
        } finally { event.recycle(); }
    }

    private void tap() {
        assertFalse(touch(1000, ACTION_DOWN, x, y));
        assertFalse(touch(1040, ACTION_UP, x, y));
    }

    private void waitForHold() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(510));
    }

    @Test public void secondDownDragReturnsCompleteStreamWithoutSpeedChange() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            assertFalse(touch(1200, ACTION_MOVE, x + 100, y));
            waitForHold();
            assertFalse(touch(1750, ACTION_UP, x + 100, y));
            assertEquals(List.of(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_MOVE, ACTION_UP), host.received);
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void secondDownCanBecomeAnEnabledSwipe() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            assertTrue(touch(1200, ACTION_MOVE, x, y - 45));
            waitForHold();
            assertTrue(touch(1750, ACTION_UP, x, y - 45));
            assertEquals(List.of(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_CANCEL), host.received);
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void successfulDoubleTapTogglesOnlyOnce() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            assertTrue(touch(1200, ACTION_UP, x, y));
            waitForHold();
            verify(media.controls, only()).pause();
            assertEquals(List.of(ACTION_DOWN, ACTION_UP), host.received);
        }
    }

    @Test public void tapsWorkOutsideSwipeAreaEvenWhenSwipesAreDisabled() {
        gestures.destroy();
        gestures = new GestureController(host, SettingsStore.OFF.with(SettingsStore.KEY_DOUBLE_TAP, true));
        x = 10;
        successfulDoubleTapTogglesOnlyOnce();
    }

    @Test public void cancelledSecondTapCannotProduceAHoldOrToggle() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            assertTrue(touch(1170, ACTION_CANCEL, x, y));
            waitForHold();
            assertEquals(List.of(ACTION_DOWN, ACTION_UP), host.received);
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void stationarySecondPressIsReturnedAfterTimeout() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            waitForHold();
            assertEquals(List.of(ACTION_DOWN, ACTION_UP, ACTION_DOWN), host.received);
            assertFalse(touch(1700, ACTION_UP, x, y));
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void failedDelayedReplayDropsTheRestOfTheTap() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            host.rejectDown = true;
            waitForHold();
            host.rejectDown = false;
            assertTrue(touch(1700, ACTION_UP, x, y));
            assertEquals(List.of(ACTION_DOWN, ACTION_UP), host.received);
            assertFalse(touch(2000, ACTION_DOWN, x, y));
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void pauseMidSwipeDoesNotPassThroughAnOrphanedUp() {
        assertFalse(touch(1000, ACTION_DOWN, x, y));
        assertTrue(touch(1050, ACTION_MOVE, x, y - 45));
        gestures.pause();
        assertTrue(touch(1100, ACTION_UP, x, y));
        assertEquals(List.of(ACTION_DOWN, ACTION_CANCEL), host.received);
        assertFalse(touch(1500, ACTION_DOWN, x, y));
    }

    @Test public void unavailableToggleReplaysSecondTap() {
        media.state(STATE_PLAYING, 2000, 1f, 0);
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            assertFalse(touch(1200, ACTION_UP, x, y));
            assertEquals(List.of(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_UP), host.received);
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void doubleTapControlIsNeverClaimed() {
        Button button = new Button(host);
        parent.addView(button);
        button.layout(0, 0, parent.getWidth(), parent.getHeight());
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertFalse(touch(1150, ACTION_DOWN, x, y));
            assertFalse(touch(1200, ACTION_UP, x, y));
            hooks.verify(() -> NativePlaybackHooks.toggle(host), never());
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void secondPointerReleasesBufferedTapAndCancelsHold() {
        try (var hooks = mockStatic(NativePlaybackHooks.class)) {
            hooks.when(() -> NativePlaybackHooks.isFullscreen(any())).thenReturn(true);
            tap();
            assertTrue(touch(1150, ACTION_DOWN, x, y));
            assertFalse(touch(1200, ACTION_POINTER_DOWN, x, y));
            waitForHold();
            assertFalse(touch(1750, ACTION_UP, x, y));
            assertEquals(List.of(ACTION_DOWN, ACTION_UP, ACTION_DOWN, ACTION_POINTER_DOWN, ACTION_UP), host.received);
            verifyNoInteractions(media.controls);
        }
    }

    @Test public void brightnessUsesLeftSideAndDoesNotChangeMediaVolume() {
        int px = x - 60;
        var attributes = host.getWindow().getAttributes();
        attributes.screenBrightness = .4f;
        host.getWindow().setAttributes(attributes);
        assertFalse(touch(1000, ACTION_DOWN, px, y));
        assertTrue(touch(1030, ACTION_MOVE, px, y - 50));
        assertTrue(touch(1070, ACTION_UP, px, y - 50));
        assertTrue(host.getWindow().getAttributes().screenBrightness > .4f);
        verifyNoInteractions(host.audio, media.controls);
    }

    @Test public void volumeWriteFailureDoesNotReturnPartialStreamToHost() {
        doThrow(new SecurityException()).when(host.audio).setStreamVolume(anyInt(), anyInt(), anyInt());
        assertFalse(touch(1000, ACTION_DOWN, x, y));
        assertThrows(SecurityException.class, () -> touch(1050, ACTION_MOVE, x, y - 50));
        assertTrue(gestures.abort(false));
        assertTrue(touch(1100, ACTION_UP, x, y - 50));
        assertEquals(List.of(ACTION_DOWN, ACTION_CANCEL), host.received);
        assertFalse(touch(2000, ACTION_DOWN, x, y));
        verifyNoInteractions(media.controls);
    }

    @Test public void identicalMovesWriteVolumeOnce() {
        assertFalse(touch(1000, ACTION_DOWN, x, y));
        for (int i = 0; i < 60; i++) assertTrue(touch(1010 + i * 10, ACTION_MOVE, x, y - 45));
        assertTrue(touch(1620, ACTION_UP, x, y - 45));
        verify(host.audio).setStreamVolume(eq(AudioManager.STREAM_MUSIC), anyInt(), eq(0));
        verify(host.audio).getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        verify(media.controller, never()).getMetadata();
    }

    @Test public void unsupportedSeekDoesNotCancelHost() {
        assertFalse(touch(1000, ACTION_DOWN, x, y));
        assertFalse(touch(1050, ACTION_MOVE, x + 80, y));
        assertFalse(touch(1080, ACTION_UP, x + 80, y));
        assertEquals(List.of(ACTION_DOWN, ACTION_MOVE, ACTION_UP), host.received);
        verifyNoInteractions(media.controls);
    }

    @Test public void seekCommitsOnceAtUp() {
        media.state(STATE_PLAYING, 5000, 1f, ACTION_SEEK_TO);
        touch(1000, ACTION_DOWN, x, y);
        assertTrue(touch(1050, ACTION_MOVE, x + 80, y));
        verifyNoInteractions(media.controls);
        assertTrue(touch(1080, ACTION_UP, x + 80, y));
        verify(media.controls, only()).seekTo(GestureMath.seek(5000, 80, parent.getWidth(), 600000));
        assertEquals(List.of(ACTION_DOWN, ACTION_CANCEL), host.received);
    }

    @Test public void changedItemDoesNotReceiveOldSeek() {
        media.state(STATE_PLAYING, 5000, 1f, ACTION_SEEK_TO);
        touch(1000, ACTION_DOWN, x, y);
        assertTrue(touch(1050, ACTION_MOVE, x + 80, y));
        media.item("second");
        assertTrue(touch(1080, ACTION_UP, x + 80, y));
        verifyNoInteractions(media.controls);
    }

    @Test public void unknownSeekPositionIsNotZero() {
        media.state(STATE_PLAYING, PLAYBACK_POSITION_UNKNOWN, 1f, ACTION_SEEK_TO);
        assertEquals(PLAYBACK_POSITION_UNKNOWN, PlaybackBridge.local(false).position());
        assertEquals(PLAYBACK_POSITION_UNKNOWN, GestureMath.seek(-1, 100, 1000, 600000));
        unsupportedSeekDoesNotCancelHost();
    }

    @Test public void holdRestoresSpeedEvenAfterSecondPointer() {
        media.state(STATE_PLAYING, 2000, 1.25f, ACTION_SET_PLAYBACK_SPEED);
        touch(1000, ACTION_DOWN, x, y);
        waitForHold();
        verify(media.controls).setPlaybackSpeed(2f);
        assertTrue(touch(1550, ACTION_POINTER_DOWN, x, y));
        verify(media.controls).setPlaybackSpeed(1.25f);
        assertTrue(touch(1600, ACTION_MOVE, x + 60, y));
        assertTrue(touch(1650, ACTION_UP, x, y));
        assertFalse(touch(2000, ACTION_DOWN, x, y));
        verifyNoMoreInteractions(media.controls);
    }

    @Test public void holdReadsOneStateSnapshotAndPauseRestores() {
        var snapshot = new android.media.session.PlaybackState.Builder().setState(STATE_PLAYING, 5000, 1f)
                .setActions(ACTION_SET_PLAYBACK_SPEED).build();
        when(media.controller.getPlaybackState()).thenReturn(snapshot).thenReturn(null);
        touch(1000, ACTION_DOWN, x, y);
        waitForHold();
        verify(media.controller).getPlaybackState();
        verify(media.controls).setPlaybackSpeed(2f);
        gestures.pause();
        verify(media.controls).setPlaybackSpeed(1f);
        touch(2000, ACTION_DOWN, x, y);
        waitForHold();
        verifyNoMoreInteractions(media.controls);
    }

    @Test public void portraitAndDisabledAvoidServiceLookups() {
        host.getResources().getConfiguration().orientation = Configuration.ORIENTATION_PORTRAIT;
        tap();
        host.getResources().getConfiguration().orientation = Configuration.ORIENTATION_LANDSCAPE;
        gestures.destroy();
        gestures = new GestureController(host, SettingsStore.OFF);
        host.received.clear();
        unsupportedSeekDoesNotCancelHost();
        waitForHold();
        verifyNoInteractions(media.controller, host.audio);
    }

    @Test public void offsetWindowUsesLocalCoordinates() {
        int offset = parent.getWidth();
        MotionEvent event = MotionEvent.obtain(1000, 1000, ACTION_DOWN, x + offset, y, 0);
        event.offsetLocation(-offset, 0);
        try { assertFalse(gestures.touch(event)); }
        finally { event.recycle(); }
        assertTrue(touch(1040, ACTION_MOVE, x, y - 45));
        verify(host.audio).setStreamVolume(eq(AudioManager.STREAM_MUSIC), anyInt(), eq(0));
    }
}
