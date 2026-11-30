package ps.reso.instaeclipse.library.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Message model instances the capture already handed to the queue, so a thread rebuilt on every
 * change is not serialized again and again. An observation counts only once the queue took it
 * (queued, or unchanged); one refused for lack of room is serialized again on the next sighting.
 */
public final class MirrorObservations {
    private final LinkedHashMap<String, Boolean> settled;

    public MirrorObservations(int capacity) {
        settled = new LinkedHashMap<String, Boolean>(1024, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > capacity;
            }
        };
    }

    public synchronized boolean shouldSerialize(String observation) {
        return observation != null && !settled.containsKey(observation);
    }

    public synchronized void settle(String observation, MirrorOfferQueue.Add outcome) {
        if (observation == null) return;
        if (outcome == MirrorOfferQueue.Add.QUEUED || outcome == MirrorOfferQueue.Add.UNCHANGED
                || outcome == MirrorOfferQueue.Add.INVALID) {
            settled.put(observation, Boolean.TRUE);
        } else {
            settled.remove(observation);
        }
    }

    public synchronized void clear() { settled.clear(); }
}
