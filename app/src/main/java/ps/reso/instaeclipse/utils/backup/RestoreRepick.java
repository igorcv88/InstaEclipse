package ps.reso.instaeclipse.utils.backup;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperSpec;
import ps.reso.instaeclipse.utils.i18n.I18n;

/**
 * A backup holds settings, not files: a restored choice that points at a picked file (custom font,
 * emoji font, own chat wallpaper, "Your picture") stays chosen, but works only once that file is
 * picked again. This names the ones whose file is not here, so the restore can say so.
 */
public final class RestoreRepick {

    public enum Item { FONT, EMOJI, WALLPAPER, PICTURE }

    /** Where the files are: each process answers for what it can see. */
    public interface Files {
        boolean font();
        boolean emoji();
        /** An own chat wallpaper file (name as saved in the wallpaper choice). */
        boolean ownWallpaper(String name);
        /** The "Your picture" file. */
        boolean picture();
    }

    /** Chat wallpaper settings that can hold an own picture. */
    static final String[] WALLPAPER_KEYS = {"chatWallpaper", "chatWallpaperLight", "chatWallpaperChats"};

    private RestoreRepick() { }

    /** The restored choices whose file is missing, in menu order. */
    public static List<Item> missing(Map<String, ?> restored, Files files) {
        List<Item> out = new ArrayList<>();
        if (Boolean.TRUE.equals(restored.get("customFontEnabled")) && !files.font()) out.add(Item.FONT);
        if (Boolean.TRUE.equals(restored.get("customEmojiEnabled")) && !files.emoji()) out.add(Item.EMOJI);
        for (String name : ownWallpapers(restored)) {
            if (!files.ownWallpaper(name)) {
                out.add(Item.WALLPAPER);
                break;
            }
        }
        Object picture = restored.get("characterPicture");
        if (picture instanceof Integer && (Integer) picture != 0 && !files.picture()) out.add(Item.PICTURE);
        return out;
    }

    /** File names of the own chat wallpapers in these settings (all chats, light, per chat). */
    public static Set<String> ownWallpapers(Map<String, ?> prefs) {
        Set<String> out = new LinkedHashSet<>();
        addOwn(prefs.get("chatWallpaper"), out);
        addOwn(prefs.get("chatWallpaperLight"), out);
        Object chats = prefs.get("chatWallpaperChats");
        if (chats instanceof String && !((String) chats).isEmpty()) {
            try {
                JSONObject all = new JSONObject((String) chats);
                for (Iterator<String> it = all.keys(); it.hasNext(); ) {
                    JSONObject o = all.optJSONObject(it.next());
                    if (o == null) continue;
                    addOwn(o.optString("d", ""), out);
                    addOwn(o.optString("l", ""), out);
                }
            } catch (Exception ignored) { /* a broken map shows Instagram's background, nothing to pick */ }
        }
        return out;
    }

    /** The items' names for a message, joined the way the language lists things (both processes). */
    public static String names(android.content.Context ctx, List<Item> items) {
        StringBuilder out = new StringBuilder();
        for (Item item : items) {
            if (out.length() > 0) out.append(I18n.t(ctx, R.string.restore_repick_join));
            int name;
            switch (item) {
                case FONT: name = R.string.restore_repick_font; break;
                case EMOJI: name = R.string.restore_repick_emoji; break;
                case WALLPAPER: name = R.string.restore_repick_wallpaper; break;
                default: name = R.string.restore_repick_picture; break;
            }
            out.append(I18n.t(ctx, name));
        }
        return out.toString();
    }

    private static void addOwn(Object json, Set<String> out) {
        if (!(json instanceof String)) return;
        WallpaperSpec s = WallpaperSpec.fromJson((String) json);
        if (s.kind == WallpaperSpec.OWN && !s.key.isEmpty()) out.add(s.key);
    }
}
