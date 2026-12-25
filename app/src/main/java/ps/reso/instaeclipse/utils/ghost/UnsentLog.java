package ps.reso.instaeclipse.utils.ghost;

import ps.reso.instaeclipse.compat.AndroidAppHelper;
import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import ps.reso.instaeclipse.utils.feature.FeatureCatalog;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/** Host-private history. The module mirror lives in another Android sandbox. */
public class UnsentLog {

    public static class Entry {
        private long rowId;
        public long cursor() { return rowId; }
        public final long time;       // when we captured it (wall clock)
        public final String thread;   // thread id it belongs to (for per-thread filtering)
        public final String id;       // message id (lets a kept bubble be re-marked after a restart; may be "")
        public final String sender;   // best-effort sender label (may be "")
        public final String text;
        public final String account, senderId;
        public final boolean own;     // unsent by this account itself ("Keep my own unsent messages")
        public final String media;    // file name in UnsentMedia's folder, "" when nothing was saved
        public Entry(long time, String thread, String sender, String text) {
            this(time, thread, "", sender, text);
        }
        public Entry(long time, String thread, String id, String sender, String text) {
            this(time, thread, id, sender, text, "", "", false, "");
        }
        Entry(long time, String thread, String id, String sender, String text, String account, String senderId,
              boolean own, String media) {
            this.own = own; this.media = media == null ? "" : media;
            this.account = account;
            this.senderId = senderId;
            this.time = time; this.thread = thread; this.id = id == null ? "" : id;
            this.sender = sender; this.text = text;
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong REVISION = new java.util.concurrent.atomic.AtomicLong();
    public static long revision() { return REVISION.get(); }
    private static void changed() {
        REVISION.incrementAndGet();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(
                ps.reso.instaeclipse.mods.ghost.ConversationMenuHook::refreshAll);
    }

    private static final String FILE_NAME = "ie_unsent_log.json";
    static final int SCHEMA = 3;
    /** Instagram's message JSON is bounded by the mirror's own limit; larger payloads keep the description only. */
    static final int MAX_JSON_CHARS = ps.reso.instaeclipse.library.core.MirrorMessage.MAX_JSON_CHARS;
    private static android.database.sqlite.SQLiteDatabase db;
    public enum RemovalResult { REMOVED, STALE, FAILED }

    private static android.database.sqlite.SQLiteDatabase database() {
        if (db != null) return db;
        Context context = AndroidAppHelper.currentApplication();
        if (context == null) throw new IllegalStateException();
        var local = context.openOrCreateDatabase("ie_unsent.db", Context.MODE_PRIVATE, null);
        try {
            boolean upgrading = local.getVersion() < SCHEMA;
            local.beginTransaction();
            try {
                if (local.getVersion() == 0) {
                    local.execSQL("CREATE TABLE history (n INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT NOT NULL,"
                            + " thread TEXT NOT NULL, item TEXT NOT NULL, sender TEXT NOT NULL, event INTEGER NOT NULL,"
                            + " sent_us INTEGER NOT NULL, kind TEXT NOT NULL, body TEXT NOT NULL)");
                    local.execSQL("CREATE UNIQUE INDEX verified ON history(account,thread,item,sender)"
                            + " WHERE account<>'' AND sender<>'' AND thread<>'' AND item<>''");
                    local.execSQL("CREATE INDEX timeline ON history(thread,n DESC)");
                    migrate(context, local);
                    local.setVersion(1);
                }
                if (local.getVersion() == 1) {
                    // v2: keep Instagram's own serialized message next to the description, so a
                    // removed row can be rebuilt with Instagram's parser after a restart. Additive.
                    local.execSQL("ALTER TABLE history ADD COLUMN json TEXT");
                    local.setVersion(2);
                }
                if (local.getVersion() == 2) {
                    // v3: own unsent messages and saved media files. Additive.
                    local.execSQL("ALTER TABLE history ADD COLUMN own INTEGER NOT NULL DEFAULT 0");
                    local.execSQL("ALTER TABLE history ADD COLUMN media TEXT");
                    local.setVersion(3);
                }
                if (local.getVersion() != SCHEMA) throw new IllegalStateException();
                local.setTransactionSuccessful();
            } finally { local.endTransaction(); }
            if (upgrading) ModuleLog.line("(InstaEclipse | UnsentLog) migration_committed");
            db = local;
            return local;
        } catch (Exception failure) {
            local.close();
            ModuleLog.line("(InstaEclipse | UnsentLog) database initialization failed; migration rolled back");
            throw new IllegalStateException(failure);
        }
    }

    /** Tests only: the next call opens the database again. */
    static synchronized void closeForTest() {
        if (db != null) db.close();
        db = null;
        index.clear();
    }

    private static void migrate(Context context, android.database.sqlite.SQLiteDatabase local) throws Exception {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.exists() && !new File(file + ".bak").exists()) return;
        JSONArray rows = new JSONArray(new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8));
        int imported = 0, ambiguous = 0;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String account = row.optString("account", ""), sender = row.optString("sender_id", "");
            String thread = row.optString("th", ""), item = row.optString("id", "");
            if (account.isEmpty() || sender.isEmpty() || account.equals(sender) || thread.isEmpty() || item.isEmpty()) {
                account = sender = "";
                ambiguous++;
            }
            String body = row.optString("m", "");
            if (body.length() >= 80 && body.matches("[A-Za-z0-9+/=_-]+")) body = "[Unavailable]";
            if (insert(local, account, thread, item, sender, row.optLong("t"), 0, "legacy", body)) imported++;
        }
        ModuleLog.line("(InstaEclipse | UnsentLog) migration staged imported=" + imported + " duplicates="
                + (rows.length() - imported) + " ambiguous=" + ambiguous + " failures=0");
    }

    private static boolean insert(android.database.sqlite.SQLiteDatabase local, String account, String thread,
            String item, String sender, long event, long sent, String kind, String body) {
        try (var statement = local.compileStatement("INSERT OR IGNORE INTO history"
                + "(account,thread,item,sender,event,sent_us,kind,body) VALUES(?,?,?,?,?,?,?,?)")) {
            statement.bindString(1, account);
            statement.bindString(2, thread);
            statement.bindString(3, item);
            statement.bindString(4, sender);
            statement.bindLong(5, event);
            statement.bindLong(6, sent);
            statement.bindString(7, kind);
            statement.bindString(8, body);
            return statement.executeInsert() != -1;
        }
    }

    public static RemovalResult removeEntry(Entry selected) { return removeEntry(selected, activeAccount()); }

    public static synchronized RemovalResult removeEntry(Entry selected, String account) {
        if (selected == null || selected.rowId <= 0) return RemovalResult.STALE;
        try {
            if (!selected.account.equals(account) || database().delete("history", "n=? AND account=?",
                    new String[]{Long.toString(selected.rowId), selected.account}) != 1)
                return RemovalResult.STALE;
        } catch (RuntimeException failure) { return RemovalResult.FAILED; }
        dropMedia(selected.media);
        changed();
        index.remove(new Identity(selected.account, selected.thread, selected.id, selected.senderId));
        ps.reso.instaeclipse.mods.ghost.KeepUnsentMessagesHook.onHistoryRemoved(
                selected.account, selected.thread, selected.id);
        return RemovalResult.REMOVED;
    }

    /** Synthetic-list/file seam; never looks up real user history. */
    static RemovalResult removeEntryFrom(List<Entry> entries, Entry selected, File destination) {
        int index = -1;
        for (int i = 0; i < entries.size(); i++) if (entries.get(i) == selected) { index = i; break; }
        if (index < 0) return RemovalResult.STALE;
        List<Entry> next = new ArrayList<>(entries);
        next.remove(index);
        try { writeSnapshot(destination, next); }
        catch (IOException failure) { return RemovalResult.FAILED; }
        entries.remove(index);
        return RemovalResult.REMOVED;
    }

    static void writeSnapshot(File destination, List<Entry> entries) throws IOException {
        if (destination == null) throw new IOException("Local history destination unavailable");
        AtomicFile atomic = new AtomicFile(destination);
        FileOutputStream output = null;
        try {
            JSONArray array = new JSONArray();
            for (Entry entry : entries) {
                JSONObject object = new JSONObject();
                object.put("t", entry.time); object.put("th", entry.thread);
                object.put("id", entry.id);
                if (!entry.account.isEmpty()) {
                    object.put("account", entry.account);
                    object.put("sender_id", entry.senderId);
                }
                object.put("s", entry.sender); object.put("m", entry.text);
                array.put(object);
            }
            byte[] bytes = array.toString().getBytes(StandardCharsets.UTF_8);
            output = atomic.startWrite();
            output.write(bytes);
            output.getFD().sync();
            atomic.finishWrite(output);
            output = null;
            // Some AtomicFile rename failures are only logged by Android. Verify the commit
            // before exposing a removal to callers or dropping the selected cached object.
            if (!java.util.Arrays.equals(bytes, atomic.readFully()))
                throw new IOException("Local history commit could not be verified");
        } catch (Exception failure) {
            atomic.failWrite(output);
            throw new IOException("Local history could not be saved", failure);
        }
    }

    public enum Outcome { inserted, already_present, invalid_scope, unsupported_type, serialize_failed, commit_failed }

    public static synchronized Outcome record(ps.reso.instaeclipse.library.core.MirrorMessage m, long event) {
        return record(m, event, false);
    }

    /** @param own a message this account unsent itself: only those may have the account as their sender */
    public static synchronized Outcome record(ps.reso.instaeclipse.library.core.MirrorMessage m, long event, boolean own) {
        if (m == null) return Outcome.serialize_failed;
        if (m.senderId == null || m.senderId.isEmpty() || m.accountKey.equals(m.senderId) != own) return Outcome.invalid_scope;
        String body = HistoryBody.describe(m.itemType, m.text);
        if (body == null) return Outcome.unsupported_type;
        try {
            var local = database();
            boolean inserted = insert(local, m.accountKey, m.threadKey, m.itemId, m.senderId, event,
                    m.timestampMicros, m.itemType, body);
            if (m.json != null && m.json.length() <= MAX_JSON_CHARS) {
                // Also fills the payload of a row an earlier version stored without it.
                local.execSQL("UPDATE history SET json=? WHERE account=? AND thread=? AND item=? AND sender=? AND json IS NULL",
                        new Object[]{m.json, m.accountKey, m.threadKey, m.itemId, m.senderId});
            }
            if (own) local.execSQL("UPDATE history SET own=1 WHERE account=? AND thread=? AND item=? AND sender=?",
                    new Object[]{m.accountKey, m.threadKey, m.itemId, m.senderId});
            index.put(new Identity(m.accountKey, m.threadKey, m.itemId, m.senderId), true);
            if (inserted) { trim(local, m.accountKey); changed(); }
            return inserted ? Outcome.inserted : Outcome.already_present;
        } catch (RuntimeException failure) { return Outcome.commit_failed; }
    }

    /**
     * Records a verified removal whose content could not be serialized: the identity (account,
     * conversation, item, sender) still comes from Instagram's own lookup, so the row keeps its
     * tag and stays in the trash, described honestly as unavailable.
     */
    public static synchronized Outcome recordIdentity(String account, String thread, String item, String sender, long event) {
        if (account == null || account.isEmpty() || thread == null || thread.isEmpty() || item == null || item.isEmpty()
                || sender == null || sender.isEmpty() || account.equals(sender)) return Outcome.invalid_scope;
        try {
            boolean inserted = insert(database(), account, thread, item, sender, event, 0, HistoryBody.UNAVAILABLE,
                    HistoryBody.describe(HistoryBody.UNAVAILABLE, null));
            index.put(new Identity(account, thread, item, sender), true);
            if (inserted) { trim(database(), account); changed(); }
            return inserted ? Outcome.inserted : Outcome.already_present;
        } catch (RuntimeException failure) { return Outcome.commit_failed; }
    }

    /** A verified history row that may be rebuilt in the conversation. {@code json} may be null. */
    public record Restorable(String item, String sender, String json) {}

    /** Newest first; only verified rows of this exact account and conversation. Worker thread. */
    public static synchronized List<Restorable> restorable(String account, String thread, int limit) {
        List<Restorable> out = new ArrayList<>();
        if (account == null || account.isEmpty() || thread == null || thread.isEmpty()) return out;
        try (var c = database().rawQuery("SELECT item,sender,json FROM history WHERE account=? AND thread=?"
                + " AND sender<>'' AND sender<>account AND item<>'' ORDER BY sent_us DESC, n DESC LIMIT "
                + Math.max(1, Math.min(limit, 500)), new String[]{account, thread})) {
            while (c.moveToNext()) out.add(new Restorable(c.getString(0), c.getString(1), c.isNull(2) ? null : c.getString(2)));
        }
        return out;
    }

    /** Stores a payload found later (e.g. in the module mirror) for a row saved without one. */
    public static synchronized void attachJson(String account, String thread, String item, String sender, String json) {
        if (json == null || json.length() > MAX_JSON_CHARS) return;
        try {
            database().execSQL("UPDATE history SET json=? WHERE account=? AND thread=? AND item=? AND sender=? AND json IS NULL",
                    new Object[]{json, account, thread, item, sender});
        } catch (RuntimeException failure) { ModuleLog.line("(InstaEclipse | UnsentLog) attach_failed"); }
    }

    /** The saved photo, video, voice message or GIF of message {@code item} is on the phone now. */
    public static synchronized boolean attach(String item, String media) {
        if (item == null || item.isEmpty()) return false;
        try (var statement = database().compileStatement("UPDATE history SET media=? WHERE item=?")) {
            statement.bindString(1, media);
            statement.bindString(2, item);
            if (statement.executeUpdateDelete() == 0) return false;
            changed();
            return true;
        } catch (RuntimeException failure) { ModuleLog.error("(InstaEclipse | UnsentLog) attach_failed"); return false; }
    }

    /** Deletes a saved file once no entry names it: two accounts in one chat share the file of a message. */
    private static void dropMedia(String media) {
        if (media == null || media.isEmpty()) return;
        try (var c = database().rawQuery("SELECT 1 FROM history WHERE media=? LIMIT 1", new String[]{media})) {
            if (c.moveToFirst()) return;
        }
        UnsentMedia.delete(media);
    }

    // ── "Messages to keep" and "Delete after" ───────────────────────────────────
    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static int limit() { return FeatureCatalog.num("unsent_limit"); }
    private static int keepDays() { return FeatureCatalog.num("unsent_keep_days"); }

    /** Entries (oldest first) over the limit or older than {@code days}; 0 keeps them all, for either. */
    static List<Entry> expired(List<Entry> entries, long now, int limit, int days) {
        List<Entry> out = new ArrayList<>();
        int over = limit <= 0 ? 0 : entries.size() - limit;
        for (int i = 0; i < entries.size(); i++)
            if (i < over || days > 0 && now - entries.get(i).time > days * DAY_MS) out.add(entries.get(i));
        return out;
    }

    /** Applies both to one account. Rows that never got an account are left alone. */
    private static boolean trim(android.database.sqlite.SQLiteDatabase local, String account) {
        int limit = limit(), days = keepDays();
        if (account == null || account.isEmpty() || limit <= 0 && days <= 0) return false;
        List<Entry> all = new ArrayList<>();
        try (var c = local.rawQuery("SELECT n,event,media FROM history WHERE account=? ORDER BY n", new String[]{account})) {
            while (c.moveToNext()) {
                Entry e = new Entry(c.getLong(1), "", "", "", "", account, "", false, c.getString(2));
                e.rowId = c.getLong(0);
                all.add(e);
            }
        }
        List<Entry> old = expired(all, System.currentTimeMillis(), limit, days);
        if (old.isEmpty()) return false;
        local.beginTransaction();
        try {
            for (Entry e : old) local.delete("history", "n=?", new String[]{Long.toString(e.rowId)});
            local.setTransactionSuccessful();
        } finally { local.endTransaction(); }
        for (Entry e : old) dropMedia(e.media);
        index.clear();
        return true;
    }

    /** Applies the limit and the age now (the settings changed, or the viewer opens). */
    public static synchronized void cleanUp() { cleanUp(activeAccount()); }

    static synchronized void cleanUp(String account) {
        try { if (trim(database(), account)) changed(); }
        catch (RuntimeException failure) { ModuleLog.error("(InstaEclipse | UnsentLog) cleanup failed"); }
    }

    // ── Data backup (DataBackup) ────────────────────────────────────────────────
    /** Every row of every account, oldest first. Saved media files are not part of a backup. */
    public static synchronized JSONArray exportRows() throws org.json.JSONException {
        JSONArray out = new JSONArray();
        try (var c = database().rawQuery("SELECT account,thread,item,sender,event,sent_us,kind,body,json,own FROM history ORDER BY n", null)) {
            while (c.moveToNext()) {
                JSONObject row = new JSONObject().put("account", c.getString(0)).put("th", c.getString(1))
                        .put("id", c.getString(2)).put("sender_id", c.getString(3)).put("t", c.getLong(4))
                        .put("sent_us", c.getLong(5)).put("kind", c.getString(6)).put("m", c.getString(7));
                if (!c.isNull(8)) row.put("json", c.getString(8));
                if (c.getInt(9) != 0) row.put("o", true);
                out.put(row);
            }
        }
        return out;
    }

    /** Adds the rows of a backup (this app's or an older one's) that the phone does not have. @return how many */
    public static synchronized int importRows(JSONArray rows) {
        var local = database();
        int added = 0;
        local.beginTransaction();
        try {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String account = row.optString("account", ""), sender = row.optString("sender_id", "");
                String thread = row.optString("th", ""), item = row.optString("id", ""), body = row.optString("m", "");
                boolean own = row.optBoolean("o");
                long event = row.optLong("t");
                boolean verified = !account.isEmpty() && !sender.isEmpty() && account.equals(sender) == own
                        && !thread.isEmpty() && !item.isEmpty();
                if (!verified) {
                    // No unique index covers these: the same row is recognized by its time, chat and text.
                    account = sender = "";
                    try (var same = local.rawQuery("SELECT 1 FROM history WHERE event=? AND thread=? AND body=? LIMIT 1",
                            new String[]{Long.toString(event), thread, body})) { if (same.moveToFirst()) continue; }
                }
                if (!insert(local, account, thread, item, sender, event, row.optLong("sent_us"),
                        verified ? row.optString("kind", "legacy") : "legacy", body)) continue;
                added++;
                String json = row.optString("json", "");
                if (!verified || json.length() > MAX_JSON_CHARS) json = "";
                if (own || !json.isEmpty()) local.execSQL("UPDATE history SET own=?, json=? WHERE account=? AND thread=? AND item=? AND sender=?",
                        new Object[]{verified && own ? 1 : 0, json.isEmpty() ? null : json, account, thread, item, sender});
            }
            local.setTransactionSuccessful();
        } finally { local.endTransaction(); }
        index.clear();
        if (added > 0) changed();
        return added;
    }

    /** The table itself, for the full backup. */
    public static synchronized android.database.sqlite.SQLiteDatabase forBackup() { return database(); }

    /**
     * Rows of a backup were added behind the phone's own: puts all of them back in the order they
     * were unsent, which is how the list is shown and which end of it the limit takes from.
     */
    public static synchronized void restored() {
        var local = database();
        local.beginTransaction();
        try {
            java.util.List<Long> order = new java.util.ArrayList<>();
            try (var c = local.rawQuery("SELECT n FROM history ORDER BY event,n", null)) {
                while (c.moveToNext()) order.add(c.getLong(0));
            }
            boolean sorted = true;
            for (int i = 1; i < order.size() && sorted; i++) sorted = order.get(i) > order.get(i - 1);
            if (!sorted) {
                // Through negative numbers: a new number may still belong to another row.
                try (var move = local.compileStatement("UPDATE history SET n=? WHERE n=?")) {
                    for (int i = 0; i < order.size(); i++) {
                        move.bindLong(1, -(i + 1L));
                        move.bindLong(2, order.get(i));
                        move.executeUpdateDelete();
                    }
                }
                local.execSQL("UPDATE history SET n=-n");
            }
            local.setTransactionSuccessful();
        } finally { local.endTransaction(); }
        index.clear();
    }

    private static long scalar(String query, String... args) {
        try (var cursor = database().rawQuery(query, args)) {
            return cursor.moveToFirst() ? cursor.getLong(0) : 0;
        } catch (RuntimeException failure) { return 0; }
    }

    // One exact sender for this server item. Never match the unassigned legacy partition.
    public static synchronized String verifiedSender(String account, String thread, String item) {
        if (account == null || account.isEmpty() || thread == null || thread.isEmpty()
                || item == null || item.isEmpty()) return null;
        try (var rows = database().rawQuery("SELECT sender FROM history WHERE account=? AND thread=? AND item=?"
                + " AND sender<>'' AND sender<>account LIMIT 2", new String[]{account, thread, item})) {
            if (!rows.moveToFirst()) return null;
            String sender = rows.getString(0);
            return rows.moveToNext() ? null : sender;
        }
    }

    private record Identity(String account, String thread, String item, String sender) {}
    private static final java.util.Map<Identity, Boolean> index = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<Identity, Boolean>(128, .75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<Identity, Boolean> oldest) {
                    return size() > 2048;
                }
            });
    private static final java.util.Set<Identity> pending = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public static final java.util.concurrent.Executor READS = java.util.concurrent.Executors.newSingleThreadExecutor();

    // The matcher must inspect visible rows even before the first asynchronous result.
    public static boolean hasVerified() { return true; }

    public static boolean containsVerified(String account, String thread, String item, String sender) {
        Identity key = new Identity(account, thread, item, sender);
        Boolean cached = index.get(key);
        if (cached != null) return cached;
        if (pending.add(key)) READS.execute(() -> {
            boolean found;
            try {
                synchronized (UnsentLog.class) {
                    try (var c = database().rawQuery("SELECT 1 FROM history WHERE account=? AND thread=? AND item=? AND sender=? LIMIT 1",
                            new String[]{account, thread, item, sender})) {
                        found = c.moveToFirst();
                        index.put(key, found);
                    }
                }
                if (found) ps.reso.instaeclipse.mods.ghost.KeepUnsentMessagesHook.historyReady();
            } catch (RuntimeException failure) { ModuleLog.line("(InstaEclipse | UnsentLog) read_failed"); }
            finally { pending.remove(key); }
        });
        return false;
    }

    public static String accountFor(Context context, String thread) {
        if (!(context instanceof android.app.Activity activity) || activity.isDestroyed() || activity.isFinishing()) return null;
        try {
            if (thread != null) {
                var snapshot = CurrentConversation.resolve(activity);
                if (snapshot != null) return thread.equals(snapshot.threadId) ? snapshot.accountId : null;
            }
            return CurrentConversation.accountId(activity);
        } catch (RuntimeException unavailable) { return null; }
    }

    private static String activeAccount() {
        try {
            return CurrentConversation.accountId(ps.reso.instaeclipse.mods.ui.UIHookManager.getCurrentActivity());
        } catch (RuntimeException unavailable) { return null; }
    }

    public static synchronized List<Entry> page(String account, String thread, long before, int count) {
        if (account == null || account.isEmpty()) throw new IllegalArgumentException("Unresolved account");
        List<Entry> result = new ArrayList<>();
        String[] args = thread == null ? new String[]{account, Long.toString(before)} : new String[]{account, Long.toString(before), thread};
        try (var c = database().rawQuery("SELECT n,event,thread,item,body,account,sender,kind,own,media FROM history WHERE account=? AND n<?"
                + (thread == null ? "" : " AND thread=?") + " ORDER BY n DESC LIMIT " + Math.max(1, Math.min(count, 200)), args)) {
            while (c.moveToNext()) {
                String body = HistoryBody.describe(c.getString(7), c.getString(4));
                Entry e = new Entry(c.getLong(1), c.getString(2), c.getString(3), "", body == null ? c.getString(4) : body,
                        c.getString(5), c.getString(6), c.getInt(8) != 0, c.getString(9));
                e.rowId = c.getLong(0);
                result.add(e);
            }
        } catch (RuntimeException failure) { ModuleLog.line("(InstaEclipse | UnsentLog) read_failed"); throw failure; }
        return result;
    }

    public static List<Entry> getAll() { return getForThread(null); }

    public static List<Entry> getForThread(String thread) {
        List<Entry> entries = new ArrayList<>();
        String account = activeAccount();
        if (account == null || account.isEmpty()) return entries;
        long before = Long.MAX_VALUE;
        while (true) {
            List<Entry> batch;
            try { batch = page(account, thread, before, 200); }
            catch (RuntimeException failure) { return new ArrayList<>(); }
            entries.addAll(batch);
            if (batch.size() < 200) return entries;
            before = batch.get(batch.size() - 1).rowId;
        }
    }

    public static synchronized int size() {
        String account = activeAccount();
        if (account == null || account.isEmpty()) return 0;
        try { return (int) scalar("SELECT COUNT(*) FROM history WHERE account=?", account); }
        catch (RuntimeException unavailable) { return 0; }
    }
    public static synchronized int unassignedCount() {
        try (var c = database().rawQuery("SELECT COUNT(*) FROM history WHERE account='' OR sender=''", null)) {
            if (!c.moveToFirst()) throw new IllegalStateException();
            return c.getInt(0);
        }
    }

    public static synchronized void clear() { delete(activeAccount(), null); }
    public static synchronized void clearThread(String thread) { if (thread != null) delete(activeAccount(), thread); }
    public static synchronized boolean delete(String account, String thread) {
        try {
            if (account == null || account.isEmpty()) return false;
            List<String> files = new ArrayList<>();
            try (var c = database().rawQuery("SELECT media FROM history WHERE media IS NOT NULL AND account=?"
                    + (thread == null ? "" : " AND thread=?"), thread == null ? new String[]{account} : new String[]{account, thread})) {
                while (c.moveToNext()) files.add(c.getString(0));
            }
            if (database().delete("history", thread == null ? "account=?" : "account=? AND thread=?",
                    thread == null ? new String[]{account} : new String[]{account, thread}) == 0) return false;
            for (String file : files) dropMedia(file);
            index.clear();
            changed();
            ps.reso.instaeclipse.mods.ghost.KeepUnsentMessagesHook.onHistoryRemoved(account, thread, null);
            return true;
        } catch (RuntimeException failure) { ModuleLog.line("(InstaEclipse | UnsentLog) delete failed"); return false; }

    }
}

