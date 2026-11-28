package ps.reso.instaeclipse.library.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Instagram-process queue of serialized messages waiting to reach the module's mirror.
 * Instagram rebuilds every row of an open thread on each change, so the same message is seen
 * many times: a JSON already accepted by the module is never offered again, and only the newest
 * JSON of a pending message is kept. Bounded; a refused or unavailable offer is retried.
 */
public final class MirrorOfferQueue {
    public static final int MAX_PENDING = 5000;
    public static final int MAX_ATTEMPTS = 5;
    /** Characters per offer; Binder transactions are capped at 1 MB and strings are UTF-16. */
    public static final int MAX_BATCH_CHARS = 150_000;
    static final int ACCEPTED_MEMORY = 50_000;

    public enum Add { QUEUED, UNCHANGED, FULL, INVALID }

    public static final class Entry {
        public final String accountKey, threadKey, itemId, json;
        final int hash;
        int attempts;
        Entry(String accountKey, String threadKey, String itemId, String json) {
            this.accountKey = accountKey; this.threadKey = threadKey; this.itemId = itemId; this.json = json;
            this.hash = json.hashCode();
        }
        String key() { return accountKey + '|' + threadKey + '|' + itemId; }
    }

    private final LinkedHashMap<String, Entry> pending = new LinkedHashMap<>();
    /** Key → hash of the JSON the module accepted last. */
    private final LinkedHashMap<String, Integer> accepted = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
            return size() > ACCEPTED_MEMORY;
        }
    };

    public synchronized Add add(String accountKey, String threadKey, String itemId, String json) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)
                || !ImportRequest.validKey(itemId) || json == null || json.isEmpty()
                || json.length() > MirrorMessage.MAX_JSON_CHARS) return Add.INVALID;
        Entry entry = new Entry(accountKey, threadKey, itemId, json);
        String key = entry.key();
        Integer known = accepted.get(key);
        if (known != null && known == entry.hash) return Add.UNCHANGED;
        Entry queued = pending.get(key);
        if (queued != null && queued.hash == entry.hash) return Add.UNCHANGED;
        if (queued == null && pending.size() >= MAX_PENDING) return Add.FULL;
        pending.put(key, entry);
        return Add.QUEUED;
    }

    public synchronized boolean hasPending() { return !pending.isEmpty(); }

    /**
     * Pending entries grouped by (account, thread), each group cut into batches that respect
     * {@link MessageMirror#MAX_BATCH} and {@link #MAX_BATCH_CHARS}. Entries stay queued until
     * {@link #finish}.
     */
    public synchronized List<List<Entry>> batches() {
        Map<String, List<Entry>> byThread = new LinkedHashMap<>();
        for (Entry e : pending.values()) {
            byThread.computeIfAbsent(e.accountKey + '|' + e.threadKey, k -> new ArrayList<>()).add(e);
        }
        List<List<Entry>> result = new ArrayList<>();
        for (List<Entry> thread : byThread.values()) {
            List<Entry> batch = new ArrayList<>();
            int chars = 0;
            for (Entry e : thread) {
                if (!batch.isEmpty() && (batch.size() >= MessageMirror.MAX_BATCH
                        || chars + e.json.length() > MAX_BATCH_CHARS)) {
                    result.add(batch);
                    batch = new ArrayList<>();
                    chars = 0;
                }
                batch.add(e);
                chars += e.json.length();
            }
            if (!batch.isEmpty()) result.add(batch);
        }
        return result;
    }

    /**
     * Records the module's answer for one batch. Accepted entries are remembered and leave the
     * queue unless a newer JSON replaced them meanwhile; refused ones are retried up to
     * {@link #MAX_ATTEMPTS}. Returns how many were dropped after the last attempt.
     */
    public synchronized int finish(List<Entry> batch, boolean ok) {
        int dropped = 0;
        for (Entry e : batch) {
            String key = e.key();
            Entry current = pending.get(key);
            if (ok) {
                accepted.put(key, e.hash);
                if (current == e) pending.remove(key);
            } else if (current == e && ++e.attempts >= MAX_ATTEMPTS) {
                pending.remove(key);
                dropped++;
            }
        }
        return dropped;
    }

    synchronized int size() { return pending.size(); }

    /** Forget everything (the feature was turned off). */
    public synchronized void clear() {
        pending.clear();
        Iterator<String> it = accepted.keySet().iterator();
        while (it.hasNext()) { it.next(); it.remove(); }
    }
}
