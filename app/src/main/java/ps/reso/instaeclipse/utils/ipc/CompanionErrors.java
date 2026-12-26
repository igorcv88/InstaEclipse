package ps.reso.instaeclipse.utils.ipc;

import android.content.Context;

/**
 * {@link CompanionBridge}'s error codes stay English (callers match them, for example to save in
 * Instagram instead); this turns one into plain, translated text that says what to do.
 */
public final class CompanionErrors {

    private CompanionErrors() {}

    /** The message for {@code error}, or 0 when it is already text for the user. */
    static int messageRes(String error) {
        if (error == null) return 0;
        if (error.startsWith("Companion connection") || error.startsWith("Companion unavailable")
                || error.startsWith("Companion disconnected")) return ps.reso.instaeclipse.R.string.qa_companion_unreachable;
        if (error.startsWith("Companion is busy")) return ps.reso.instaeclipse.R.string.qa_companion_busy;
        if (error.startsWith("Companion request failed") || error.startsWith("Companion launch failed"))
            return ps.reso.instaeclipse.R.string.qa_companion_failed;
        if (error.startsWith("Companion request denied")) return ps.reso.instaeclipse.R.string.qa_companion_denied;
        if (error.startsWith("Open this action from the current screen")) return ps.reso.instaeclipse.R.string.qa_companion_open_screen;
        if (error.startsWith("Invalid ")) return ps.reso.instaeclipse.R.string.qa_companion_bad_request;
        return 0;
    }

    /** Runs inside Instagram, so the module's own strings (the phone's language). */
    public static String userMessage(Context context, String error) {
        int res = messageRes(error);
        if (res == 0 || context == null) return error;
        String text = ps.reso.instaeclipse.utils.i18n.I18n.t(context, res);
        return text == null || text.isEmpty() ? error : text;
    }
}
