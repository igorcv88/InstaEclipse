package ps.reso.instaeclipse.utils.patcher;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * What the patcher leaves on the phone: its work folder, the parts handed to Android, the
 * Instagram file read by Get Instagram and the patched file waiting to be installed. Hundreds of MB.
 */
public final class PatcherFiles {
    private PatcherFiles() { }

    /** Every folder the patcher writes to. */
    @NonNull
    public static List<File> folders(@NonNull Context context) {
        File cache = context.getCacheDir();
        return Arrays.asList(new File(cache, "patcher"), new File(cache, "patcher-install"),
                new File(cache, "get-instagram"), ApkPatchWorker.keptDir(context));
    }

    /** Bytes the patcher files take now. */
    @WorkerThread
    public static long size(@NonNull Context context) {
        long total = 0;
        for (File f : folders(context)) total += sizeOf(f);
        return total;
    }

    /** Deletes every patcher file except {@code keep}; returns how many bytes were freed. */
    @WorkerThread
    public static long clear(@NonNull Context context, @Nullable File keep) {
        long freed = 0;
        for (File f : folders(context)) freed += deleteInside(f, keep);
        return freed;
    }

    static long sizeOf(@Nullable File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        File[] children = f.listFiles();
        long total = 0;
        if (children != null) for (File c : children) total += sizeOf(c);
        return total;
    }

    /** Empties {@code dir} (not {@code dir} itself), skipping {@code keep}; returns the bytes really deleted. */
    static long deleteInside(@NonNull File dir, @Nullable File keep) {
        File[] children = dir.listFiles();
        if (children == null) return 0;
        long freed = 0;
        for (File c : children) freed += delete(c, keep);
        return freed;
    }

    private static long delete(File f, @Nullable File keep) {
        if (keep != null && f.getAbsoluteFile().equals(keep.getAbsoluteFile())) return 0;
        if (f.isDirectory()) {
            long freed = deleteInside(f, keep);
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            return freed;
        }
        long size = f.length();
        return f.delete() ? size : 0;
    }

    /**
     * Deletes the Instagram file the user picked, when its app allows it. Returns the bytes freed,
     * or -1 when it couldn't be deleted (a file in another app, a read-only place).
     */
    @WorkerThread
    public static long deleteOriginal(@NonNull Context context, @Nullable Uri picked) {
        if (picked == null || !ContentResolver.SCHEME_CONTENT.equals(picked.getScheme())) return -1;
        ContentResolver cr = context.getContentResolver();
        long size = 0;
        try (Cursor c = cr.query(picked, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) size = c.getLong(0);
        } catch (RuntimeException ignored) { }
        try {
            if (DocumentsContract.isDocumentUri(context, picked) && DocumentsContract.deleteDocument(cr, picked)) {
                return size;
            }
        } catch (Exception e) {
            ModuleLog.error("[patcher] could not delete the original file: " + e.getClass().getSimpleName());
        }
        return -1;
    }
}
