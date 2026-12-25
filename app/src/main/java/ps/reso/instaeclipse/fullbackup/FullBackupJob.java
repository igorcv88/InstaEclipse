package ps.reso.instaeclipse.fullbackup;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import ps.reso.instaeclipse.BuildConfig;
import ps.reso.instaeclipse.library.core.LibraryException;
import ps.reso.instaeclipse.utils.ipc.CompanionBridge;
import ps.reso.instaeclipse.utils.ipc.LockCommands;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * The one full backup or restore that is running, or its result. It lives in the app's process, not
 * in a screen: Instagram is in front while its half crosses.
 */
final class FullBackupJob {
    enum Phase { IDLE, WAITING, INSTAGRAM, APP, CHECKING, CONFIRM, DONE, FAILED }
    enum Kind { BACKUP, CHECK, RESTORE }
    enum Error { NONE, PASSWORD, NEWER, NO_SPACE, NO_ANSWER, CANCELLED, OTHER }

    /** Everything a screen shows; a new object for each change. */
    static final class State {
        final Kind kind;
        final Phase phase;
        final long bytes;
        final Error error;
        final Result result;
        final BackupFile.Info info;

        State(Kind kind, Phase phase, long bytes, Error error, Result result, BackupFile.Info info) {
            this.kind = kind; this.phase = phase; this.bytes = bytes; this.error = error; this.result = result; this.info = info;
        }
        boolean running() {
            return phase == Phase.WAITING || phase == Phase.INSTAGRAM || phase == Phase.APP || phase == Phase.CHECKING;
        }
    }

    static final class Result {
        long rows, files, skipped, size;
        boolean instagram, instagramExpected, configSkipped;
        final TreeSet<String> failed = new TreeSet<>();

        void add(JSONObject report) {
            if (report == null) return;
            rows += report.optLong("rows");
            files += report.optLong("files");
            skipped += report.optLong("skipped");
            if (!report.optBoolean("config", true)) configSkipped = true;
            JSONArray names = report.optJSONArray("failed");
            if (names != null) for (int i = 0; i < names.length() && i < 50; i++) failed.add(names.optString(i));
        }
    }

    interface Listener { void changed(State state); }

    /** Instagram has to be in front to start and to answer; it may first have to look its hooks up. */
    private static final long ANSWER_MS = 180_000, ASK_EVERY_MS = 2_500, STALL_MS = 180_000;

    private static State state = new State(null, Phase.IDLE, 0, Error.NONE, null, null);
    private static Listener listener;
    private static FullBackupJob current;

    static synchronized State state() { return state; }

    static void listen(Listener l) {
        State now;
        synchronized (FullBackupJob.class) { listener = l; now = state; }
        if (l != null) l.changed(now);
    }

    static synchronized void unlisten(Listener l) { if (listener == l) listener = null; }

    private static void show(State next) {
        Listener l;
        synchronized (FullBackupJob.class) { state = next; l = listener; }
        if (l != null) l.changed(next);
    }

    /** Back to the start; the password of a file that was only checked is forgotten. */
    static void reset() {
        FullBackupJob old;
        synchronized (FullBackupJob.class) {
            if (state.running()) return;
            old = current;
            current = null;
        }
        if (old != null) old.wipe();
        show(new State(null, Phase.IDLE, 0, Error.NONE, null, null));
    }

    // ---- one run ----

    private final Context ctx;
    private final Kind kind;
    private final Uri file;
    private final char[] password;
    private volatile boolean cancelled;
    private volatile long bytes, lastShown;
    private volatile Phase phase = Phase.WAITING;
    private BackupFile.Info info;

    private FullBackupJob(Context ctx, Kind kind, Uri file, char[] password) {
        this.ctx = ctx.getApplicationContext();
        this.kind = kind;
        this.file = file;
        this.password = password;
    }

    /** @return false when another one is still running. {@code password} is wiped when it isn't needed any more. */
    static boolean begin(Context ctx, Kind kind, Uri file, char[] password) { return begin(ctx, kind, file, password, null); }

    private static boolean begin(Context ctx, Kind kind, Uri file, char[] password, BackupFile.Info info) {
        FullBackupJob job = new FullBackupJob(ctx, kind, file, password);
        job.info = info;
        synchronized (FullBackupJob.class) {
            if (state.running()) return false;
            if (current != null) current.wipe();
            current = job;
            job.phase = kind == Kind.CHECK ? Phase.CHECKING : Phase.WAITING;
            state = new State(kind, job.phase, 0, Error.NONE, null, null);
        }
        FullBackupService.start(ctx);
        return true;
    }

    /** The user agreed to what the check found: the same file with the same password. */
    static boolean confirmRestore(Context ctx) {
        FullBackupJob checked;
        synchronized (FullBackupJob.class) {
            checked = current;
            if (checked == null || state.phase != Phase.CONFIRM) return false;
        }
        return begin(ctx, Kind.RESTORE, checked.file, checked.password.clone(), checked.info);
    }

    static void cancel() {
        FullBackupJob job;
        synchronized (FullBackupJob.class) { job = current; }
        if (job == null) return;
        job.cancelled = true;
    }

    private void wipe() { Arrays.fill(password, '\0'); }

    static FullBackupJob waiting() { synchronized (FullBackupJob.class) { return current; } }

    /** Blocking; on the service's thread. */
    void run() {
        Error error = Error.NONE;
        Result result = null;
        try {
            if (kind == Kind.BACKUP) result = backup();
            else if (kind == Kind.CHECK) info = check();
            else result = restore();
        } catch (Throwable t) {
            error = why(t);
            ModuleLog.error("(InstaEclipse | FullBackup) " + kind + " stopped (" + error + "): " + t.getClass().getSimpleName());
            if (kind == Kind.BACKUP) discard();
        }
        boolean keep = kind == Kind.CHECK && error == Error.NONE;
        if (!keep) wipe();
        phase = error != Error.NONE ? Phase.FAILED : keep ? Phase.CONFIRM : Phase.DONE;
        show(new State(kind, phase, bytes, error, result, info));
    }

    private Error why(Throwable t) {
        if (cancelled) return Error.CANCELLED;
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof NoAnswer) return Error.NO_ANSWER;
            if (c instanceof BackupFile.NewerVersion) return Error.NEWER;
            if (c instanceof LibraryException l && l.code == LibraryException.Code.BACKUP_INVALID) return Error.PASSWORD;
            if (c instanceof android.system.ErrnoException e && e.errno == android.system.OsConstants.ENOSPC) return Error.NO_SPACE;
            if (String.valueOf(c.getMessage()).contains("ENOSPC")) return Error.NO_SPACE;
        }
        // Opened with the right password, but not (all of) what a backup is made of.
        if (kind != Kind.BACKUP && (t instanceof EOFException || t instanceof java.util.zip.ZipException)) return Error.PASSWORD;
        return Error.OTHER;
    }

    private static final class NoAnswer extends IOException { }

    /** Instagram can be frozen or closed in the middle of its half; nothing would ever arrive again. */
    private void patience(long idle) throws IOException {
        if (cancelled) throw new IOException("cancelled");
        if (idle > STALL_MS) throw new NoAnswer();
    }

    private void moved(long more) throws IOException {
        if (cancelled) throw new IOException("cancelled");
        bytes += more;
        long now = SystemClock.elapsedRealtime();
        if (now - lastShown > 300) { lastShown = now; publish(); }
    }

    private void phase(Phase next) {
        phase = next;
        publish();
    }

    private void publish() { show(new State(kind, phase, bytes, Error.NONE, null, info)); }

    // ---- Instagram's half ----

    /** Asks Instagram until it takes its end of the pipe. */
    private ParcelFileDescriptor ask(FullBackupProvider.Session session) throws IOException {
        long until = SystemClock.elapsedRealtime() + ANSWER_MS;
        while (SystemClock.elapsedRealtime() < until) {
            if (cancelled) throw new IOException("cancelled");
            ctx.sendBroadcast(new Intent(InstagramSide.ACTION).setPackage(session.target)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .putExtra(InstagramSide.EXTRA_SESSION, session.id)
                    .putExtra(InstagramSide.EXTRA_RESTORE, session.restore));
            try { return session.pipe.get(ASK_EVERY_MS, TimeUnit.MILLISECONDS); }
            catch (TimeoutException again) { /* not started yet */ }
            catch (ExecutionException | InterruptedException e) { throw new IOException(e); }
        }
        throw new NoAnswer();
    }

    private JSONObject word(FullBackupProvider.Session session) throws IOException {
        long until = SystemClock.uptimeMillis() + STALL_MS;
        while (SystemClock.uptimeMillis() < until) {
            if (cancelled) throw new IOException("cancelled");
            try {
                Bundle word = session.done.get(500, TimeUnit.MILLISECONDS);
                if (word.getBoolean(FullBackupProvider.EXTRA_ERROR)) return null;
                return new JSONObject(word.getString(FullBackupProvider.EXTRA_REPORT, "{}"));
            } catch (TimeoutException again) { /* still putting the last things in their place */ }
            catch (JSONException e) { return null; }
            catch (ExecutionException | InterruptedException e) { throw new IOException(e); }
        }
        return null;
    }

    /** The Instagram to work with, or null when none is installed (or none this app trusts). */
    static String target(Context ctx) {
        String pkg = LockCommands.targetInstagram(ctx);
        return pkg != null && CompanionBridge.isTrustedHost(ctx, pkg) ? pkg : null;
    }

    // ---- backup ----

    private Result backup() throws IOException, JSONException {
        Result result = new Result();
        String target = target(ctx);
        result.instagramExpected = target != null;
        FullBackupProvider.Session session = target == null ? null : FullBackupProvider.expect(target, false);
        try (OutputStream out = output();
             BackupZip zip = BackupFile.create(out, password, this::moved)) {
            zip.put(BackupFile.MANIFEST, 0, true, o -> o.write(BackupFile.manifest(BuildConfig.VERSION_NAME, System.currentTimeMillis())));
            if (session != null) {
                ParcelFileDescriptor pipe = ask(session);
                phase(Phase.INSTAGRAM);
                boolean ended = false;
                try (InputStream raw = PipeStreams.input(pipe, this::patience);
                     ZipInputStream from = new ZipInputStream(new BufferedInputStream(raw, 64 * 1024))) {
                    for (ZipEntry e; (e = from.getNextEntry()) != null; ) {
                        if (e.getName().equals(SideBackup.END)) {
                            // Its own list of what it has: without it Instagram was closed half way.
                            JSONObject report = BackupFile.json(from);
                            result.add(report);
                            zip.text(BackupFile.IG + SideBackup.END, report.toString());
                            ended = true;
                        } else zip.stream(BackupFile.IG + e.getName(), e.getTime(), BackupZip.entryOf(from));
                    }
                }
                if (!ended) throw new IOException("Instagram broke off");
                result.instagram = true;
            }
            phase(Phase.APP);
            SideBackup side = new SideBackup(ctx, false);
            side.write(zip, BackupFile.APP);
            result.add(side.report());
            zip.text(BackupFile.END, "{}");
        } finally {
            if (session != null) FullBackupProvider.forget(session);
        }
        // Read back whole, as a restore would: a backup that can't be opened is found today.
        phase(Phase.CHECKING);
        check();
        result.size = size();
        return result;
    }

    private OutputStream output() throws IOException {
        OutputStream out = ctx.getContentResolver().openOutputStream(file, "wt");
        if (out == null) throw new FileNotFoundException();
        return new BufferedOutputStream(out, 64 * 1024);
    }

    private long size() {
        try (ParcelFileDescriptor f = ctx.getContentResolver().openFileDescriptor(file, "r")) {
            return f == null ? 0 : Math.max(0, f.getStatSize());
        } catch (Exception unknown) { return 0; }
    }

    /** Half a backup is no backup, and it would look like one. */
    private void discard() {
        try {
            if (DocumentsContract.deleteDocument(ctx.getContentResolver(), file)) return;
        } catch (Exception cannotDelete) { /* emptied instead */ }
        try (OutputStream out = ctx.getContentResolver().openOutputStream(file, "wt")) {
            ModuleLog.line("(InstaEclipse | FullBackup) the unfinished file was emptied");
        } catch (Exception ignored) { }
    }

    // ---- restore ----

    private BackupFile.Info check() throws IOException {
        try (InputStream in = input()) {
            return BackupFile.read(in, password, null);
        }
    }

    private InputStream input() throws IOException {
        InputStream in = ctx.getContentResolver().openInputStream(file);
        if (in == null) throw new FileNotFoundException();
        return new java.io.FilterInputStream(in) {
            @Override public int read(byte[] b, int off, int len) throws IOException {
                int n = in.read(b, off, len);
                // The check of a finished backup doesn't add to what was backed up.
                moved(kind == Kind.BACKUP || n < 0 ? 0 : n);
                return n;
            }
            @Override public int read() throws IOException { moved(0); return in.read(); }
        };
    }

    private Result restore() throws IOException, JSONException {
        // Read whole and found good before the user agreed; every piece is authenticated again as it is used.
        BackupFile.Info found = info;
        Result result = new Result();
        String target = target(ctx);
        result.instagramExpected = found.hasInstagram();
        SideBackup side = new SideBackup(ctx, false);
        ToInstagram there = !found.hasInstagram() || target == null ? null : new ToInstagram(target);
        try {
            if (there != null) { phase(Phase.WAITING); there.connect(); }
            phase(there == null ? Phase.APP : Phase.INSTAGRAM);
            try (InputStream in = input()) {
                BackupFile.read(in, password, (name, time, entry) -> {
                    if (name.startsWith(BackupFile.IG)) {
                        if (there != null) there.send(name.substring(BackupFile.IG.length()), time, entry);
                    } else if (name.startsWith(BackupFile.APP)) {
                        if (phase == Phase.INSTAGRAM) { there.end(); phase(Phase.APP); }
                        side.read(name.substring(BackupFile.APP.length()), time, entry);
                    }
                });
            }
            side.finish();
            result.add(side.report());
            if (there != null) {
                there.end();
                JSONObject word = there.broken ? null : word(there.session);
                result.instagram = word != null;
                result.add(word);
            }
        } finally {
            if (there != null) there.close();
        }
        return result;
    }

    /** Instagram's entries on their way back. Losing Instagram doesn't lose the app's own half. */
    private final class ToInstagram {
        final FullBackupProvider.Session session;
        private BackupZip zip;
        private ParcelFileDescriptor pipe;
        private boolean ended;
        boolean broken;

        ToInstagram(String target) { session = FullBackupProvider.expect(target, true); }

        void connect() throws IOException {
            pipe = ask(session);
            zip = new BackupZip(new BufferedOutputStream(PipeStreams.output(pipe, FullBackupJob.this::patience), 64 * 1024), true, more -> { });
        }

        void send(String name, long time, InputStream entry) throws IOException {
            if (broken) return;
            try {
                zip.stream(name, time, entry);
            } catch (IOException e) {
                if (cancelled || !zip.broken()) throw e;
                broken = true;
            }
        }

        void end() throws IOException {
            if (ended || broken) return;
            ended = true;
            try {
                zip.text(SideBackup.END, "{}");
                zip.close();
            } catch (IOException e) {
                if (cancelled) throw e;
                broken = true;
            }
        }

        void close() {
            FullBackupProvider.forget(session);
            try { if (pipe != null) pipe.close(); } catch (IOException ignored) { }
        }
    }
}
