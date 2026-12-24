package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Where the patcher is, kept outside the screen so a rotation, a theme change or leaving the app
 * mid-patch comes back to the same page with the progress. Patching events reach the screen
 * that is open; the ones that end a step wait for the next screen when none is.
 */
final class PatchFlow implements ApkPatchWorker.Listener, SessionInstaller.Listener {
    enum Stage { SOURCE, OPTIONS, PATCH, INSTALL, DONE }

    /** The open patcher screen: worker and install events, and "something changed, redraw". */
    interface Screen extends ApkPatchWorker.Listener, SessionInstaller.Listener {
        void changed();
    }

    private static final int LOG_LINES = 600;
    private static final String RUN_PREFS = "instaeclipse_patcher";
    /** Set while a patch runs; still there on the next start means Android closed the app mid-patch. */
    private static final String RUN_AT = "runningSince", RUN_URI = "runningUri", RUN_NAME = "runningName",
            RUN_PHONE = "runningFromPhone";
    @Nullable private static PatchFlow current;

    Stage stage = Stage.SOURCE;
    @Nullable Uri sourceUri;
    @Nullable String sourceName;
    boolean fromPhone;
    @Nullable File patchedApk;
    @Nullable String patchedPackage;
    @Nullable String patchedVersion;
    long patchedCode;
    /** How saving the copy went, null when none was made yet. */
    @Nullable PatchedCopy.Result copy;
    /** Bytes cleared after the install; -1 when nothing was cleared. */
    long freed = -1;
    boolean originalKept;
    @Nullable ApkPatchWorker worker;
    boolean stopping;
    boolean installing, installed, installFailed, wasPatched;
    boolean clearing, saving;
    /** The last percentage, -1 while it can't be told. */
    int percent = -1;
    /** What went wrong on the patch or install page. */
    int problemTitle;
    @Nullable String problemText;
    @Nullable InstallProblem.Next problemNext;
    /** What the worker is doing right now (a bundle repeats its steps, so the list's last line can be older). */
    @Nullable String nowDoing;
    /** The log sheet is open; it opens again after a rotation. */
    boolean showLog;
    /** The checklist on the Patch page. */
    final PatchSteps checks = new PatchSteps();
    /** The version read from the picked file, null until the worker read it. */
    @Nullable PatchVersion.Check version;
    /** The worker waits for the user's answer about this version; null when nothing is asked. */
    @Nullable PatchVersion.Check ask;
    /** The version the user said to patch anyway, carried into a run started again right after. */
    @Nullable PatchVersion.Check versionYes;
    /** The patcher screen is in front (no result notification needed). */
    boolean visible;
    /** Android's daily limit for background work ended the run. */
    boolean timedOut;
    /** Finished steps, then the current one on the last line. */
    final List<String> steps = new ArrayList<>();
    /** Every status as it came, with the time. */
    final List<String> log = new ArrayList<>();

    private final Context app;
    @Nullable private Screen screen;
    /** The screen that last showed the flow; only it may end the flow. */
    @Nullable private Screen owner;
    private final List<Consumer<Screen>> missed = new ArrayList<>();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    private PatchFlow(Context app) {
        this.app = app;
    }

    @MainThread
    static PatchFlow get(@NonNull Context ctx) {
        if (current == null) current = new PatchFlow(ctx.getApplicationContext());
        return current;
    }

    /** True while there is work that a new screen must come back to. */
    static boolean busy() {
        return current != null && (current.worker != null || current.installing);
    }

    /** The flow now, or null when it ended and none started since. */
    @Nullable
    static PatchFlow peek() {
        return current;
    }

    /**
     * Starts over next time, unless something is still running or another screen took the flow
     * over (a second patcher screen opened on top must not end the one under it).
     */
    @MainThread
    static void end(@NonNull Screen by) {
        if (current != null && (current.owner == null || current.owner == by)) end();
    }

    /** Starts over next time, unless something is still running. */
    @MainThread
    static void end() {
        if (current != null && current.worker == null && !current.installing) {
            SessionInstaller.forget(current);
            current = null;
        }
    }

    /** True when nothing was picked or done yet, so a saved screen state may fill it in. */
    boolean fresh() {
        return stage == Stage.SOURCE && sourceUri == null && !fromPhone && patchedApk == null && worker == null;
    }

    /** The open screen gets the events; the ones it missed come first. */
    @MainThread
    void attach(@NonNull Screen to) {
        screen = to;
        owner = to;
        List<Consumer<Screen>> late = new ArrayList<>(missed);
        missed.clear();
        for (Consumer<Screen> e : late) e.accept(to);
    }

    /** True while {@code s} gets the events. */
    boolean attached(@NonNull Screen s) {
        return screen == s;
    }

    @MainThread
    void detach(@NonNull Screen from) {
        if (screen == from) screen = null;
    }

    private void deliver(Consumer<Screen> event) {
        if (screen != null) event.accept(screen);
        else missed.add(event);
    }

    /** Work that ran off the screen (saving, clearing) finished: the open screen redraws. */
    @MainThread
    void changed() {
        if (screen != null) screen.changed();
    }

    // ------------------------------------------------------------------ install events

    @Override public void onProgress(int percent) {
        main.post(() -> {
            this.percent = percent;
            step(app.getString(ps.reso.instaeclipse.R.string.patch_installing, percent));
            changed();
        });
    }

    @Override public void onResult(@Nullable InstallProblem problem) {
        main.post(() -> deliver(l -> l.onResult(problem)));
    }

    // ------------------------------------------------------------------ steps

    /** Starts the list of steps over; null empties it. */
    void say(@Nullable String line) {
        steps.clear();
        nowDoing = null;
        if (line != null) {
            steps.add(line);
            logLine(line);
        }
    }

    /** Adds a step, or updates the last one when only its percentage moved. */
    void step(String line) {
        String last = steps.isEmpty() ? "" : steps.get(steps.size() - 1);
        if (last.equals(line)) return;
        if (!last.isEmpty() && last.replaceAll("\\d+", "").equals(line.replaceAll("\\d+", ""))) {
            steps.set(steps.size() - 1, line);
        } else {
            steps.add(line);
        }
        logLine(line);
    }

    void logLine(String line) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        log.add(time + "  " + line);
        while (log.size() > LOG_LINES) log.remove(0);
    }

    void noProblem() {
        problemTitle = 0;
        problemText = null;
        problemNext = null;
    }

    // ------------------------------------------------------------------ running

    /** A patch starts: the checklist, the log's first lines, the background service and the marker. */
    @MainThread
    void begin(@NonNull ApkPatchWorker w, boolean bundleGuess, boolean save, @NonNull List<String> header) {
        worker = w;
        stopping = false;
        timedOut = false;
        ask = null;
        version = null;
        checks.reset(bundleGuess, save);
        for (String line : header) logLine(line);
        app.getSharedPreferences(RUN_PREFS, Context.MODE_PRIVATE).edit()
                .putLong(RUN_AT, System.currentTimeMillis())
                .putString(RUN_URI, sourceUri == null ? null : sourceUri.toString())
                .putString(RUN_NAME, sourceName)
                .putBoolean(RUN_PHONE, fromPhone).apply();
        PatchService.start(app);
    }

    /** Stop, from the screen or the notification. */
    @MainThread
    void stopNow() {
        if (worker == null || stopping) return;
        stopping = true;
        ask = null;
        worker.cancel();
        step(app.getString(ps.reso.instaeclipse.R.string.patcher_status_cancelling));
        PatchService.update(app, this, true);
        changed();
    }

    /** Android's time limit for background work ran out (Android 15+). */
    @MainThread
    void timedOut() {
        timedOut = true;
        logLine("Android's time limit for background work was reached");
        stopNow();
    }

    /** The user answered the version question. */
    @MainThread
    void answer(boolean goOn) {
        versionYes = goOn ? ask : null;
        ask = null;
        if (worker != null) worker.answer(goOn);
        logLine(goOn ? "Patch anyway: yes" : "Patch anyway: no");
        PatchService.update(app, this, true);
        changed();
    }

    /** A patch that was running when Android closed the app; null when there was none. */
    @Nullable
    static Interrupted interrupted(@NonNull Context ctx) {
        android.content.SharedPreferences p = ctx.getSharedPreferences(RUN_PREFS, Context.MODE_PRIVATE);
        long at = p.getLong(RUN_AT, 0);
        if (at <= 0) return null;
        String uri = p.getString(RUN_URI, null);
        return new Interrupted(at, uri == null ? null : Uri.parse(uri), p.getString(RUN_NAME, null),
                p.getBoolean(RUN_PHONE, false));
    }

    static void forgetInterrupted(@NonNull Context ctx) {
        ctx.getSharedPreferences(RUN_PREFS, Context.MODE_PRIVATE).edit()
                .remove(RUN_AT).remove(RUN_URI).remove(RUN_NAME).remove(RUN_PHONE).apply();
    }

    static final class Interrupted {
        final long at;
        @Nullable final Uri uri;
        @Nullable final String name;
        final boolean fromPhone;

        Interrupted(long at, @Nullable Uri uri, @Nullable String name, boolean fromPhone) {
            this.at = at;
            this.uri = uri;
            this.name = name;
            this.fromPhone = fromPhone;
        }
    }

    private void ended() {
        worker = null;
        stopping = false;
        ask = null;
        forgetInterrupted(app);
    }

    /** The step's name and what it does now, for the bar and the notification. */
    String nowText(Context ctx) {
        PatchSteps.Step at = checks.current();
        if (stopping) return ctx.getString(ps.reso.instaeclipse.R.string.patcher_status_cancelling);
        if (at == null) return nowDoing != null ? nowDoing : ctx.getString(ps.reso.instaeclipse.R.string.patch_pill_wait);
        String name = ctx.getString(stepName(at));
        String detail = checks.detail(at);
        String line = detail == null ? name : ctx.getString(ps.reso.instaeclipse.R.string.patch_step_detail, name, detail);
        int p = checks.percent(at);
        return p < 0 ? line : ctx.getString(ps.reso.instaeclipse.R.string.patch_bar_stage, line, p);
    }

    static int stepName(PatchSteps.Step step) {
        switch (step) {
            case COPY: return ps.reso.instaeclipse.R.string.patch_check_copy;
            case CHECK: return ps.reso.instaeclipse.R.string.patch_check_check;
            case PATCH: return ps.reso.instaeclipse.R.string.patch_check_patch;
            case SIGN: return ps.reso.instaeclipse.R.string.patch_check_sign;
            case PACK: return ps.reso.instaeclipse.R.string.patch_check_pack;
            default: return ps.reso.instaeclipse.R.string.patch_check_save;
        }
    }

    /** The plain-words reason shown on the failed step, and what to do about it. */
    static String reason(Context ctx, int statusRes, @Nullable String detail) {
        int r = statusRes;
        if (r == ps.reso.instaeclipse.R.string.patcher_err_space) return ctx.getString(r, detail);
        // The technical words for these are in the log; the plain ones say it all.
        if (r == ps.reso.instaeclipse.R.string.patcher_err_full || r == ps.reso.instaeclipse.R.string.patcher_err_memory
                || r == ps.reso.instaeclipse.R.string.patcher_err_file_gone || detail == null || detail.isEmpty()) {
            return ctx.getString(r);
        }
        return ctx.getString(ps.reso.instaeclipse.R.string.patcher_status_failed_detail, ctx.getString(r), detail);
    }

    static InstallProblem.Next next(int statusRes) {
        int r = statusRes;
        if (r == ps.reso.instaeclipse.R.string.patcher_err_space || r == ps.reso.instaeclipse.R.string.patcher_err_full) {
            return InstallProblem.Next.FREE_SPACE;
        }
        if (r == ps.reso.instaeclipse.R.string.patch_err_key) return InstallProblem.Next.RESTORE_KEY;
        if (r == ps.reso.instaeclipse.R.string.patcher_status_failed || r == ps.reso.instaeclipse.R.string.patcher_status_verify_failed
                || r == ps.reso.instaeclipse.R.string.patcher_err_memory) return InstallProblem.Next.TRY_AGAIN;
        if (r == ps.reso.instaeclipse.R.string.patcher_status_module_missing) return InstallProblem.Next.NONE;
        return InstallProblem.Next.OTHER_FILE;
    }

    // ------------------------------------------------------------------ worker events

    @Override public void onStep(PatchSteps.Step step, @Nullable String detail, int percent) {
        if (worker == null) return;
        boolean moved = checks.current() != step;
        checks.progress(step, detail, percent);
        this.percent = checks.barPercent();
        String name = app.getString(stepName(step));
        nowDoing = detail == null ? name : app.getString(ps.reso.instaeclipse.R.string.patch_step_detail, name, detail);
        if (moved) step(name);
        else if (detail != null && !log.isEmpty() && !log.get(log.size() - 1).endsWith(nowDoing)) logLine(nowDoing);
        PatchService.update(app, this, moved);
        changed();
    }

    @Override public void onPlan(boolean bundle, boolean save) {
        checks.plan(bundle, save);
        changed();
    }

    @Override public void onLog(String line) {
        logLine(line);
        if (screen != null) screen.changed();
    }

    @Override public void onVersion(PatchVersion.Check check) {
        version = check;
        changed();
    }

    @Override public void onAsk(PatchVersion.Check check) {
        if (worker == null || stopping) return;
        ask = check;
        PatchService.update(app, this, true);
        changed();
    }

    @Override public void onSuccess(File apk, String pkg, String versionName, long versionCode,
                                    @Nullable PatchedCopy.Result saved) {
        ended();
        checks.finish();
        percent = -1;
        patchedApk = apk;
        patchedPackage = pkg;
        patchedVersion = versionName;
        patchedCode = versionCode;
        copy = saved;
        // Kept until it is installed or deleted, even when Android closes the app meanwhile.
        LeftoverPatch.remember(app, apk, pkg, versionName, versionCode);
        PatchService.finished(app, this, ps.reso.instaeclipse.R.string.patch_note_ready,
                app.getString(ps.reso.instaeclipse.R.string.patch_note_ready_sub, versionName));
        deliver(l -> l.onSuccess(apk, pkg, versionName, versionCode, saved));
    }

    @Override public void onFailure(int statusRes, String detail) {
        PatchSteps.Step at = checks.current();
        ended();
        percent = -1;
        String text = reason(app, statusRes, detail);
        checks.fail(text);
        problemTitle = ps.reso.instaeclipse.R.string.patch_stopped;
        problemText = text;
        problemNext = next(statusRes);
        logLine("Failed at " + (at == null ? "start" : at.name().toLowerCase(Locale.ROOT)) + ": " + text
                + (detail == null || detail.isEmpty() ? "" : " | " + detail));
        for (String line : PatchReport.now(app)) logLine(line);
        PatchService.finished(app, this, ps.reso.instaeclipse.R.string.patch_stopped, text);
        deliver(l -> l.onFailure(statusRes, detail));
    }

    @Override public void onCancelled() {
        boolean limit = timedOut;
        ended();
        percent = -1;
        String text = app.getString(limit ? ps.reso.instaeclipse.R.string.patch_time_limit
                : ps.reso.instaeclipse.R.string.patcher_status_cancelled);
        checks.stop(text);
        PatchService.finished(app, this, limit ? ps.reso.instaeclipse.R.string.patch_stopped : 0, text);
        deliver(ApkPatchWorker.Listener::onCancelled);
    }

    @Override public void onMod(String packageName, String signer) {
        ended();
        percent = -1;
        checks.stop(app.getString(ps.reso.instaeclipse.R.string.patch_mod_title));
        PatchService.finished(app, this, ps.reso.instaeclipse.R.string.patch_mod_title,
                app.getString(ps.reso.instaeclipse.R.string.patch_note_open));
        deliver(l -> l.onMod(packageName, signer));
    }
}
