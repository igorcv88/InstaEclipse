package ps.reso.instaeclipse.utils.patcher;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import ps.reso.instaeclipse.utils.core.IgCompat;

/**
 * The version read from the picked file itself (not its name), judged before the long part:
 * one InstaEclipse wasn't checked on, or older than the Instagram already on the phone. Either is
 * a warning the user may pass, never a block.
 */
final class PatchVersion {
    enum Support {
        /** Checked on this version, or another build of a checked one. */
        OK,
        /** Newer than anything checked: some features may not work. */
        NEWER,
        /** Older than anything checked: many features won't work. */
        OLDER,
        /** The file names no version. */
        UNKNOWN
    }

    /** What the worker found; {@link #needsAnswer()} says whether to ask before going on. */
    static final class Check {
        @Nullable final String version;
        final long code;
        final Support support;
        /** The Instagram on the phone, when the file is older than it; else null. */
        @Nullable final String installedVersion;

        Check(@Nullable String version, long code, Support support, @Nullable String installedVersion) {
            this.version = version;
            this.code = code;
            this.support = support;
            this.installedVersion = installedVersion;
        }

        boolean olderThanInstalled() {
            return installedVersion != null;
        }

        boolean needsAnswer() {
            return support != Support.OK || olderThanInstalled();
        }
    }

    private PatchVersion() { }

    static Support support(@NonNull IgCompat.Status status) {
        switch (status) {
            case TESTED:
            case CHECKED_OFFLINE:
            case UNTESTED_BUILD: return Support.OK;
            case NEWER:
            case NEWER_ALPHA: return Support.NEWER;
            case OLDER: return Support.OLDER;
            default: return Support.UNKNOWN;
        }
    }

    /**
     * @param installedCode the same package's version code on the phone, -1 when it isn't installed
     */
    static Check judge(@Nullable String version, long code, @NonNull IgCompat.Status status,
                       @Nullable String installedVersion, long installedCode) {
        boolean older = installedCode >= 0 && code > 0 && code < installedCode;
        return new Check(version, code, support(status),
                older ? (installedVersion == null ? "" : installedVersion) : null);
    }
}
