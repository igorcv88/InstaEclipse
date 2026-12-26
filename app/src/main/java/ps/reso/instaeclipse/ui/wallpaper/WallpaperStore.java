package ps.reso.instaeclipse.ui.wallpaper;

import android.content.Context;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.Collections;
import java.util.Set;

/**
 * Where chosen chat wallpapers live: Instagram's private files folder ({@code filesDir/ie_wallpapers}),
 * not the cache, so a picked wallpaper survives cache clears and works offline.
 * {@code lib/<id>.webp} holds hosted catalog pictures, {@code own/<name>} the user's own imports.
 */
public final class WallpaperStore {
    public static final int TYPE_NONE = 0, TYPE_IMAGE = 1, TYPE_GIF = 2, TYPE_VIDEO = 3;

    static final String ID_RE = "[a-z0-9-]{1,64}";
    static final String OWN_RE = "[a-z0-9_-]{1,80}\\.(webp|jpg|gif|mp4|webm)";

    private static final String PART = ".part";

    private WallpaperStore() {}

    static File root(Context ctx) {
        return new File(ctx.getFilesDir(), "ie_wallpapers");
    }

    private static File sub(Context ctx, String name) {
        File d = new File(root(ctx), name);
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** The kept file of a hosted wallpaper (it may not exist yet); null for a bad id. */
    @Nullable
    public static File libraryFile(Context ctx, String id) {
        if (id == null || !id.matches(ID_RE)) return null;
        return new File(sub(ctx, "lib"), id + ".webp");
    }

    public static boolean hasLibrary(Context ctx, String id) {
        File f = libraryFile(ctx, id);
        return f != null && f.isFile() && f.length() > 0;
    }

    /** True when {@code name} is a valid own file name (no paths, known type). */
    public static boolean isOwnName(String name) {
        return name != null && name.matches(OWN_RE);
    }

    /** The user's own imported file (it may not exist yet); null for a bad name. */
    @Nullable
    public static File ownFile(Context ctx, String name) {
        if (!isOwnName(name)) return null;
        return new File(sub(ctx, "own"), name);
    }

    /** TYPE_IMAGE / TYPE_GIF / TYPE_VIDEO from the file name, TYPE_NONE for anything else. */
    public static int ownType(String name) {
        if (!isOwnName(name)) return TYPE_NONE;
        if (name.endsWith(".gif")) return TYPE_GIF;
        if (name.endsWith(".mp4") || name.endsWith(".webm")) return TYPE_VIDEO;
        return TYPE_IMAGE;
    }

    /**
     * Deletes kept files nothing uses any more, plus leftovers of interrupted writes.
     * Null sets count as empty.
     */
    public static void prune(Context ctx, @Nullable Set<String> libIdsInUse, @Nullable Set<String> ownNamesInUse) {
        Set<String> lib = libIdsInUse == null ? Collections.emptySet() : libIdsInUse;
        Set<String> own = ownNamesInUse == null ? Collections.emptySet() : ownNamesInUse;
        File[] libs = sub(ctx, "lib").listFiles();
        if (libs != null) for (File f : libs) {
            String n = f.getName();
            String id = n.endsWith(".webp") ? n.substring(0, n.length() - 5) : null;
            if (freshPart(f)) continue;
            if (id == null || !lib.contains(id)) delete(f);
        }
        File[] owns = sub(ctx, "own").listFiles();
        if (owns != null) for (File f : owns) {
            if (freshPart(f)) continue;
            if (!own.contains(f.getName())) delete(f);
        }
    }

    /** A write in progress (see {@link #partFile}): left alone for an hour, then it is a leftover. */
    private static boolean freshPart(File f) {
        return f.getName().endsWith(PART) && System.currentTimeMillis() - f.lastModified() < 60L * 60 * 1000;
    }

    /** The temporary file next to {@code target} that a write goes to before its rename. */
    static File partFile(File target) {
        return new File(target.getPath() + "." + System.nanoTime() + PART);
    }

    /** Moves a finished temporary file onto {@code target}; deletes it and throws when that fails. */
    static void commit(File part, File target) throws java.io.IOException {
        if (!part.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw new java.io.IOException("rename failed");
        }
    }

    /** Bytes taken by all kept wallpapers. */
    public static long usedBytes(Context ctx) {
        return size(root(ctx));
    }

    private static long size(File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) n += size(k);
        return n;
    }

    private static void delete(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) delete(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
