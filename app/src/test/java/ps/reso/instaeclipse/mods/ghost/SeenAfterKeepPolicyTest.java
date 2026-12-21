package ps.reso.instaeclipse.mods.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

/**
 * "Send Seen after keeping": the decisions that were wrong in 6ed3cf34 are reproduced here —
 * sent recorded before delivery, network release consumed by the first of two interceptor passes,
 * release scoped to the thread instead of the item, and no re-check of the option at the network.
 */
public class SeenAfterKeepPolicyTest {
    private static final String KEY = SeenAfterKeepPolicy.key("1", "9", "42");
    private static final String OTHER = SeenAfterKeepPolicy.key("1", "9", "43");
    private static final String PATH = "/api/v1/direct_v2/visual_threads/9/item_seen/";

    private static SeenAfterKeepPolicy released(String... keys) {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        for (String k : keys) {
            p.noteViewOnce(k);
            assertTrue(p.onCopyShown(k, false, true));
        }
        return p;
    }

    @Test public void heldUntilTheCopyIsShown() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        p.noteViewOnce(KEY);
        assertEquals(SeenAfterKeepPolicy.Decision.HOLD, p.onReporter(KEY, true, false, 0));
        assertTrue(p.onCopyShown(KEY, false, true));
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, p.onReporter(KEY, true, false, 0));
    }

    @Test public void sentIsRecordedOnlyAfterTheServerAnswered() {
        SeenAfterKeepPolicy p = released(KEY);
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, p.onReporter(KEY, true, false, 0));
        assertFalse("dispatch is not delivery", p.wasConfirmed(KEY));
        // Offline / timeout: not confirmed, still released, may be sent again.
        assertTrue(p.onDelivered(KEY, false, 10));
        assertFalse(p.wasConfirmed(KEY));
        assertTrue(p.releasedKeys().contains(KEY));
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, p.onReporter(KEY, true, false, 20));
        assertFalse(p.onDelivered(KEY, true, 30));
        assertTrue(p.wasConfirmed(KEY));
        assertEquals(SeenAfterKeepPolicy.Decision.HOLD, p.onReporter(KEY, true, false, 40));
        assertFalse(p.onCopyShown(KEY, false, true));
    }

    @Test public void restartBeforeTheAnswerLeavesTheItemReleasedNotSent() {
        SeenAfterKeepPolicy p = released(KEY);
        p.onReporter(KEY, true, false, 0);              // in flight when the process dies
        SeenAfterKeepPolicy after = new SeenAfterKeepPolicy();
        after.restore(p.releasedKeys(), p.confirmedKeys());
        after.noteViewOnce(KEY);
        assertFalse(after.wasConfirmed(KEY));
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, after.onReporter(KEY, true, false, 0));
    }

    @Test public void bothInterceptorPassesOfOneRequestArePassed() {
        SeenAfterKeepPolicy p = released(KEY);
        p.onReporter(KEY, true, false, 0);
        // TigonServiceLayer.startRequest and the chain entry see the same request.
        assertTrue(p.networkAllows(PATH, true, 100));
        assertTrue(p.networkAllows(PATH, true, 101));
        p.onDelivered(KEY, true, 200);
        assertFalse("nothing in flight any more", p.networkAllows(PATH, true, 201));
    }

    @Test public void networkIsClosedWhenTheOptionIsTurnedOffMidFlight() {
        SeenAfterKeepPolicy p = released(KEY);
        p.onReporter(KEY, true, false, 0);
        assertFalse(p.networkAllows(PATH, false, 1));
    }

    @Test public void releaseIsPerItemNotPerThread() {
        SeenAfterKeepPolicy p = released(KEY);
        p.noteViewOnce(OTHER);
        assertEquals(SeenAfterKeepPolicy.Decision.HOLD, p.onReporter(OTHER, true, false, 0));
        assertFalse("no released item of this thread is in flight", p.networkAllows(PATH, true, 1));
    }

    @Test public void inFlightReleaseExpires() {
        SeenAfterKeepPolicy p = released(KEY);
        p.onReporter(KEY, true, false, 0);
        assertFalse(p.networkAllows(PATH, true, SeenAfterKeepPolicy.IN_FLIGHT_MS + 1));
    }

    @Test public void whitelistedThreadPassesWithoutTheOption() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        assertEquals(SeenAfterKeepPolicy.Decision.PASS_THROUGH, p.onReporter(KEY, false, true, 0));
        assertEquals(SeenAfterKeepPolicy.Decision.PASS_THROUGH, p.onReporter(null, false, true, 0));
    }

    @Test public void unknownIdentityIsHeldNeverSent() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        assertEquals(SeenAfterKeepPolicy.Decision.HOLD, p.onReporter(null, true, false, 0));
    }

    @Test public void neverForOwnOrConventionalOrDisabled() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        assertFalse("not known as view-once", p.onCopyShown(KEY, false, true));
        p.noteViewOnce(KEY);
        assertFalse("own message", p.onCopyShown(KEY, true, true));
        assertFalse("option off", p.onCopyShown(KEY, false, false));
        assertTrue(p.onCopyShown(KEY, false, true));
        assertEquals("option turned off after release", SeenAfterKeepPolicy.Decision.HOLD,
                p.onReporter(KEY, false, false, 0));
    }

    @Test public void retriesAreBounded() {
        SeenAfterKeepPolicy p = released(KEY);
        int retries = 0;
        for (int i = 0; i < 20; i++) {
            p.onReporter(KEY, true, false, i);
            if (p.onDelivered(KEY, false, i)) retries++;
        }
        assertEquals(SeenAfterKeepPolicy.MAX_ATTEMPTS - 1, retries);
        assertFalse(p.wasConfirmed(KEY));
    }

    @Test public void restoreDropsReleasedThatWereConfirmed() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        p.restore(Collections.singleton(KEY), Collections.singleton(KEY));
        assertTrue(p.releasedKeys().isEmpty());
        assertTrue(p.wasConfirmed(KEY));
    }

    @Test public void keyAndPathParsing() {
        assertNull(SeenAfterKeepPolicy.key("1", null, "2"));
        assertNull(SeenAfterKeepPolicy.key("1|x", "9", "2"));
        assertEquals("9", SeenAfterKeepPolicy.seenThread(PATH));
        assertNull(SeenAfterKeepPolicy.seenThread("/api/v1/direct_v2/threads/9/item_seen/"));
        assertNull(SeenAfterKeepPolicy.seenThread("/api/v1/direct_v2/visual_threads/9/x/item_seen/"));
    }

    @Test public void oneRequestAtATimePerItemUntilCallbackOrDeadline() {
        SeenAfterKeepPolicy p = new SeenAfterKeepPolicy();
        p.noteViewOnce(KEY);
        assertTrue(p.onCopyShown(KEY, false, true));
        assertFalse(p.inFlight(KEY, 0));
        assertEquals(SeenAfterKeepPolicy.Decision.SEND, p.onReporter(KEY, true, false, 0));
        assertTrue(p.inFlight(KEY, 1));
        assertFalse(p.inFlight(KEY, SeenAfterKeepPolicy.IN_FLIGHT_MS + 1));
        p.onReporter(KEY, true, false, 10);
        p.onDelivered(KEY, true, 20);
        assertFalse(p.inFlight(KEY, 21));
        assertTrue(p.wasConfirmed(KEY));
        assertFalse(p.onCopyShown(KEY, false, true));
    }
}
