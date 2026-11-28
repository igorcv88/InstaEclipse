package ps.reso.instaeclipse.mods.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

public class SeenAfterKeepPolicyTest {
    private static final String KEY = SeenAfterKeepPolicy.key("1", "9", "42");
    private static final String PATH = "/api/v1/direct_v2/visual_threads/9/item_seen/";

    @Test public void blockedUntilCopyIsShownThenSentOnce() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        p.noteViewOnce(KEY);
        assertEquals(SeenAfterKeepPolicy.Decision.BLOCK, p.onReporter(KEY, true));
        assertTrue(p.onCopyShown(KEY, false, true));
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, p.onReporter(KEY, true));
        p.markSent(KEY, "9", 0);
        assertEquals(SeenAfterKeepPolicy.Decision.BLOCK, p.onReporter(KEY, true));
        assertFalse(p.onCopyShown(KEY, false, true));
    }

    @Test public void neverForOwnOrConventionalOrDisabled() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        assertFalse("not known as view-once", p.onCopyShown(KEY, false, true));
        p.noteViewOnce(KEY);
        assertFalse("own message", p.onCopyShown(KEY, true, true));
        assertFalse("option off", p.onCopyShown(KEY, false, false));
        assertTrue(p.onCopyShown(KEY, false, true));
        assertEquals("option turned off after release", SeenAfterKeepPolicy.Decision.BLOCK, p.onReporter(KEY, false));
    }

    @Test public void otherItemsStayBlocked() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        p.noteViewOnce(KEY);
        p.onCopyShown(KEY, false, true);
        assertEquals(SeenAfterKeepPolicy.Decision.BLOCK, p.onReporter(SeenAfterKeepPolicy.key("1", "9", "43"), true));
        assertEquals(SeenAfterKeepPolicy.Decision.BLOCK, p.onReporter(null, true));
    }

    @Test public void releaseAndSentSurviveRestart() {
        SeenAfterKeepPolicy first = new SeenAfterKeepPolicy();
        first.noteViewOnce(KEY);
        first.onCopyShown(KEY, false, true);
        SeenAfterKeepPolicy restarted = new SeenAfterKeepPolicy();
        restarted.restore(first.releasedKeys(), first.sentKeys());
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, restarted.onReporter(KEY, true));
        restarted.markSent(KEY, "9", 0);
        SeenAfterKeepPolicy again = new SeenAfterKeepPolicy();
        again.restore(restarted.releasedKeys(), restarted.sentKeys());
        assertEquals(SeenAfterKeepPolicy.Decision.BLOCK, again.onReporter(KEY, true));
        assertTrue(again.wasSent(KEY));
    }

    @Test public void networkPassesOncePerSentItemWithinWindow() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        assertFalse(p.consumeNetwork(PATH, 0));
        p.markSent(KEY, "9", 1_000);
        assertFalse(p.consumeNetwork("/api/v1/direct_v2/visual_threads/8/item_seen/", 1_000));
        assertFalse(p.consumeNetwork("/api/v1/direct_v2/visual_threads/9/item_replayed/", 1_000));
        assertTrue(p.consumeNetwork(PATH, 1_500));
        assertFalse(p.consumeNetwork(PATH, 1_600));
        p.markSent(SeenAfterKeepPolicy.key("1", "9", "43"), "9", 2_000);
        assertFalse(p.consumeNetwork(PATH, 2_000 + SeenAfterKeepPolicy.NETWORK_WINDOW_MS + 1));
    }

    @Test public void keysAndPaths() {
        assertNull(SeenAfterKeepPolicy.key("1", null, "2"));
        assertNull(SeenAfterKeepPolicy.key("1", "a|b", "2"));
        assertEquals("9", SeenAfterKeepPolicy.seenThread(PATH));
        assertNull(SeenAfterKeepPolicy.seenThread("/api/v1/direct_v2/visual_threads/9/visual_items/4/seen/"));
        assertNull(SeenAfterKeepPolicy.seenThread("/api/v1/direct_v2/threads/9/item_seen/"));
    }

    @Test public void boundedMemory() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        java.util.List<String> many = new java.util.ArrayList<>();
        for (int i = 0; i < SeenAfterKeepPolicy.LIMIT + 10; i++) many.add("1|9|" + i);
        p.restore(Collections.emptyList(), many);
        assertEquals(SeenAfterKeepPolicy.LIMIT, p.sentKeys().size());
    }
}
