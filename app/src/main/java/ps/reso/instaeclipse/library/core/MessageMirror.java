package ps.reso.instaeclipse.library.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Local, permanent copy of every Direct message the device received, per (account, thread, item).
 * Lives in the module's process. Updates are upserts: an edit or a new reaction replaces the JSON;
 * a message Instagram later removes (unsend, expiry, pruning) stays. Nothing here deletes rows.
 */
public final class MessageMirror {
    static final int VERSION = 1;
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

    private void migrate() {
        sql.inTransaction(() -> {
            if (sql.userVersion() >= VERSION) return null;
            sql.exec("CREATE TABLE IF NOT EXISTS messages("
                    + "account_key TEXT NOT NULL, thread_key TEXT NOT NULL, item_id TEXT NOT NULL,"
                    + "client_context TEXT, sender_id TEXT, item_type TEXT NOT NULL,"
                    + "timestamp_us INTEGER NOT NULL, text TEXT, json BLOB NOT NULL, json_sha TEXT NOT NULL,"
                    + "first_seen INTEGER NOT NULL, updated_at INTEGER NOT NULL, edited_at INTEGER,"
                    + "PRIMARY KEY(account_key, thread_key, item_id))");
            sql.exec("CREATE INDEX IF NOT EXISTS messages_order ON messages(account_key, thread_key, timestamp_us)");
            sql.exec("CREATE TABLE IF NOT EXISTS threads("
                    + "account_key TEXT NOT NULL, thread_key TEXT NOT NULL, title TEXT, participants_json TEXT,"
                    + "updated_at INTEGER NOT NULL, PRIMARY KEY(account_key, thread_key))");
            sql.setUserVersion(VERSION);
            return null;
        });
    }

    /** Result of one offer. */
    public static final class Upsert {
        public final int inserted, updated, unchanged, refused;
        Upsert(int inserted, int updated, int unchanged, int refused) {
            this.inserted = inserted; this.updated = updated; this.unchanged = unchanged; this.refused = refused;
        }
    }

    /** Stores one page of one thread. Messages of another thread or account are refused. */
    public Upsert upsert(String accountKey, String threadKey, Collection<MirrorMessage> messages) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)) {
            throw new IllegalArgumentException("scope");
        }
        if (messages.size() > MAX_BATCH) throw new IllegalArgumentException("batch");
        return sql.inTransaction(() -> {
            int inserted = 0, updated = 0, unchanged = 0, refused = 0;
            long now = clock.nowMillis();
            for (MirrorMessage m : messages) {
                if (m == null || !accountKey.equals(m.accountKey) || !threadKey.equals(m.threadKey)) {
                    refused++;
                    continue;
                }
                String sha = sha256(m.json);
                List<Map<String, Object>> existing = sql.query("SELECT json_sha, text FROM messages "
                        + "WHERE account_key=? AND thread_key=? AND item_id=?", accountKey, threadKey, m.itemId);
                if (existing.isEmpty()) {
                    sql.insert("INSERT INTO messages(account_key, thread_key, item_id, client_context, sender_id,"
                                    + " item_type, timestamp_us, text, json, json_sha, first_seen, updated_at)"
                                    + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                            accountKey, threadKey, m.itemId, m.clientContext, m.senderId, m.itemType,
                            m.timestampMicros, m.text, deflate(m.json), sha, now, now);
                    inserted++;
                    continue;
                }
                if (sha.equals(Sql.Rows.getString(existing.get(0), "json_sha"))) {
                    unchanged++;
                    continue;
                }
                String oldText = Sql.Rows.getString(existing.get(0), "text");
                boolean edited = oldText != null && m.text != null && !oldText.equals(m.text);
                // A later copy may lack the timestamp or sender of the first: keep what is known.
                sql.update("UPDATE messages SET client_context=COALESCE(?, client_context),"
                                + " sender_id=COALESCE(?, sender_id), item_type=?,"
                                + " timestamp_us=CASE WHEN ?>0 THEN ? ELSE timestamp_us END,"
                                + " text=COALESCE(?, text), json=?, json_sha=?, updated_at=?,"
                                + " edited_at=CASE WHEN ? THEN ? ELSE edited_at END"
                                + " WHERE account_key=? AND thread_key=? AND item_id=?",
                        m.clientContext, m.senderId, m.itemType, m.timestampMicros, m.timestampMicros,
                        m.text, deflate(m.json), sha, now, edited ? 1 : 0, now,
                        accountKey, threadKey, m.itemId);
                updated++;
            }
            return new Upsert(inserted, updated, unchanged, refused);
        });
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
        public final long timestampMicros, editedAt;
        Row(Map<String, Object> r) {
            itemId = Sql.Rows.getString(r, "item_id");
            senderId = Sql.Rows.getString(r, "sender_id");
            itemType = Sql.Rows.getString(r, "item_type");
            text = Sql.Rows.getString(r, "text");
            timestampMicros = Sql.Rows.getLong(r, "timestamp_us");
            editedAt = Sql.Rows.getLong(r, "edited_at");
            json = inflate((byte[]) r.get("json"));
        }
    }

    /** The whole thread, oldest first. */
    public List<Row> thread(String accountKey, String threadKey) {
        List<Row> rows = new ArrayList<>();
        for (Map<String, Object> r : sql.query("SELECT item_id, sender_id, item_type, text, timestamp_us, edited_at, json"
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

    /** Every mirrored thread, most recent first. */
    public List<ThreadSummary> threads() {
        List<ThreadSummary> result = new ArrayList<>();
        for (Map<String, Object> r : sql.query("SELECT m.account_key, m.thread_key, COUNT(*) AS n,"
                + " MAX(m.timestamp_us) AS newest, t.title, t.participants_json,"
                + " (SELECT x.text FROM messages x WHERE x.account_key=m.account_key AND x.thread_key=m.thread_key"
                + "  ORDER BY x.timestamp_us DESC LIMIT 1) AS last_text,"
                + " (SELECT x.item_type FROM messages x WHERE x.account_key=m.account_key AND x.thread_key=m.thread_key"
                + "  ORDER BY x.timestamp_us DESC LIMIT 1) AS last_type"
                + " FROM messages m LEFT JOIN threads t ON t.account_key=m.account_key AND t.thread_key=m.thread_key"
                + " GROUP BY m.account_key, m.thread_key ORDER BY newest DESC")) {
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
