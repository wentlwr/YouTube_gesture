package dev.ytgestures;

/** Android-independent gesture policy. */
public final class GestureMath {
    public enum Mode { PENDING, BRIGHTNESS, VOLUME, SEEK, HOLD, CANCELLED }
    private GestureMath() {}

    public static Mode classify(float dx, float dy, float slop, boolean left) {
        if (Math.max(Math.abs(dx), Math.abs(dy)) < slop) return Mode.PENDING;
        if (Math.abs(dx) > Math.abs(dy) * 1.25f) return Mode.SEEK;
        if (Math.abs(dy) > Math.abs(dx) * 1.25f)
            return left ? Mode.BRIGHTNESS : Mode.VOLUME;
        return Mode.PENDING;
    }
    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
    public static long seek(long start, float dx, float width, long duration) {
        if (start < 0 || duration <= 0 || width <= 0) return start;
        // A full-width swipe seeks up to 120 seconds, or the whole shorter clip.
        long delta = (long) (dx / width * Math.min(duration, 120_000L));
        return Math.max(0, Math.min(duration, start + delta));
    }
}
