package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * Defects of the first offline-mirror queue, each reproduced deterministically: these tests fail
 * against the queue of commit 6ed3cf34 and pass with the per-item, digest-based queue.
 */
public class MirrorQueueIntegrityTest {
    private static String json(String id, String text) {
        return "{\"item_id\":\"" + id + "\",\"text\":\"" + text + "\"}";
    }

    private static MirrorOfferQueue.Ack allStored(List<MirrorOfferQueue.Entry> batch) {
        byte[] status = new byte[batch.size()];
        java.util.Arrays.fill(status, MirrorOfferQueue.Ack.STORED);
        return MirrorOfferQueue.Ack.of(status);
    }

    @Test public void javaHashCollisionIsNotTakenForEquality() {
        // "Aa" and "BB" share String.hashCode(); so do the two whole JSON documents.
        assertEquals(json("10", "Aa").hashCode(), json("10", "BB").hashCode());
        MirrorOfferQueue q = new MirrorOfferQueue();
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "Aa")));
        // Pending comparison: the edit must replace the pending JSON.
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "BB")));
        assertEquals(json("10", "BB"), q.batches().get(0).get(0).json);
        List<MirrorOfferQueue.Entry> batch = q.batches().get(0);
        q.finish(batch, allStored(batch));
        // Accepted comparison: going back to "Aa" is a real change.
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "Aa")));
    }

    @Test public void revertWhileEditIsPendingReachesTheMirror() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "A"));
        List<MirrorOfferQueue.Entry> first = q.batches().get(0);
        q.finish(first, allStored(first));                       // module holds A
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "B")));
        // Back to A while B is still pending: A must win, not B.
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "A")));
        List<List<MirrorOfferQueue.Entry>> batches = q.batches();
        assertEquals(1, batches.size());
        assertEquals(json("10", "A"), batches.get(0).get(0).json);
    }

    @Test public void revertWhileEditIsInFlightIsSentAgain() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "A"));
        List<MirrorOfferQueue.Entry> a = q.batches().get(0);
        q.finish(a, allStored(a));
        q.add("1", "9", "10", json("10", "B"));
        List<MirrorOfferQueue.Entry> inFlight = q.batches().get(0);   // B on its way
        q.add("1", "9", "10", json("10", "A"));
        q.finish(inFlight, allStored(inFlight));                      // module now holds B
        assertTrue(q.hasPending());
        assertEquals(json("10", "A"), q.batches().get(0).get(0).json);
    }

    @Test public void transientFailureIsNeverDroppedSilently() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "a"));
        for (int i = 0; i < 50; i++) {
            List<MirrorOfferQueue.Entry> batch = q.batches().get(0);
            MirrorOfferQueue.Result r = q.finish(batch, MirrorOfferQueue.Ack.UNANSWERED);
            assertEquals(0, r.rejected);
            assertEquals(1, r.retried);
        }
        assertTrue(q.hasPending());
        assertTrue(q.retryDelayMs() > 0);
    }

    @Test public void partialAcceptanceKeepsTheUnstoredItems() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "a"));
        q.add("1", "9", "11", json("11", "b"));
        q.add("1", "9", "12", json("12", "c"));
        List<MirrorOfferQueue.Entry> batch = q.batches().get(0);
        // Module stored 10, refused 11 for good (invalid), could not answer for 12.
        MirrorOfferQueue.Result r = q.finish(batch, MirrorOfferQueue.Ack.of(new byte[] {
                MirrorOfferQueue.Ack.STORED, MirrorOfferQueue.Ack.REJECTED, MirrorOfferQueue.Ack.TRANSIENT}));
        assertEquals(1, r.stored);
        assertEquals(1, r.rejected);
        assertEquals(1, r.retried);
        List<MirrorOfferQueue.Entry> left = q.batches().get(0);
        assertEquals(1, left.size());
        assertEquals("12", left.get(0).itemId);
        // The rejected JSON is not offered again; a stored one is unchanged.
        assertEquals(MirrorOfferQueue.Add.UNCHANGED, q.add("1", "9", "10", json("10", "a")));
        assertEquals(MirrorOfferQueue.Add.UNCHANGED, q.add("1", "9", "11", json("11", "b")));
    }

    @Test public void mismatchedAckLengthIsTreatedAsUnanswered() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "a"));
        q.add("1", "9", "11", json("11", "b"));
        List<MirrorOfferQueue.Entry> batch = q.batches().get(0);
        MirrorOfferQueue.Result r = q.finish(batch, MirrorOfferQueue.Ack.of(new byte[] {MirrorOfferQueue.Ack.STORED}));
        assertEquals(0, r.stored);
        assertEquals(2, r.retried);
    }

    @Test public void countersSeparateObservedStoredPendingAndOverflow() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        for (int i = 1; i <= MirrorOfferQueue.MAX_PENDING; i++) q.add("1", "9", "" + i, json("" + i, "x"));
        assertEquals(MirrorOfferQueue.Add.FULL, q.add("1", "9", "0", json("0", "x")));
        MirrorOfferQueue.Stats s = q.stats("1", "9");
        assertEquals(MirrorOfferQueue.MAX_PENDING, s.pending);
        assertEquals(1, s.overflow);
        assertEquals(0, s.stored);
        assertFalse(s.settled());
    }

    @Test public void observationIsCommittedOnlyWhenTheQueueTookIt() {
        MirrorObservations seen = new MirrorObservations(100);
        assertTrue(seen.shouldSerialize("10@1"));
        seen.settle("10@1", MirrorOfferQueue.Add.FULL);
        // A refused (full) observation must be serialized again next time.
        assertTrue(seen.shouldSerialize("10@1"));
        seen.settle("10@1", MirrorOfferQueue.Add.QUEUED);
        assertFalse(seen.shouldSerialize("10@1"));
        seen.settle("11@1", MirrorOfferQueue.Add.UNCHANGED);
        assertFalse(seen.shouldSerialize("11@1"));
    }
}
