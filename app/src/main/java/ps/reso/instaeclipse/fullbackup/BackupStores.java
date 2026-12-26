package ps.reso.instaeclipse.fullbackup;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import ps.reso.instaeclipse.fullbackup.TableDump.Table;

/**
 * Everything InstaEclipse keeps, on both sides: in its own app and inside Instagram. A new store has
 * to be added here to be part of the full backup.
 *
 * <p>Left out on purpose: Instagram's own files (session, messages, cookies), the passcode of the
 * locks, which Instagram copies are trusted, the key of the patcher (it has a backup of its own),
 * logs, crash reports and caches.</p>
 */
final class BackupStores {
    private BackupStores() { }

    /** Folders of files that never change once written: a file the phone already has is kept. */
    static final List<String> APP_FOLDERS = Arrays.asList("locked", "ie_wallpapers", "ie_cosmetics");
    static final List<String> IG_FOLDERS = Arrays.asList("ie_unsent_media", "ie_history/previews",
            "ie_stories", "ie_instants", "ie_wallpapers", "ie_cosmetics");

    static final String CHARACTER = "character_picture";
    static final String FONT = "ie_custom_font.ttf", EMOJI = "ie_custom_emoji.ttf";
    static final String COSMETICS_INDEX = "ie_cosmetics/installed.json";
    static final String STORY_INDEX = "ie_story_cache.json", INSTANT_INDEX = "ie_instant_history.json";
    static final String UNSENT_EVENTS = "ie_unsent_events.json";
    /** Only for the very Instagram version it was made on: the numbers in it mean something else in another. */
    static final String CONFIG = "mobileconfig/mc_overrides.json";

    private static final Set<String> APP_FILES = Collections.singleton(CHARACTER);
    private static final Set<String> IG_FILES = new HashSet<>(Arrays.asList(CHARACTER, FONT, EMOJI, CONFIG,
            STORY_INDEX, INSTANT_INDEX, UNSENT_EVENTS, "ie_hidden_threads_v2.json", "ie_thread_names.json",
            "ie_post_counts.json", "ie_read_receipt_whitelist.json"));

    static final List<String> APP_PREFS = Arrays.asList("analyzer_settings", "ie_appearance");
    static final List<String> IG_PREFS = Arrays.asList("ie_pinned_chats", "ie_alert_people", "ie_chat_sounds",
            "ie_download_collections", "ie_story_viewer_controls", "ie_view_once_seen_after_keep");

    /** Whether {@code path}, below the side's files folder, is a file of ours that a backup may carry. */
    static boolean isFile(boolean instagram, String path) {
        if (!safe(path) || path.endsWith(".part") || path.endsWith(".tmp") || path.endsWith(".bak")) return false;
        if ((instagram ? IG_FILES : APP_FILES).contains(path)) return true;
        for (String folder : instagram ? IG_FOLDERS : APP_FOLDERS) {
            if (path.startsWith(folder + "/") && path.length() > folder.length() + 1) return true;
        }
        return instagram && path.indexOf('/') < 0 && path.endsWith(".json")
                && (path.startsWith("ie_watch_") || path.startsWith("ie_watchlist_") || path.startsWith("ie_followers_history_"))
                || instagram && path.equals("ie_watchlist_self");
    }

    /** No way out of the files folder, whatever a file claims. */
    static boolean safe(String path) {
        if (path == null || path.isEmpty() || path.length() > 400 || path.startsWith("/")) return false;
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf('\\') >= 0) return false;
            for (int i = 0; i < part.length(); i++) if (Character.isISOControl(part.charAt(i))) return false;
        }
        return true;
    }

    /** Every file of ours below {@code root}, small stores first. */
    static List<String> files(boolean instagram, File root) {
        List<String> out = new ArrayList<>();
        File[] top = root.listFiles();
        if (top != null) {
            Arrays.sort(top);
            for (File f : top) if (f.isFile() && isFile(instagram, f.getName())) out.add(f.getName());
        }
        if (instagram && new File(root, CONFIG).isFile()) out.add(CONFIG);
        for (String folder : instagram ? IG_FOLDERS : APP_FOLDERS) walk(instagram, new File(root, folder), folder, out, 0);
        return out;
    }

    private static void walk(boolean instagram, File dir, String path, List<String> out, int depth) {
        File[] all = depth > 8 ? null : dir.listFiles();
        if (all == null) return;
        Arrays.sort(all);
        for (File f : all) {
            String child = path + "/" + f.getName();
            if (f.isDirectory()) walk(instagram, f, child, out, depth + 1);
            else if (f.isFile() && isFile(instagram, child)) out.add(child);
        }
    }

    // ---- databases ----

    static List<Table> mirror() {
        return Arrays.asList(
                new Table("threads").key("account_key", "thread_key").fill("title", "participants_json"),
                new Table("messages").key("account_key", "thread_key", "item_id")
                        .fill("unsent_at", "edited_at", "client_context"),
                new Table("revisions").key("account_key", "thread_key", "item_id", "json_sha"),
                new Table("unsent_events").key("account_key", "thread_key", "item_id", "sender_id"));
    }

    /** What the media library knows beside the files: which messages had media and how far it read. */
    static List<Table> libraryCoverage() {
        String[] account = {"package_name", "account_key"};
        return Arrays.asList(
                new Table("accounts").omit("id").key(account),
                new Table("direct_items").omit("id").ref("account_id", "accounts", account)
                        .key("account_id", "thread_key", "message_key", "from_me"),
                new Table("direct_threads").ref("account_id", "accounts", account).key("account_id", "thread_key"));
    }

    static List<Table> mediaCenter(File files) {
        return Arrays.asList(
                // The address to try a failed download again is signed and gone in hours.
                new Table("items").omit("id", "retry", "retry_until").key("name").max("favourite")
                        .fix("locked_path", here(files)),
                new Table("meta").key("pk"),
                new Table("pictures").key("author"),
                new Table("collections").omit("id").key("name"),
                new Table("collection_items").ref("coll", "collections", "name").ref("item", "items", "name").key("coll", "item"));
    }

    static List<Table> analyzer() {
        return Arrays.asList(
                new Table("accounts").key("account").fill("username", "pic"),
                // A list the phone has is newer; old people in it would look like they still follow.
                new Table("people").scope("account", "list").key("account", "list", "uid"),
                new Table("lists").key("account", "list"),
                new Table("events").omit("id").key("account", "ts", "type", "uid", "detail"),
                new Table("counts").key("account", "ts", "followers", "following"),
                new Table("keep").key("account", "uid"),
                new Table("log").omit("id").key("account", "ts", "kind", "list", "result"));
    }

    static List<Table> unsent() {
        return Collections.singletonList(new Table("history").omit("n").key("event", "thread", "item", "body")
                .match("account", "thread", "item", "sender").fill("json", "media"));
    }

    static List<Table> history() {
        return Collections.singletonList(new Table("seen").key("account", "key")
                .fill("user", "highlight").min("first").max("last", "count"));
    }

    // ---- files that name other files, or grow ----

    /** A path in the backup's files folder, in this phone's. */
    static UnaryOperator<Object> here(File files) {
        return path -> path instanceof String ? relocate((String) path, files) : path;
    }

    static String relocate(String path, File files) {
        int at = path.indexOf("/files/");
        String rest = at < 0 ? null : path.substring(at + 7);
        return rest != null && safe(rest) ? new File(files, rest).getPath() : path;
    }

    /** Whether the phone's copy of {@code path} is completed from the backup rather than replaced by it. */
    static boolean merged(String path) {
        return path.equals(STORY_INDEX) || path.equals(INSTANT_INDEX) || path.equals(UNSENT_EVENTS) || path.equals(COSMETICS_INDEX);
    }

    static String merge(String path, String phone, String backup, File files) throws JSONException {
        if (path.equals(COSMETICS_INDEX)) return mergeItems(phone, backup);
        return path.equals(UNSENT_EVENTS) ? mergeRows(phone, backup, "i", "t", files) : mergeRows(phone, backup, "id", "at", files);
    }

    /** Rows of both, oldest first; the phone's where both have one. */
    private static String mergeRows(String phone, String backup, String id, String time, File files) throws JSONException {
        List<JSONObject> rows = new ArrayList<>();
        Set<String> have = new HashSet<>();
        for (String side : new String[]{phone, backup}) {
            if (side == null) continue;
            JSONArray all = new JSONArray(side);
            for (int i = 0; i < all.length(); i++) {
                JSONObject row = all.getJSONObject(i);
                if (!have.add(row.optString(id))) continue;
                if (side == backup && row.has("path")) row.put("path", relocate(row.getString("path"), files));
                rows.add(row);
            }
        }
        rows.sort((a, b) -> Long.compare(a.optLong(time), b.optLong(time)));
        JSONArray out = new JSONArray();
        for (JSONObject row : rows) out.put(row);
        return out.toString();
    }

    private static String mergeItems(String phone, String backup) throws JSONException {
        JSONObject from = new JSONObject(backup), to = phone == null ? new JSONObject() : new JSONObject(phone);
        JSONObject items = to.optJSONObject("items"), more = from.optJSONObject("items");
        if (items == null) to.put("items", items = new JSONObject());
        if (more != null) for (Iterator<String> it = more.keys(); it.hasNext(); ) {
            String id = it.next();
            if (!items.has(id)) items.put(id, more.get(id));
        }
        return to.toString();
    }
}
