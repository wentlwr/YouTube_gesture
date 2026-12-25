package dev.ytgestures;

import static org.mockito.Mockito.*;

import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.PlaybackInfoBuilder;

public final class MediaFixture implements AutoCloseable {
    interface Commands {
        void pause();
        void play();
        void setPlaybackSpeed(float speed);
        void seekTo(long position);
    }

    // Android's final inner TransportControls cannot be redefined by Mockito under Robolectric.
    @Implements(MediaController.TransportControls.class)
    public static class ControlsShadow {
        Commands commands;
        @Implementation protected void pause() { commands.pause(); }
        @Implementation protected void play() { commands.play(); }
        @Implementation protected void seekTo(long position) { commands.seekTo(position); }
        @Implementation protected void setPlaybackSpeed(float speed) { commands.setPlaybackSpeed(speed); }
    }

    final MediaSession session = mock(MediaSession.class);
    final MediaController controller = mock(MediaController.class);
    final Commands controls = mock(Commands.class);

    MediaFixture() {
        when(session.isActive()).thenReturn(true);
        when(session.getController()).thenReturn(controller);
        var transport = Shadow.newInstanceOf(MediaController.TransportControls.class);
        ControlsShadow shadow = Shadow.extract(transport);
        shadow.commands = controls;
        when(controller.getTransportControls()).thenReturn(transport);
        setRoute(MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL);
        state(PlaybackState.STATE_PLAYING, 5000, 1f,
                PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_SET_PLAYBACK_SPEED);
        item("first");
        PlaybackBridge.track(session);
    }

    void setRoute(int type) {
        MediaController.PlaybackInfo info = PlaybackInfoBuilder.newBuilder().setVolumeType(type).build();
        when(controller.getPlaybackInfo()).thenReturn(info);
    }

    void item(String id) {
        MediaMetadata metadata = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 600000).build();
        when(controller.getMetadata()).thenReturn(metadata);
    }

    void state(int state, long position, float speed, long actions) {
        PlaybackState snapshot = new PlaybackState.Builder().setState(state, position, speed, 0)
                .setActions(actions).build();
        when(controller.getPlaybackState()).thenReturn(snapshot);
    }

    @Override public void close() { PlaybackBridge.forget(session); }
}
