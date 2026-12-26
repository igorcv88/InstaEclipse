package ps.reso.instaeclipse.mods.ui;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Counts how often the very same change (same kind, same old and new value) is made to the same
 * view. When Instagram puts a value back on every layout and we set ours again before each frame,
 * the two fight: every frame is laid out and drawn twice, on every page, until Instagram restarts.
 * After {@link #MAX} of the same change on one view within {@link #WINDOW_MS} that change is left
 * alone for good (for that view), so a fight can never slow down all of Instagram. Other changes
 * to the view go on. Main thread only.
 */
final class LayoutFights {
    static final int MAX = 10;
    static final long WINDOW_MS = 1000;

    /** What {@link #note} answers. */
    static final int OK = 0, STOPPED_NOW = 1, STOPPED = 2;

    private static final class Count {
        long start;
        int n;
        boolean stopped;
    }

    private final Map<Object, Map<String, Count>> seen = new WeakHashMap<>();

    /**
     * Notes that {@code what} (the kind of change with its old and new value) is about to be done
     * on {@code view} at {@code now} (ms).
     * {@link #OK}: go on. {@link #STOPPED_NOW}: this change just turned out to be a fight, leave it
     * (log it). {@link #STOPPED}: leave it, already logged.
     */
    int note(Object view, String what, long now) {
        Map<String, Count> kinds = seen.get(view);
        if (kinds == null) seen.put(view, kinds = new HashMap<>());
        Count c = kinds.get(what);
        if (c == null) kinds.put(what, c = new Count());
        if (c.stopped) return STOPPED;
        if (c.n == 0 || now - c.start > WINDOW_MS) {
            c.start = now;
            c.n = 0;
        }
        if (++c.n <= MAX) return OK;
        c.stopped = true;
        return STOPPED_NOW;
    }

    /** True once {@code what} on {@code view} was given up as a fight. */
    boolean stopped(Object view, String what) {
        Map<String, Count> kinds = seen.get(view);
        Count c = kinds == null ? null : kinds.get(what);
        return c != null && c.stopped;
    }
}
