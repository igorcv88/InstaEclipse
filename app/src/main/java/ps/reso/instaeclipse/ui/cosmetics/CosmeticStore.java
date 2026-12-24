package ps.reso.instaeclipse.ui.cosmetics;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog.FileRef;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog.Item;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.update.CosmeticsHttp;

/**
 * Downloaded cosmetics, in Instagram's private files folder ({@code filesDir/ie_cosmetics}):
 * {@code files/<folder>/<name>} for every file (paths never change, so versions never collide),
 * {@code pack/<id>-<sha8>/} for unpacked packs and {@code installed.json}
 * ({@code {"items": {id: item}}}). A download is checked (size, sha256, then the file's type) before
 * it is recorded; any failure leaves the installed version as it was. Blocking: background threads.
 */
public final class CosmeticStore {
    private static final String TAG = CosmeticCatalog.TAG;

    public interface Progress { void on(long done, long total); }

    /** The item needs a newer InstaEclipse than this one. */
    public static final class NeedsNewerModuleException extends IOException {
        NeedsNewerModuleException(String need) { super("needs InstaEclipse " + need); }
    }

    /** One part of an unpacked pack. */
    public static final class PackPart {
        public final String part;
        public final File file;
        public final int fps;
        /** iImageN -> image file in the pack. */
        public final Map<String, File> textures;

        PackPart(String part, File file, int fps, Map<String, File> textures) {
            this.part = part;
            this.file = file;
            this.fps = fps;
            this.textures = Collections.unmodifiableMap(textures);
        }
    }

    /** pack.json entry as read, before it is tied to a folder. */
    static final class PackSpec {
        final String part, file;
        final int fps;
        final Map<String, String> textures;

        PackSpec(String part, String file, int fps, Map<String, String> textures) {
            this.part = part;
            this.file = file;
            this.fps = fps;
            this.textures = textures;
        }
    }

    static final String[] PARTS = {"ring", "ring_small", "chatscene", "storybar", "typingdots", "like", "wallpaper"};
    static final int ZIP_ENTRIES_MAX = 64;
    static final long ZIP_TOTAL_MAX = 48L * 1024 * 1024;
    static final int PACK_JSON_MAX = 16 * 1024;
    static final long PACK_IMAGE_MAX = 8L * 1024 * 1024;
    static final Pattern ZIP_NAME = Pattern.compile("^[A-Za-z0-9_-]{1,48}\\.(agsl|png|webp|jpg|json)$");

    private static final Object LOCK = new Object();
    private static final String PART = ".part";
    // installed.json read once per change of the file
    private static Map<String, Item> memo;
    private static String memoKey;

    private CosmeticStore() {}

    // ------------------------------------------------------------------------------------ places

    static File root(Context ctx) {
        return new File(ctx.getFilesDir(), "ie_cosmetics");
    }

    /** Local file of a catalog path (it may not exist); null for an unsafe path. */
    @Nullable
    static File localFile(Context ctx, String path) {
        if (path == null || !CosmeticCatalog.SAFE.matcher(path).matches()) return null;
        return new File(new File(root(ctx), "files"), path);
    }

    static File packDir(Context ctx, Item it) {
        return new File(new File(root(ctx), "pack"), it.id + "-" + it.main().sha256.substring(0, 8));
    }

    // ------------------------------------------------------------------------------------ installed

    public static boolean isInstalled(Context ctx, String id) {
        return installed(ctx, id) != null;
    }

    @Nullable
    public static Item installed(Context ctx, String id) {
        if (id == null) return null;
        return readInstalled(ctx).get(id);
    }

    public static List<Item> installedItems(Context ctx) {
        return new ArrayList<>(readInstalled(ctx).values());
    }

    /** True when {@code catalogItem} is installed with other files than the catalog has now. */
    public static boolean hasUpdate(Context ctx, Item catalogItem) {
        Item have = installed(ctx, catalogItem.id);
        return have != null && !have.version().equals(catalogItem.version());
    }

    /** The local file of {@code it.files[key]}; null when it isn't there (or not complete). */
    @Nullable
    public static File file(Context ctx, Item it, String key) {
        FileRef r = it.files.get(key);
        return r == null ? null : fileForPath(ctx, it, r.path);
    }

    /** The local file of one of {@code it}'s paths; null when that isn't its path or it isn't there. */
    @Nullable
    public static File fileForPath(Context ctx, Item it, String path) {
        FileRef r = path == null ? null : it.byPath(path);
        if (r == null) return null;
        File f = localFile(ctx, r.path);
        return f != null && f.isFile() && f.length() == r.size ? f : null;
    }

    /** Forgets {@code id} and deletes its files (unless another installed item uses them) and its pack. */
    public static void remove(Context ctx, String id) {
        synchronized (LOCK) {
            Map<String, Item> all = new LinkedHashMap<>(readInstalled(ctx));
            Item old = all.remove(id);
            if (old == null) return;
            try {
                writeInstalled(ctx, all);
            } catch (IOException e) {
                ModuleLog.error(TAG + "remove " + id + ": " + e);
                return;
            }
            deleteUnused(ctx, old, all.values());
            delete(packDir(ctx, old));
            ModuleLog.line(TAG + "removed " + id);
        }
    }

    /** Bytes of everything kept. */
    public static long usedBytes(Context ctx) {
        return size(root(ctx));
    }

    private static Map<String, Item> readInstalled(Context ctx) {
        synchronized (LOCK) {
            File f = new File(root(ctx), "installed.json");
            String key = f.isFile() ? f.getAbsolutePath() + ":" + f.lastModified() + ":" + f.length() : "none";
            if (memo != null && key.equals(memoKey)) return memo;
            Map<String, Item> out = new LinkedHashMap<>();
            if (f.isFile()) {
                try {
                    JSONObject root = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                    JSONObject items = root.optJSONObject("items");
                    if (items != null) {
                        Iterator<String> it = items.keys();
                        while (it.hasNext()) {
                            String id = it.next();
                            JSONObject o = items.optJSONObject(id);
                            Item item = o == null ? null : CosmeticCatalog.parseItem(o);
                            if (item != null && item.id.equals(id)) out.put(id, item);
                        }
                    }
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "installed.json: " + t);
                }
            }
            memo = Collections.unmodifiableMap(out);
            memoKey = key;
            return memo;
        }
    }

    private static void writeInstalled(Context ctx, Map<String, Item> all) throws IOException {
        try {
            JSONObject items = new JSONObject();
            for (Item it : all.values()) items.put(it.id, new JSONObject(it.raw));
            byte[] body = new JSONObject().put("items", items).toString().getBytes(StandardCharsets.UTF_8);
            File f = new File(root(ctx), "installed.json");
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            File tmp = new File(f.getPath() + "." + System.nanoTime() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(body);
                out.getFD().sync();
            }
            if (!tmp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw new IOException("rename failed");
            }
            memo = null;
            memoKey = null;
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
    }

    /** Deletes {@code old}'s files that none of {@code keep} uses. */
    private static void deleteUnused(Context ctx, Item old, Iterable<Item> keep) {
        Set<String> used = new HashSet<>();
        for (Item k : keep) for (FileRef r : k.files.values()) used.add(r.path);
        for (FileRef r : old.files.values()) {
            if (used.contains(r.path)) continue;
            File f = localFile(ctx, r.path);
            //noinspection ResultOfMethodCallIgnored
            if (f != null) f.delete();
        }
    }

    // ------------------------------------------------------------------------------------ download

    /**
     * Downloads every file of {@code it} (but the licence), checks size, sha256 and type, unpacks a
     * pack, then records it and drops the previous version's files. A sha256 or size mismatch
     * throws {@link SecurityException}; a file of the wrong type throws SecurityException with the
     * reason; an item for a newer module throws {@link NeedsNewerModuleException}. On any failure the
     * installed version (if any) stays as it was.
     */
    public static void download(Context ctx, Item it, @Nullable Progress progress, @Nullable AtomicBoolean cancel) throws IOException {
        if (CosmeticCatalog.needsNewerModule(it.minModule, BuildConfig.VERSION_NAME)) {
            throw new NeedsNewerModuleException(it.minModule);
        }
        List<FileRef> want = new ArrayList<>();
        long total = 0;
        for (FileRef r : it.files.values()) {
            if ("licence".equals(r.key)) continue;
            want.add(r);
            total += r.size;
        }
        final long all = total;
        final long[] done = {0};
        final long[] tick = {0};
        List<File> created = new ArrayList<>();
        File packTmp = null;
        boolean ok = false;
        try {
            for (FileRef r : want) {
                File dst = localFile(ctx, r.path);
                if (dst == null) throw new SecurityException("bad path");
                if (dst.isFile() && dst.length() == r.size && r.sha256.equals(sha256(dst))) {
                    done[0] += r.size;
                    if (progress != null) progress.on(done[0], all);
                    continue;
                }
                //noinspection ResultOfMethodCallIgnored
                dst.getParentFile().mkdirs();
                File part = new File(dst.getPath() + "." + System.nanoTime() + PART);
                HttpURLConnection c = CosmeticsHttp.open(CosmeticsHttp.base() + r.path);
                try (InputStream in = c.getInputStream()) {
                    final long base = done[0];
                    copyVerified(in, part, r.size, testBadSha(it.id) ? BAD_SHA : r.sha256, cancel, n -> {
                        long now = System.currentTimeMillis();
                        if (progress != null && now - tick[0] > 100) {
                            tick[0] = now;
                            progress.on(base + n, all);
                        }
                    });
                } finally {
                    c.disconnect();
                }
                if (!part.renameTo(dst)) {
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    throw new IOException("rename failed");
                }
                created.add(dst);
                done[0] += r.size;
                if (progress != null) progress.on(done[0], all);
            }

            // type checks on what is now on disk
            for (FileRef r : want) {
                if (cancel != null && cancel.get()) throw new InterruptedIOException("cancelled");
                String why = checkFile(it, r, localFile(ctx, r.path));
                if (why != null) throw new SecurityException(r.key + ": " + why);
            }
            File target = null;
            if (CosmeticCatalog.PACK.equals(it.kind)) {
                File packs = new File(root(ctx), "pack");
                packTmp = new File(packs, ".tmp-" + it.id + "-" + System.nanoTime());
                try (InputStream in = new FileInputStream(localFile(ctx, it.main().path))) {
                    unzipPack(in, packTmp);
                }
                target = packDir(ctx, it);
            }

            synchronized (LOCK) {
                if (target != null) {
                    delete(target);
                    if (!packTmp.renameTo(target)) throw new IOException("rename failed");
                    packTmp = null;
                }
                Map<String, Item> map = new LinkedHashMap<>(readInstalled(ctx));
                Item prev = map.put(it.id, it);
                writeInstalled(ctx, map);
                ok = true;
                if (prev != null) {
                    map.remove(it.id);
                    List<Item> keep = new ArrayList<>(map.values());
                    keep.add(it);
                    deleteUnused(ctx, prev, keep);
                    if (CosmeticCatalog.PACK.equals(prev.kind)) {
                        File oldPack = packDir(ctx, prev);
                        if (!oldPack.equals(target)) delete(oldPack);
                    }
                }
            }
            ModuleLog.line(TAG + "installed " + it.id + " (" + it.kind + ", " + all + " bytes)");
        } catch (IOException | RuntimeException e) {
            ModuleLog.error(TAG + "download " + it.id + ": " + e);
            throw e;
        } finally {
            if (packTmp != null) delete(packTmp);
            if (!ok) {
                Set<String> used = new HashSet<>();
                for (Item k : readInstalled(ctx).values()) for (FileRef r : k.files.values()) used.add(r.path);
                for (File f : created) {
                    String rel = f.getAbsolutePath().substring(new File(root(ctx), "files").getAbsolutePath().length() + 1);
                    //noinspection ResultOfMethodCallIgnored
                    if (!used.contains(rel)) f.delete();
                }
            }
        }
    }

    /**
     * Copies {@code in} to {@code out}, at most {@code size} bytes, and checks it is exactly
     * {@code size} bytes with sha256 {@code sha}. A mismatch throws SecurityException and deletes
     * {@code out}, so does any other failure.
     */
    private static final String BAD_SHA = "0000000000000000000000000000000000000000000000000000000000000000";

    /**
     * Test builds only (" Debug" versions): {@code setprop debug.instaeclipse.cosbadsha <id>} makes that item's download
     * expect a wrong sha256, to see on a phone that a mismatch is refused.
     */
    private static boolean testBadSha(String id) {
        if (!ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) return false; // compiled out of the stable build
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "debug.instaeclipse.cosbadsha");
            return id.equals(v);
        } catch (Throwable t) {
            return false;
        }
    }

    static void copyVerified(InputStream in, File out, long size, String sha, @Nullable AtomicBoolean cancel,
                             @Nullable LongConsumer onBytes) throws IOException {
        boolean ok = false;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long done = 0;
            try (OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancel != null && cancel.get() || Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("cancelled");
                    }
                    done += n;
                    if (done > size) throw new SecurityException("larger than the catalog says");
                    os.write(buf, 0, n);
                    md.update(buf, 0, n);
                    if (onBytes != null) onBytes.accept(done);
                }
                ((FileOutputStream) os).getFD().sync();
            }
            if (done != size || !CosmeticCatalog.hex(md.digest()).equals(sha)) throw new SecurityException("sha256 mismatch");
            ok = true;
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (!ok) out.delete();
        }
    }

    /** Null when the downloaded file {@code f} is what its role says, else the reason. */
    @Nullable
    static String checkFile(Item it, FileRef r, @Nullable File f) {
        if (f == null || !f.isFile()) return "missing";
        String ext = r.ext();
        if ("main".equals(r.key)) {
            switch (it.kind) {
                case CosmeticCatalog.WALL_STATIC: return checkImage(f, CosmeticCatalog.SIDE_MAX);
                case CosmeticCatalog.WALL_MOVING: return checkVideo(f);
                case CosmeticCatalog.PACK: return null; // unpacked and checked after
                default: return checkShader(f, it.kind, it.textures().keySet());
            }
        }
        if ("preview".equals(r.key)) return checkImage(f, CosmeticCatalog.SIDE_MAX);
        if ("agsl".equals(ext)) return checkShader(f, CosmeticShader.RING_SMALL, it.textures().keySet());
        return checkImage(f, CosmeticCatalog.TEXTURE_SIDE_MAX);
    }

    /** Null when {@code f} decodes as an image no larger than {@code maxSide} a side. */
    @Nullable
    static String checkImage(File f, int maxSide) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return "not an image";
        if (o.outWidth > maxSide || o.outHeight > maxSide) return "image larger than " + maxSide + " px";
        return null;
    }

    @Nullable
    private static String checkVideo(File f) {
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        try {
            mr.setDataSource(f.getAbsolutePath());
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d == null) return "not a video";
            long ms = Long.parseLong(d.trim());
            if (ms <= 0) return "not a video";
            return ms > CosmeticCatalog.VIDEO_MS_MAX ? "video longer than 30 s" : null;
        } catch (Throwable t) {
            return "not a video";
        } finally {
            try {
                mr.release();
            } catch (Throwable ignored) {
                // nothing to do
            }
        }
    }

    @Nullable
    private static String checkShader(File f, String kind, Set<String> textures) {
        if (f.length() > CosmeticCatalog.SHADER_MAX) return "larger than 64 KB";
        try {
            return CosmeticShader.check(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), kind, textures);
        } catch (IOException e) {
            return "unreadable";
        }
    }

    // ------------------------------------------------------------------------------------ packs

    /**
     * Unpacks a pack zip into {@code dest} (created, should not exist) with the zip rules of
     * docs/COSMETICS-APP.md and checks pack.json, its shaders and every image. Returns pack.json's
     * parts. Anything wrong throws SecurityException with the reason; the caller deletes {@code dest}.
     */
    static Map<String, PackSpec> unzipPack(InputStream zip, File dest) throws IOException {
        if (!dest.mkdirs() && !dest.isDirectory()) throw new IOException("can't make " + dest);
        Set<String> names = new HashSet<>();
        long total = 0;
        int count = 0;
        try (ZipInputStream zin = new ZipInputStream(zip)) {
            ZipEntry e;
            byte[] buf = new byte[64 * 1024];
            while ((e = zin.getNextEntry()) != null) {
                if (++count > ZIP_ENTRIES_MAX) throw bad("more than " + ZIP_ENTRIES_MAX + " entries");
                String name = e.getName();
                if (e.isDirectory() || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) throw bad("folders are not allowed");
                if (!ZIP_NAME.matcher(name).matches()) throw bad("bad entry name");
                if (!names.add(name)) throw bad("entry twice: " + name);
                int m = e.getMethod();
                if (m != ZipEntry.STORED && m != ZipEntry.DEFLATED) throw bad("unknown compression");
                long cap = entryCap(name);
                long n = 0;
                try (OutputStream os = new FileOutputStream(new File(dest, name))) {
                    int r;
                    while ((r = zin.read(buf)) != -1) {
                        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("cancelled");
                        n += r;
                        total += r;
                        if (n > cap) throw bad(name + " is too large");
                        if (total > ZIP_TOTAL_MAX) throw bad("more than 48 MB unpacked");
                        os.write(buf, 0, r);
                    }
                }
            }
        } catch (java.util.zip.ZipException ze) {
            throw bad("broken zip: " + ze.getMessage());
        }
        if (!names.contains("pack.json")) throw bad("pack.json missing");
        Map<String, PackSpec> specs;
        try {
            byte[] pj = java.nio.file.Files.readAllBytes(new File(dest, "pack.json").toPath());
            specs = parsePackJson(new String(pj, StandardCharsets.UTF_8), names);
        } catch (IllegalArgumentException | org.json.JSONException ex) {
            throw bad("pack.json: " + ex.getMessage());
        }
        for (PackSpec s : specs.values()) {
            if ("wallpaper".equals(s.part)) continue;
            String why = checkShader(new File(dest, s.file), s.part, s.textures.keySet());
            if (why != null) throw bad(s.part + ": " + why);
        }
        for (String name : names) {
            if (!isImageName(name)) continue;
            String why = checkImage(new File(dest, name), CosmeticCatalog.SIDE_MAX);
            if (why != null) throw bad(name + ": " + why);
        }
        return specs;
    }

    private static SecurityException bad(String why) {
        return new SecurityException("bad pack: " + why);
    }

    private static long entryCap(String name) {
        if (name.endsWith(".agsl")) return CosmeticCatalog.SHADER_MAX;
        if (name.endsWith(".json")) return PACK_JSON_MAX;
        return PACK_IMAGE_MAX;
    }

    private static boolean isImageName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".jpg");
    }

    /**
     * pack.json: any of the parts, each a file name in the zip or {"file", "fps", "uniforms"};
     * wallpaper is an image, the others .agsl; textures name images in the zip. At least one part.
     * Throws IllegalArgumentException with the reason.
     */
    static Map<String, PackSpec> parsePackJson(String json, Set<String> entries) throws org.json.JSONException {
        if (json == null || json.getBytes(StandardCharsets.UTF_8).length > PACK_JSON_MAX) {
            throw new IllegalArgumentException("larger than 16 KB");
        }
        JSONObject o = new JSONObject(json);
        Map<String, PackSpec> out = new LinkedHashMap<>();
        for (String part : PARTS) {
            if (!o.has(part)) continue;
            Object v = o.opt(part);
            String file;
            int fps = 20;
            Map<String, String> tex = new LinkedHashMap<>();
            if (v instanceof String) {
                file = (String) v;
            } else if (v instanceof JSONObject) {
                JSONObject po = (JSONObject) v;
                Object fv = po.opt("file");
                if (!(fv instanceof String)) throw new IllegalArgumentException(part + ": file missing");
                file = (String) fv;
                Object fpsV = po.opt("fps");
                if (!CosmeticCatalog.fpsOk(fpsV)) throw new IllegalArgumentException(part + ": bad fps");
                if (fpsV != null) fps = ((Number) fpsV).intValue();
                CosmeticCatalog.readUniforms(po.opt("uniforms"), tex);
            } else {
                throw new IllegalArgumentException(part + ": bad entry");
            }
            if (!entries.contains(file)) throw new IllegalArgumentException(part + ": " + file + " not in the zip");
            if ("wallpaper".equals(part)) {
                if (!isImageName(file)) throw new IllegalArgumentException("wallpaper is not an image");
                if (!tex.isEmpty()) throw new IllegalArgumentException("wallpaper has uniforms");
            } else if (!file.endsWith(".agsl")) {
                throw new IllegalArgumentException(part + " is not an .agsl program");
            }
            for (String t : tex.values()) {
                if (!entries.contains(t) || !isImageName(t)) throw new IllegalArgumentException(part + ": texture " + t + " not an image in the zip");
            }
            out.put(part, new PackSpec(part, file, fps, tex));
        }
        if (out.isEmpty()) throw new IllegalArgumentException("no parts");
        return out;
    }

    /** The parts of an installed, unpacked pack; null when it isn't one or isn't there. */
    @Nullable
    public static Map<String, PackPart> pack(Context ctx, Item it) {
        if (!CosmeticCatalog.PACK.equals(it.kind)) return null;
        File dir = packDir(ctx, it);
        File pj = new File(dir, "pack.json");
        if (!pj.isFile() || pj.length() > PACK_JSON_MAX) return null;
        try {
            String[] list = dir.list();
            Set<String> names = new HashSet<>();
            if (list != null) Collections.addAll(names, list);
            Map<String, PackSpec> specs = parsePackJson(
                    new String(java.nio.file.Files.readAllBytes(pj.toPath()), StandardCharsets.UTF_8), names);
            Map<String, PackPart> out = new LinkedHashMap<>();
            for (PackSpec s : specs.values()) {
                Map<String, File> tex = new LinkedHashMap<>();
                for (Map.Entry<String, String> e : s.textures.entrySet()) tex.put(e.getKey(), new File(dir, e.getValue()));
                out.put(s.part, new PackPart(s.part, new File(dir, s.file), s.fps, tex));
            }
            return out;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "pack " + it.id + ": " + t);
            return null;
        }
    }

    // ------------------------------------------------------------------------------------ helpers

    @Nullable
    static String sha256(File f) {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            return CosmeticCatalog.hex(md.digest());
        } catch (Exception e) {
            return null;
        }
    }

    private static long size(File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) n += size(k);
        return n;
    }

    static void delete(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) delete(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Tests only: what installed.json would hold. */
    static String installedJsonForTest(Context ctx) throws IOException {
        File f = new File(root(ctx), "installed.json");
        return f.isFile() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    /** Tests only: records {@code it} as installed without downloading. */
    static void recordForTest(Context ctx, Item it) throws IOException {
        synchronized (LOCK) {
            Map<String, Item> map = new LinkedHashMap<>(readInstalled(ctx));
            map.put(it.id, it);
            writeInstalled(ctx, map);
        }
    }
}
