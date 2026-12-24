package ps.reso.instaeclipse.utils.patcher;

import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import ps.reso.instaeclipse.R;

/**
 * "Install as a separate app": the user's choice (kept in the patcher prefs) and the decisions that
 * follow from it. While it is on, the whole patcher works on the copy's name, never on the official
 * Instagram, so nothing ever offers to remove or replace that one.
 */
final class CloneChoice {
    /** Patcher prefs: the switch, the package name and the name on the home screen (may be empty). */
    static final String KEY_ON = "cloneOn", KEY_PKG = "clonePkg", KEY_LABEL = "cloneLabel";

    /** What a package asked for by another screen means for the switch. */
    enum Preset { KEEP, ON, OFF }

    private CloneChoice() { }

    static boolean on(@NonNull SharedPreferences p) {
        return p.getBoolean(KEY_ON, false);
    }

    @NonNull
    static String pkg(@NonNull SharedPreferences p) {
        return clean(p.getString(KEY_PKG, null));
    }

    @NonNull
    static String label(@NonNull SharedPreferences p) {
        return clean(p.getString(KEY_LABEL, null));
    }

    /** What the user typed, without the spaces around it. */
    @NonNull
    static String clean(@Nullable CharSequence typed) {
        return typed == null ? "" : typed.toString().trim();
    }

    /** The line under the name field for a problem; 0 when the name is fine. */
    @StringRes
    static int problemText(@Nullable CloneRename.Problem p) {
        if (p == null) return 0;
        switch (p) {
            case EMPTY: return R.string.patch_clone_err_empty;
            case INVALID: return R.string.patch_clone_err_invalid;
            case OFFICIAL: return R.string.patch_clone_err_official;
            case OURS: return R.string.patch_clone_err_ours;
            case TAKEN: return R.string.patch_clone_err_taken;
            default: return 0;
        }
    }

    /**
     * The package the patcher installs and checks: the copy's name while the switch is on,
     * else (as before) the patched file's, the one another screen asked for, the one that opens
     * links, and Instagram's own last.
     */
    @NonNull
    static String targetPackage(boolean on, @Nullable String clonePkg, @Nullable String patched,
                                @Nullable String requested, @Nullable String linked) {
        if (on && clonePkg != null && !clonePkg.isEmpty()) return clonePkg;
        if (patched != null) return patched;
        if (requested != null) return requested;
        return linked != null ? linked : InstagramSignature.PACKAGE;
    }

    /**
     * The installed Instagram to read when "use the one on this phone" is picked. Off, it is the
     * target itself; on, it is the asked one, else the one that opens links (the copy is made from it).
     */
    @NonNull
    static String sourcePackage(boolean on, @NonNull String target, @Nullable String requested,
                                @Nullable String linked) {
        if (!on) return target;
        // The copy itself carries a renamed original that is no longer Meta's file: never patch from it.
        if (requested != null && !requested.equals(target)) return requested;
        return linked != null && !linked.equals(target) ? linked : InstagramSignature.PACKAGE;
    }

    /**
     * Another screen asked to patch {@code asked} again: a copy of ours turns the switch on with its
     * name, any other Instagram turns it off (it is updated under its own name), nothing keeps it.
     */
    @NonNull
    static Preset preset(@Nullable String asked, boolean known, boolean copyOfOurs) {
        if (asked == null || !known) return Preset.KEEP;
        if (copyOfOurs && !InstagramSignature.PACKAGE.equals(asked)) return Preset.ON;
        return Preset.OFF;
    }

    /** A patched file made for another name than the target can't be installed as it. */
    static boolean stale(@Nullable String patched, @NonNull String target) {
        return patched != null && !patched.equals(target);
    }
}
