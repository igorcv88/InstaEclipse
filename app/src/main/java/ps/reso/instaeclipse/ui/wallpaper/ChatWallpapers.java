package ps.reso.instaeclipse.ui.wallpaper;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/**
 * Which wallpaper a chat shows: its own one (per chat, light / dark) or the one for all chats.
 * Light mode uses the light choice only when "separate for light mode" is on.
 * An empty value means nothing was picked: the chat shows the Characters scene when a character
 * is on (Sync with character), else Instagram's background. Anything picked, also Instagram's own
 * ({@link WallpaperSpec#NONE_JSON}), wins until the user picks the Character scene again.
 */
public final class ChatWallpapers {
    private ChatWallpapers() {}

    private static String parsedChats;
    private static JSONObject chats = new JSONObject();

    private static synchronized JSONObject chats() {
        String raw = FeatureFlags.chatWallpaperChats;
        if (raw == null) raw = "";
        if (!raw.equals(parsedChats)) {
            parsedChats = raw;
            try {
                chats = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            } catch (Exception e) {
                chats = new JSONObject();
            }
        }
        return chats;
    }

    public static boolean hasPerChat() { return chats().length() > 0; }

    private static boolean useLight(boolean dark) { return !dark && FeatureFlags.chatWallpaperSplit; }

    /** Saved JSON for this chat and mode ("" = none); a chat without its own uses the all-chats one. */
    @NonNull
    public static String json(@Nullable String threadId, boolean dark) {
        if (threadId != null && !threadId.isEmpty()) {
            JSONObject o = chats().optJSONObject(threadId);
            if (o != null) {
                String s = o.optString(useLight(dark) ? "l" : "d", "");
                if (!s.isEmpty()) return s;
            }
        }
        String s = useLight(dark) ? FeatureFlags.chatWallpaperLight : FeatureFlags.chatWallpaper;
        return s == null ? "" : s;
    }

    /** True when nothing is picked for this chat and mode, so the Characters scene (if on) shows. */
    public static boolean isDefault(@Nullable String threadId, boolean dark) {
        return json(threadId, dark).isEmpty();
    }

    @NonNull
    public static WallpaperSpec get(@Nullable String threadId, boolean dark) {
        return WallpaperSpec.fromJson(json(threadId, dark));
    }

    /** True when this chat has its own wallpaper for this mode. */
    public static boolean hasOwn(@Nullable String threadId, boolean dark) {
        if (threadId == null || threadId.isEmpty()) return false;
        JSONObject o = chats().optJSONObject(threadId);
        return o != null && !o.optString(useLight(dark) ? "l" : "d", "").isEmpty();
    }

    /**
     * Saves {@code spec} for one chat (threadId) or all chats (null) in the current mode's slot.
     * A null spec on a chat removes its own choice so it follows all chats again; on all chats it
     * clears the choice. A NONE spec is saved as a pick of Instagram's own.
     */
    public static synchronized void set(@Nullable String threadId, boolean dark, @Nullable WallpaperSpec spec) {
        String j = spec == null ? "" : spec.isNone() ? WallpaperSpec.NONE_JSON : spec.toJson();
        boolean light = useLight(dark);
        if (threadId == null || threadId.isEmpty()) {
            if (light) FeatureFlags.chatWallpaperLight = j;
            else FeatureFlags.chatWallpaper = j;
        } else {
            try {
                JSONObject all = new JSONObject(chats().toString());
                JSONObject o = all.optJSONObject(threadId);
                if (o == null) o = new JSONObject();
                if (spec == null) o.remove(light ? "l" : "d");
                else o.put(light ? "l" : "d", j);
                if (o.length() == 0) all.remove(threadId);
                else all.put(threadId, o);
                FeatureFlags.chatWallpaperChats = all.length() == 0 ? "" : all.toString();
            } catch (Exception ignored) {}
        }
        SettingsManager.saveAllFlags();
        // a Character scene of a hosted character, or a catalog wallpaper: fetch it if it isn't here
        if (spec != null && (spec.kind == WallpaperSpec.CHARACTER || spec.kind == WallpaperSpec.CATALOG)) {
            ps.reso.instaeclipse.ui.cosmetics.Cosmetics.ensureChosen(SettingsManager.appContext());
        }
    }

    /** Deletes stored pictures no saved choice uses any more. Blocking file work: background thread. */
    public static void prune(Context ctx) {
        Set<String> lib = new HashSet<>(), own = new HashSet<>();
        collect(FeatureFlags.chatWallpaper, lib, own);
        collect(FeatureFlags.chatWallpaperLight, lib, own);
        JSONObject all = chats();
        for (Iterator<String> it = all.keys(); it.hasNext(); ) {
            JSONObject o = all.optJSONObject(it.next());
            if (o == null) continue;
            collect(o.optString("d", ""), lib, own);
            collect(o.optString("l", ""), lib, own);
        }
        WallpaperStore.prune(ctx, lib, own);
    }

    /** Catalog ids of every saved chat wallpaper choice (all chats, light, per chat). */
    public static Set<String> catalogIds() {
        Set<String> ids = new HashSet<>();
        java.util.List<String> all = new java.util.ArrayList<>();
        all.add(FeatureFlags.chatWallpaper);
        all.add(FeatureFlags.chatWallpaperLight);
        JSONObject chats = chats();
        for (Iterator<String> it = chats.keys(); it.hasNext(); ) {
            JSONObject o = chats.optJSONObject(it.next());
            if (o == null) continue;
            all.add(o.optString("d", ""));
            all.add(o.optString("l", ""));
        }
        for (String j : all) {
            WallpaperSpec s = WallpaperSpec.fromJson(j);
            if (s.kind == WallpaperSpec.CATALOG && !s.key.isEmpty()) ids.add(s.key);
        }
        return ids;
    }

    /** Keys of every Character scene chat wallpaper (all chats and per chat, both modes). */
    public static java.util.List<String> characterKeys() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        java.util.List<String> all = new java.util.ArrayList<>();
        all.add(FeatureFlags.chatWallpaper);
        all.add(FeatureFlags.chatWallpaperLight);
        JSONObject chats = chats();
        for (Iterator<String> it = chats.keys(); it.hasNext(); ) {
            JSONObject o = chats.optJSONObject(it.next());
            if (o == null) continue;
            all.add(o.optString("d", ""));
            all.add(o.optString("l", ""));
        }
        for (String j : all) {
            WallpaperSpec s = WallpaperSpec.fromJson(j);
            if (s.kind == WallpaperSpec.CHARACTER) keys.add(s.key);
        }
        return keys;
    }

    private static void collect(String json, Set<String> lib, Set<String> own) {
        WallpaperSpec s = WallpaperSpec.fromJson(json);
        if (s.kind == WallpaperSpec.LIBRARY) lib.add(s.key);
        else if (s.kind == WallpaperSpec.OWN) own.add(s.key);
    }
}
