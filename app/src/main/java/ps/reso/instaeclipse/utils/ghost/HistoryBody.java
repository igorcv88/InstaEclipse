package ps.reso.instaeclipse.utils.ghost;

/** Event descriptions never imply a retained attachment or a confirmed reason for removal. */
public final class HistoryBody {
    private HistoryBody() {}
    public static String describe(String kind, String text) {
        if (kind == null) return null;
        return switch (kind) {
            case "text" -> text == null || text.isEmpty() ? null : text;
            case "media_share", "xma_media_share" -> "[Shared post unavailable]";
            case "clip", "clips", "xma_clip" -> "[Reel unavailable]";
            case "media" -> "[Media unavailable]";
            case "raven_media", "visual_media" -> "[Visual media event · content unavailable]";
            default -> null;
        };
    }
}
