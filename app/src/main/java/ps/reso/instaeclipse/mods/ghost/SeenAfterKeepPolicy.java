package ps.reso.instaeclipse.mods.ghost;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides when a received view-once item's "seen" may reach the sender: only after the library
 * holds its copy and the bubble shows that copy (confirmed by the module in this conversation open
 * and drawn in a committed frame), and only for that exact (account, thread, item). Pure state, no
 * Android: the hook layer persists it.
 *
 * <p>States per item: released (persisted) → in flight (memory only) → confirmed (persisted, only
 * when Instagram's mutation callback reported success, i.e. the server answered the request). A
 * failure or a process death leaves the item released, so it can still be sent; retries are bounded.
 * The network filter passes a thread's {@code visual_threads/{t}/item_seen/} request only while one
 * of that thread's released items is in flight and the option is on; it never consumes a token, so
 * the two interceptor passes of one request are both allowed.</p>
 */
public final class SeenAfterKeepPolicy {
    public enum Decision {
        /** Do not send: Instagram's queue is acknowledged locally and the call may be kept. */
        HOLD,
        /** Released item: let Instagram's call run and observe its outcome. */
        SEND,
        /** Read-receipt whitelist: behave as without Ghost view-once. */
        PASS_THROUGH
    }

    static final int LIMIT = 10_000;
    static final int MAX_ATTEMPTS = 5;
    static final long IN_FLIGHT_MS = 120_000L;

    private final Set<String> viewOnce = new LinkedHashSet<>();
    private final Set<String> released = new LinkedHashSet<>();
    private final Set<String> confirmed = new LinkedHashSet<>();
    /** Key → deadline of its in-flight request. */
    private final Map<String, Long> inFlight = new HashMap<>();
    private final Map<String, Integer> attempts = new HashMap<>();

    public static String key(String account, String thread, String item) {
        if (!valid(account) || !valid(thread) || !valid(item)) return null;
        return account + "|" + thread + "|" + item;
    }

    /**
     * True when a shown copy's "opened" has to wait for the user's reply or reaction: receipts are
     * hidden until then, and neither view-once switch says otherwise for this item.
     */
    static boolean waitsForReply(boolean hideSeen, boolean seenAfterAction, boolean seenAfterKeep,
                                 boolean hideOpened, boolean whitelisted) {
        return hideSeen && seenAfterAction && !seenAfterKeep && !hideOpened && !whitelisted;
    }

    static String threadOf(String key) {
        if (key == null) return null;
        int a = key.indexOf('|'), b = key.indexOf('|', a + 1);
        return a < 0 || b < 0 ? null : key.substring(a + 1, b);
    }

    private static boolean valid(String part) {
        return part != null && !part.isEmpty() && part.length() <= 128 && part.indexOf('|') < 0;
    }

    public synchronized void restore(Collection<String> releasedKeys, Collection<String> confirmedKeys) {
        if (releasedKeys != null) for (String k : releasedKeys) add(released, k);
        if (confirmedKeys != null) for (String k : confirmedKeys) add(confirmed, k);
        released.removeAll(confirmed);
    }

    /** The module answered that its copy of this message is a view-once (or replayable) item. */
    public synchronized void noteViewOnce(String key) {
        add(viewOnce, key);
    }

    /**
     * The bubble now shows the module-confirmed copy in a committed frame.
     * @return true when the item is (now or already) released and not yet confirmed.
     */
    public synchronized boolean onCopyShown(String key, boolean fromMe, boolean enabled) {
        if (!enabled || fromMe || key == null || !viewOnce.contains(key) || confirmed.contains(key)) return false;
        add(released, key);
        return true;
    }

    /** Instagram's visual seen reporter is about to run for this item. */
    public synchronized Decision onReporter(String key, boolean enabled, boolean whitelisted, long nowMs) {
        if (whitelisted) return Decision.PASS_THROUGH;
        if (!enabled || key == null || !released.contains(key) || confirmed.contains(key)) return Decision.HOLD;
        Integer tried = attempts.get(key);
        if (tried != null && tried >= MAX_ATTEMPTS) return Decision.HOLD;
        attempts.put(key, tried == null ? 1 : tried + 1);
        inFlight.put(key, nowMs + IN_FLIGHT_MS);
        return Decision.SEND;
    }

    /**
     * Instagram's callback for an item this policy sent.
     * @return true when a failed item may be tried again.
     */
    public synchronized boolean onDelivered(String key, boolean success, long nowMs) {
        if (key == null) return false;
        inFlight.remove(key);
        if (success) {
            released.remove(key);
            add(confirmed, key);
            attempts.remove(key);
            return false;
        }
        Integer tried = attempts.get(key);
        return released.contains(key) && (tried == null || tried < MAX_ATTEMPTS);
    }

    /** True for a visual seen request of a thread that has a released item in flight. */
    public synchronized boolean networkAllows(String path, boolean enabled, long nowMs) {
        if (!enabled) return false;
        String thread = seenThread(path);
        if (thread == null) return false;
        for (Iterator<Map.Entry<String, Long>> it = inFlight.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() < nowMs) {
                it.remove();
                continue;
            }
            if (thread.equals(threadOf(e.getKey()))) return true;
        }
        return false;
    }

    /** Thread id of {@code /direct_v2/visual_threads/{id}/item_seen/}, else null. */
    static String seenThread(String path) {
        if (path == null) return null;
        String marker = "/direct_v2/visual_threads/";
        int start = path.indexOf(marker);
        if (start < 0 || !path.endsWith("/item_seen/")) return null;
        start += marker.length();
        int end = path.indexOf('/', start);
        if (end <= start || end != path.length() - "/item_seen/".length()) return null;
        return path.substring(start, end);
    }

    public synchronized boolean wasConfirmed(String key) { return confirmed.contains(key); }

    /** A request for this item is still waiting for Instagram's callback: do not start another. */
    public synchronized boolean inFlight(String key, long nowMs) {
        Long deadline = key == null ? null : inFlight.get(key);
        if (deadline == null) return false;
        if (deadline < nowMs) { inFlight.remove(key); return false; }
        return true;
    }

    public synchronized boolean isReleased(String key) { return released.contains(key); }

    public synchronized List<String> releasedKeys() { return new ArrayList<>(released); }

    public synchronized List<String> confirmedKeys() { return new ArrayList<>(confirmed); }

    private static void add(Set<String> set, String key) {
        if (key == null) return;
        set.remove(key);
        set.add(key);
        Iterator<String> oldest = set.iterator();
        while (set.size() > LIMIT && oldest.hasNext()) {
            oldest.next();
            oldest.remove();
        }
    }
}
