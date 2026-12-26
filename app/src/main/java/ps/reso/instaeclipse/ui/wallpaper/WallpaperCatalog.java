package ps.reso.instaeclipse.ui.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.update.WallpapersHttp;

/**
 * The hosted chat wallpapers (wallpapers/catalog.json next to the updates). Nothing of it ships
 * in the APK: the list and its previews are fetched over HTTPS through the update client, cached
 * in Instagram's cache folder ({@code ie_wallpapers}), refreshed at most once a day and used from
 * the cache when offline. A chosen picture is downloaded, checked against the catalog's size and
 * sha256 and kept by {@link WallpaperStore}. All methods block: call them off the main thread.
 */
public final class WallpaperCatalog {

    public static final class Entry {
        public final String id, name, category, file, preview, licence, author, tone, sha256;
        public final long bytes, previewBytes;
        public final int width, height;
        public final float luma;

        Entry(JSONObject o) {
            id = o.optString("id");
            name = o.optString("name", id);
            category = o.optString("category");
            file = o.optString("file");
            preview = o.optString("preview");
            licence = o.optString("licence");
            author = o.optString("author");
            tone = o.optString("tone");
            sha256 = o.optString("sha256").toLowerCase(Locale.ROOT);
            bytes = o.optLong("bytes");
            previewBytes = o.optLong("preview_bytes");
            width = o.optInt("width");
            height = o.optInt("height");
            double l = o.optDouble("luma", 0.5);
            luma = Double.isNaN(l) ? 0.5f : (float) Math.max(0, Math.min(1, l));
        }

        public boolean isDark() { return "dark".equals(tone) || (tone.isEmpty() && luma < 0.5f); }
    }

    public static final class Category {
        public final String id, name;

        Category(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    public static final class Catalog {
        public final List<Category> categories = new ArrayList<>();
        public final List<Entry> wallpapers = new ArrayList<>();
        public String updated = "";
    }

    public interface Progress { void on(long done, long total); }

    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    static final int CATALOG_MAX = 256 * 1024;
    static final int PREVIEW_MAX = 96 * 1024;
    static final long FILE_MAX = 4L * 1024 * 1024;
    static final int SIDE_MAX = 4096;
    // Paths inside the folder: plain names and sub folders only.
    static final String SAFE_PATH = "[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*\\.[A-Za-z0-9]+";

    private WallpaperCatalog() {}

    public static boolean available() { return WallpapersHttp.available(); }

    private static File dir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "ie_wallpapers");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** The list: the cached copy while it is less than a day old, else a fresh one, else the cache. Null when none. */
    @Nullable
    public static Catalog load(Context ctx) {
        File f = new File(dir(ctx), "catalog.json");
        boolean fresh = f.isFile() && System.currentTimeMillis() - f.lastModified() < DAY_MS;
        if (!fresh && available()) {
            try {
                byte[] body = WallpapersHttp.get(WallpapersHttp.base() + "catalog.json", CATALOG_MAX);
                Catalog c = parse(new String(body, StandardCharsets.UTF_8));
                if (!c.wallpapers.isEmpty()) {
                    write(f, body);
                    return c;
                }
            } catch (Throwable t) {
                ModuleLog.error("(InstaEclipse | Wallpaper) catalog fetch: " + t);
            }
        }
        try {
            if (f.isFile() && f.length() <= CATALOG_MAX) {
                return parse(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Wallpaper) catalog cache: " + t);
        }
        return null;
    }

    /** Reads catalog text; anything unsafe is dropped. A wrong version gives an empty catalog. */
    static Catalog parse(String json) throws Exception {
        Catalog c = new Catalog();
        if (json == null || json.length() > CATALOG_MAX) return c;
        JSONObject root = new JSONObject(json);
        if (root.optInt("version", 0) != 1) return c;
        c.updated = root.optString("updated");
        Set<String> cats = new HashSet<>();
        JSONArray ca = root.optJSONArray("categories");
        if (ca != null) for (int i = 0; i < ca.length(); i++) {
            JSONObject o = ca.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id");
            if (!id.matches(WallpaperStore.ID_RE) || !cats.add(id)) continue;
            c.categories.add(new Category(id, o.optString("name", id)));
        }
        Set<String> ids = new HashSet<>();
        JSONArray wa = root.optJSONArray("wallpapers");
        if (wa != null) for (int i = 0; i < wa.length(); i++) {
            JSONObject o = wa.optJSONObject(i);
            if (o == null) continue;
            Entry e = new Entry(o);
            if (valid(e, cats) && ids.add(e.id)) c.wallpapers.add(e);
        }
        return c;
    }

    static boolean valid(Entry e, Set<String> categories) {
        return e.id.matches(WallpaperStore.ID_RE)
                && categories.contains(e.category)
                && e.file.matches(SAFE_PATH)
                && (e.preview.isEmpty() || e.preview.matches(SAFE_PATH))
                && e.sha256.matches("[0-9a-f]{64}")
                && e.bytes > 0 && e.bytes <= FILE_MAX
                && e.previewBytes >= 0 && e.previewBytes <= PREVIEW_MAX
                && e.width >= 0 && e.width <= SIDE_MAX
                && e.height >= 0 && e.height <= SIDE_MAX;
    }

    @Nullable
    public static Entry find(@Nullable Catalog c, @Nullable String id) {
        if (c == null || id == null) return null;
        for (Entry e : c.wallpapers) if (e.id.equals(id)) return e;
        return null;
    }

    /** The small preview, from the cache or fetched (kept a day); null when there is none. */
    @Nullable
    public static Bitmap preview(Context ctx, Entry e) {
        if (e.preview.isEmpty() || !e.preview.matches(SAFE_PATH)) return null;
        File f = new File(new File(dir(ctx), "preview"), e.preview.replace('/', '_'));
        boolean fresh = f.isFile() && System.currentTimeMillis() - f.lastModified() < DAY_MS;
        if (!fresh && available()) {
            try {
                byte[] body = WallpapersHttp.get(WallpapersHttp.base() + e.preview, PREVIEW_MAX);
                if (BitmapFactory.decodeByteArray(body, 0, body.length) != null) write(f, body);
            } catch (Throwable ignored) {
                // offline or not there: use what we have
            }
        }
        return f.isFile() && f.length() <= PREVIEW_MAX ? BitmapFactory.decodeFile(f.getAbsolutePath()) : null;
    }

    /**
     * Downloads {@code e}, checks size and sha256 and moves it to {@link WallpaperStore#libraryFile}.
     * Returns that file. On an error or cancel the partial file is deleted; a size or checksum
     * mismatch throws {@link SecurityException} so the caller can say so.
     */
    public static File download(Context ctx, Entry e, @Nullable Progress progress, AtomicBoolean cancel) throws IOException {
        File target = WallpaperStore.libraryFile(ctx, e.id);
        if (target == null || !e.file.matches(SAFE_PATH)) throw new SecurityException("bad catalog entry");
        File tmp = WallpaperStore.partFile(target);
        boolean ok = false;
        HttpURLConnection c = null;
        try {
            c = WallpapersHttp.open(WallpapersHttp.base() + e.file);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long done = 0;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                long lastTick = 0;
                while ((n = in.read(buf)) != -1) {
                    if (cancel != null && cancel.get() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("cancelled");
                    done += n;
                    if (done > e.bytes) throw new SecurityException("larger than the catalog says");
                    out.write(buf, 0, n);
                    sha.update(buf, 0, n);
                    long now = System.currentTimeMillis();
                    if (progress != null && now - lastTick > 100) { lastTick = now; progress.on(done, e.bytes); }
                }
                out.getFD().sync();
            }
            if (done != e.bytes || !hex(sha.digest()).equals(e.sha256)) throw new SecurityException("sha256 mismatch");
            WallpaperStore.commit(tmp, target);
            if (progress != null) progress.on(done, e.bytes);
            ok = true;
            return target;
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IOException(ex);
        } finally {
            if (c != null) c.disconnect();
            //noinspection ResultOfMethodCallIgnored
            if (!ok) tmp.delete();
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        return sb.toString();
    }

    private static void write(File f, byte[] body) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(body); }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("rename failed");
        }
    }
}
