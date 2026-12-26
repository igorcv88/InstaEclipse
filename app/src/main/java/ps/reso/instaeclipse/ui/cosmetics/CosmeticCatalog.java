package ps.reso.instaeclipse.ui.cosmetics;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.update.CosmeticsHttp;

/**
 * The hosted cosmetics (cosmetics/catalog.json next to the updates, format in
 * docs/COSMETICS-CATALOG.md, the checks in docs/COSMETICS-APP.md). The list and its previews are
 * fetched over HTTPS through the update client and cached in Instagram's cache folder
 * ({@code ie_cosmetics}); downloads are kept by {@link CosmeticStore}. Every item is checked here
 * before anything uses it: a broken item is skipped, the rest still show. All network methods
 * block: call them off the main thread.
 */
public final class CosmeticCatalog {
    static final String TAG = "(InstaEclipse | Cosmetics) ";

    public static final String WALL_STATIC = "wallpaper.static";
    public static final String WALL_MOVING = "wallpaper.moving";
    public static final String WALL_LIVE = "wallpaper.live";
    public static final String RING = "ring";
    public static final String CHAT = "chatscene";
    public static final String STORYBAR = "storybar";
    public static final String TYPING = "typingdots";
    public static final String PACK = "pack";
    static final List<String> KINDS = Collections.unmodifiableList(Arrays.asList(
            WALL_STATIC, WALL_MOVING, WALL_LIVE, RING, CHAT, STORYBAR, TYPING, PACK));

    public static final String ORIGINAL = "Eclipse Mods original";
    static final List<String> LICENCES = Collections.unmodifiableList(Arrays.asList(
            "SIL OFL 1.1", "Apache 2.0", "MIT", "CC BY 4.0", "CC BY-SA 4.0", "Ubuntu Font Licence", ORIGINAL));

    public static final int CATALOG_MAX = 512 * 1024;
    public static final int ITEMS_MAX = 500;
    public static final long STATIC_MAX = 8L * 1024 * 1024;
    public static final long MOVING_MAX = 24L * 1024 * 1024;
    public static final long SHADER_MAX = 64L * 1024;
    public static final long PACK_MAX = 24L * 1024 * 1024;
    public static final long TEXTURE_MAX = 2L * 1024 * 1024;
    public static final long PREVIEW_MAX = 512L * 1024;
    public static final long LICENCE_MAX = 64L * 1024;
    public static final int SIDE_MAX = 4096;
    public static final int TEXTURE_SIDE_MAX = 2048;
    public static final long VIDEO_MS_MAX = 30_500;
    static final int PREVIEW_PX = 512;

    public static final String SAFE_PATH = "^[a-z]+/[A-Za-z0-9]+-[0-9a-f]{8}(-[a-z0-9]+)?\\.[a-z0-9]+$";
    static final Pattern SAFE = Pattern.compile(SAFE_PATH);
    static final Pattern ID = Pattern.compile("^[A-Za-z0-9]{1,48}$");
    static final Pattern TAG_RE = Pattern.compile("^[a-z0-9 -]{1,20}$");
    static final Pattern FILE_KEY = Pattern.compile("^[a-z0-9_]{1,24}$");
    static final Pattern SHA = Pattern.compile("^[0-9a-f]{64}$");
    static final Pattern VERSION = Pattern.compile("^[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}$");
    static final Pattern IMAGE_NAME = Pattern.compile("^iImage[0-3]$");

    // Same lists as the fonts tab (livepage fonts.py BANNED / BANNED_WORDS): no brand or proprietary art.
    static final String[] BANNED = {"apple color emoji", "apple inc", "samsung", "segoe ui emoji",
            "microsoft corporation. all rights reserved"};
    static final Pattern BANNED_WORDS = Pattern.compile(
            "\\b(apple|ios|macos|iphone|ipados|samsung|one ?ui|whatsapp|facebook|huawei|emojione ?2|joypixels|htc|lg ?emoji)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final long FRESH_MS = 5L * 60 * 1000;

    /** One entry of an item's {@code files}. */
    public static final class FileRef {
        public final String key, path, sha256;
        public final long size;

        FileRef(String key, String path, String sha256, long size) {
            this.key = key;
            this.path = path;
            this.sha256 = sha256;
            this.size = size;
        }

        /** "wallpaper", "shader", ... (the part before the slash). */
        public String folder() { return path.substring(0, path.indexOf('/')); }

        /** The file name after the folder. */
        public String name() { return path.substring(path.indexOf('/') + 1); }

        /** Lower-case extension without the dot. */
        public String ext() { return path.substring(path.lastIndexOf('.') + 1); }
    }

    /** One checked catalog item. */
    public static final class Item {
        public final String id, kind, title, author, licence, licenceFile, minModule, added;
        public final List<String> tags;
        public final Map<String, FileRef> files;
        public final JSONObject params;
        /** The item's JSON text as it came, kept in installed.json. */
        public final String raw;
        private final Map<String, String> textures;
        @Nullable private final String small;

        Item(String id, String kind, String title, String author, String licence, String licenceFile,
             String minModule, String added, List<String> tags, Map<String, FileRef> files,
             JSONObject params, String raw, Map<String, String> textures, @Nullable String small) {
            this.id = id;
            this.kind = kind;
            this.title = title;
            this.author = author;
            this.licence = licence;
            this.licenceFile = licenceFile;
            this.minModule = minModule;
            this.added = added;
            this.tags = Collections.unmodifiableList(tags);
            this.files = Collections.unmodifiableMap(files);
            this.params = params;
            this.raw = raw;
            this.textures = Collections.unmodifiableMap(textures);
            this.small = small;
        }

        public FileRef main() { return files.get("main"); }

        public FileRef preview() { return files.get("preview"); }

        /** Frames per second for shader kinds, 10..30 (20 when not given). */
        public int fps() {
            int f = params.optInt("fps", 20);
            return Math.max(10, Math.min(30, f));
        }

        /** How much the wallpaper is dimmed, 0..1. */
        public float dim(boolean dark) {
            double d = params.optDouble(dark ? "dim_dark" : "dim_light", 0);
            if (Double.isNaN(d)) return 0f;
            return (float) Math.max(0, Math.min(1, d));
        }

        /** Texture uniforms: iImageN -> path (one of the files' paths). */
        public Map<String, String> textures() { return textures; }

        /** Path of the small-avatar program of a ring, or null. */
        @Nullable public String smallPath() { return small; }

        /** Bytes the app downloads (every file but the licence). */
        public long downloadSize() {
            long n = 0;
            for (FileRef f : files.values()) if (!"licence".equals(f.key)) n += f.size;
            return n;
        }

        /**
         * Changes when a file the look uses changes: main sha256, then key:sha of the others in key
         * order. The preview is left out: a new picture in the list is not an update of the look.
         */
        public String version() {
            StringBuilder sb = new StringBuilder(main().sha256);
            for (Map.Entry<String, FileRef> e : new TreeMap<>(files).entrySet()) {
                if ("main".equals(e.getKey()) || "preview".equals(e.getKey())) continue;
                sb.append('|').append(e.getKey()).append(':').append(e.getValue().sha256);
            }
            return sb.toString();
        }

        public boolean isWallpaper() { return kind.startsWith("wallpaper."); }

        public boolean isShaderKind() { return isShader(kind); }

        /** The file whose path is {@code path}, or null. */
        @Nullable public FileRef byPath(String path) {
            for (FileRef f : files.values()) if (f.path.equals(path)) return f;
            return null;
        }
    }

    public static final class Catalog {
        public final List<Item> items = new ArrayList<>();
        public String updated = "";
        /** The catalog's format version; only 1 gives items. */
        public int version;

        @Nullable public Item find(@Nullable String id) {
            if (id == null) return null;
            for (Item it : items) if (it.id.equals(id)) return it;
            return null;
        }
    }

    private CosmeticCatalog() {}

    static boolean isShader(String kind) {
        return WALL_LIVE.equals(kind) || RING.equals(kind) || CHAT.equals(kind)
                || STORYBAR.equals(kind) || TYPING.equals(kind);
    }

    public static boolean available() { return CosmeticsHttp.available(); }

    // ------------------------------------------------------------------------------------ parse

    /** Reads catalog text. Too big or another version: an empty catalog. Not JSON: throws. */
    static Catalog parse(String json) throws JSONException {
        Catalog c = new Catalog();
        if (json == null || json.length() > CATALOG_MAX) return c;
        JSONObject root = new JSONObject(json);
        c.version = root.optInt("version", 0);
        if (c.version != 1) return c;
        c.updated = root.optString("updated");
        JSONArray arr = root.optJSONArray("items");
        if (arr == null) return c;
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < arr.length() && i < ITEMS_MAX; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item it = parseItem(o);
            if (it == null) {
                ModuleLog.line(TAG + "catalog: item " + i + " (" + o.optString("id") + ") skipped");
                continue;
            }
            if (ids.add(it.id)) c.items.add(it);
        }
        return c;
    }

    /** One item, or null when anything about it is wrong. */
    @Nullable
    static Item parseItem(JSONObject o) {
        try {
            return parseItemOrThrow(o);
        } catch (Exception e) {
            return null;
        }
    }

    /** Like {@link #parseItem} but says why (an IllegalArgumentException with the reason). */
    static Item parseItemOrThrow(JSONObject o) {
        String id = str(o, "id");
        need(ID.matcher(id).matches(), "bad id");
        String kind = str(o, "kind");
        need(KINDS.contains(kind), "unknown kind");
        String title = str(o, "title");
        need(text(title), "bad title");
        String author = str(o, "author");
        need(text(author), "bad author");
        String licence = str(o, "licence");
        need(LICENCES.contains(licence), "unknown licence");
        String licenceFile = o.has("licence_file") ? str(o, "licence_file") : "";
        if (licenceFile.isEmpty()) {
            need(ORIGINAL.equals(licence), "licence_file missing");
        } else {
            need(pathOk(licenceFile, id, "licence", "txt", "md"), "bad licence_file");
        }
        String minModule = str(o, "min_module");
        need(VERSION.matcher(minModule).matches(), "bad min_module");
        String added = o.has("added") ? str(o, "added") : "";
        need(added.length() <= 32, "bad added");

        List<String> tags = new ArrayList<>();
        if (o.has("tags")) {
            JSONArray ta = o.optJSONArray("tags");
            need(ta != null && ta.length() <= 8, "bad tags");
            for (int i = 0; i < ta.length(); i++) {
                Object t = ta.opt(i);
                need(t instanceof String && TAG_RE.matcher((String) t).matches(), "bad tag");
                tags.add((String) t);
            }
        }

        need(!banned(id) && !banned(title) && !banned(author), "banned name");
        for (String t : tags) need(!banned(t), "banned tag");

        // files: shape first, roles after params are known
        JSONObject fo = o.optJSONObject("files");
        need(fo != null, "files missing");
        Map<String, FileRef> files = new LinkedHashMap<>();
        Set<String> paths = new HashSet<>();
        Iterator<String> keys = fo.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            need(FILE_KEY.matcher(key).matches(), "bad file key");
            JSONObject f = fo.optJSONObject(key);
            need(f != null, "bad file " + key);
            String path = str(f, "path");
            String sha = str(f, "sha256");
            Object sz = f.opt("size");
            need(sz instanceof Integer || sz instanceof Long, "bad size");
            long size = ((Number) sz).longValue();
            need(SAFE.matcher(path).matches(), "bad path");
            need(path.startsWith(path.substring(0, path.indexOf('/')) + "/" + id + "-"), "path of another id");
            need(SHA.matcher(sha).matches(), "bad sha256");
            String sha8 = path.substring(path.indexOf('/') + 1 + id.length() + 1).substring(0, 8);
            need(sha.startsWith(sha8), "path hex is not the sha256");
            need(size > 0, "bad size");
            need(!banned(path), "banned file name");
            need(paths.add(path), "path listed twice");
            files.put(key, new FileRef(key, path, sha, size));
        }
        FileRef main = files.get("main"), preview = files.get("preview");
        need(main != null && preview != null, "main or preview missing");

        // params
        Object po = o.opt("params");
        need(po == null || po instanceof JSONObject, "bad params");
        JSONObject params = po == null ? new JSONObject() : (JSONObject) po;
        Map<String, String> textures = new LinkedHashMap<>();
        String small = null;
        if (kind.startsWith("wallpaper.") && !WALL_LIVE.equals(kind)) {
            need(unit(params, "dim_light") && unit(params, "dim_dark"), "bad dim");
        }
        if (isShader(kind)) {
            need(fpsOk(params.opt("fps")), "bad fps");
            readUniforms(params.opt("uniforms"), textures);
            if (RING.equals(kind) && params.has("small")) {
                Object s = params.opt("small");
                need(s instanceof String, "bad small");
                small = (String) s;
            }
        }
        need(RING.equals(kind) || !params.has("small"), "small on a non-ring");

        // roles: main, preview, licence, and the extras params point at
        for (Map.Entry<String, FileRef> e : files.entrySet()) {
            String key = e.getKey();
            FileRef f = e.getValue();
            if ("main".equals(key)) {
                need(mainOk(kind, f), "bad main file");
            } else if ("preview".equals(key)) {
                need(roleOk(f, "preview", PREVIEW_MAX, "png", "webp"), "bad preview file");
            } else if ("licence".equals(key)) {
                need(roleOk(f, "licence", LICENCE_MAX, "txt", "md"), "bad licence file");
            } else if (small != null && small.equals(f.path)) {
                need(roleOk(f, "shader", SHADER_MAX, "agsl"), "bad small file");
            } else if (textures.containsValue(f.path)) {
                need(roleOk(f, "shader", TEXTURE_MAX, "png", "jpg", "webp"), "bad texture file");
            } else {
                throw new IllegalArgumentException("file " + key + " not used");
            }
        }
        // every path params name is one of the extra files
        if (small != null) need(extraHas(files, small), "small not in files");
        for (String p : textures.values()) need(extraHas(files, p), "texture not in files");

        return new Item(id, kind, title, author, licence, licenceFile, minModule, added, tags, files,
                params, o.toString(), textures, small);
    }

    private static boolean extraHas(Map<String, FileRef> files, String path) {
        for (FileRef f : files.values()) {
            if (f.path.equals(path)) return !"main".equals(f.key) && !"preview".equals(f.key) && !"licence".equals(f.key);
        }
        return false;
    }

    private static boolean mainOk(String kind, FileRef f) {
        switch (kind) {
            case WALL_STATIC: return roleOk(f, "wallpaper", STATIC_MAX, "png", "jpg", "webp");
            case WALL_MOVING: return roleOk(f, "wallpaper", MOVING_MAX, "mp4", "webm");
            case PACK: return roleOk(f, "pack", PACK_MAX, "zip");
            default: return roleOk(f, "shader", SHADER_MAX, "agsl");
        }
    }

    private static boolean roleOk(FileRef f, String folder, long cap, String... exts) {
        return f.folder().equals(folder) && f.size <= cap && Arrays.asList(exts).contains(f.ext());
    }

    private static boolean pathOk(String path, String id, String folder, String... exts) {
        if (!SAFE.matcher(path).matches() || !path.startsWith(folder + "/" + id + "-") || banned(path)) return false;
        return Arrays.asList(exts).contains(path.substring(path.lastIndexOf('.') + 1));
    }

    /** {"iImage0": {"file": p}} or [{"name": "iImage0", "file": p}]; null/absent = none. */
    static void readUniforms(@Nullable Object u, Map<String, String> into) {
        if (u == null) return;
        if (u instanceof JSONObject) {
            JSONObject uo = (JSONObject) u;
            Iterator<String> it = uo.keys();
            while (it.hasNext()) {
                String name = it.next();
                JSONObject v = uo.optJSONObject(name);
                need(v != null, "bad uniform");
                putTexture(into, name, v.opt("file"));
            }
        } else if (u instanceof JSONArray) {
            JSONArray ua = (JSONArray) u;
            for (int i = 0; i < ua.length(); i++) {
                JSONObject v = ua.optJSONObject(i);
                need(v != null, "bad uniform");
                Object n = v.opt("name");
                need(n instanceof String, "bad uniform name");
                putTexture(into, (String) n, v.opt("file"));
            }
        } else {
            throw new IllegalArgumentException("bad uniforms");
        }
    }

    private static void putTexture(Map<String, String> into, String name, Object file) {
        need(IMAGE_NAME.matcher(name).matches(), "bad uniform name");
        need(file instanceof String && !((String) file).isEmpty(), "bad uniform file");
        need(!into.containsKey(name), "uniform named twice");
        into.put(name, (String) file);
    }

    /** Absent, or a whole number 10..30. */
    static boolean fpsOk(@Nullable Object v) {
        if (v == null) return true;
        if (!(v instanceof Number)) return false;
        double d = ((Number) v).doubleValue();
        return d == Math.rint(d) && d >= 10 && d <= 30;
    }

    private static boolean unit(JSONObject p, String key) {
        if (!p.has(key)) return true;
        Object v = p.opt(key);
        if (!(v instanceof Number)) return false;
        double d = ((Number) v).doubleValue();
        return d >= 0 && d <= 1;
    }

    private static String str(JSONObject o, String key) {
        Object v = o.opt(key);
        need(v instanceof String, key + " missing");
        return (String) v;
    }

    /** 1..60 chars, no control characters. */
    private static boolean text(String s) {
        if (s.isEmpty() || s.length() > 60) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isISOControl(ch) || ch == ' ' || ch == ' ') return false;
        }
        return true;
    }

    private static void need(boolean ok, String why) {
        if (!ok) throw new IllegalArgumentException(why);
    }

    /** True when {@code s} names a brand or proprietary art (the fonts tab's lists). */
    public static boolean banned(@Nullable String s) {
        if (s == null) return false;
        String low = s.toLowerCase(Locale.ROOT);
        for (String b : BANNED) if (low.contains(b)) return true;
        return BANNED_WORDS.matcher(s).find();
    }

    /**
     * True when an item needing {@code minModule} can't run on {@code moduleVersion}
     * ("1.0.0 Debug" counts as 1.0.0). An unreadable min_module counts as too new.
     */
    public static boolean needsNewerModule(@Nullable String minModule, @Nullable String moduleVersion) {
        int[] need = numbers(minModule);
        if (need == null) return true;
        int[] have = numbers(moduleVersion);
        if (have == null) return true;
        for (int i = 0; i < 3; i++) {
            if (have[i] != need[i]) return have[i] < need[i];
        }
        return false;
    }

    @Nullable
    private static int[] numbers(@Nullable String v) {
        if (v == null) return null;
        String s = v.trim();
        int sp = s.indexOf(' ');
        if (sp >= 0) s = s.substring(0, sp);
        String[] parts = s.split("\\.", -1);
        if (parts.length < 1 || parts.length > 3) return null;
        int[] out = new int[3];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            int end = 0;
            while (end < p.length() && end < 6 && Character.isDigit(p.charAt(end))) end++;
            if (end == 0) return null;
            // "0-beta": digits then a suffix only on the last part
            if (end < p.length() && i < parts.length - 1) return null;
            out[i] = Integer.parseInt(p.substring(0, end));
        }
        return out;
    }

    // ------------------------------------------------------------------------------------ network

    static File cacheDir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "ie_cosmetics");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /**
     * The catalog. {@code fresh} (the store is open): refetched when the cached copy is older than
     * 5 minutes, else when older than a day. Offline or a bad answer: the cached copy. Null when none.
     */
    @Nullable
    public static Catalog load(Context ctx, boolean fresh) {
        return load(ctx, fresh, false);
    }

    /** True when the last catalog download that was tried failed (offline); a cached list was used. */
    public static volatile boolean lastFetchFailed;

    /** {@link #load(Context, boolean)}; {@code now}: ask the server even when the cache is new (Try again). */
    @Nullable
    public static Catalog load(Context ctx, boolean fresh, boolean now) {
        File f = new File(cacheDir(ctx), "catalog.json");
        long age = f.isFile() ? System.currentTimeMillis() - f.lastModified() : Long.MAX_VALUE;
        if ((now || age >= (fresh ? FRESH_MS : DAY_MS)) && available()) {
            try {
                byte[] body;
                Catalog c;
                try {
                    body = CosmeticsHttp.get(CosmeticsHttp.base() + "catalog.json", CATALOG_MAX);
                    c = parse(new String(body, StandardCharsets.UTF_8));
                    lastFetchFailed = false;
                } catch (Throwable t) {
                    lastFetchFailed = true;
                    throw t;
                }
                if (c.version == 1) {
                    write(f, body);
                    return c;
                }
                // A newer format: nothing new to show, keep the old list and don't ask again for a while.
                ModuleLog.line(TAG + "catalog version " + c.version + ", keeping the cached one");
                //noinspection ResultOfMethodCallIgnored
                if (f.isFile()) f.setLastModified(System.currentTimeMillis());
            } catch (Throwable t) {
                ModuleLog.error(TAG + "catalog fetch: " + t);
            }
        }
        try {
            if (f.isFile() && f.length() <= CATALOG_MAX) {
                return parse(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "catalog cache: " + t);
        }
        return null;
    }

    /**
     * The item's preview at most 512 px a side (the full picture), or null. See {@link #previewFile}.
     */
    @Nullable
    public static Bitmap preview(Context ctx, Item it) {
        File f = previewFile(ctx, it, true);
        return f == null ? null : decodeSampled(f, PREVIEW_PX);
    }

    /** The item's preview for a list row: scaled so its shorter side is about {@code minSidePx}. */
    @Nullable
    public static Bitmap previewThumb(Context ctx, Item it, int minSidePx, boolean fetch) {
        File f = previewFile(ctx, it, fetch);
        return f == null ? null : decodeThumb(f, minSidePx);
    }

    /** Where the preview of {@code path} is kept in the cache. */
    static File previewCache(Context ctx, String path) {
        return new File(new File(cacheDir(ctx), "preview"), path.replace('/', '_'));
    }

    /**
     * The item's preview file. A path carries the start of its sha256 and was checked when it was
     * saved, so a cached file is used for as long as the catalog names the same path: it is never
     * downloaded again (a new picture is a new path). {@code fetch} false: only the cache.
     */
    @Nullable
    public static File previewFile(Context ctx, Item it, boolean fetch) {
        FileRef p = it.preview();
        if (p == null || !SAFE.matcher(p.path).matches()) return null;
        File f = previewCache(ctx, p.path);
        if (!usableCached(f.isFile(), f.length(), p.size) && fetch && available()) {
            try {
                byte[] body = CosmeticsHttp.get(CosmeticsHttp.base() + p.path, (int) Math.min(PREVIEW_MAX, p.size));
                if (body.length == p.size && hex(sha256(body)).equals(p.sha256)) {
                    write(f, body);
                } else {
                    ModuleLog.line(TAG + "preview " + p.path + ": sha256 mismatch");
                }
            } catch (Throwable ignored) {
                // offline or not there: use what we have
            }
        }
        return usableCached(f.isFile(), f.length(), p.size) ? f : null;
    }

    /** A cached preview is used when it is there with the size the catalog gives (sha checked on save). */
    static boolean usableCached(boolean exists, long length, long catalogSize) {
        return exists && length > 0 && length <= PREVIEW_MAX && length == catalogSize;
    }

    /**
     * Removes cached previews the catalog no longer names (pictures that were replaced), so the
     * cache doesn't keep growing now that kept previews never expire. Only call with a fresh catalog.
     */
    public static void prunePreviews(Context ctx, Catalog c) {
        File dir = new File(cacheDir(ctx), "preview");
        String[] names = dir.list();
        if (names == null) return;
        Set<String> keep = new HashSet<>();
        List<Item> named = new ArrayList<>(c.items);
        named.addAll(CosmeticStore.installedItems(ctx));    // downloads the catalog dropped still show theirs
        for (Item it : named) {
            FileRef p = it.preview();
            if (p != null) keep.add(p.path.replace('/', '_'));
        }
        long now = System.currentTimeMillis();
        for (String n : stalePreviews(names, keep)) {
            File f = new File(dir, n);
            if (n.endsWith(".tmp") && now - f.lastModified() < 10 * 60 * 1000L) continue;   // may be being written
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    /** The cache names that are not in {@code keep} (left-over .tmp files too). */
    static List<String> stalePreviews(String[] names, Set<String> keep) {
        List<String> out = new ArrayList<>();
        for (String n : names) if (!keep.contains(n)) out.add(n);
        return out;
    }

    /** The power-of-two sample that keeps the shorter side at or above {@code minSide} (1 = none). */
    static int thumbSample(int w, int h, int minSide) {
        int sample = 1;
        if (minSide <= 0) return 1;
        while (Math.min(w, h) / (sample * 2) >= minSide) sample *= 2;
        return sample;
    }

    /** Decodes {@code f} for a list row: sampled, then scaled so the shorter side is {@code minSide}. */
    @Nullable
    static Bitmap decodeThumb(File f, int minSide) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = thumbSample(o.outWidth, o.outHeight, minSide);
        Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), d);
        if (b == null) return null;
        int shorter = Math.min(b.getWidth(), b.getHeight());
        if (minSide <= 0 || shorter <= minSide) return b;
        float s = minSide / (float) shorter;
        Bitmap scaled = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * s)),
                Math.max(1, Math.round(b.getHeight() * s)), true);
        if (scaled != b) b.recycle();
        return scaled;
    }

    /** Decodes {@code f} with a power-of-two sample so neither side is above {@code maxPx}. */
    @Nullable
    static Bitmap decodeSampled(File f, int maxPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > maxPx) sample *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = sample;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), d);
    }

    static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    static void write(File f, byte[] body) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + "." + System.nanoTime() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(body); }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("rename failed");
        }
    }
}
