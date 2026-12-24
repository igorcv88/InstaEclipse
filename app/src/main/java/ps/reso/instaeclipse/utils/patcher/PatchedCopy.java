package ps.reso.instaeclipse.utils.patcher;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Saves a copy of the patched file where the user can find it: Download/InstaEclipse through
 * MediaStore (Android 10 and newer, no permission), the old Download folder on Android 9 (with the
 * storage permission), or any folder the user picked through the system file picker.
 * A copy that ends up empty or cut is deleted and never called saved.
 */
public final class PatchedCopy {
    /** Folder under Download where copies go. */
    public static final String SUB_FOLDER = "InstaEclipse";
    /** Android's Download folder name ({@code Environment.DIRECTORY_DOWNLOADS}) and ours under it. */
    static final String RELATIVE_PATH = "Download/" + SUB_FOLDER;
    private static final int BUFFER = 256 * 1024;

    public enum Where { DOWNLOADS, FOLDER }

    /** Where to put the copy: Download/InstaEclipse, or a picked folder. */
    public static final class Target {
        public final Where where;
        @Nullable public final Uri folder;

        public Target(@NonNull Where where, @Nullable Uri folder) {
            this.where = where;
            this.folder = folder;
        }
    }

    /** Download/InstaEclipse as a document of the phone's own storage, for the Files app. */
    public static Uri downloadsFolderDocument() {
        return android.provider.DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:" + RELATIVE_PATH);
    }

    /** How saving went; {@link #ok} only when the whole file is there. */
    public static final class Result {
        public final boolean ok;
        /** The saved file, to share or open. */
        @Nullable public final Uri uri;
        /** The folder, for the Files app ({@link Where#FOLDER} only). */
        @Nullable public final Uri folder;
        /** Shown to the user, like Download/InstaEclipse/Instagram-patched.apk. */
        @Nullable public final String place;
        public final long size;
        @Nullable public final String error;
        public final Where where;

        Result(boolean ok, Where where, @Nullable Uri uri, @Nullable Uri folder, @Nullable String place,
               long size, @Nullable String error) {
            this.ok = ok;
            this.where = where;
            this.uri = uri;
            this.folder = folder;
            this.place = place;
            this.size = size;
            this.error = error;
        }

        static Result failed(Where where, String error) {
            return new Result(false, where, null, null, null, 0, error);
        }
    }

    /** Thrown when the user stopped it while it was copying. */
    public static final class Stopped extends RuntimeException {
        Stopped() { super("stopped"); }
    }

    private PatchedCopy() {}

    /** The copy's name: a bundle keeps its patched name, an apk gets the picked name plus the patch mark. */
    @NonNull
    public static String nameFor(@NonNull File patched, @Nullable String sourceName) {
        if (PatchTargetValidator.isBundleFileName(patched.getName())) return patched.getName();
        return PatchTargetValidator.patchedFileName(sourceName == null ? patched.getName() : sourceName,
                org.lsposed.lspatch.share.LSPConfig.instance.VERSION_CODE);
    }

    @NonNull
    static String mimeFor(@NonNull String name) {
        return PatchTargetValidator.isBundleFileName(name) ? "application/octet-stream"
                : "application/vnd.android.package-archive";
    }

    /** What the user sees as the place: the folder path and the file name. */
    @NonNull
    static String place(@Nullable String folder, @NonNull String name) {
        return folder == null || folder.isEmpty() ? name : folder + "/" + name;
    }

    /** Android 9 and older need the storage permission for the Download folder. */
    public static boolean needsPermission(@NonNull Context ctx) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED;
    }

    @NonNull
    public static Result save(@NonNull Context ctx, @NonNull File patched, @NonNull String name,
                              @NonNull Target target, @NonNull BooleanSupplier stopped) {
        try {
            if (target.where == Where.FOLDER) return toFolder(ctx, patched, name, target.folder, stopped);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return toDownloads(ctx, patched, name, stopped);
            return toOldDownloads(ctx, patched, name, stopped);
        } catch (Stopped e) {
            throw e;
        } catch (Exception e) {
            ModuleLog.error("[patcher] saving a copy failed", e);
            String why = e.getMessage();
            return Result.failed(target.where, why == null ? e.getClass().getSimpleName() : why);
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static Result toDownloads(Context ctx, File patched, String name, BooleanSupplier stopped)
            throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        try {
            return toDownloadsAs(cr, patched, name, stopped);
        } catch (Stopped e) {
            throw e;
        } catch (RuntimeException e) {
            // Android still says the name is taken: keep the copy under a new name instead.
            ModuleLog.error("[patcher] saving as " + name + " failed, trying a new name", e);
            return toDownloadsAs(cr, patched, numbered(name, 1), stopped);
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static Result toDownloadsAs(ContentResolver cr, File patched, String name, BooleanSupplier stopped)
            throws IOException {
        dropUnfinished(cr, name);
        dropStale(cr, name);
        Uri uri = insertRow(cr, name);
        boolean done = false;
        try {
            write(cr, patched, uri, stopped);
            long size = sizeOf(cr, uri);
            if (size != patched.length()) throw new IOException("copy has " + size + " of " + patched.length() + " bytes");
            ContentValues ready = new ContentValues();
            ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, ready, null, null);
            done = true;
            // Android adds " (1)" when the name is taken: show the name it really got.
            String real = displayName(cr, uri);
            return new Result(true, Where.DOWNLOADS, uri, null,
                    place(RELATIVE_PATH, real == null ? name : real), size, null);
        } finally {
            if (!done) {
                try { cr.delete(uri, null, null); } catch (RuntimeException ignored) { }
            }
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static Uri insertRow(ContentResolver cr, String name) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeFor(name));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Android refused a new file in Download");
        return uri;
    }

    /**
     * A saved copy deleted behind Android's back (some file managers, {@code rm}) leaves its row.
     * Android then renames the new file into place but can't publish it: "UNIQUE constraint
     * failed: files._data". Drop our rows for this name whose file is really gone.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static void dropStale(ContentResolver cr, String name) {
        String where = MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?";
        String[] whereArgs = {RELATIVE_PATH + "/", name};
        try (Cursor c = queryAll(cr, where, whereArgs)) {
            while (c != null && c.moveToNext()) {
                Uri row = android.content.ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                if (!fileGone(cr, row)) continue;
                try {
                    cr.delete(row, null, null);
                    ModuleLog.line("[patcher] dropped a stale Download entry for " + name);
                } catch (RuntimeException e) {
                    ModuleLog.error("[patcher] could not drop a stale Download row", e);
                }
            }
        } catch (RuntimeException e) {
            ModuleLog.error("[patcher] could not look for a stale Download row", e);
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    @Nullable
    private static Cursor queryAll(ContentResolver cr, String where, String[] whereArgs) {
        String[] cols = {MediaStore.MediaColumns._ID};
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols, where, whereArgs, null);
        }
        android.os.Bundle args = new android.os.Bundle();
        args.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
        args.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where);
        args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, whereArgs);
        return cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cols, args, null);
    }

    /** True only when opening the row's file says it isn't there. */
    private static boolean fileGone(ContentResolver cr, Uri row) {
        try (ParcelFileDescriptor fd = cr.openFileDescriptor(row, "r")) {
            return fd == null;
        } catch (java.io.FileNotFoundException e) {
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * A copy cut off when Android closed the app stays hidden as pending and takes the name:
     * remove ours before saving again (Android 11+ lets an app see its own pending files).
     */
    private static void dropUnfinished(ContentResolver cr, String name) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            android.os.Bundle args = new android.os.Bundle();
            args.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY);
            args.putString(ContentResolver.QUERY_ARG_SQL_SELECTION,
                    MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?");
            args.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{RELATIVE_PATH + "/", name});
            try (Cursor c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns._ID}, args, null)) {
                while (c != null && c.moveToNext()) {
                    cr.delete(android.content.ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)), null, null);
                }
            }
        } catch (RuntimeException e) {
            ModuleLog.error("[patcher] could not look for an unfinished copy", e);
        }
    }

    /** Android 9: the public Download folder, written as a file, then shown to other apps. */
    private static Result toOldDownloads(Context ctx, File patched, String name, BooleanSupplier stopped)
            throws IOException {
        if (needsPermission(ctx)) throw new IOException("no storage permission");
        @SuppressWarnings("deprecation")
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("can't make " + RELATIVE_PATH);
        File out = free(dir, name);
        boolean done = false;
        try (InputStream in = new FileInputStream(patched);
             OutputStream os = new java.io.FileOutputStream(out)) {
            copy(in, os, stopped);
            os.flush();
            done = out.length() == patched.length();
            if (!done) throw new IOException("copy has " + out.length() + " of " + patched.length() + " bytes");
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (!done) out.delete();
        }
        android.media.MediaScannerConnection.scanFile(ctx, new String[]{out.getAbsolutePath()},
                new String[]{mimeFor(name)}, null);
        return new Result(true, Where.DOWNLOADS, Uri.fromFile(out), null,
                place(RELATIVE_PATH, out.getName()), out.length(), null);
    }

    /** A name in {@code dir} not used yet: name, name (1), name (2)... */
    static File free(File dir, String name) {
        File f = new File(dir, name);
        for (int i = 1; f.exists() && i < 1000; i++) f = new File(dir, numbered(name, i));
        return f;
    }

    /** "name (i).ext" */
    @NonNull
    static String numbered(@NonNull String name, int i) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        return stem + " (" + i + ")" + ext;
    }

    private static Result toFolder(Context ctx, File patched, String name, @Nullable Uri folderUri,
                                   BooleanSupplier stopped) throws IOException {
        if (folderUri == null) throw new IOException("no folder chosen");
        DocumentFile folder = DocumentFile.fromTreeUri(ctx, folderUri);
        if (folder == null || !folder.canWrite()) throw new IOException("the folder can't be written any more");
        DocumentFile target = folder.createFile(mimeFor(name), name);
        if (target == null) throw new IOException("the folder refused a new file");
        boolean done = false;
        try {
            ContentResolver cr = ctx.getContentResolver();
            write(cr, patched, target.getUri(), stopped);
            long size = target.length();
            if (size != patched.length()) throw new IOException("copy has " + size + " of " + patched.length() + " bytes");
            done = true;
            String real = target.getName();
            return new Result(true, Where.FOLDER, target.getUri(), folderUri,
                    place(folder.getName(), real == null ? name : real), size, null);
        } finally {
            // An empty or cut copy in the user's folder is worse than none.
            if (!done) {
                try { target.delete(); } catch (RuntimeException ignored) { }
            }
        }
    }

    private static void write(ContentResolver cr, File patched, Uri to, BooleanSupplier stopped) throws IOException {
        try (InputStream in = new FileInputStream(patched); OutputStream out = cr.openOutputStream(to, "w")) {
            if (out == null) throw new IOException("no output");
            copy(in, out, stopped);
            out.flush();
        }
    }

    private static void copy(InputStream in, OutputStream out, BooleanSupplier stopped) throws IOException {
        byte[] buffer = new byte[BUFFER];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (stopped.getAsBoolean()) throw new Stopped();
            out.write(buffer, 0, read);
        }
    }

    /** The real size on disk; MediaStore's own column lags behind while the file is pending. */
    private static long sizeOf(ContentResolver cr, Uri uri) {
        try (ParcelFileDescriptor fd = cr.openFileDescriptor(uri, "r")) {
            return fd == null ? -1 : fd.getStatSize();
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    @Nullable
    private static String displayName(ContentResolver cr, Uri uri) {
        try (Cursor c = cr.query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (RuntimeException ignored) { }
        return null;
    }
}
