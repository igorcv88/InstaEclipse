package ps.reso.instaeclipse.mods.media;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.widget.Toast;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.download.DownloadEngine;
import ps.reso.instaeclipse.utils.history.HistoryStore;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * Back up / restore the module's own data kept in Instagram's private files, so it survives a
 * reinstall: deleted (unsent) messages, analyzed profiles (watchlist), followers history, hidden
 * chats, chat names, read receipt exceptions, pinned chats, people alerts, chat sounds and the
 * History list (without its pictures). Never the passcode, lock state, keys or anything secret.
 *
 * <p>Backup: one zip saved from Instagram's process to Download/InstaEclipse (no size limit).
 * Restore: the companion's picker (DataImportActivity) reads the zip and sends it here in Base64
 * pieces, since one broadcast can't carry more than about a megabyte. Deleted messages and History
 * are merged with what's on the phone; the other files are put back as they were. Instagram then
 * restarts so every store reloads from disk.
 */
public final class DataBackup {

    private static final String TAG = "(InstaEclipse | DataBackup) ";
    public static final String ACTION_RESTORE = "ps.reso.instaeclipse.ACTION_RESTORE_DATA";
    private static final String MANIFEST = "instaeclipse_data.json";
    private static final String UNSENT = "ie_unsent_log.json";
    /** Used when the "unsent_limit" setting can't be read; the setting's own default. */
    static final int DEFAULT_UNSENT_LIMIT = 1000;
    static final String HIDDEN = "ie_hidden_threads_v2.json";
    /** Hidden chats as saved before accounts were kept apart; only read from old backups. */
    static final String HIDDEN_V1 = "ie_hidden_threads.json";
    /** Small settings files of our own (not secrets), saved as JSON entries named PREFS + name + ".json". */
    static final String PREFS = "prefs_";
    static final String[] PREF_FILES = {"ie_pinned_chats", "ie_alert_people", "ie_chat_sounds"};
    /** The History list's entries (the database itself stays on the phone). */
    static final String HISTORY = "history_seen.json";
    private static final long MAX_BYTES = 64L << 20;

    private DataBackup() {}

    /** Files that belong in a backup: our stores only (not caches or logs). */
    static boolean included(String name) {
        return name.equals(UNSENT) || name.equals(HIDDEN) || name.equals(HIDDEN_V1) || name.equals("ie_thread_names.json") || name.equals("ie_post_counts.json")
                || name.equals("ie_read_receipt_whitelist.json")
                || name.startsWith("ie_watch") || name.startsWith("ie_followers_history_");
    }

    /** Which of the files in Instagram's folder go into a backup. */
    static List<File> backupFiles(File[] files) {
        List<File> out = new ArrayList<>();
        if (files == null) return out;
        boolean hasV2 = false;
        for (File f : files) if (f.isFile() && f.getName().equals(HIDDEN)) hasV2 = true;
        for (File f : files) {
            if (!f.isFile() || !included(f.getName())) continue;
            // Once the new file exists the app no longer reads the old one (its chats were carried over).
            if (hasV2 && f.getName().equals(HIDDEN_V1)) continue;
            out.add(f);
        }
        return out;
    }

    static String prefEntry(String file) { return PREFS + file + ".json"; }

    /** A settings file as JSON: key -> {"t": type, "v": value}. */
    static JSONObject prefsToJson(SharedPreferences p) throws Exception {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            Object v = e.getValue();
            JSONObject o = new JSONObject();
            if (v instanceof String) o.put("t", "s").put("v", v);
            else if (v instanceof Set) {
                JSONArray a = new JSONArray();
                for (Object x : (Set<?>) v) a.put(String.valueOf(x));
                o.put("t", "set").put("v", a);
            } else if (v instanceof Boolean) o.put("t", "b").put("v", v);
            else if (v instanceof Integer) o.put("t", "i").put("v", v);
            else if (v instanceof Long) o.put("t", "l").put("v", v);
            else if (v instanceof Float) o.put("t", "f").put("v", ((Float) v).doubleValue());
            else continue;
            out.put(e.getKey(), o);
        }
        return out;
    }

    /** Puts backed-up keys back; keys the backup doesn't have stay as they are. */
    static int jsonToPrefs(JSONObject in, SharedPreferences p) {
        SharedPreferences.Editor ed = p.edit();
        int n = 0;
        for (Iterator<String> it = in.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject o = in.optJSONObject(k);
            if (o == null) continue;
            switch (o.optString("t")) {
                case "s": ed.putString(k, o.optString("v")); break;
                case "set": {
                    JSONArray a = o.optJSONArray("v");
                    if (a == null) continue;
                    Set<String> set = new HashSet<>();
                    for (int i = 0; i < a.length(); i++) set.add(a.optString(i));
                    ed.putStringSet(k, set);
                    break;
                }
                case "b": ed.putBoolean(k, o.optBoolean("v")); break;
                case "i": ed.putInt(k, o.optInt("v")); break;
                case "l": ed.putLong(k, o.optLong("v")); break;
                case "f": ed.putFloat(k, (float) o.optDouble("v")); break;
                default: continue;
            }
            n++;
        }
        ed.commit();
        return n;
    }

    /**
     * Hidden chats from an old backup, in the account-scoped document the app reads now. The old
     * file never said which account a chat was hidden on, so its chats go to the unassigned part
     * (as the app's own migration does) and the phone's per-account chats are kept.
     */
    static String hiddenFromV1(String currentV2, byte[] v1) {
        JsonObject legacy = JsonParser.parseString(new String(v1, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject doc = null;
        if (currentV2 != null) {
            try {
                JsonObject cur = JsonParser.parseString(currentV2).getAsJsonObject();
                if (cur.has("version") && cur.get("version").getAsInt() == 2
                        && cur.has("accounts") && cur.get("accounts").isJsonObject()
                        && cur.has("legacyUnassigned") && cur.get("legacyUnassigned").isJsonObject()) doc = cur;
            } catch (RuntimeException ignored) { }
        }
        if (doc == null) {
            doc = new JsonObject();
            doc.addProperty("version", 2);
            doc.add("accounts", new JsonObject());
            doc.add("legacyUnassigned", new JsonObject());
        }
        JsonObject unassigned = doc.getAsJsonObject("legacyUnassigned");
        for (Map.Entry<String, JsonElement> e : legacy.entrySet()) {
            JsonElement v = e.getValue();
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) continue; // the store rejects anything else
            if (!unassigned.has(e.getKey())) unassigned.add(e.getKey(), v);
        }
        return doc.toString();
    }

    /** The user's "unsent_limit" setting, or its default when it can't be read. */
    private static int unsentLimit() {
        int n = 0;
        try { n = ps.reso.instaeclipse.utils.feature.FeatureCatalog.num("unsent_limit"); } catch (Throwable ignored) { }
        return n > 0 ? n : DEFAULT_UNSENT_LIMIT;
    }

    // ----- backup -----

    public static void export(Activity a) {
        Context app = a.getApplicationContext();
        new Thread(() -> {
            File zip = null;
            try {
                int count = 0;
                zip = File.createTempFile("ie_data_", ".zip", app.getCacheDir());
                try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
                    for (File f : backupFiles(app.getFilesDir().listFiles())) {
                        out.putNextEntry(new ZipEntry(f.getName()));
                        out.write(java.nio.file.Files.readAllBytes(f.toPath()));
                        out.closeEntry();
                        count++;
                    }
                    for (String name : PREF_FILES) {
                        JSONObject p = prefsToJson(app.getSharedPreferences(name, Context.MODE_PRIVATE));
                        if (p.length() == 0) continue;
                        out.putNextEntry(new ZipEntry(prefEntry(name)));
                        out.write(p.toString().getBytes(StandardCharsets.UTF_8));
                        out.closeEntry();
                        count++;
                    }
                    if (new File(app.getFilesDir(), "ie_history/history.db").isFile()) try {
                        JSONArray rows = HistoryStore.get(app).exportRows();
                        if (rows.length() > 0) {
                            out.putNextEntry(new ZipEntry(HISTORY));
                            out.write(rows.toString().getBytes(StandardCharsets.UTF_8));
                            out.closeEntry();
                            count++;
                        }
                    } catch (Throwable t) {
                        ModuleLog.error(TAG + "history left out: " + t);
                    }
                    JSONObject m = new JSONObject();
                    m.put("app", "InstaEclipse");
                    m.put("type", "data");
                    m.put("version", 2);
                    m.put("created", System.currentTimeMillis());
                    out.putNextEntry(new ZipEntry(MANIFEST));
                    out.write(m.toString().getBytes(StandardCharsets.UTF_8));
                    out.closeEntry();
                }
                String name = "instaeclipse_data_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".zip";
                DownloadPublisher.save(app, zip, name, "application/zip", "", "", false, new DownloadEngine.Cancellation());
                ModuleLog.line(TAG + "backup saved: " + count + " files, " + zip.length() + " bytes");
                toast(app, I18n.t(app, R.string.ig_data_backup_saved, "Download/InstaEclipse/" + name), true);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "backup failed: " + t);
                toast(app, I18n.t(app, R.string.ig_data_backup_failed), true);
            } finally {
                if (zip != null) zip.delete();
            }
        }, "IE-DataBackup").start();
    }

    /** Opens the companion's file picker, which sends the chosen backup back to Instagram. */
    public static void pickAndRestore(Activity a) {
        Intent i = new Intent();
        i.setComponent(new ComponentName("ps.reso.instaeclipse", "ps.reso.instaeclipse.mods.devops.config.DataImportActivity"));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtra("target_package", a.getPackageName());
        ps.reso.instaeclipse.utils.ipc.CompanionBridge.launchActivity(a, i);
    }

    // ----- restore -----

    private static final Map<String, String[]> PENDING = new HashMap<>();
    private static final Map<String, Long> PENDING_SINCE = new HashMap<>();
    // Pieces arrive in one burst; an unfinished restore expires instead of holding
    // up to 2000 x 120 KB in memory indefinitely.
    private static final long PENDING_TIMEOUT_MS = 10 * 60 * 1000L;

    public static void registerRestoreReceiver(Context context) {
        ps.reso.instaeclipse.utils.ipc.CompanionReceiver receiver = new ps.reso.instaeclipse.utils.ipc.CompanionReceiver() {
            @Override protected void onCommand(Context ctx, Intent intent) {
                String id = intent.getStringExtra("id");
                String piece = intent.getStringExtra("piece");
                int index = intent.getIntExtra("index", -1), total = intent.getIntExtra("total", 0);
                if (id == null || piece == null || total <= 0 || total > 2000 || index < 0 || index >= total) return;
                String[] parts;
                synchronized (PENDING) {
                    long now = System.currentTimeMillis();
                    Iterator<Map.Entry<String, Long>> stale = PENDING_SINCE.entrySet().iterator();
                    while (stale.hasNext()) {
                        Map.Entry<String, Long> e = stale.next();
                        if (now - e.getValue() > PENDING_TIMEOUT_MS) {
                            PENDING.remove(e.getKey());
                            stale.remove();
                            ModuleLog.line(TAG + "restore pieces expired (timeout)");
                        }
                    }
                    parts = PENDING.get(id);
                    if (parts == null) {
                        PENDING.clear(); // one restore at a time
                        PENDING_SINCE.clear();
                        parts = new String[total];
                        PENDING.put(id, parts);
                        PENDING_SINCE.put(id, now);
                        final String[] scheduled = parts;
                        new Handler(Looper.getMainLooper()).postDelayed(() -> {
                            synchronized (PENDING) {
                                if (PENDING.get(id) == scheduled) {
                                    PENDING.remove(id);
                                    PENDING_SINCE.remove(id);
                                    ModuleLog.line(TAG + "restore pieces expired (timeout)");
                                }
                            }
                        }, PENDING_TIMEOUT_MS);
                    }
                    if (parts.length != total) return;
                    parts[index] = piece;
                    for (String p : parts) if (p == null) return;
                    PENDING.remove(id);
                    PENDING_SINCE.remove(id);
                }
                final String[] all = parts;
                Context app = ctx.getApplicationContext();
                new Thread(() -> restore(app, all), "IE-DataRestore").start();
            }
        };
        try {
            ps.reso.instaeclipse.utils.core.IpcSecurity.registerCompanionOnlyReceiver(context, receiver, new IntentFilter(ACTION_RESTORE));
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ receiver: " + t.getMessage());
        }
    }

    private static void restore(Context app, String[] parts) {
        try {
            StringBuilder b64 = new StringBuilder();
            for (String p : parts) b64.append(p);
            byte[] zip = Base64.decode(b64.toString(), Base64.NO_WRAP);
            Map<String, byte[]> files = unzip(zip);
            if (!files.containsKey(MANIFEST) || !"data".equals(new JSONObject(new String(files.get(MANIFEST), StandardCharsets.UTF_8)).optString("type")))
                throw new IllegalArgumentException("not an InstaEclipse data backup");
            File dir = app.getFilesDir();
            int restored = 0;
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                String name = e.getKey();
                if (!included(name) || name.contains("/") || name.contains("\\")) continue;
                try {
                    if (name.equals(HIDDEN_V1)) {
                        if (files.containsKey(HIDDEN)) continue; // the newer copy wins
                        File target = new File(dir, HIDDEN);
                        String current = target.exists() ? new String(java.nio.file.Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8) : null;
                        write(target, hiddenFromV1(current, e.getValue()).getBytes(StandardCharsets.UTF_8));
                    } else {
                        byte[] data = name.equals(UNSENT) ? mergeUnsent(new File(dir, UNSENT), e.getValue(), unsentLimit()) : e.getValue();
                        write(new File(dir, name), data);
                    }
                    restored++;
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "skipped " + name + ": " + t);
                }
            }
            for (String name : PREF_FILES) {
                byte[] data = files.get(prefEntry(name));
                if (data == null) continue;
                try {
                    jsonToPrefs(new JSONObject(new String(data, StandardCharsets.UTF_8)), app.getSharedPreferences(name, Context.MODE_PRIVATE));
                    restored++;
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "skipped " + name + ": " + t);
                }
            }
            byte[] history = files.get(HISTORY);
            if (history != null) {
                try {
                    HistoryStore.get(app).importRows(new JSONArray(new String(history, StandardCharsets.UTF_8)));
                    restored++;
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "skipped history: " + t);
                }
            }
            ModuleLog.line(TAG + "restored " + restored + " files");
            toast(app, I18n.t(app, R.string.ig_data_restore_done, restored), false);
            // Every store keeps a copy in memory: restart so they all read the restored files.
            new Handler(Looper.getMainLooper()).postDelayed(() -> restart(app), 1800);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "restore failed: " + t);
            toast(app, I18n.t(app, R.string.ig_data_restore_failed), true);
        }
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws Exception {
        Map<String, byte[]> out = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[16384];
            while ((e = in.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) throw new IllegalArgumentException("backup too large");
                    bytes.write(buf, 0, n);
                }
                out.put(e.getName(), bytes.toByteArray());
            }
        }
        return out;
    }

    /**
     * Deleted messages from the backup and the phone, each once, oldest first. Every message that
     * was on the phone stays; when the total is over {@code limit}, only the oldest restored ones
     * that the phone didn't have are left out.
     */
    static byte[] mergeUnsent(File current, byte[] backup, int limit) throws Exception {
        Map<String, JSONObject> merged = new LinkedHashMap<>();
        Set<String> onPhone = new HashSet<>();
        JSONArray restored = new JSONArray(new String(backup, StandardCharsets.UTF_8));
        JSONArray phone = null;
        if (current.exists()) {
            try { phone = new JSONArray(new String(new android.util.AtomicFile(current).readFully(), StandardCharsets.UTF_8)); }
            catch (Throwable ignored) { }
        }
        for (int i = 0; i < restored.length(); i++) {
            JSONObject o = restored.optJSONObject(i);
            if (o != null) merged.put(unsentKey(o), o);
        }
        if (phone != null) for (int i = 0; i < phone.length(); i++) {
            JSONObject o = phone.optJSONObject(i);
            if (o == null) continue;
            String k = unsentKey(o);
            merged.put(k, o); // the phone's copy wins
            onPhone.add(k);
        }
        List<JSONObject> list = new ArrayList<>(merged.values());
        list.sort((x, y) -> Long.compare(x.optLong("t"), y.optLong("t")));
        int extra = list.size() - Math.max(limit, 0);
        if (extra > 0) {
            List<JSONObject> kept = new ArrayList<>(list.size());
            for (JSONObject o : list) {
                if (extra > 0 && !onPhone.contains(unsentKey(o))) { extra--; continue; }
                kept.add(o);
            }
            list = kept;
        }
        JSONArray out = new JSONArray();
        for (JSONObject o : list) out.put(o);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String unsentKey(JSONObject o) {
        return o.optLong("t") + "|" + o.optString("th") + "|" + o.optString("m");
    }

    private static void write(File f, byte[] data) throws Exception {
        android.util.AtomicFile atomic = new android.util.AtomicFile(f);
        FileOutputStream out = atomic.startWrite();
        try {
            out.write(data);
            atomic.finishWrite(out);
        } catch (Exception e) {
            atomic.failWrite(out);
            throw e;
        }
    }

    private static void restart(Context app) {
        ps.reso.instaeclipse.utils.core.RestartActivity.restartHost(app);
    }

    private static void toast(Context ctx, String text, boolean longer) {
        new Handler(Looper.getMainLooper()).post(() ->
                IeToast.makeText(ctx, text, longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show());
    }

    /** For the companion: the zip's Base64 split into broadcast-sized pieces. */
    public static List<String> pieces(InputStream in) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_BYTES) throw new IllegalArgumentException("backup too large");
            bytes.write(buf, 0, n);
        }
        String b64 = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
        List<String> out = new ArrayList<>();
        int size = 120_000;
        for (int i = 0; i < b64.length(); i += size) out.add(b64.substring(i, Math.min(b64.length(), i + size)));
        return out;
    }
}
