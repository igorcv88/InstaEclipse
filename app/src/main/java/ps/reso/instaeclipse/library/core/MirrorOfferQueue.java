package ps.reso.instaeclipse.library.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Instagram-process queue of serialized messages waiting to reach the module's mirror.
 *
 * <p>Instagram rebuilds every row of an open thread on each change, so the same message is seen
 * many times. Equality is decided on content, never on {@link String#hashCode()}: a pending entry is
 * compared with the whole JSON, an accepted one with a 128-bit SHA-256 prefix.</p>
 *
 * <p>Nothing leaves the queue unless the module answered for that exact item: stored, or rejected
 * for good (the JSON can never be stored). An unanswered offer (IPC failure, module process gone,
 * feature off in the module) stays queued and is retried with a growing delay; it is never dropped.
 * The newest JSON of a message always wins, including a return to a previous version (A → B → A).</p>
 */
public final class MirrorOfferQueue {
    public static final int MAX_PENDING = 5000;
    /** Characters per offer; Binder transactions are capped at 1 MB and strings are UTF-16. */
    public static final int MAX_BATCH_CHARS = 150_000;
    /** Memory of accepted digests; an evicted key only costs one redundant (unchanged) offer. */
    static final int ACCEPTED_MEMORY = 20_000;
    static final long FIRST_RETRY_MS = 2_000L;
    static final long MAX_RETRY_MS = 5 * 60_000L;

    public enum Add { QUEUED, UNCHANGED, FULL, INVALID }

    /** 128-bit content digest (SHA-256 prefix). */
    static final class Digest {
        final long hi, lo;
        Digest(long hi, long lo) { this.hi = hi; this.lo = lo; }
        @Override public boolean equals(Object o) {
            return o instanceof Digest && ((Digest) o).hi == hi && ((Digest) o).lo == lo;
        }
        @Override public int hashCode() { return Long.hashCode(hi ^ lo); }

        static Digest of(String json) {
            try {
                byte[] d = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
                long hi = 0, lo = 0;
                for (int i = 0; i < 8; i++) hi = (hi << 8) | (d[i] & 0xff);
                for (int i = 8; i < 16; i++) lo = (lo << 8) | (d[i] & 0xff);
                return new Digest(hi, lo);
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    public static final class Entry {
        public final String accountKey, threadKey, itemId, json;
        final Digest digest;
        int attempts;
        Entry(String accountKey, String threadKey, String itemId, String json) {
            this.accountKey = accountKey; this.threadKey = threadKey; this.itemId = itemId; this.json = json;
            this.digest = Digest.of(json);
        }
        String key() { return accountKey + '|' + threadKey + '|' + itemId; }
        String scope() { return accountKey + '|' + threadKey; }
    }

    /** The module's answer for one batch, item by item (same order as the batch). */
    public static final class Ack {
        public static final byte TRANSIENT = 0, STORED = 1, REJECTED = 2;
        /** No answer at all: every item is retried. */
        public static final Ack UNANSWERED = new Ack(null);
        final byte[] status;
        private Ack(byte[] status) { this.status = status; }
        public static Ack of(byte[] status) { return status == null ? UNANSWERED : new Ack(status.clone()); }
        byte statusOf(int index, int size) {
            if (status == null || status.length != size) return TRANSIENT;
            return status[index];
        }
    }

    /** What one {@link #finish} did. */
    public static final class Result {
        public final int stored, rejected, retried;
        Result(int stored, int rejected, int retried) {
            this.stored = stored; this.rejected = rejected; this.retried = retried;
        }
    }

    /** Per-conversation counters since this process started (or the last {@link #clear}). */
    public static final class Stats {
        public final int pending;
        public final long queued, stored, rejected, overflow;
        Stats(int pending, long queued, long stored, long rejected, long overflow) {
            this.pending = pending; this.queued = queued; this.stored = stored;
            this.rejected = rejected; this.overflow = overflow;
        }
        /** What happened between {@code before} and this snapshot (pending is the current value). */
        public Stats since(Stats before) {
            if (before == null) return this;
            return new Stats(pending, queued - before.queued, stored - before.stored,
                    rejected - before.rejected, overflow - before.overflow);
        }

        /** Everything offered was answered for and nothing was refused for lack of room. */
        public boolean settled() { return pending == 0 && overflow == 0; }
    }

    private static final class Counters { long queued, stored, rejected, overflow; }

    private final LinkedHashMap<String, Entry> pending = new LinkedHashMap<>();
    /** Key → digest of the JSON the module answered for last (stored or rejected). */
    private final LinkedHashMap<String, Digest> accepted = new LinkedHashMap<String, Digest>(1024, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Digest> eldest) {
            return size() > ACCEPTED_MEMORY;
        }
    };
    private final Map<String, Counters> counters = new HashMap<>();
    private int consecutiveFailures;

    public synchronized Add add(String accountKey, String threadKey, String itemId, String json) {
        if (!ImportRequest.validKey(accountKey) || !ImportRequest.validKey(threadKey)
                || !ImportRequest.validKey(itemId) || json == null || json.isEmpty()
                || json.length() > MirrorMessage.MAX_JSON_CHARS) return Add.INVALID;
        String key = accountKey + '|' + threadKey + '|' + itemId;
        Entry queued = pending.get(key);
        if (queued != null) {
            if (queued.json.equals(json)) return Add.UNCHANGED;
            // Newest wins, even when it equals what the module already holds (A → B → A).
            pending.put(key, new Entry(accountKey, threadKey, itemId, json));
            count(accountKey + '|' + threadKey).queued++;
            return Add.QUEUED;
        }
        Entry entry = new Entry(accountKey, threadKey, itemId, json);
        if (entry.digest.equals(accepted.get(key))) return Add.UNCHANGED;
        if (pending.size() >= MAX_PENDING) {
            count(entry.scope()).overflow++;
            return Add.FULL;
        }
        pending.put(key, entry);
        count(entry.scope()).queued++;
        return Add.QUEUED;
    }

    /** Re-queues entries recovered from the journal after a process restart. */
    public synchronized int restore(Collection<Entry> recovered) {
        int restored = 0;
        for (Entry e : recovered) {
            if (pending.containsKey(e.key()) || pending.size() >= MAX_PENDING) continue;
            pending.put(e.key(), e);
            restored++;
        }
        return restored;
    }

    public static Entry entry(String accountKey, String threadKey, String itemId, String json) {
        return new Entry(accountKey, threadKey, itemId, json);
    }

    public synchronized boolean hasPending() { return !pending.isEmpty(); }

    /** Snapshot of everything still pending, for the journal. */
    public synchronized List<Entry> pendingEntries() { return new ArrayList<>(pending.values()); }

    /**
     * Pending entries grouped by (account, thread), each group cut into batches that respect
     * {@link MessageMirror#MAX_BATCH} and {@link #MAX_BATCH_CHARS}. Entries stay queued until
     * {@link #finish}.
     */
    public synchronized List<List<Entry>> batches() {
        Map<String, List<Entry>> byThread = new LinkedHashMap<>();
        for (Entry e : pending.values()) {
            byThread.computeIfAbsent(e.scope(), k -> new ArrayList<>()).add(e);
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
     * Records the module's answer for one batch. An item leaves the queue only when the module
     * answered for that exact JSON (stored or rejected) and no newer JSON replaced it meanwhile.
     */
    public synchronized Result finish(List<Entry> batch, Ack ack) {
        int stored = 0, rejected = 0, retried = 0;
        for (int i = 0; i < batch.size(); i++) {
            Entry e = batch.get(i);
            String key = e.key();
            Entry current = pending.get(key);
            byte status = ack.statusOf(i, batch.size());
            if (status == Ack.STORED || status == Ack.REJECTED) {
                accepted.put(key, e.digest);
                if (current == e) pending.remove(key);
                Counters c = count(e.scope());
                if (status == Ack.STORED) { stored++; c.stored++; } else { rejected++; c.rejected++; }
            } else {
                if (current == e) e.attempts++;
                retried++;
            }
        }
        if (retried > 0 && stored == 0 && rejected == 0) consecutiveFailures++;
        else if (stored > 0 || rejected > 0) consecutiveFailures = 0;
        return new Result(stored, rejected, retried);
    }

    /** Delay before the next flush: 0 when the last answer was good, then 2 s doubling to 5 min. */
    public synchronized long retryDelayMs() {
        if (consecutiveFailures == 0) return 0L;
        long delay = FIRST_RETRY_MS << Math.min(consecutiveFailures - 1, 20);
        return Math.min(MAX_RETRY_MS, delay);
    }

    public synchronized Stats stats(String accountKey, String threadKey) {
        String scope = accountKey + '|' + threadKey;
        int waiting = 0;
        for (Entry e : pending.values()) if (e.scope().equals(scope)) waiting++;
        Counters c = counters.get(scope);
        return c == null ? new Stats(waiting, 0, 0, 0, 0)
                : new Stats(waiting, c.queued, c.stored, c.rejected, c.overflow);
    }

    private Counters count(String scope) {
        return counters.computeIfAbsent(scope, k -> new Counters());
    }

    synchronized int size() { return pending.size(); }

    /** Forget everything (the feature was turned off). */
    public synchronized void clear() {
        pending.clear();
        accepted.clear();
        counters.clear();
        consecutiveFailures = 0;
    }
}
