package ps.reso.instaeclipse.library.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-conversation evidence from Instagram's own page responses in this process: how many pages
 * and messages arrived, and whether a page said there is nothing older (the server's own
 * has_older=false). "The list stopped scrolling" is weaker evidence than this.
 */
public final class NativePages {
    public static final class Coverage {
        public final int pages, messages;
        public final boolean reachedStart;
        Coverage(int pages, int messages, boolean reachedStart) {
            this.pages = pages; this.messages = messages; this.reachedStart = reachedStart;
        }
    }

    private static final int MAX_THREADS = 256;
    private static final Map<String, int[]> COUNTS = new LinkedHashMap<String, int[]>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, int[]> eldest) {
            return size() > MAX_THREADS;
        }
    };

    private NativePages() {}

    /** One page: {pages, messages, reachedStart(0/1)}. */
    public static synchronized void record(String account, String thread, int messages, boolean hasOlder) {
        int[] c = COUNTS.computeIfAbsent(account + '|' + thread, k -> new int[3]);
        c[0]++;
        c[1] += Math.max(0, messages);
        if (!hasOlder) c[2] = 1;
    }

    public static synchronized Coverage coverage(String account, String thread) {
        int[] c = COUNTS.get(account + '|' + thread);
        return c == null ? new Coverage(0, 0, false) : new Coverage(c[0], c[1], c[2] == 1);
    }

    static synchronized void clear() { COUNTS.clear(); }
}
