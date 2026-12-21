package ps.reso.instaeclipse.utils.ghost;

/**
 * Event descriptions never imply a retained attachment or a confirmed reason for removal, and never
 * carry raw payload strings. Every verified removal gets a row: an unrecognized type is described
 * generically instead of being dropped (a dropped row also lost its Unsent tag).
 */
public final class HistoryBody {
    /** Kind stored for a verified removal whose content could not be serialized. */
    public static final String UNAVAILABLE = "unavailable";

    private HistoryBody() {}
    public static String describe(String kind, String text) {
        if (kind == null || kind.isEmpty()) return null;
        return switch (kind) {
            case "text" -> text == null || text.isEmpty() ? null : text;
            case "media_share", "xma_media_share" -> "[Shared post]";
            case "clip", "clips", "xma_clip", "xma_clips_share" -> "[Shared Reel]";
            case "media" -> "[Media]";
            case "raven_media", "visual_media", "expiring_media" -> "[Temporary media]";
            case "voice_media" -> "[Voice message]";
            case "animated_media" -> "[GIF]";
            case "link" -> text == null || text.isEmpty() ? "[Link]" : text;
            case "reel_share", "story_share", "xma_story_share", "xma_reel_share" -> "[Story]";
            case "like" -> "[Like]";
            case "legacy" -> text;
            case UNAVAILABLE -> "[Message unavailable]";
            default -> "[Message]";
        };
    }
}
