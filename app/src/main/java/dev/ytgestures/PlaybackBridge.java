package dev.ytgestures;

import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/** Only active local sessions constructed inside the scoped process are eligible. */
final class PlaybackBridge {
    private static final CopyOnWriteArrayList<WeakReference<MediaSession>> sessions =
            new CopyOnWriteArrayList<>();

    static synchronized void track(MediaSession session) {
        sessions.removeIf(ref -> ref.get() == null);
        for (WeakReference<MediaSession> ref : sessions) if (ref.get() == session) return;
        sessions.add(new WeakReference<>(session));
    }

    static synchronized void forget(MediaSession session) {
        sessions.removeIf(ref -> {
            MediaSession old = ref.get();
            return old == null || old == session;
        });
    }

    static final class Target {
        final MediaSession session;
        final MediaController controller;
        final PlaybackState state;

        Target(MediaSession session, MediaController controller, PlaybackState state) {
            this.session = session;
            this.controller = controller;
            this.state = state;
        }

        boolean playing() { return state.getState() == PlaybackState.STATE_PLAYING; }
        boolean supports(long action) { return (state.getActions() & action) != 0; }

        float restorableSpeed() {
            float speed = state.getPlaybackSpeed();
            return Build.VERSION.SDK_INT >= 31 && playing() && Float.isFinite(speed) && speed > 0
                    && supports(PlaybackState.ACTION_SET_PLAYBACK_SPEED) ? speed : 0;
        }

        void speed(float value) {
            if (Build.VERSION.SDK_INT >= 29) controller.getTransportControls().setPlaybackSpeed(value);
        }

        long position() {
            long position = state.getPosition();
            if (position < 0) return PlaybackState.PLAYBACK_POSITION_UNKNOWN;
            long updated = state.getLastPositionUpdateTime();
            if (playing() && updated > 0) {
                long delta = Math.max(0L, SystemClock.elapsedRealtime() - updated);
                position += (long) (delta * state.getPlaybackSpeed());
            }
            return position;
        }
    }

    static Target local(boolean includePaused) {
        Target best = null;
        for (WeakReference<MediaSession> ref : sessions) {
            MediaSession session = ref.get();
            if (session == null) continue;
            try {
                if (!session.isActive()) continue;
                MediaController controller = session.getController();
                PlaybackState state = controller.getPlaybackState();
                if (state == null || (state.getState() != PlaybackState.STATE_PLAYING
                        && !(includePaused && state.getState() == PlaybackState.STATE_PAUSED))) continue;
                if (best != null) {
                    // During handoff the outgoing session can remain active for a few updates.
                    boolean playing = state.getState() == PlaybackState.STATE_PLAYING;
                    if (playing != best.playing()) {
                        if (!playing) continue;
                    } else if (state.getLastPositionUpdateTime() <= best.state.getLastPositionUpdateTime()) {
                        continue;
                    }
                }
                MediaController.PlaybackInfo info = controller.getPlaybackInfo();
                if (info == null || info.getPlaybackType() != MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL)
                    continue;
                best = new Target(session, controller, state);
            } catch (RuntimeException error) {
                // A released session should not prevent checking the remaining ones.
                Module.log(error);
            }
        }
        return best;
    }

    static boolean toggle() {
        Target target = local(true);
        if (target == null) return false;
        long action = target.playing() ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY;
        if (!target.supports(action | PlaybackState.ACTION_PLAY_PAUSE)) return false;
        if (target.playing()) target.controller.getTransportControls().pause();
        else target.controller.getTransportControls().play();
        return true;
    }

    static void pauseLocal() {
        Target target = local(false);
        if (target != null) target.controller.getTransportControls().pause();
    }

    /** Keep a seek tied to the session and media item where the gesture started. */
    static final class Seek {
        private final MediaSession session;
        private final String id;
        private final long queueId;
        final long start, duration;

        private Seek(Target target, MediaMetadata metadata, long position) {
            session = target.session;
            id = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
            queueId = target.state.getActiveQueueItemId();
            duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
            start = Math.min(position, duration);
        }

        static Seek begin(Target target) {
            if (target == null || !target.playing() || !target.supports(PlaybackState.ACTION_SEEK_TO))
                return null;
            long position = target.position();
            if (position < 0) return null;
            MediaMetadata metadata = target.controller.getMetadata();
            if (metadata == null || metadata.getLong(MediaMetadata.METADATA_KEY_DURATION) <= 0)
                return null;
            return new Seek(target, metadata, position);
        }

        void commit(long position) {
            Target target = local(false);
            if (target == null || target.session != session) return;
            Seek current = begin(target);
            if (current != null && current.duration == duration && queueId == current.queueId
                    && Objects.equals(id, current.id)) target.controller.getTransportControls().seekTo(position);
        }
    }
}
