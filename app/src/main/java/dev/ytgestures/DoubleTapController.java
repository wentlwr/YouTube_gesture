package dev.ytgestures;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** Buffer only the second DOWN. Replay it before passing a rejected tap back to the app. */
final class DoubleTapController {
    private final int slop, doubleSlop;
    private boolean candidate;
    private long lastUp, down;
    private float lastX, lastY, x, y;
    private MotionEvent buffered;

    DoubleTapController(Activity activity) {
        ViewConfiguration config = ViewConfiguration.get(activity);
        slop = config.getScaledTouchSlop();
        doubleSlop = config.getScaledDoubleTapSlop();
    }

    boolean begin(MotionEvent event) {
        discard();
        x = event.getX();
        y = event.getY();
        down = event.getEventTime();
        candidate = true;
        if (PlaybackInteractionPolicy.isDoubleTap(lastUp, down, x - lastX, y - lastY,
                ViewConfiguration.getDoubleTapTimeout(), doubleSlop)) {
            buffered = MotionEvent.obtain(event);
        }
        lastUp = 0;
        return buffered != null;
    }

    boolean tracking() { return candidate; }

    boolean pending() { return buffered != null; }

    boolean touch(Activity activity, MotionEvent event) {
        if (!candidate) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            boolean consumed = pending();
            reset();
            return consumed;
        }
        if (event.getPointerCount() > 1 || action == MotionEvent.ACTION_POINTER_DOWN
                || event.getEventTime() - down >= ViewConfiguration.getLongPressTimeout()
                || Math.hypot(event.getX() - x, event.getY() - y) > slop) {
            release(activity);
            return false;
        }
        if (action != MotionEvent.ACTION_UP) return pending();
        candidate = false;
        if (!pending()) {
            lastUp = event.getEventTime();
            lastX = x;
            lastY = y;
            return false;
        }
        try {
            if (NativePlaybackHooks.isFullscreen(activity.getWindow().getDecorView())
                    && (NativePlaybackHooks.toggle(activity) || PlaybackBridge.toggle())) {
                discard();
                return true;
            }
        } catch (RuntimeException error) {
            Module.log(error);
        }
        release(activity);
        return false;
    }

    void release(Activity activity) {
        candidate = false;
        MotionEvent replay = buffered;
        buffered = null;
        if (replay != null) {
            try { activity.dispatchTouchEvent(replay); }
            finally { replay.recycle(); }
        }
    }

    private void discard() {
        if (buffered != null) buffered.recycle();
        buffered = null;
    }

    void reset() {
        lastUp = 0;
        candidate = false;
        discard();
    }
}
