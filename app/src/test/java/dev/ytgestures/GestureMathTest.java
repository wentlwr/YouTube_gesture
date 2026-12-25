package dev.ytgestures;

import static dev.ytgestures.GestureMath.Mode.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class GestureMathTest {
    @Test public void classificationWaitsForDirection() {
        assertEquals(PENDING, GestureMath.classify(3, 0, 8, true));
        assertEquals(PENDING, GestureMath.classify(36, 39, 8, true));
        assertEquals(BRIGHTNESS, GestureMath.classify(5, -40, 8, true));
        assertEquals(VOLUME, GestureMath.classify(5, 40, 8, false));
        assertEquals(SEEK, GestureMath.classify(-40, 5, 8, false));
    }

    @Test public void seekStaysWithinVideoAndPreservesUnknownPosition() {
        assertEquals(-1, GestureMath.seek(-1, 80, 640, 80000));
        assertEquals(0, GestureMath.seek(1000, -80, 640, 80000));
        assertEquals(80000, GestureMath.seek(79999, 80, 640, 80000));
        assertEquals(30000, GestureMath.seek(0, 160, 640, 600000));
    }

    @Test public void doubleTapRequiresRecentNearbyFirstTap() {
        assertFalse(PlaybackInteractionPolicy.isDoubleTap(0, 50, 0, 0, 250, 80));
        assertTrue(PlaybackInteractionPolicy.isDoubleTap(100, 300, 10, 10, 250, 80));
        assertFalse(PlaybackInteractionPolicy.isDoubleTap(100, 400, 10, 10, 250, 80));
        assertFalse(PlaybackInteractionPolicy.isDoubleTap(100, 300, 60, 60, 250, 80));
    }

    @Test public void onlyRecognizedPlayerStatesAreChanged() {
        assertEquals(0, NativePlaybackPolicy.toggleAction("BUFFERING"));
        assertEquals(-1, NativePlaybackPolicy.toggleAction("PLAYING"));
        assertEquals(1, NativePlaybackPolicy.toggleAction("PAUSED"));
        assertEquals(0, NativePlaybackPolicy.destination(true, 2));
        assertEquals(3, NativePlaybackPolicy.destination(true, 3));
        assertEquals(2, NativePlaybackPolicy.destination(false, 2));
    }
}
