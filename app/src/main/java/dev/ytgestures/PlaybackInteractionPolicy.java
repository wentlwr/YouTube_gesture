package dev.ytgestures;

final class PlaybackInteractionPolicy {
    private PlaybackInteractionPolicy() { }
    static boolean isDoubleTap(long previousUp, long down, float dx, float dy,
                               long timeout, float distance) {
        return previousUp > 0 && down >= previousUp && down - previousUp <= timeout
                && dx * dx + dy * dy <= distance * distance;
    }
    static boolean stopInBackground(boolean enabled, boolean changingConfiguration) {
        return enabled && !changingConfiguration;
    }
}
