package ps.reso.instaeclipse.library.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * A disappearing photo/video unsent before the module kept its copy has no media left. Rebuilt as
 * it was, Instagram draws an empty tile whose tap opens its viewer on nothing. Instead the row is
 * rebuilt as a plain text message with the same identity (item id, sender, time, client context),
 * so it keeps its place and Unsent tag and only says what it was. Pure: no Android, no I/O.
 */
public final class LostMediaPlaceholder {
    private LostMediaPlaceholder() {}

    /** Instagram's stored JSON of a raven/visual item → JSON of a text item, or null. */
    public static String of(String json, Locale locale) {
        if (json == null) return null;
        try {
            JSONObject source = new JSONObject(json);
            String type = source.optString("item_type", "");
            if (!"raven_media".equals(type) && !"visual_media".equals(type)) return null;
            String item = source.optString("item_id", ""), sender = source.optString("user_id", "");
            long time = source.optLong("timestamp", 0L);
            if (item.isEmpty() || sender.isEmpty() || time <= 0) return null;
            JSONObject text = new JSONObject();
            text.put("item_id", item);
            text.put("user_id", source.get("user_id"));
            text.put("timestamp", source.get("timestamp"));
            if (source.has("client_context")) text.put("client_context", source.get("client_context"));
            text.put("item_type", "text");
            text.put("text", label(source, locale));
            return text.toString();
        } catch (JSONException damaged) {
            return null;
        }
    }

    static String label(JSONObject source, Locale locale) {
        JSONObject visual = source.optJSONObject("visual_media");
        if (visual == null) visual = source.optJSONObject("raven_media");
        JSONObject media = visual == null ? null : visual.optJSONObject("media");
        if (media == null) media = visual;
        int kind = media == null ? 0 : media.optInt("media_type", 0);
        String mode = visual == null ? "" : visual.optString("view_mode", "");
        boolean pt = locale != null && "pt".equals(locale.getLanguage());
        String what = kind == 2 ? (pt ? "Vídeo" : "Video") : kind == 1 ? (pt ? "Foto" : "Photo") : (pt ? "Mídia" : "Media");
        String view = "once".equals(mode) ? (pt ? " de visualização única" : " (view once)")
                : "replayable".equals(mode) ? (pt ? " de visualização dupla" : " (view twice)") : "";
        String icon = kind == 2 ? "🎥 " : "📷 ";
        return pt ? icon + what + view + (kind == 2 ? " desenviado antes de ser salvo" : " desenviada antes de ser salva")
                : icon + what + view + " unsent before it could be saved";
    }
}
