package dev.ytgestures;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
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
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaController media;
    private Mode mode = Mode.CANCELLED;
    private boolean tracking, claimed, swallow, dispatchingCancel, speedChanged;
    private float x, y, brightness, volume, originalSpeed;
    private int rootX, rootY;
    private long start, target, duration;
    private Rect area;
    private TextView hud;
    private final Runnable hide = () -> { if (hud != null) hud.setVisibility(View.GONE); };
    private final Runnable hold = this::longPress;

    GestureController(Activity activity) {
        owner = new WeakReference<>(activity);
        doubleTap = new DoubleTapController(activity);
    }

    boolean touch(MotionEvent event) {
        if (dispatchingCancel) return false;
        Activity activity = owner.get();
        if (activity == null) return false;
        int action = event.getActionMasked();
        boolean doubleConsumed = doubleTap.touch(event);
        if (doubleConsumed && action != MotionEvent.ACTION_DOWN) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) finish(false);
            return true;
        }

        // Once we sent CANCEL to the app, consume the rest of that pointer stream.
        // A new DOWN starts a completely new stream.
        if (swallow) {
            if (action == MotionEvent.ACTION_DOWN) {
                swallow = false;
            } else {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) swallow = false;
                return true;
            }
        }

        if (action == MotionEvent.ACTION_DOWN) {
            finish(false);
            View root = activity.getWindow().getDecorView();
            int[] location = new int[2];
            root.getLocationOnScreen(location);
            rootX = location[0];
            rootY = location[1];
            area = videoArea(root);
            media = PlaybackBridge.playing(activity);
            if (activity.getResources().getConfiguration().orientation != Configuration.ORIENTATION_LANDSCAPE
                    || media == null || area == null || activity.isInPictureInPictureMode()) return doubleConsumed;
            x = event.getRawX();
            y = event.getRawY();
            float edge = 24 * activity.getResources().getDisplayMetrics().density;
            if (x < area.left + edge || x > area.right - edge
                    || y < area.top + area.height() * .15f || y > area.bottom - area.height() * .2f
                    || onControl(root, (int) x, (int) y)) return doubleConsumed;
            tracking = true;
            mode = Mode.PENDING;
            brightness = activity.getWindow().getAttributes().screenBrightness;
            if (brightness < 0) brightness = Settings.System.getInt(
                    activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
            AudioManager audio = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
            volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            start = PlaybackBridge.position(media);
            target = start;
            duration = PlaybackBridge.duration(media);
            if (SettingsStore.isEnabled(activity, SettingsStore.KEY_SPEED))
                handler.postDelayed(hold, 500);
            return doubleConsumed;
        }
        if (!tracking) return false;

        if (action == MotionEvent.ACTION_POINTER_DOWN || event.getPointerCount() > 1) {
            boolean consumed = claimed;
            if (claimed) {
                swallow = true;
                finish(false, true);
            } else {
                finish(false, false);
            }
            return consumed;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            boolean consumed = claimed;
            finish(false, false);
            return consumed;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = event.getRawX() - x;
            float dy = event.getRawY() - y;
            float slop = ViewConfiguration.get(activity).getScaledTouchSlop() * 1.5f;
            if (Math.hypot(dx, dy) >= slop) handler.removeCallbacks(hold);
            if (mode == Mode.PENDING) {
                mode = GestureMath.classify(dx, dy, slop, x < area.centerX());
                if (mode != Mode.PENDING && !SettingsStore.isEnabled(activity, mode)) {
                    // Disabled features leave the stream to YouTube's native gesture handling.
                    mode = Mode.CANCELLED;
                } else if (mode != Mode.PENDING) {
                    claim(event);
                    if (mode == Mode.SEEK && (duration <= 0
                            || !PlaybackBridge.supports(media, PlaybackState.ACTION_SEEK_TO))) {
                        mode = Mode.CANCELLED;
                        show("此视频未开放进度控制");
                    }
                }
            }
            switch (mode) {
                case BRIGHTNESS:
                    float level = GestureMath.clamp(
                            brightness - dy / (area.height() * .7f), .01f, 1f);
                    WindowManager.LayoutParams attrs = activity.getWindow().getAttributes();
                    attrs.screenBrightness = level;
                    activity.getWindow().setAttributes(attrs);
                    show("亮度 " + Math.round(level * 100) + "%");
                    break;
                case VOLUME:
                    AudioManager audio = (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE);
                    int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int min = android.os.Build.VERSION.SDK_INT >= 28
                            ? audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) : 0;
                    int value = Math.round(GestureMath.clamp(
                            volume - dy / (area.height() * .7f) * max, min, max));
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0);
                    show("音量 " + (max == 0 ? 0 : Math.round(value * 100f / max)) + "%");
                    break;
                case SEEK:
                    target = GestureMath.seek(start, dx, area.width(), duration);
                    show(time(target) + " / " + time(duration));
                    break;
                default:
                    break;
            }
        }
        boolean consumed = claimed;
        if (action == MotionEvent.ACTION_UP) finish(true);
        return consumed;
    }

    private void longPress() {
        if (!tracking || mode != Mode.PENDING || media == null) return;
        try {
            if (!PlaybackBridge.canSpeed(media)) {
                show("未开放倍速接口，保留原生长按");
                return;
            }
            originalSpeed = media.getPlaybackState().getPlaybackSpeed();
            speedChanged = true;
            PlaybackBridge.speed(media, 2f);
            mode = Mode.HOLD;
            claim(null);
            show("▶▶ 2.0×");
        } catch (RuntimeException error) {
            finish(false);
            Module.log(error);
        }
    }

    private void claim(MotionEvent source) {
        if (claimed) return;
        claimed = true;
        Activity activity = owner.get();
        if (activity == null) return;
        MotionEvent cancel;
        if (source == null) {
            long now = android.os.SystemClock.uptimeMillis();
            cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL,
                    x - rootX, y - rootY, 0);
        } else {
            cancel = MotionEvent.obtain(source);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
        }
        dispatchingCancel = true;
        try {
            // Deliver CANCEL through Activity.dispatchTouchEvent so Activity-level
            // GestureDetectors see the same cancellation as the child view.
            activity.dispatchTouchEvent(cancel);
        } finally {
            dispatchingCancel = false;
            cancel.recycle();
        }
    }

    void resetTaps() { doubleTap.reset(); }
    void finish(boolean commit) { finish(commit, false); }

    private void finish(boolean commit, boolean keepSwallow) {
        handler.removeCallbacks(hold);
        try {
            if (commit && mode == Mode.SEEK && media != null)
                media.getTransportControls().seekTo(target);
        } finally {
            try {
                if (speedChanged && media != null) PlaybackBridge.speed(media, originalSpeed);
            } finally {
                speedChanged = false;
                tracking = false;
                claimed = false;
                mode = Mode.CANCELLED;
                media = null;
                if (!keepSwallow) swallow = false;
                handler.removeCallbacks(hide);
                handler.postDelayed(hide, 650);
            }
        }
    }

    void destroy() {
        try {
            finish(false);
        } finally {
            handler.removeCallbacksAndMessages(null);
            if (hud != null && hud.getParent() instanceof ViewGroup)
                ((ViewGroup) hud.getParent()).removeView(hud);
            hud = null;
        }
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

    static Rect videoArea(View view) {
        Rect best = null;
        if (view instanceof SurfaceView || view instanceof TextureView) {
            Rect rect = new Rect();
            if (view.getGlobalVisibleRect(rect) && rect.width() > rect.height()) best = rect;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                Rect child = videoArea(group.getChildAt(i));
                if (child != null && (best == null
                        || (long) child.width() * child.height() > (long) best.width() * best.height()))
                    best = child;
            }
        }
        return best;
    }

    private boolean onControl(View view, int px, int py) {
        if (view == hud || view.getVisibility() != View.VISIBLE) return false;
        Rect rect = new Rect();
        if (!view.getGlobalVisibleRect(rect) || !rect.contains(px, py)) return false;
        if (view instanceof android.widget.Button || view instanceof android.widget.ImageButton
                || view instanceof android.widget.SeekBar || view instanceof android.widget.EditText) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                if (onControl(group.getChildAt(i), px, py)) return true;
        }
        return false;
    }
}
