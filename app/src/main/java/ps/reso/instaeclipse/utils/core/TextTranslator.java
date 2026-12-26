package ps.reso.instaeclipse.utils.core;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Hands a piece of text to the user's translation app (#233) - no network or API keys of our own.
 *
 * Tries, in order: the system translate intent (handled by Google Translate and others), a
 * PROCESS_TEXT chooser (DeepL, Translate, …), then a plain share sheet. Each step is a straight
 * startActivity in try/catch rather than a resolveActivity check, because Instagram's own
 * package-visibility (<queries>) would hide most handlers from a lookup.
 */
public final class TextTranslator {

    private TextTranslator() {}

    public static void translate(Context ctx, String text) {
        if (ctx == null || text == null || text.trim().isEmpty()) return;
        boolean newTask = !(ctx instanceof Activity);

        Intent translate = new Intent("android.intent.action.TRANSLATE")
                .putExtra(Intent.EXTRA_TEXT, text);
        if (start(ctx, translate, newTask)) return;

        Intent process = new Intent(Intent.ACTION_PROCESS_TEXT)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
        if (start(ctx, Intent.createChooser(process, title(ctx)), newTask)) return;

        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        start(ctx, Intent.createChooser(send, title(ctx)), newTask);
    }

    /** Runs inside Instagram: the module's own strings, not Instagram's. */
    private static String title(Context ctx) {
        String t = ps.reso.instaeclipse.utils.i18n.I18n.t(ctx, ps.reso.instaeclipse.R.string.qa_translate_chooser);
        return t == null || t.isEmpty() ? "Translate" : t;
    }

    private static boolean start(Context ctx, Intent intent, boolean newTask) {
        try {
            if (newTask) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Translate) ⚠️ " + t);
            return false;
        }
    }
}
