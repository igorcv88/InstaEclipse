package ps.reso.instaeclipse.fullbackup;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import ps.reso.instaeclipse.analyzer.AnalyzerStore;
import ps.reso.instaeclipse.fullbackup.TableDump.Table;
import ps.reso.instaeclipse.library.android.AndroidSql;
import ps.reso.instaeclipse.library.android.MediaLibraryRuntime;
import ps.reso.instaeclipse.library.android.MessageMirrorRuntime;
import ps.reso.instaeclipse.library.core.LibraryBackup;
import ps.reso.instaeclipse.library.core.Sql;
import ps.reso.instaeclipse.mediacenter.MediaIndexDb;
import ps.reso.instaeclipse.mods.media.DataBackup;
import ps.reso.instaeclipse.utils.backup.SettingsBackupManager;
import ps.reso.instaeclipse.utils.backup.SettingsRestore;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.LockGuard;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.UnsentLog;
import ps.reso.instaeclipse.utils.history.HistoryStore;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * One side of the full backup: everything {@link BackupStores} names in the process this runs in,
 * the InstaEclipse app or Instagram. Written entry by entry and read back the same way, each to the
 * place it came from.
 *
 * <p>A store that can't be read or put back doesn't take the others with it; its name ends up in
 * {@link #failed} and is shown to the user. Only a problem with the stream itself ends everything.</p>
 */
final class SideBackup {
    static final String SETTINGS = "settings.json", FONTS = "fonts.json", LIBRARY = "library",
            START = "start.json", END = "end.json";
    static final String PREFS = "prefs/", DB = "db/", FILES = "files/";
    private static final String TAG = "(InstaEclipse | FullBackup) ";
    private static final String[] APP_DBS = {"direct_mirror", "library_coverage", "media_center", "analyzer"};
    private static final String[] IG_DBS = {"unsent", "history"};
    private static final long MAX_TEXT = 64L << 20;

    private final Context ctx;
    private final boolean instagram;
    private final File root;
    /** What the user is told: rows of the databases, files, and the names of what went wrong. */
    long rows, files, skipped;
    final TreeSet<String> failed = new TreeSet<>();
    private boolean configKept = true;
    private boolean unsentAdded;

    SideBackup(Context ctx, boolean instagram) {
        this.ctx = ctx.getApplicationContext() == null ? ctx : ctx.getApplicationContext();
        this.instagram = instagram;
        this.root = ctx.getFilesDir();
    }

    private interface Step { void run() throws Exception; }

    // ---- backup ----

    void write(BackupZip zip, String prefix) throws IOException {
        zip.text(prefix + START, "{\"version\":" + hostVersion() + "}");
        step(zip, "settings", () -> zip.text(prefix + SETTINGS, instagram ? SettingsBackupManager.toJson() : appSettings()));
        if (instagram) step(zip, "fonts", () -> zip.text(prefix + FONTS, fonts().toString()));
        for (String name : instagram ? BackupStores.IG_PREFS : BackupStores.APP_PREFS) {
            step(zip, name, () -> {
                JSONObject p = DataBackup.prefsToJson(ctx.getSharedPreferences(name, Context.MODE_PRIVATE));
                if (p.length() > 0) zip.text(prefix + PREFS + name + ".json", p.toString());
            });
        }
        // The library first: what the coverage says about a message names a file of the library.
        if (!instagram) step(zip, LIBRARY, () -> zip.put(prefix + LIBRARY, 0, false, out -> {
            LibraryBackup.ExportReport report = new LibraryBackup(MediaLibraryRuntime.get(ctx)).exportInto(out);
            files += report.blobs;
            skipped += report.skippedUnavailable;
        }));
        for (String name : instagram ? IG_DBS : APP_DBS) {
            if (!exists(name)) continue;
            step(zip, name, () -> zip.put(prefix + DB + name, 0, true, out -> rows += TableDump.write(sql(name), tables(name), out)));
        }
        for (String path : BackupStores.files(instagram, root)) {
            File file = new File(root, path);
            // Deleted since it was listed (a story ran out, a limit was reached): not a failure.
            if (!file.isFile()) continue;
            step(zip, path.substring(0, path.indexOf('/') < 0 ? path.length() : path.indexOf('/')), () -> {
                zip.file(prefix + FILES + path, file);
                files++;
            });
        }
        try {
            zip.text(prefix + END, report().toString());
        } catch (JSONException impossible) {
            throw new IOException(impossible);
        }
    }

    private void step(BackupZip zip, String name, Step step) throws IOException {
        try {
            step.run();
        } catch (Exception | LinkageError e) {
            if (zip.broken()) throw e instanceof IOException io ? io : new IOException(e);
            fail(name, e);
        }
    }

    private void fail(String name, Throwable why) {
        failed.add(name);
        ModuleLog.error(TAG + name + ": " + why.getClass().getSimpleName());
    }

    JSONObject report() throws JSONException {
        return new JSONObject().put("rows", rows).put("files", files).put("skipped", skipped)
                .put("failed", new JSONArray(failed)).put("version", hostVersion()).put("config", configKept);
    }

    private long hostVersion() {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).getLongVersionCode();
        } catch (Exception unknown) { return 0; }
    }

    /** What this side's databases are called and whether there is one: asking must not create it. */
    private boolean exists(String name) {
        switch (name) {
            case "direct_mirror": return ctx.getDatabasePath("direct_mirror.db").isFile();
            case "library_coverage": return ctx.getDatabasePath("media_library.db").isFile();
            case "media_center": return ctx.getDatabasePath(MediaIndexDb.NAME).isFile();
            case "analyzer": return ctx.getDatabasePath(AnalyzerStore.NAME).isFile();
            case "history": return new File(root, "ie_history/history.db").isFile();
            default: return true;
        }
    }

    private Sql sql(String name) throws IOException {
        switch (name) {
            case "direct_mirror": return MessageMirrorRuntime.get(ctx).sql();
            case "library_coverage": return MediaLibraryRuntime.get(ctx).sql();
            case "media_center": return AndroidSql.over(MediaIndexDb.get(ctx).getWritableDatabase());
            case "analyzer": return AndroidSql.over(AnalyzerStore.get(ctx).getWritableDatabase());
            case "unsent": return AndroidSql.over(UnsentLog.forBackup());
            case "history": return AndroidSql.over(HistoryStore.get(ctx).database());
            default: throw new IOException("unknown database");
        }
    }

    private List<Table> tables(String name) {
        switch (name) {
            case "direct_mirror": return BackupStores.mirror();
            case "library_coverage": return BackupStores.libraryCoverage();
            case "media_center": return BackupStores.mediaCenter(root);
            case "analyzer": return BackupStores.analyzer();
            case "unsent": return BackupStores.unsent();
            default: return BackupStores.history();
        }
    }

    // ---- settings ----

    private String appSettings() throws JSONException {
        JSONObject settings = new JSONObject();
        for (Map.Entry<String, Object> e : SettingsRestore.backupEntries(CommonUtils.companionCache(ctx).getAll()).entrySet()) {
            settings.put(e.getKey(), e.getValue());
        }
        return new JSONObject().put("version", 1).put("settings", settings).toString();
    }

    /** As the settings restore of the app does it: Extreme Mode and the passcode locks can't be lifted this way. */
    private void restoreAppSettings(String json) throws IOException {
        SharedPreferences cache = CommonUtils.companionCache(ctx);
        Map<String, Object> parsed = SettingsRestore.filterLocked(SettingsRestore.parse(json), SettingsRestore.isLocked(
                cache.getBoolean("isExtremeMode", false), cache.getString("focusLockUntil", ""), System.currentTimeMillis()));
        Map<String, Object> restored = LockGuard.keepLocksOn(parsed,
                key -> cache.getBoolean(key, FeatureFlags.defaultOn(key)), cache.getBoolean(LockGuard.PASSCODE_SET, false));
        SharedPreferences.Editor editor = cache.edit();
        for (Map.Entry<String, Object> e : SettingsRestore.parseCompanionLocal(json).entrySet()) {
            if (e.getValue() instanceof Boolean on) editor.putBoolean(e.getKey(), on);
            else editor.putString(e.getKey(), (String) e.getValue());
        }
        if (!editor.commit()) throw new IOException("settings not saved");
        CommonUtils.broadcastBatchToInstagram(ctx, restored);
    }

    private static JSONObject fonts() throws JSONException {
        return new JSONObject().put("font", FeatureFlags.customFontPath != null && !FeatureFlags.customFontPath.isEmpty())
                .put("fontId", FeatureFlags.customFontCatalogId)
                .put("emoji", FeatureFlags.customEmojiPath != null && !FeatureFlags.customEmojiPath.isEmpty())
                .put("emojiId", FeatureFlags.customEmojiCatalogId);
    }

    private JSONObject fonts;

    // ---- restore ----

    /** Puts one entry where it belongs. {@code name} is without the side's prefix. */
    void read(String name, long time, InputStream in) throws IOException {
        Source source = new Source(in);
        try {
            restore(name, time, source);
        } catch (Exception | LinkageError e) {
            // The file or the pipe itself: what follows can't be read either.
            if (source.failed != null) throw source.failed;
            // The same names the backup reports: the store, or the folder of a file.
            String store = name.startsWith(FILES) || name.startsWith(DB) || name.startsWith(PREFS)
                    ? name.substring(name.indexOf('/') + 1) : name;
            int slash = store.indexOf('/');
            fail(slash < 0 ? store : store.substring(0, slash), e);
        }
    }

    private void restore(String name, long time, InputStream in) throws Exception {
        if (name.equals(START)) {
            madeOn = new JSONObject(text(in)).optLong("version");
        } else if (name.equals(SETTINGS)) {
            String json = text(in);
            if (!instagram) { restoreAppSettings(json); return; }
            SettingsBackupManager.fromJson(json);
            SettingsManager.saveAllFlags();
        } else if (instagram && name.equals(FONTS)) {
            fonts = new JSONObject(text(in));
        } else if (name.startsWith(PREFS) && name.endsWith(".json")) {
            String prefs = name.substring(PREFS.length(), name.length() - 5);
            if (!(instagram ? BackupStores.IG_PREFS : BackupStores.APP_PREFS).contains(prefs)) return;
            DataBackup.jsonToPrefs(new JSONObject(text(in)), ctx.getSharedPreferences(prefs, Context.MODE_PRIVATE));
        } else if (!instagram && name.equals(LIBRARY)) {
            files += new LibraryBackup(MediaLibraryRuntime.get(ctx)).restoreFrom(BackupZip.entryOf(in)).itemsRestored;
        } else if (name.startsWith(DB)) {
            String db = name.substring(DB.length());
            if (!java.util.Arrays.asList(instagram ? IG_DBS : APP_DBS).contains(db)) return;
            long added = TableDump.read(sql(db), tables(db), in);
            rows += added;
            if (db.equals("unsent") && added > 0) unsentAdded = true;
        } else if (name.startsWith(FILES)) {
            restoreFile(name.substring(FILES.length()), time, in);
        }
    }

    private void restoreFile(String path, long time, InputStream in) throws Exception {
        if (!BackupStores.isFile(instagram, path)) return;
        File target = new File(root, path);
        if (!target.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) return;
        if (path.equals(BackupStores.CONFIG) && madeOn != hostVersion()) {
            configKept = false;
            return;
        }
        if (BackupStores.merged(path)) {
            String backup = text(in);
            String phone = target.isFile() ? new String(java.nio.file.Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8) : null;
            String merged;
            try {
                merged = BackupStores.merge(path, phone, backup, root);
            } catch (JSONException damaged) {
                // The phone's own list can't be read: the backup's is better than none.
                merged = BackupStores.merge(path, null, backup, root);
            }
            write(target, 0, new java.io.ByteArrayInputStream(merged.getBytes(StandardCharsets.UTF_8)));
        } else {
            boolean media = path.indexOf('/') > 0 && !path.equals(BackupStores.CONFIG);
            if (media && target.isFile() && target.length() > 0) { skipped++; return; }
            write(target, time, in);
            if (new File(target.getPath() + ".bak").delete()) ModuleLog.line(TAG + "older copy dropped");
        }
        files++;
    }

    /** The whole file or nothing: written beside and moved into place. */
    private static void write(File target, long time, InputStream in) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("no folder");
        File part = new File(target.getPath() + ".part");
        try {
            try (FileOutputStream out = new FileOutputStream(part)) {
                BackupZip.copy(in, out);
                out.getFD().sync();
            }
            // The size limits delete the oldest files first: they have to keep their age.
            if (time > 0 && !part.setLastModified(time)) ModuleLog.line(TAG + "a file lost its date");
            java.nio.file.Files.move(part.toPath(), target.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
    }

    /** The version of this side's app the backup was made on. */
    private long madeOn = -1;

    /** After the last entry: what only works once every file is there. */
    void finish() {
        try {
            if (unsentAdded) UnsentLog.restored();
        } catch (RuntimeException e) { fail("unsent", e); }
        if (fonts == null) return;
        File font = new File(root, BackupStores.FONT), emoji = new File(root, BackupStores.EMOJI);
        if (fonts.optBoolean("font") && font.isFile()) {
            FeatureFlags.customFontPath = font.getAbsolutePath();
            FeatureFlags.customFontCatalogId = fonts.optString("fontId");
        }
        if (fonts.optBoolean("emoji") && emoji.isFile()) {
            FeatureFlags.customEmojiPath = emoji.getAbsolutePath();
            FeatureFlags.customEmojiCatalogId = fonts.optString("emojiId");
        }
        SettingsManager.saveAllFlags();
    }

    static String text(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        for (int n; (n = in.read(buffer)) > 0; ) {
            if (out.size() + n > MAX_TEXT) throw new IOException("too large");
            out.write(buffer, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /** Tells a bad entry from a stream that broke off. */
    private static final class Source extends java.io.FilterInputStream {
        IOException failed;
        Source(InputStream in) { super(in); }
        @Override public int read() throws IOException {
            try { return in.read(); } catch (IOException e) { failed = e; throw e; }
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            try { return in.read(b, off, len); } catch (IOException e) { failed = e; throw e; }
        }
        @Override public void close() { }
    }
}
