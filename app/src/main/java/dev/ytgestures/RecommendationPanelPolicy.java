package dev.ytgestures;

final class RecommendationPanelPolicy {
    private RecommendationPanelPolicy() { }

    // IDs confirmed in official YouTube 21.35.442 base.apk resources.
    static boolean isPanelName(String name) {
        if (name == null) return false;
        switch (name) {
            case "fullscreen_engagement_element_container":
            case "fullscreen_watch_next_chips":
            case "full_screen_end_screen":
            case "related_endscreen_results":
            case "suggested_videos_list":
            case "suggested_videos_header":
            case "suggested_videos_header_modern_type":
            case "suggested_videos_companion_card":
            case "suggested_videos_companion_card_stub":
            case "autonav_preview_stub":
            case "autonav_title":
            case "autonav_video":
            case "related_chip_cloud":
            case "related_chip_cloud_container":
                return true;
            default:
                return false;
        }
    }

    static boolean isFullscreenMarkerName(String name) {
        return "fullscreen_mode_container".equals(name);
    }
}
