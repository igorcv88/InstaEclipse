package ps.reso.instaeclipse.library.android;

import java.util.LinkedHashMap;
import java.util.Map;

/** Used under the cache lock, including when a negative answer removes a preview. */
final class InlineLookupOrder<K> {
    private final int capacity;
    private final Map<K, Long> lookups = new LinkedHashMap<>();
    private long open;
    private long sequence;
    private boolean warmFenced;

    InlineLookupOrder(int capacity) {
        this.capacity = capacity;
    }

    boolean enter(long generation) {
        if (generation < open) return false;
        if (generation != open) {
            open = generation;
            lookups.clear();
            warmFenced = false;
        }
        return true;
    }

    long begin(K key, long generation) {
        if (!enter(generation)) return 0;
        lookups.remove(key);
        lookups.put(key, ++sequence);
        if (lookups.size() > capacity) {
            lookups.remove(lookups.keySet().iterator().next());
            // Treat evicted query history as unknown: older prefetches cannot resurrect it.
            warmFenced = true;
        }
        return sequence;
    }

    boolean accepts(K key, long generation, long ticket) {
        return generation == open && ticket != 0 && Long.valueOf(ticket).equals(lookups.get(key));
    }

    boolean canWarm(K key, long generation) {
        return generation == open && !warmFenced && !lookups.containsKey(key);
    }
}
