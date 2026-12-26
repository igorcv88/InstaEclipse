package ps.reso.instaeclipse.library.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Local, permanent copy of every Direct message the device received, per (account, thread, item).
 * Lives in the module's process.
 *
 * <ul>
 *   <li>Current version: the newest complete representation Instagram gave. A thinner copy (no
 *       sender or no timestamp where the stored one has them) never replaces a complete one.</li>
 *   <li>Revisions: every distinct JSON ever seen for an item is kept (bounded per item), so an
 *       edit, a removed reaction or a stale page never erases what was known.</li>
 *   <li>A message Instagram later removes (unsend, expiry, pruning) stays; {@code unsent_at} records
 *       an unsend the device observed. Rows leave only when the user deletes a conversation.</li>
 * </ul>
 * Pages are read newest-first by keyset on {@code (timestamp_us, item_id)}: a conversation of any
 * size is walked through the index without loading it whole.
 */
public final class MessageMirror {
    static final int VERSION = 3;
    /** Distinct versions kept per message. */
    static final int MAX_REVISIONS = 64;
    /** Rows one offer may carry; the host splits larger pages. */
    public static final int MAX_BATCH = 200;

    private final Sql sql;
    private final Clock clock;

    @FunctionalInterface
    public interface Clock { long nowMillis(); }

    public MessageMirror(Sql sql, Clock clock) {
        this.sql = sql;
        this.clock = clock;
        migrate();
    }

    /** The tables themselves, for the full backup. */
    public Sql sql() { return sql; }

    private void migrate() {
        sql.inTransaction(() -> {
            int version = sql.userVersion();
            if (version >= VERSION) return null;
            if (version < 1) {
                sql.exec("CREATE TABLE IF NOT EXISTS messages("
                        + "account_key TEXT NOT NULL, thread_key TEXT NOT NULL, item_id TEXT NOT NULL,"
                        + "client_context TEXT, sender_id TEXT, item_type TEXT NOT NULL,"
                        + "timestamp_us INTEGER NOT NULL, text TEXT, json BLOB NOT NULL, json_sha TEXT NOT NULL,"
                        + "first_seen INTEGER NOT NULL, updated_at INTEGER NOT NULL, edited_at INTEGER,"
                        + "PRIMARY KEY(account_key, thread_key, item_id))");
                sql.exec("CREATE TABLE IF NOT EXISTS threads("
                        + "account_key TEXT NOT NULL, thread_key TEXT NOT NULL, title TEXT, participants_json TEXT,"
                        + "updated_at INTEGER NOT NULL, PRIMARY KEY(account_key, thread_key))");
            }
            if (version < 2) {
                // v2: unsend marker, every distinct version, a total order for keyset paging.
                sql.exec("ALTER TABLE messages ADD COLUMN unsent_at INTEGER");
                sql.exec("CREATE TABLE IF NOT EXISTS revisions("
                        + "account_key TEXT NOT NULL, thread_key TEXT NOT NULL, item_id TEXT NOT NULL,"
                        + "json_sha TEXT NOT NULL, json BLOB NOT NULL, first_seen INTEGER NOT NULL,"
                        + "PRIMARY KEY(account_key, thread_key, item_id, json_sha))");
                sql.exec("INSERT OR IGNORE INTO revisions(account_key, thread_key, item_id, json_sha, json, first_seen)"
                        + " SELECT account_key, thread_key, item_id, json_sha, json, updated_at FROM messages");
                sql.exec("DROP INDEX IF EXISTS messages_order");
                sql.exec("CREATE INDEX messages_order ON messages(account_key, thread_key, timestamp_us, item_id)");
            }
            sql.exec("CREATE TABLE IF NOT EXISTS unsent_events("
                    + "account_key TEXT NOT NULL, thread_key TEXT NOT NULL, item_id TEXT NOT NULL,"
                    + "sender_id TEXT NOT NULL, unsent_at INTEGER NOT NULL,"
                    + "PRIMARY KEY(account_key, thread_key, item_id, sender_id))");
            sql.setUserVersion(VERSION);
            return null;
        });
    }

    /** Result of one offer: totals and, item by item, {@link MirrorOfferQueue.Ack} status. */
    public static final class Upsert {
        public final int inserted, updated, unchanged, partial, refused;
        public final byte[] status;
        Upsert(int inserted, int updated, int unchanged, int partial, int refused, byte[] status) {
            this.inserted = inserted; this.updated = updated; this.unchanged = unchanged;
            this.partial = partial; this.refused = refused; this.status = status;
        }
    }

    /**
     * Stores one page of one thread. A null entry (unparseable JSON) or a message of another thread
     * or account is rejected; every other entry is stored (inserted, updated, unchanged, or kept as a
     * revision of a more complete current version).
     */
    public Upsert upsert(String accountKey, String threadKey, List<MirrorMessage> messages) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)) {
            throw new IllegalArgumentException("scope");
        }
        if (messages.size() > MAX_BATCH) throw new IllegalArgumentException("batch");
        return sql.inTransaction(() -> {
            int inserted = 0, updated = 0, unchanged = 0, partial = 0, refused = 0;
            byte[] status = new byte[messages.size()];
            long now = clock.nowMillis();
            for (int i = 0; i < messages.size(); i++) {
                MirrorMessage m = messages.get(i);
                if (m == null || !accountKey.equals(m.accountKey) || !threadKey.equals(m.threadKey)) {
                    refused++;
                    status[i] = MirrorOfferQueue.Ack.REJECTED;
                    continue;
                }
                status[i] = MirrorOfferQueue.Ack.STORED;
                String sha = sha256(m.json);
                List<Map<String, Object>> existing = sql.query("SELECT json_sha, text, sender_id, timestamp_us,"
                        + " item_type FROM messages WHERE account_key=? AND thread_key=? AND item_id=?",
                        accountKey, threadKey, m.itemId);
                if (!existing.isEmpty()) {
                    String sender = Sql.Rows.getString(existing.get(0), "sender_id");
                    if (sender != null && m.senderId != null && !sender.equals(m.senderId)) {
                        status[i] = MirrorOfferQueue.Ack.REJECTED;
                        refused++;
                        continue;
                    }
                }
                if (existing.isEmpty()) {
                    byte[] packed = deflate(m.json);
                    sql.insert("INSERT INTO messages(account_key, thread_key, item_id, client_context, sender_id,"
                                    + " item_type, timestamp_us, text, json, json_sha, first_seen, updated_at)"
                                    + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                            accountKey, threadKey, m.itemId, m.clientContext, m.senderId, m.itemType,
                            m.timestampMicros, m.text, packed, sha, now, now);
                    revision(accountKey, threadKey, m.itemId, sha, packed, now);
                    applyUnsentEvent(accountKey, threadKey, m.itemId);
                    inserted++;
                    continue;
                }
                Map<String, Object> old = existing.get(0);
                if (sha.equals(Sql.Rows.getString(old, "json_sha"))) {
                    unchanged++;
                    continue;
                }
                byte[] packed = deflate(m.json);
                revision(accountKey, threadKey, m.itemId, sha, packed, now);
                if (thinner(m, old)) {
                    partial++;
                    continue;
                }
                String oldText = Sql.Rows.getString(old, "text");
                boolean edited = oldText != null && m.text != null && !oldText.equals(m.text);
                sql.update("UPDATE messages SET client_context=COALESCE(?, client_context),"
                                + " sender_id=COALESCE(?, sender_id), item_type=?,"
                                + " timestamp_us=CASE WHEN ?>0 THEN ? ELSE timestamp_us END,"
                                + " text=?, json=?, json_sha=?, updated_at=?,"
                                + " edited_at=CASE WHEN ? THEN ? ELSE edited_at END"
                                + " WHERE account_key=? AND thread_key=? AND item_id=?",
                        m.clientContext, m.senderId, m.itemType, m.timestampMicros, m.timestampMicros,
                        m.text, packed, sha, now, edited ? 1 : 0, now,
                        accountKey, threadKey, m.itemId);
                applyUnsentEvent(accountKey, threadKey, m.itemId);
                updated++;
            }
            return new Upsert(inserted, updated, unchanged, partial, refused, status);
        });
    }

    /** A copy that lacks what the stored version has (sender, time, a known type) is not newer. */
    private static boolean thinner(MirrorMessage m, Map<String, Object> old) {
        if (m.senderId == null && Sql.Rows.getString(old, "sender_id") != null) return true;
        if (m.timestampMicros <= 0 && Sql.Rows.getLong(old, "timestamp_us") > 0) return true;
        return "unknown".equals(m.itemType) && !"unknown".equals(Sql.Rows.getString(old, "item_type"));
    }

    private void revision(String account, String thread, String item, String sha, byte[] packed, long now) {
        sql.exec("INSERT OR IGNORE INTO revisions(account_key, thread_key, item_id, json_sha, json, first_seen)"
                + " VALUES(?,?,?,?,?,?)", account, thread, item, sha, packed, now);
        sql.exec("DELETE FROM revisions WHERE account_key=? AND thread_key=? AND item_id=? AND json_sha NOT IN"
                + " (SELECT json_sha FROM revisions WHERE account_key=? AND thread_key=? AND item_id=?"
                + " ORDER BY first_seen DESC LIMIT " + MAX_REVISIONS + ")",
                account, thread, item, account, thread, item);
    }

    /** The current JSON of one stored message, or null. */
    public String latestJson(String accountKey, String threadKey, String itemId) {
        for (Map<String, Object> r : sql.query("SELECT json FROM messages WHERE account_key=? AND thread_key=?"
                + " AND item_id=? LIMIT 1", accountKey, threadKey, itemId)) {
            Object packed = r.get("json");
            if (packed instanceof byte[] bytes) return inflate(bytes);
        }
        return null;
    }

    /** Every distinct JSON kept for one message, oldest first. */
    public List<String> revisions(String accountKey, String threadKey, String itemId) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> r : sql.query("SELECT json FROM revisions WHERE account_key=? AND thread_key=?"
                + " AND item_id=? ORDER BY first_seen ASC, json_sha ASC", accountKey, threadKey, itemId)) {
            out.add(inflate((byte[]) r.get("json")));
        }
        return out;
    }

    /** Records that the device saw this message being unsent; the content stays. */
    public boolean markUnsent(String accountKey, String threadKey, String itemId) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)
                || !ImportRequest.validKey(itemId)) return false;
        return sql.update("UPDATE messages SET unsent_at=COALESCE(unsent_at, ?) WHERE account_key=?"
                + " AND thread_key=? AND item_id=?", clock.nowMillis(), accountKey, threadKey, itemId) > 0;
    }

    /** Persist verified removals even if the asynchronous page offer has not arrived yet. */
    public boolean recordIncomingUnsent(String accountKey, String threadKey, String itemId, String senderId) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)
                || !ImportRequest.validKey(itemId) || !ImportRequest.validKey(senderId)
                || accountKey.equals(senderId)) return false;
        return sql.inTransaction(() -> {
            sql.exec("INSERT OR IGNORE INTO unsent_events(account_key, thread_key, item_id, sender_id, unsent_at)"
                    + " VALUES(?,?,?,?,?)", accountKey, threadKey, itemId, senderId, clock.nowMillis());
            applyUnsentEvent(accountKey, threadKey, itemId);
            return true;
        });
    }

    private void applyUnsentEvent(String accountKey, String threadKey, String itemId) {
        sql.update("UPDATE messages SET unsent_at=(SELECT e.unsent_at FROM unsent_events e"
                + " WHERE e.account_key=messages.account_key AND e.thread_key=messages.thread_key"
                + " AND e.item_id=messages.item_id AND e.sender_id=messages.sender_id)"
                + " WHERE account_key=? AND thread_key=? AND item_id=? AND unsent_at IS NULL"
                + " AND EXISTS (SELECT 1 FROM unsent_events e WHERE e.account_key=messages.account_key"
                + " AND e.thread_key=messages.thread_key AND e.item_id=messages.item_id"
                + " AND e.sender_id=messages.sender_id)",
                accountKey, threadKey, itemId);
    }

    /** Deletes one conversation (messages, revisions, title). Returns the messages removed. */
    public int deleteThread(String accountKey, String threadKey) {
        return sql.inTransaction(() -> {
            int removed = sql.update("DELETE FROM messages WHERE account_key=? AND thread_key=?", accountKey, threadKey);
            sql.update("DELETE FROM revisions WHERE account_key=? AND thread_key=?", accountKey, threadKey);
            sql.update("DELETE FROM unsent_events WHERE account_key=? AND thread_key=?", accountKey, threadKey);
            sql.update("DELETE FROM threads WHERE account_key=? AND thread_key=?", accountKey, threadKey);
            return removed;
        });
    }

    public long count(String accountKey, String threadKey) {
        List<Map<String, Object>> r = sql.query("SELECT COUNT(*) AS n FROM messages WHERE account_key=? AND thread_key=?",
                accountKey, threadKey);
        return r.isEmpty() ? 0 : Sql.Rows.getLong(r.get(0), "n");
    }

    /** What is actually stored for one conversation. */
    public Map<String, Long> coverage(String accountKey, String threadKey) {
        Map<String, Object> r = sql.query("SELECT COUNT(*) AS n, MIN(timestamp_us) AS oldest, MAX(timestamp_us) AS newest,"
                + " SUM(CASE WHEN unsent_at IS NOT NULL THEN 1 ELSE 0 END) AS unsent FROM messages"
                + " WHERE account_key=? AND thread_key=?", accountKey, threadKey).get(0);
        Map<String, Long> out = new java.util.LinkedHashMap<>();
        out.put("messages", Sql.Rows.getLong(r, "n"));
        out.put("oldest_us", Sql.Rows.getLong(r, "oldest"));
        out.put("newest_us", Sql.Rows.getLong(r, "newest"));
        out.put("unsent", Sql.Rows.getLong(r, "unsent"));
        return out;
    }

    /** Keyset position: the last row of the previous page. */
    public static final class Cursor {
        final long timestampMicros;
        final String itemId;
        Cursor(long timestampMicros, String itemId) { this.timestampMicros = timestampMicros; this.itemId = itemId; }
        public static Cursor of(Row row) { return new Cursor(row.timestampMicros, row.itemId); }
    }

    private static final String ROW_COLUMNS = "item_id, sender_id, item_type, text, timestamp_us, edited_at, unsent_at, json";
    private static final String OLDER_PAGE = "SELECT " + ROW_COLUMNS + " FROM messages"
            + " WHERE account_key=? AND thread_key=? AND (timestamp_us<? OR (timestamp_us=? AND item_id<?))"
            + " ORDER BY timestamp_us DESC, item_id DESC LIMIT ?";

    /** Up to {@code limit} messages older than {@code cursor} (null: from the newest), newest first. */
    public List<Row> olderPage(String accountKey, String threadKey, Cursor cursor, int limit) {
        long ts = cursor == null ? Long.MAX_VALUE : cursor.timestampMicros;
        String id = cursor == null ? "￿" : cursor.itemId;
        List<Row> rows = new ArrayList<>();
        for (Map<String, Object> r : sql.query(OLDER_PAGE, accountKey, threadKey, ts, ts, id,
                Math.max(1, Math.min(limit, 1000)))) {
            rows.add(new Row(r));
        }
        return rows;
    }

    /** A page answered from the mirror in place of a page Instagram could not fetch. */
    public static final class LocalPage {
        /** Newest first; never a message the other side unsent (it would come back as live). */
        public final List<Row> rows;
        /** False: the boundary message is not stored here, so nothing can be said about what is older. */
        public final boolean boundaryKnown;
        /** More stored messages exist beyond this page. */
        public final boolean more;
        LocalPage(List<Row> rows, boolean boundaryKnown, boolean more) {
            this.rows = rows; this.boundaryKnown = boundaryKnown; this.more = more;
        }
    }

    /**
     * The stored messages just older than {@code beforeItemId} (the oldest message Instagram holds),
     * for answering Instagram's own "older page" request from local storage. The boundary must be a
     * stored message of this exact account and thread: paging never starts from a guess.
     */
    public LocalPage pageBefore(String accountKey, String threadKey, String beforeItemId, int limit) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)
                || !ImportRequest.validKey(beforeItemId)) return new LocalPage(new ArrayList<>(), false, false);
        List<Map<String, Object>> at = sql.query("SELECT timestamp_us FROM messages WHERE account_key=?"
                + " AND thread_key=? AND item_id=?", accountKey, threadKey, beforeItemId);
        Object ts = at.isEmpty() ? null : at.get(0).get("timestamp_us");
        if (!(ts instanceof Number) || ((Number) ts).longValue() <= 0) return new LocalPage(new ArrayList<>(), false, false);
        int wanted = Math.max(1, Math.min(limit, 200));
        Cursor cursor = new Cursor(((Number) ts).longValue(), beforeItemId);
        List<Row> rows = new ArrayList<>();
        // Unsent rows are skipped, not counted: read until one eligible row beyond the page is
        // known (more = true) or the start of the conversation is reached.
        while (rows.size() <= wanted) {
            List<Row> batch = olderPage(accountKey, threadKey, cursor, wanted + 1);
            for (Row r : batch) {
                if (r.unsentAt <= 0 && r.json != null && r.timestampMicros > 0) rows.add(r);
                if (rows.size() > wanted) break;
            }
            if (batch.size() < wanted + 1) break;
            cursor = Cursor.of(batch.get(batch.size() - 1));
        }
        boolean more = rows.size() > wanted;
        if (more) rows = new ArrayList<>(rows.subList(0, wanted));
        return new LocalPage(rows, true, more);
    }

    /** The query plan of {@link #olderPage}, for the index test. */
    String explainOlderPage() {
        StringBuilder plan = new StringBuilder();
        for (Map<String, Object> r : sql.query("EXPLAIN QUERY PLAN " + OLDER_PAGE, "1", "9", 1L, 1L, "1", 10)) {
            plan.append(r.get("detail")).append('\n');
        }
        return plan.toString();
    }

    /** Title and participants (user id → username JSON) of a thread; null values keep what is stored. */
    public void describeThread(String accountKey, String threadKey, String title, String participantsJson) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)) return;
        if (title != null && title.length() > 512) title = title.substring(0, 512);
        if (participantsJson != null && participantsJson.length() > 64 * 1024) participantsJson = null;
        String t = title, p = participantsJson;
        sql.inTransaction(() -> {
            long now = clock.nowMillis();
            if (sql.update("UPDATE threads SET title=COALESCE(?, title), participants_json=COALESCE(?, participants_json),"
                    + " updated_at=? WHERE account_key=? AND thread_key=?", t, p, now, accountKey, threadKey) == 0) {
                sql.insert("INSERT INTO threads(account_key, thread_key, title, participants_json, updated_at)"
                        + " VALUES(?,?,?,?,?)", accountKey, threadKey, t, p, now);
            }
            return null;
        });
    }

    /** A stored message. */
    public static final class Row {
        public final String itemId, senderId, itemType, text, json;
        public final long timestampMicros, editedAt, unsentAt;
        Row(Map<String, Object> r) {
            itemId = Sql.Rows.getString(r, "item_id");
            senderId = Sql.Rows.getString(r, "sender_id");
            itemType = Sql.Rows.getString(r, "item_type");
            text = Sql.Rows.getString(r, "text");
            timestampMicros = Sql.Rows.getLong(r, "timestamp_us");
            editedAt = Sql.Rows.getLong(r, "edited_at");
            unsentAt = Sql.Rows.getLong(r, "unsent_at");
            json = inflate((byte[]) r.get("json"));
        }
    }

    /** The whole thread, oldest first. */
    public List<Row> thread(String accountKey, String threadKey) {
        List<Row> rows = new ArrayList<>();
        for (Map<String, Object> r : sql.query("SELECT " + ROW_COLUMNS
                        + " FROM messages WHERE account_key=? AND thread_key=? ORDER BY timestamp_us ASC, item_id ASC",
                accountKey, threadKey)) {
            rows.add(new Row(r));
        }
        return rows;
    }

    /** A mirrored thread, for the list. */
    public static final class ThreadSummary {
        public final String accountKey, threadKey, title, participantsJson, lastText, lastType;
        public final long count, newestMicros;
        ThreadSummary(Map<String, Object> r) {
            accountKey = Sql.Rows.getString(r, "account_key");
            threadKey = Sql.Rows.getString(r, "thread_key");
            title = Sql.Rows.getString(r, "title");
            participantsJson = Sql.Rows.getString(r, "participants_json");
            count = Sql.Rows.getLong(r, "n");
            newestMicros = Sql.Rows.getLong(r, "newest");
            lastText = Sql.Rows.getString(r, "last_text");
            lastType = Sql.Rows.getString(r, "last_type");
        }
    }

    /** Every mirrored thread of every account, most recent first. */
    public List<ThreadSummary> threads() { return threads(null); }

    /** Mirrored threads of one account (every account when null), most recent first. */
    public List<ThreadSummary> threads(String accountKey) {
        List<ThreadSummary> result = new ArrayList<>();
        for (Map<String, Object> r : sql.query("SELECT m.account_key, m.thread_key, COUNT(*) AS n,"
                + " MAX(m.timestamp_us) AS newest, t.title, t.participants_json,"
                + " (SELECT x.text FROM messages x WHERE x.account_key=m.account_key AND x.thread_key=m.thread_key"
                + "  ORDER BY x.timestamp_us DESC LIMIT 1) AS last_text,"
                + " (SELECT x.item_type FROM messages x WHERE x.account_key=m.account_key AND x.thread_key=m.thread_key"
                + "  ORDER BY x.timestamp_us DESC LIMIT 1) AS last_type"
                + " FROM messages m LEFT JOIN threads t ON t.account_key=m.account_key AND t.thread_key=m.thread_key"
                + (accountKey == null ? "" : " WHERE m.account_key=?")
                + " GROUP BY m.account_key, m.thread_key ORDER BY newest DESC",
                accountKey == null ? new Object[0] : new Object[] {accountKey})) {
            result.add(new ThreadSummary(r));
        }
        return result;
    }

    /** The stored participants JSON (user id → username) of one thread, or null. */
    public String participants(String accountKey, String threadKey) {
        List<Map<String, Object>> r = sql.query("SELECT participants_json, title FROM threads"
                + " WHERE account_key=? AND thread_key=?", accountKey, threadKey);
        return r.isEmpty() ? null : Sql.Rows.getString(r.get(0), "participants_json");
    }

    public String title(String accountKey, String threadKey) {
        List<Map<String, Object>> r = sql.query("SELECT title FROM threads WHERE account_key=? AND thread_key=?",
                accountKey, threadKey);
        return r.isEmpty() ? null : Sql.Rows.getString(r.get(0), "title");
    }

    static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static byte[] deflate(String text) {
        byte[] input = text.getBytes(StandardCharsets.UTF_8);
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, input.length / 3));
            byte[] buffer = new byte[8192];
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer));
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    static String inflate(byte[] data) {
        if (data == null) return null;
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length * 4);
            byte[] buffer = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(buffer);
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break;
                out.write(buffer, 0, n);
                if (out.size() > 4 * MirrorMessage.MAX_JSON_CHARS) break;
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (DataFormatException | java.io.UnsupportedEncodingException corrupt) {
            return null;
        } finally {
            inflater.end();
        }
    }
}
