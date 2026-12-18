package dev.ytgestures;

final class NativePlaybackPolicy {
    private NativePlaybackPolicy() { }
    static int destination(boolean enabled, int requested) {
        return enabled && requested == 2 ? 0 : requested;
    }
    static int toggleAction(String state) {
        if ("PLAYING".equals(state)) return -1;
        if ("PAUSED".equals(state)) return 1;
        return 0;
    }
    static boolean isFullscreen(int state) { return state == 3; }
}
