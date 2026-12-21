package ps.reso.instaeclipse.library.core;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * One Direct message as Instagram serialized it ({@code X.01hN}, the JSON {@code direct.db} keeps),
 * with the fields the offline mirror indexes. Every item type is kept: text, links, reactions,
 * shares, calls, action logs and media alike. The JSON is the source of truth; columns are copies.
 */
public final class MirrorMessage {
    /** A message JSON larger than this is refused (a normal message is 0.5–2 KB). */
    public static final int MAX_JSON_CHARS = 256 * 1024;

    public final String accountKey;
    public final String threadKey;
    public final String itemId;
    public final String clientContext;
    public final String senderId;
    public final String itemType;
    public final long timestampMicros;
    public final String text;
    public final String json;

    private MirrorMessage(String accountKey, String threadKey, String itemId, String clientContext,
                          String senderId, String itemType, long timestampMicros, String text, String json) {
        this.accountKey = accountKey;
        this.threadKey = threadKey;
        this.itemId = itemId;
        this.clientContext = clientContext;
        this.senderId = senderId;
        this.itemType = itemType;
        this.timestampMicros = timestampMicros;
        this.text = text;
        this.json = json;
    }

    /** Null when the JSON is not a message of this account's thread with a server id. */
    public static MirrorMessage parse(String accountKey, String threadKey, String json) {
        return parse(accountKey, threadKey, json, true);
    }

    /**
     * For Unsent history only: the caller already verified account, conversation, item and sender
     * through Instagram's own thread entry, so a different thread-id spelling inside the JSON
     * (thread_id vs. the v2 key) must not drop the record. Item and sender are still re-checked.
     */
    public static MirrorMessage parseVerifiedScope(String accountKey, String threadKey, String json) {
        return parse(accountKey, threadKey, json, false);
    }

    private static MirrorMessage parse(String accountKey, String threadKey, String json, boolean checkThread) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)
                || json == null || json.isEmpty() || json.length() > MAX_JSON_CHARS) return null;
        JSONObject message;
        try {
            message = new JSONObject(json);
        } catch (JSONException invalid) {
            return null;
        }
        String itemId = message.optString("item_id", null);
        if (!ImportRequest.validKey(itemId)) return null;
        String jsonThread = message.optString("thread_id", null);
        if (checkThread && jsonThread != null && !jsonThread.isEmpty() && !jsonThread.equals(threadKey)) return null;
        String type = message.optString("item_type", "");
        if (type.isEmpty() || type.length() > 64) type = "unknown";
        String sender = message.optString("user_id", null);
        if (sender != null && sender.isEmpty()) sender = null;
        String context = message.optString("client_context", null);
        if (itemId.equals(context)) return null;
        if (context != null && (context.isEmpty() || context.length() > 128)) context = null;
        long micros = timestampMicros(message);
        String text = message.optString("text", null);
        if (text != null && text.isEmpty()) text = null;
        return new MirrorMessage(accountKey, threadKey, itemId, context, sender, type, micros, text, json);
    }

    /** Instagram writes {@code timestamp} in microseconds; older rows use {@code timestamp_in_micro}. */
    static long timestampMicros(JSONObject message) {
        long micros = message.optLong("timestamp", 0L);
        if (micros <= 0) micros = message.optLong("timestamp_in_micro", 0L);
        if (micros > 0 && micros < 100_000_000_000_000L) {
            // Seconds or milliseconds: scale to microseconds.
            micros = micros < 100_000_000_000L ? micros * 1_000_000L : micros * 1_000L;
        }
        return Math.max(0L, micros);
    }
}
