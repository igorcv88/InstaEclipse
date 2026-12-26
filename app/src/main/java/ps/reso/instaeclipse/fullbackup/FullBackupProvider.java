package ps.reso.instaeclipse.fullbackup;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.utils.core.IpcSecurity;

/**
 * Where Instagram's half of a full backup crosses to the app and back: one pipe, in memory, never a
 * file. It exists only while the user runs a backup or a restore, for the one Instagram that was
 * asked and the secret that request carried, and once.
 */
public class FullBackupProvider extends ContentProvider {
    static final String AUTHORITY = BuildConfig.APPLICATION_ID + ".fullbackup";
    static final String METHOD_DONE = "done", EXTRA_REPORT = "report", EXTRA_ERROR = "error";

    static Uri uri(String session) { return Uri.parse("content://" + AUTHORITY + "/" + session); }

    /** One expected transfer. */
    static final class Session {
        final String id = IpcSecurity.newNonce();
        final String target;
        final boolean restore;
        /** The app's end of the pipe, once Instagram has taken the other. */
        final CompletableFuture<ParcelFileDescriptor> pipe = new CompletableFuture<>();
        /** Instagram's own word about how it went. */
        final CompletableFuture<Bundle> done = new CompletableFuture<>();
        private boolean taken;

        Session(String target, boolean restore) { this.target = target; this.restore = restore; }
    }

    private static volatile Session current;

    static Session expect(String target, boolean restore) { return current = new Session(target, restore); }

    static void forget(Session session) { if (current == session) current = null; }

    private Session session(String id) {
        Context ctx = getContext();
        String caller = IpcSecurity.supportedCallerPackage(ctx, Binder.getCallingUid());
        if (caller == null) throw IpcSecurity.denied(ctx, Binder.getCallingUid());
        Session s = current;
        if (s == null || !s.target.equals(caller) || !s.id.equals(id)) throw new SecurityException("no such transfer");
        return s;
    }

    @Override public boolean onCreate() { return true; }

    @Nullable @Override
    public ParcelFileDescriptor openFile(@NonNull Uri uri, @NonNull String mode) throws FileNotFoundException {
        Session s = session(uri.getLastPathSegment());
        if (!mode.equals(s.restore ? "r" : "w")) throw new FileNotFoundException("wrong direction");
        synchronized (s) {
            if (s.taken) throw new FileNotFoundException("already taken");
            s.taken = true;
        }
        try {
            ParcelFileDescriptor[] ends = ParcelFileDescriptor.createPipe(); // [read, write]
            s.pipe.complete(ends[s.restore ? 1 : 0]);
            return ends[s.restore ? 0 : 1];
        } catch (IOException e) {
            s.pipe.completeExceptionally(e);
            throw new FileNotFoundException("no pipe");
        }
    }

    @Nullable @Override
    public Bundle call(@NonNull String method, @Nullable String arg, @Nullable Bundle extras) {
        if (!METHOD_DONE.equals(method)) return null;
        Session s = session(arg);
        String report = extras == null ? null : extras.getString(EXTRA_REPORT);
        Bundle out = new Bundle();
        if (report != null && report.length() <= 64 * 1024) out.putString(EXTRA_REPORT, report);
        out.putBoolean(EXTRA_ERROR, extras == null || extras.getBoolean(EXTRA_ERROR));
        s.done.complete(out);
        return new Bundle();
    }

    @Nullable @Override public Cursor query(@NonNull Uri uri, @Nullable String[] projection, @Nullable String selection,
                                            @Nullable String[] args, @Nullable String order) { return null; }
    @Nullable @Override public String getType(@NonNull Uri uri) { return null; }
    @Nullable @Override public Uri insert(@NonNull Uri uri, @Nullable ContentValues values) { return null; }
    @Override public int delete(@NonNull Uri uri, @Nullable String selection, @Nullable String[] args) { return 0; }
    @Override public int update(@NonNull Uri uri, @Nullable ContentValues values, @Nullable String selection, @Nullable String[] args) { return 0; }
}
