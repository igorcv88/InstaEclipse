package ps.reso.instaeclipse.mods.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.Toast;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.core.CompanionSync;
import ps.reso.instaeclipse.utils.core.LockGuard;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureCatalog;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Inside Instagram: a passcode lock switched off from the InstaEclipse app (or a restore, or a
 * sync) only goes off after the passcode was entered here. The passcode hash never leaves this
 * process, so Instagram shows its own prompt and applies the change itself on success.
 */
public final class LockOffPrompt {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long RETRY_MS = 600;

    private static String pendingKey;
    private static long pendingUntil;
    private static boolean showing;
    /** The screen the prompt is on and its lock: a screen closed under it gives no callback. */
    private static java.lang.ref.WeakReference<Activity> showingOn = new java.lang.ref.WeakReference<>(null);
    private static String showingKey;
    private static final Runnable RETRY = LockOffPrompt::tryShow;

    private LockOffPrompt() {}

    /** Reply states for {@link #request}. */
    public static final String DONE = "done", ASKING = "asking", REFUSED = "refused";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(SettingsManager.PREF_NAME, Context.MODE_PRIVATE);
    }

    /** From the stored settings, so it is right before the flags are loaded (startup sync). */
    public static boolean passcodeSet(SharedPreferences p) {
        try {
            String h = p.getString("lockDirectPasscode", "");
            return h != null && !h.isEmpty();
        } catch (ClassCastException e) {
            return false;
        }
    }

    private static boolean currentOn(SharedPreferences p, String key) {
        try {
            return p.contains(key) ? p.getBoolean(key, false) : FeatureFlags.defaultOn(key);
        } catch (ClassCastException e) {
            return false;
        }
    }

    /**
     * Called before a value from the companion is written. True when it may be written; otherwise
     * the lock stays on, the companion is told so, and a fresh change is turned into the prompt.
     */
    public static boolean allowFromCompanion(Context ctx, String key, Object value, long ts) {
        try {
            SharedPreferences p = prefs(ctx);
            if (LockGuard.moduleAccepts(key, value, currentOn(p, key), passcodeSet(p))) return true;
            ModuleLog.line("(InstaEclipse | Lock) the app asked to turn " + key + " off: kept on until the passcode is entered here");
            // A newer in-app stamp than the app's change: the app shows the lock as on again.
            p.edit().putLong("__igts_" + key, System.currentTimeMillis()).apply();
            CompanionSync.pushAsync(ctx);
            if (LockGuard.isFresh(ts, System.currentTimeMillis())) ask(key);
            return false;
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Lock) lock check failed, kept the setting: " + t);
            return !LockGuard.isGuarded(key);
        }
    }

    /**
     * The app's "turn this lock off" ({@code LockCommands}): off at once when no passcode is set
     * (nothing to check), else the passcode prompt as soon as Instagram is on screen.
     */
    public static String request(Context ctx, String key) {
        if (!LockGuard.isGuarded(key)) return REFUSED;
        SharedPreferences p = prefs(ctx);
        if (!currentOn(p, key)) return DONE;
        if (!passcodeSet(p)) {
            Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
            MAIN.post(() -> turnOff(app, key));
            return DONE;
        }
        ask(key);
        return ASKING;
    }

    /** Asks for the passcode to turn {@code key} off, now or once a screen of Instagram is in front. */
    public static void ask(String key) {
        MAIN.post(() -> {
            pendingKey = key;
            pendingUntil = SystemClock.elapsedRealtime() + LockGuard.ASK_TTL_MS;
            tryShow();
        });
    }

    private static void tryShow() {
        MAIN.removeCallbacks(RETRY);
        if (showing && gone(showingOn.get())) {
            // The screen closed with the prompt on it (no dismiss callback): ask again on the next one.
            showing = false;
            if (pendingKey == null && showingKey != null) pendingKey = showingKey;
            showingKey = null;
        }
        if (pendingKey == null) return;
        if (showing) {
            MAIN.postDelayed(RETRY, RETRY_MS);
            return;
        }
        if (SystemClock.elapsedRealtime() > pendingUntil) {
            ModuleLog.line("(InstaEclipse | Lock) passcode prompt for " + pendingKey + " not shown in time, the lock stays on");
            pendingKey = null;
            return;
        }
        Activity a = UIHookManager.getLastResumedActivity();
        // Not over the whole-app lock screen (that one asks first), and only on a screen in front.
        if (a == null || a.isFinishing() || !a.hasWindowFocus() || LockDirectMessagesHook.appLocked()) {
            MAIN.postDelayed(RETRY, RETRY_MS);
            return;
        }
        String key = pendingKey;
        pendingKey = null;
        try {
            show(a, key);
        } catch (Throwable t) {
            showing = false;
            ModuleLog.error("(InstaEclipse | Lock) passcode prompt failed, the lock stays on: " + t);
        }
    }

    private static boolean gone(Activity a) {
        return a == null || a.isFinishing() || a.isDestroyed();
    }

    private static void show(Activity a, String key) {
        showing = true;
        showingKey = key;
        showingOn = new java.lang.ref.WeakReference<>(a);
        String name = label(a, key);
        final ps.reso.instaeclipse.utils.dialog.IeDialog d = new ps.reso.instaeclipse.utils.dialog.IeDialog(a)
                .title(I18n.t(a, R.string.lock_safety_ask_title, name))
                .message(I18n.t(a, R.string.lock_safety_ask_message))
                .cancelable(false);
        final EditText code = d.input(I18n.t(a, R.string.ig_dialog_misc_lock_dms_current));
        code.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setGravity(Gravity.CENTER);
        code.setTextSize(22);
        code.setLetterSpacing(0.2f);
        final boolean[] done = {false};
        Runnable allowed = () -> {
            if (done[0]) return;
            done[0] = true;
            showing = false;
            showingKey = null;
            LockDirectMessagesHook.hideKeyboard(a, code);
            d.dismiss();
            turnOff(a.getApplicationContext(), key);
            toast(a, I18n.t(a, R.string.lock_safety_turned_off, name));
        };
        Runnable keep = () -> {
            if (done[0]) return;
            done[0] = true;
            showing = false;
            showingKey = null;
            LockDirectMessagesHook.hideKeyboard(a, code);
            toast(a, I18n.t(a, R.string.lock_safety_kept_on, name));
        };
        d.secondary(I18n.t(a, R.string.ig_dialog_cancel), keep);
        d.onClose(keep);
        d.primaryKeepOpen(I18n.t(a, R.string.lock_safety_turn_off), () -> {
            if (LockDirectMessagesHook.checkPass(code.getText().toString())) {
                allowed.run();
            } else {
                code.setText("");
                code.setError(LockDirectMessagesHook.failureText(a));
            }
        });
        // Closed any other way (screen gone, Instagram's own dismiss): free for the next ask.
        d.onDismiss(() -> {
            if (done[0]) return;
            showing = false;
        });
        android.app.Dialog shown = d.show();
        if (shown == null || !shown.isShowing()) {
            // IeDialog.show() swallows window errors: ask again on the next screen.
            showing = false;
            showingKey = null;
            if (!done[0]) {
                pendingKey = key;
                MAIN.postDelayed(RETRY, RETRY_MS);
            }
            return;
        }
        // The fingerprint unlocks here too (as on the lock screen), so a forgotten code isn't a lockout.
        if (FeatureFlags.lockUseFingerprint && LockDirectMessagesHook.canAuthenticate(a))
            LockDirectMessagesHook.promptBiometric(a, () -> { if (!done[0]) allowed.run(); });
    }

    /**
     * Turns the lock off: only that one key is written (with its in-app stamp, so the app takes
     * it over), not every flag from memory, which could undo settings a sync just stored.
     */
    private static void turnOff(Context ctx, String key) {
        prefs(ctx).edit().putBoolean(key, false)
                .putLong("__igts_" + key, System.currentTimeMillis()).apply();
        switch (key) {
            case "lockWholeApp": FeatureFlags.lockWholeApp = false; break;
            case "lockDirectMessages": FeatureFlags.lockDirectMessages = false; break;
            case "lockSavedCollections": FeatureFlags.lockSavedCollections = false; break;
            default: FeatureCatalog.set(key, false); break;
        }
        CompanionSync.pushAsync(ctx);
        ModuleLog.line("(InstaEclipse | Lock) " + key + " turned off from the app after the passcode");
    }

    /** The lock's name as the menu shows it. */
    public static String label(Context ctx, String key) {
        switch (key) {
            case "lockWholeApp": return I18n.t(ctx, R.string.ig_dialog_misc_lock_whole_app);
            case "lockDirectMessages": return I18n.t(ctx, R.string.ig_dialog_misc_lock_dms);
            case "lockSavedCollections": return I18n.t(ctx, R.string.ig_locked_coll_setting);
            default:
                FeatureCatalog.Entry e = FeatureCatalog.entry(key);
                return e != null ? I18n.t(ctx, e.label) : key;
        }
    }

    private static void toast(Context ctx, String text) {
        try {
            ps.reso.instaeclipse.utils.toast.IeToast.makeText(ctx, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) { }
    }
}
