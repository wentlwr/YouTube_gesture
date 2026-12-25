package dev.ytgestures;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.Locale;
import static dev.ytgestures.GestureMath.Mode;

final class GestureController {
    private final DoubleTapController doubleTap;
    private final WeakReference<Activity> owner;
    private final SettingsStore settings;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final VideoHitTest video = new VideoHitTest();
    private final float slop, tapSlop, edge;
    private final boolean swipeOrHold;
    private Mode mode = Mode.CANCELLED;
    private boolean claimed, swallow, forwarding;
    private float x, y, brightness, originalSpeed;
    private int width, height, volume, minVolume, maxVolume, lastVolume;
    private long downTime, target;
    private boolean left;
    private AudioManager audio;
    private PlaybackBridge.Target changedSpeed;
    private PlaybackBridge.Seek seek;
    private TextView hud;
    private final Runnable hide = () -> { if (hud != null) hud.setVisibility(View.GONE); };
    private final Runnable hold = this::longPress;
    private final Runnable releaseTap = this::releaseBufferedTap;

    private void releaseBufferedTap() {
        if (!doubleTap.pending()) return;
        Activity activity = owner.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            abort(false);
            return;
        }
        forwarding = true;
        try { doubleTap.release(activity); }
        catch (RuntimeException error) {
            // The timeout runs outside the dispatch hook. A failed replay leaves no host DOWN.
            swallow = true;
            abort(false);
            Module.log(error);
        }
        finally { forwarding = false; }
    }

    GestureController(Activity activity, SettingsStore settings) {
        this.settings = settings;
        owner = new WeakReference<>(activity);
        doubleTap = new DoubleTapController(activity);
        swipeOrHold = settings.enabled(SettingsStore.KEY_BRIGHTNESS)
                || settings.enabled(SettingsStore.KEY_VOLUME) || settings.enabled(SettingsStore.KEY_SEEK)
                || settings.enabled(SettingsStore.KEY_SPEED);
        tapSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        slop = tapSlop * 1.5f;
        edge = 24 * activity.getResources().getDisplayMetrics().density;
    }

    boolean touch(MotionEvent event) {
        Activity activity = owner.get();
        if (activity == null || forwarding) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            finish(false);
            return begin(activity, event);
        }
        boolean terminal = action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP;
        if (swallow) {
            if (terminal) swallow = false;
            return true;
        }
        if (doubleTap.tracking()) {
            forwarding = true;
            boolean buffered = doubleTap.pending();
            boolean consumed;
            try { consumed = doubleTap.touch(activity, event); }
            catch (RuntimeException error) {
                swallow = buffered;
                throw error;
            }
            finally { forwarding = false; }
            if (!doubleTap.pending()) handler.removeCallbacks(releaseTap);
            if (consumed) {
                if (terminal) finish(false);
                return true;
            }
        }
        if (mode == Mode.CANCELLED) return false;
        if (terminal || action == MotionEvent.ACTION_POINTER_DOWN || event.getPointerCount() > 1) {
            boolean consumed = claimed;
            finish(action == MotionEvent.ACTION_UP && event.getPointerCount() == 1);
            swallow = consumed && !terminal;
            return consumed;
        }
        if (action != MotionEvent.ACTION_MOVE) return claimed;
        float dx = event.getX() - x;
        float dy = event.getY() - y;
        if (mode == Mode.PENDING) {
            if (dx * dx + dy * dy > tapSlop * tapSlop) handler.removeCallbacks(hold);
            Mode next = GestureMath.classify(dx, dy, slop, left);
            if (next == Mode.PENDING) return false;
            handler.removeCallbacks(hold);
            if (!prepare(activity, next)) {
                mode = Mode.CANCELLED;
                return false;
            }
            mode = next;
            claim(activity, event);
        }
        switch (mode) {
            case BRIGHTNESS:
                float level = GestureMath.clamp(brightness - dy / (height * .7f), .01f, 1f);
                WindowManager.LayoutParams attrs = activity.getWindow().getAttributes();
                if (attrs.screenBrightness != level) {
                    attrs.screenBrightness = level;
                    activity.getWindow().setAttributes(attrs);
                    show("亮度 " + Math.round(level * 100) + "%");
                }
                break;
            case VOLUME:
                int value = Math.round(GestureMath.clamp(volume - dy / (height * .7f)
                        * (maxVolume - minVolume), minVolume, maxVolume));
                if (value != lastVolume) {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                    lastVolume = value;
                    show("音量 " + Math.round((value - minVolume) * 100f / (maxVolume - minVolume)) + "%");
                }
                break;
            case SEEK:
                long previous = target;
                target = GestureMath.seek(seek.start, dx, width, seek.duration);
                if (target / 1000 != previous / 1000 || previous == -1)
                    show(time(target) + " / " + time(seek.duration));
                break;
            default:
                break;
        }
        return claimed;
    }

    private boolean begin(Activity activity, MotionEvent event) {
        boolean taps = settings.enabled(SettingsStore.KEY_DOUBLE_TAP);
        if ((!swipeOrHold && !taps) || activity.isInPictureInPictureMode()
                || activity.getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE) {
            doubleTap.reset();
            return false;
        }
        View root = activity.getWindow().getDecorView();
        boolean fullscreenTap = taps && NativePlaybackHooks.isFullscreen(root);
        if (!swipeOrHold && !fullscreenTap) {
            doubleTap.reset();
            return false;
        }
        x = event.getX();
        y = event.getY();
        Rect area = video.area(root);
        if (x < 0 || x >= root.getWidth() || y < 0 || y >= root.getHeight()
                || video.onControl((int) x, (int) y)) {
            doubleTap.reset();
            return false;
        }
        // Swipes and holds stay away from the seek bar and system edges. A fullscreen
        // double tap only needs the player layout and an unobstructed point in its window.
        if (swipeOrHold && area != null && x >= area.left + edge && x <= area.right - edge
                && y >= area.top + area.height() * .15f && y <= area.bottom - area.height() * .2f) {
            width = area.width();
            height = area.height();
            left = x < area.centerX();
            downTime = event.getDownTime();
            mode = Mode.PENDING;
        }
        if (fullscreenTap) {
            if (doubleTap.begin(event)) {
                // This DOWN cannot start a speed gesture. Return it if the tap becomes a drag.
                handler.postDelayed(releaseTap, ViewConfiguration.getLongPressTimeout());
                return true;
            }
        } else doubleTap.reset();
        if (mode != Mode.PENDING) return false;
        if (settings.enabled(SettingsStore.KEY_SPEED)) handler.postDelayed(hold, 500);
        return false;
    }

    private boolean prepare(Activity activity, Mode next) {
        switch (next) {
            case BRIGHTNESS:
                if (!settings.enabled(SettingsStore.KEY_BRIGHTNESS) || PlaybackBridge.local(false) == null)
                    return false;
                brightness = activity.getWindow().getAttributes().screenBrightness;
                if (brightness < 0) brightness = Settings.System.getInt(
                        activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
                return true;
            case VOLUME:
                if (!settings.enabled(SettingsStore.KEY_VOLUME) || PlaybackBridge.local(false) == null)
                    return false;
                audio = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
                if (audio == null || audio.isVolumeFixed()) return false;
                maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                minVolume = android.os.Build.VERSION.SDK_INT >= 28
                        ? audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) : 0;
                volume = lastVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                return maxVolume > minVolume;
            case SEEK:
                if (!settings.enabled(SettingsStore.KEY_SEEK)) return false;
                seek = PlaybackBridge.Seek.begin(PlaybackBridge.local(false));
                target = -1;
                return seek != null;
            default:
                return false;
        }
    }

    private void longPress() {
        Activity activity = owner.get();
        if (activity == null || mode != Mode.PENDING || doubleTap.pending()) return;
        try {
            PlaybackBridge.Target media = PlaybackBridge.local(false);
            if (media == null) return;
            originalSpeed = media.restorableSpeed();
            if (originalSpeed <= 0 || originalSpeed == 2f) return;
            media.speed(2f);
            changedSpeed = media;
            mode = Mode.HOLD;
            claim(activity, null);
            show("▶▶ 2.0×");
        } catch (RuntimeException error) {
            abort(false);
            Module.log(error);
        }
    }

    private void claim(Activity activity, MotionEvent source) {
        claimed = true;
        doubleTap.reset();
        MotionEvent cancel = source == null ? MotionEvent.obtain(downTime,
                android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, x, y, 0)
                : MotionEvent.obtain(source);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        forwarding = true;
        try { activity.dispatchTouchEvent(cancel); }
        finally {
            forwarding = false;
            cancel.recycle();
        }
    }

    boolean abort(boolean terminal) {
        boolean consumed = claimed || swallow || doubleTap.pending();
        doubleTap.reset();
        finish(false);
        swallow = consumed && !terminal;
        return consumed;
    }

    void pause() {
        video.clear();
        // The window may still send UP after being paused mid-gesture.
        abort(false);
        handler.removeCallbacks(hide);
        hide.run();
    }

    private void finish(boolean commit) {
        handler.removeCallbacks(hold);
        handler.removeCallbacks(releaseTap);
        PlaybackBridge.Target restore = changedSpeed;
        PlaybackBridge.Seek pending = seek;
        boolean commitSeek = commit && mode == Mode.SEEK && target >= 0;
        changedSpeed = null;
        seek = null;
        audio = null;
        mode = Mode.CANCELLED;
        claimed = swallow = false;
        if (hud != null && hud.getVisibility() == View.VISIBLE) {
            handler.removeCallbacks(hide);
            handler.postDelayed(hide, 650);
        }
        try {
            if (restore != null) restore.speed(originalSpeed);
            if (commitSeek && pending != null) pending.commit(target);
        } catch (RuntimeException error) { Module.log(error); }
    }

    void destroy() {
        pause();
        handler.removeCallbacksAndMessages(null);
        if (hud != null && hud.getParent() instanceof ViewGroup)
            ((ViewGroup) hud.getParent()).removeView(hud);
        hud = null;
    }

    private void show(String message) {
        Activity activity = owner.get();
        if (activity == null) return;
        if (hud == null) {
            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof FrameLayout)) return;
            hud = new TextView(activity);
            hud.setTextColor(0xffffffff);
            hud.setTextSize(18);
            float density = activity.getResources().getDisplayMetrics().density;
            hud.setPadding(Math.round(22 * density), Math.round(12 * density),
                    Math.round(22 * density), Math.round(12 * density));
            android.graphics.drawable.GradientDrawable bubble = new android.graphics.drawable.GradientDrawable();
            bubble.setColor(0xec152039);
            bubble.setCornerRadius(24 * density);
            bubble.setStroke(Math.round(density), 0x354e6a9a);
            hud.setBackground(bubble);
            hud.setElevation(8 * density);
            hud.setClickable(false);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
            ((FrameLayout) content).addView(hud, params);
        }
        hud.setText(message);
        hud.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, 1200);
    }

    private static String time(long value) {
        long seconds = value / 1000;
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }
}
