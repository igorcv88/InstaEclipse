package ps.reso.instaeclipse.utils.patcher;

import androidx.annotation.Nullable;

import java.io.FileNotFoundException;
import java.util.Locale;

/**
 * What really went wrong behind an exception, so the screen names the right reason instead of
 * "not enough space" for everything. Walks the cause chain; plain Java, so it can be tested.
 */
final class PatchErrors {
    enum Cause {
        /** The phone's storage is full (ENOSPC / EDQUOT). */
        NO_SPACE,
        /** The app ran out of memory. */
        NO_MEMORY,
        /** The picked file can't be read any more: moved, deleted, or access was taken back. */
        FILE_GONE,
        /** Anything else; the technical words go with it. */
        OTHER
    }

    private PatchErrors() { }

    static Cause of(@Nullable Throwable error) {
        int depth = 0;
        for (Throwable t = error; t != null && depth < 12; t = t.getCause(), depth++) {
            if (t instanceof OutOfMemoryError) return Cause.NO_MEMORY;
            if (noSpace(t.getMessage())) return Cause.NO_SPACE;
            for (Throwable s : t.getSuppressed()) {
                if (s instanceof OutOfMemoryError) return Cause.NO_MEMORY;
                if (noSpace(s.getMessage())) return Cause.NO_SPACE;
            }
        }
        depth = 0;
        for (Throwable t = error; t != null && depth < 12; t = t.getCause(), depth++) {
            if (t instanceof FileNotFoundException || t instanceof SecurityException) return Cause.FILE_GONE;
        }
        return Cause.OTHER;
    }

    static boolean noSpace(@Nullable String message) {
        if (message == null) return false;
        String m = message.toLowerCase(Locale.ROOT);
        return m.contains("enospc") || m.contains("no space left") || m.contains("edquot")
                || m.contains("disk quota exceeded") || m.contains("not enough space");
    }
}
