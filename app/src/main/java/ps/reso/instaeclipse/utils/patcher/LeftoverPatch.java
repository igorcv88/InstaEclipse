package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;

/**
 * The patched file that waits to be installed, remembered outside the screen and the process.
 * Leaving the patcher, a failed install or Android closing the app keeps it, so the next visit
 * can offer it instead of patching again (somebody who removed Instagram has nothing else). It
 * goes once it is installed, or when the user deletes it.
 */
final class LeftoverPatch {
    static final String PREFS = "instaeclipse_patcher";
    private static final String KEY_PATH = "pendingPath";
    private static final String KEY_PKG = "pendingPkg";
    private static final String KEY_VERSION = "pendingVersion";
    private static final String KEY_CODE = "pendingCode";
    private static final String KEY_AT = "pendingAt";

    enum Offer {
        /** Nothing usable is left. */
        NONE,
        /** A patched file is there and not installed yet: offer it. */
        OFFER,
        /** It was installed after it was made (Android closed the app before the patcher heard). */
        INSTALLED
    }

    @NonNull final File file;
    @NonNull final String pkg;
    @Nullable final String version;
    final long code;
    /** When it was made, in ms. */
    final long madeAt;

    LeftoverPatch(@NonNull File file, @NonNull String pkg, @Nullable String version, long code, long madeAt) {
        this.file = file;
        this.pkg = pkg;
        this.version = version;
        this.code = code;
        this.madeAt = madeAt;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** A patch finished: remember what it made until it is installed or deleted. */
    static void remember(@NonNull Context ctx, @NonNull File file, @Nullable String pkg,
                         @Nullable String version, long code) {
        if (pkg == null) return;
        prefs(ctx).edit().putString(KEY_PATH, file.getAbsolutePath()).putString(KEY_PKG, pkg)
                .putString(KEY_VERSION, version).putLong(KEY_CODE, code)
                .putLong(KEY_AT, System.currentTimeMillis()).apply();
    }

    /** Installed or deleted: nothing to offer any more. */
    static void forget(@NonNull Context ctx) {
        prefs(ctx).edit().remove(KEY_PATH).remove(KEY_PKG).remove(KEY_VERSION).remove(KEY_CODE)
                .remove(KEY_AT).apply();
    }

    /** The remembered file, or null when none was remembered. Doesn't check the file is there. */
    @Nullable
    static LeftoverPatch read(@NonNull Context ctx) {
        SharedPreferences p = prefs(ctx);
        String path = p.getString(KEY_PATH, null), pkg = p.getString(KEY_PKG, null);
        if (path == null || pkg == null) return null;
        return new LeftoverPatch(new File(path), pkg, p.getString(KEY_VERSION, null),
                p.getLong(KEY_CODE, 0), p.getLong(KEY_AT, 0));
    }

    /** True when the remembered file is this one. */
    boolean is(@Nullable File other) {
        return other != null && other.getAbsoluteFile().equals(file.getAbsoluteFile());
    }

    /**
     * What to do with a remembered file.
     *
     * @param fileThere        the file is still on the phone
     * @param installedCode    version code of that package on the phone, -1 when it isn't installed
     * @param installedPatched the installed one is our patched one
     * @param installedAt      when that package was last installed or updated, in ms
     */
    static Offer judge(@Nullable LeftoverPatch left, boolean fileThere, long installedCode,
                       boolean installedPatched, long installedAt) {
        if (left == null || !fileThere) return Offer.NONE;
        if (installedPatched && installedCode == left.code && left.madeAt > 0 && installedAt >= left.madeAt) {
            return Offer.INSTALLED;
        }
        return Offer.OFFER;
    }

    /** Leaving the patcher asks first when a patched file would wait without being installed. */
    static boolean askBeforeLeaving(boolean hasPatchedFile, boolean installed, boolean busy) {
        return hasPatchedFile && !installed && !busy;
    }
}
