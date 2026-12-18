package dev.ytgestures;

import android.app.Activity;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.lang.ref.WeakReference;

/** Leaves the first tap/native single-tap controls intact; owns the second pointer stream. */
final class DoubleTapController {
    private final WeakReference<Activity> owner;
    private boolean enabled, candidate, second, ownsStream;
    private long lastUp, down;
    private float lastX, lastY, x, y;

    DoubleTapController(Activity activity) {
        owner = new WeakReference<>(activity);
        enabled = SettingsStore.isEnabled(activity, SettingsStore.KEY_DOUBLE_TAP);
    }

    boolean touch(MotionEvent event) {
        Activity activity = owner.get();
        if (!enabled || activity == null) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            candidate = second = ownsStream = false;
            android.view.View root = activity.getWindow().getDecorView();
            Rect area = new Rect();
            boolean full = NativePlaybackHooks.isFullscreen(root);
            if (activity.isInPictureInPictureMode() || !full
                    || !root.getGlobalVisibleRect(area)
                    || !area.contains((int) event.getRawX(), (int) event.getRawY())) {
                lastUp = 0;
                return false;
            }
            x = event.getRawX(); y = event.getRawY(); down = event.getEventTime();
            candidate = true;
            second = PlaybackInteractionPolicy.isDoubleTap(lastUp, down, x - lastX, y - lastY,
                    ViewConfiguration.getDoubleTapTimeout(), ViewConfiguration.get(activity).getScaledDoubleTapSlop());
            ownsStream = second;
            if (second) lastUp = 0;
        } else if (action == MotionEvent.ACTION_MOVE) {
            float slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            if (Math.hypot(event.getRawX() - x, event.getRawY() - y) > slop) {
                candidate = false;
                lastUp = 0;
            }
        } else if (action == MotionEvent.ACTION_POINTER_DOWN || event.getPointerCount() > 1) {
            candidate = false; lastUp = 0;
        } else if (action == MotionEvent.ACTION_UP) {
            boolean consumed = ownsStream;
            if (candidate && event.getEventTime() - down < ViewConfiguration.getLongPressTimeout()) {
                if (second) {
                    if (!NativePlaybackHooks.toggle(activity)) PlaybackBridge.toggle(activity);
                } else { lastUp = event.getEventTime(); lastX = x; lastY = y; }
            } else lastUp = 0;
            candidate = second = ownsStream = false;
            return consumed;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            boolean consumed = ownsStream;
            reset();
            return consumed;
        }
        return ownsStream;
    }

    void reset() { lastUp = 0; candidate = second = ownsStream = false; }
}
