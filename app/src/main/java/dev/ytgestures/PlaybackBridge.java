package dev.ytgestures;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import java.util.concurrent.CopyOnWriteArrayList;

/** Uses only sessions created inside the scoped YouTube process; no privileged session enumeration. */
final class PlaybackBridge {
    private static final CopyOnWriteArrayList<WeakReference<MediaSession>> sessions = new CopyOnWriteArrayList<>();

    static void track(MediaSession session) {
        for (WeakReference<MediaSession> ref : sessions) {
            MediaSession old = ref.get();
            if (old == session) return;
            if (old == null) sessions.remove(ref);
        }
        sessions.add(new WeakReference<>(session));
    }
    static MediaController playing(Context context) {
        return local(context, false);
    }
    static MediaController local(Context context, boolean includePaused) {
        for (WeakReference<MediaSession> ref : sessions) {
            MediaSession session = ref.get();
            if (session == null) { sessions.remove(ref); continue; }
            if (!session.isActive()) continue;
            MediaController controller = new MediaController(context, session.getSessionToken());
            PlaybackState state = controller.getPlaybackState();
            if (state != null && (state.getState() == PlaybackState.STATE_PLAYING
                    || (includePaused && state.getState() == PlaybackState.STATE_PAUSED))
                    && controller.getPlaybackInfo() != null
                    && controller.getPlaybackInfo().getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL)
                return controller;
        }
        return null;
    }
    static boolean toggle(Context context) {
        MediaController controller = local(context, true);
        if (controller == null) return false;
        boolean playing = controller.getPlaybackState().getState() == PlaybackState.STATE_PLAYING;
        long action = playing ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY;
        if (!supports(controller, action) && !supports(controller, PlaybackState.ACTION_PLAY_PAUSE)) return false;
        if (playing) controller.getTransportControls().pause();
        else controller.getTransportControls().play();
        return true;
    }
    static void pauseLocal(Context context) {
        MediaController controller = playing(context);
        if (controller != null) controller.getTransportControls().pause();
    }
    static long duration(MediaController controller) {
        MediaMetadata meta = controller.getMetadata();
        return meta == null ? 0 : meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
    }
    static long position(MediaController controller) {
        PlaybackState state = controller.getPlaybackState();
        if (state == null) return 0;
        long position = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING && state.getLastPositionUpdateTime() > 0)
            position += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        return Math.max(0, position);
    }
    static boolean supports(MediaController controller, long action) {
        PlaybackState state = controller.getPlaybackState();
        return state != null && (state.getActions() & action) != 0;
    }
    static boolean canSpeed(MediaController controller) {
        return Build.VERSION.SDK_INT >= 31 && supports(controller, PlaybackState.ACTION_SET_PLAYBACK_SPEED)
                && controller.getPlaybackState().getPlaybackSpeed() > 0;
    }
    static void speed(MediaController controller, float value) {
        if (Build.VERSION.SDK_INT >= 29) controller.getTransportControls().setPlaybackSpeed(value);
    }
}
