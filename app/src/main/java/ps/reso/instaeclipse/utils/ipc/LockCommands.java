package ps.reso.instaeclipse.utils.ipc;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.function.Consumer;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.utils.core.CompanionPrefs;
import ps.reso.instaeclipse.utils.core.IpcSecurity;
import ps.reso.instaeclipse.utils.core.LockGuard;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * The InstaEclipse app asking Instagram to turn a passcode lock off. The passcode hash stays in
 * Instagram, so the app can't check it: Instagram shows its own passcode prompt and applies the
 * change itself (see {@code LockOffPrompt}), then sends its settings back as usual.
 *
 * <p>Two ways in, so it also works for an Instagram that isn't running: the command over the
 * companion-only receiver (answered over a private Binder reply, so the app knows the module is
 * there), and an ask left in the app's settings ({@link LockGuard#ASK_KEY}) that Instagram's sync
 * reads on its next resume. Either way the app then brings Instagram to the front.
 */
public final class LockCommands {
    public static final String ACTION_LOCK_OFF = BuildConfig.APPLICATION_ID + ".ACTION_LOCK_OFF";
    static final String EXTRA_KEY = "key";
    static final String EXTRA_STATE = "state";
    /** Stamp of the same ask left in the app's settings, so Instagram doesn't ask twice. */
    static final String EXTRA_TS = "ts";

    /** A running Instagram with this InstaEclipse answers at once. */
    private static final long ANSWER_MS = 2500;
    private static final long OPEN_DELAY_MS = 1200;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private LockCommands() {}

    /** Result of {@link #askLockOff}. */
    public enum Outcome {
        /** Instagram turned it off (no passcode was set, or it was off already). */
        DONE,
        /** Instagram asks for the passcode; it has been brought to the front. */
        ASKING,
        /** No answer: Instagram is opened and asks when it comes up, if InstaEclipse runs in it. */
        NO_ANSWER
    }

    /**
     * Companion: asks {@code pkg} to turn the lock {@code key} off after its passcode prompt.
     * {@code done} runs on the main thread.
     */
    public static void askLockOff(Context ctx, String pkg, String key, Consumer<Outcome> done) {
        Context app = ctx.getApplicationContext();
        long ts = leaveAsk(app, pkg, key);
        boolean[] over = {false};
        ModuleReplies.Pending[] pending = {null};
        Runnable noAnswer = () -> {
            if (over[0]) return;
            over[0] = true;
            if (pending[0] != null) pending[0].cancel();
            ModuleLog.line("(InstaEclipse) lock off " + key + ": " + pkg + " did not answer, opening it");
            done.accept(Outcome.NO_ANSWER);
            openSoon(app, pkg);
        };
        Intent request = new Intent(ACTION_LOCK_OFF).setPackage(pkg)
                .putExtra(EXTRA_KEY, key)
                .putExtra(EXTRA_TS, ts)
                .putExtra(IpcSecurity.EXTRA_NONCE, IpcSecurity.newNonce());
        try {
            pending[0] = ModuleReplies.request(app, request, data -> {
                if (over[0]) return;
                over[0] = true;
                MAIN.removeCallbacks(noAnswer);
                String state = data.getString(EXTRA_STATE, "");
                if ("done".equals(state)) {
                    clearAsk(app);
                    done.accept(Outcome.DONE);
                } else {
                    done.accept(Outcome.ASKING);
                    openSoon(app, pkg);
                }
            });
        } catch (RuntimeException ignored) { }
        if (pending[0] == null) noAnswer.run();
        else MAIN.postDelayed(noAnswer, ANSWER_MS);
    }

    /**
     * The Instagram whose settings the app shows (with several copies, the one that reported them
     * last), else the picked one; null when that isn't installed.
     */
    @androidx.annotation.Nullable
    public static String targetInstagram(Context ctx) {
        String shown = null;
        try {
            shown = CompanionPrefs.get(ctx).getString(LockGuard.SHOWN_KEY, null);
        } catch (ClassCastException ignored) { }
        if (installed(ctx, shown)) return shown;
        String picked = ps.reso.instaeclipse.utils.core.CommonUtils.activeInstagramPackage(ctx);
        return installed(ctx, picked) ? picked : null;
    }

    private static boolean installed(Context ctx, String pkg) {
        if (pkg == null || !ps.reso.instaeclipse.utils.core.KnownInstagrams.isKnown(ctx, pkg)) return false;
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception gone) {
            return false;
        }
    }

    /** The ask in the app's settings, for an Instagram that only reads it when it comes up. */
    private static long leaveAsk(Context app, String pkg, String key) {
        long now = System.currentTimeMillis();
        try {
            CompanionPrefs.get(app).edit()
                    .putString(LockGuard.ASK_KEY, key)
                    .putLong("__ts_" + LockGuard.ASK_KEY, now)
                    .putString("__to_" + LockGuard.ASK_KEY, pkg)
                    .commit();
            CompanionPrefs.makeReadable(app);
        } catch (Throwable ignored) { }
        return now;
    }

    private static void clearAsk(Context app) {
        try {
            SharedPreferences.Editor e = CompanionPrefs.get(app).edit();
            e.remove(LockGuard.ASK_KEY).remove("__ts_" + LockGuard.ASK_KEY).remove("__to_" + LockGuard.ASK_KEY).commit();
        } catch (Throwable ignored) { }
    }

    /** Opens Instagram a moment later, so the app's note is read before Instagram covers it. */
    private static void openSoon(Context app, String pkg) {
        MAIN.postDelayed(() -> open(app, pkg), OPEN_DELAY_MS);
    }

    private static void open(Context app, String pkg) {
        Intent launch = app.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) return;
        try {
            app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            ModuleLog.error("(InstaEclipse) could not open " + pkg + ": " + e);
        }
    }

    // ── Instagram side (called from the companion-only receiver) ─────────────

    public static void onLockOff(Context ctx, Intent intent) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        String key = intent.getStringExtra(EXTRA_KEY);
        ps.reso.instaeclipse.utils.core.CompanionSync.markApplied(app, LockGuard.ASK_KEY, intent.getLongExtra(EXTRA_TS, 0));
        String state = ps.reso.instaeclipse.mods.ui.LockOffPrompt.request(app, key);
        ModuleLog.line("(InstaEclipse | Lock) the app asked to turn " + key + " off: " + state);
        Bundle b = new Bundle();
        b.putString(EXTRA_STATE, state);
        String nonce = intent.getStringExtra(IpcSecurity.EXTRA_NONCE);
        if (nonce != null && nonce.matches("[0-9a-f]{32}")) b.putString(IpcSecurity.EXTRA_NONCE, nonce);
        ModuleReplies.reply(intent, b);
    }
}
