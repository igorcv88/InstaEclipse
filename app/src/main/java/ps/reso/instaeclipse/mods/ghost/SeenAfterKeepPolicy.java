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
 * holds its copy and the bubble shows that copy (a real thumbnail, never the placeholder), and
 * only once per (account, thread, item). Pure state, no Android: the hook layer persists it.
 *
 * <p>Instagram 454 queues the seen as a persisted mutation ({@code send_visual_item_seen_marker})
 * when the viewer opens the item. The reporter hook holds it; this policy says when to let it go.</p>
 */
public final class SeenAfterKeepPolicy {
    public enum Decision { BLOCK, SEND }

    static final int LIMIT = 2000;
    static final long NETWORK_WINDOW_MS = 60_000L;

    private final Set<String> viewOnce = new LinkedHashSet<>();
    /** Released by a shown copy, not yet sent. Persisted: the mutation returns after a restart. */
    private final Set<String> released = new LinkedHashSet<>();
    /** Sent once; never again. Persisted. */
    private final Set<String> sent = new LinkedHashSet<>();
    /** Thread id -> network releases left and their deadline. */
    private final Map<String, long[]> network = new HashMap<>();

    public static String key(String account, String thread, String item) {
        if (!valid(account) || !valid(thread) || !valid(item)) return null;
        return account + "|" + thread + "|" + item;
    }

    private static boolean valid(String part) {
        return part != null && !part.isEmpty() && part.length() <= 128 && part.indexOf('|') < 0;
    }

    public synchronized void restore(Collection<String> releasedKeys, Collection<String> sentKeys) {
        if (releasedKeys != null) for (String k : releasedKeys) add(released, k);
        if (sentKeys != null) for (String k : sentKeys) add(sent, k);
        released.removeAll(sent);
    }

    /** The module answered that its copy of this message is a view-once (or replayable) item. */
    public synchronized void noteViewOnce(String key) {
        add(viewOnce, key);
    }

    /**
     * The bubble now shows the kept copy with a real thumbnail.
     * @return true when this call released the item (the caller sends any held reporter call).
     */
    public synchronized boolean onCopyShown(String key, boolean fromMe, boolean enabled) {
        if (!enabled || fromMe || key == null || !viewOnce.contains(key) || sent.contains(key)) return false;
        if (released.contains(key)) return true;
        add(released, key);
        return true;
    }

    /** Instagram's visual seen reporter is about to run for this item. */
    public synchronized Decision onReporter(String key, boolean enabled) {
        if (!enabled || key == null || !released.contains(key) || sent.contains(key)) return Decision.BLOCK;
        return Decision.SEND;
    }

    /** The reporter ran for a released item; its request may pass the network filter once. */
    public synchronized void markSent(String key, String thread, long nowMs) {
        if (key == null) return;
        released.remove(key);
        add(sent, key);
        if (thread != null) {
            long[] slot = network.get(thread);
            if (slot == null || slot[1] < nowMs) slot = new long[] {0, 0};
            slot[0]++;
            slot[1] = nowMs + NETWORK_WINDOW_MS;
            network.put(thread, slot);
        }
    }

    /** True for a visual seen request of a thread with a pending release; consumes it. */
    public synchronized boolean consumeNetwork(String path, long nowMs) {
        String thread = seenThread(path);
        if (thread == null) return false;
        long[] slot = network.get(thread);
        if (slot == null || slot[1] < nowMs || slot[0] <= 0) {
            network.remove(thread);
            return false;
        }
        if (--slot[0] <= 0) network.remove(thread);
        return true;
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

    public synchronized boolean wasSent(String key) { return sent.contains(key); }

    public synchronized List<String> releasedKeys() { return new ArrayList<>(released); }

    public synchronized List<String> sentKeys() { return new ArrayList<>(sent); }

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
