package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class MirrorOfferQueueTest {
    private static String json(String id, String text) {
        return "{\"item_id\":\"" + id + "\",\"text\":\"" + text + "\"}";
    }

    private static MirrorOfferQueue.Ack stored(List<MirrorOfferQueue.Entry> batch) {
        byte[] status = new byte[batch.size()];
        java.util.Arrays.fill(status, MirrorOfferQueue.Ack.STORED);
        return MirrorOfferQueue.Ack.of(status);
    }

    @Test public void acceptedJsonIsNeverOfferedAgainButEditsAre() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "a")));
        assertEquals(MirrorOfferQueue.Add.UNCHANGED, q.add("1", "9", "10", json("10", "a")));
        List<List<MirrorOfferQueue.Entry>> batches = q.batches();
        q.finish(batches.get(0), stored(batches.get(0)));
        assertFalse(q.hasPending());
        assertEquals(MirrorOfferQueue.Add.UNCHANGED, q.add("1", "9", "10", json("10", "a")));
        assertEquals(MirrorOfferQueue.Add.QUEUED, q.add("1", "9", "10", json("10", "b")));
    }

    @Test public void unansweredIsRetriedWithGrowingDelay() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "a"));
        assertEquals(0, q.retryDelayMs());
        q.finish(q.batches().get(0), MirrorOfferQueue.Ack.UNANSWERED);
        long first = q.retryDelayMs();
        q.finish(q.batches().get(0), MirrorOfferQueue.Ack.UNANSWERED);
        assertTrue(q.retryDelayMs() > first);
        assertTrue(q.hasPending());
        q.finish(q.batches().get(0), stored(q.batches().get(0)));
        assertEquals(0, q.retryDelayMs());
        assertFalse(q.hasPending());
    }

    @Test public void newerJsonDuringFlightStaysQueued() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        q.add("1", "9", "10", json("10", "a"));
        List<MirrorOfferQueue.Entry> inFlight = q.batches().get(0);
        q.add("1", "9", "10", json("10", "b"));
        q.finish(inFlight, stored(inFlight));
        assertTrue(q.hasPending());
        assertEquals(json("10", "b"), q.batches().get(0).get(0).json);
    }

    @Test public void batchesRespectThreadCountAndSize() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        for (int i = 1; i <= MessageMirror.MAX_BATCH + 5; i++) q.add("1", "9", "" + i, json("" + i, "x"));
        q.add("1", "8", "1", json("1", "x"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 100_000; i++) big.append('z');
        q.add("2", "9", "1", json("1", big.toString()));
        q.add("2", "9", "2", json("2", big.toString()));
        List<List<MirrorOfferQueue.Entry>> batches = q.batches();
        assertEquals(5, batches.size());
        assertEquals(MessageMirror.MAX_BATCH, batches.get(0).size());
        assertEquals(5, batches.get(1).size());
        assertEquals("8", batches.get(2).get(0).threadKey);
        assertEquals(1, batches.get(3).size());
        assertEquals(1, batches.get(4).size());
        for (List<MirrorOfferQueue.Entry> b : batches) {
            String thread = b.get(0).accountKey + b.get(0).threadKey;
            for (MirrorOfferQueue.Entry e : b) assertEquals(thread, e.accountKey + e.threadKey);
        }
    }

    @Test public void invalidAndFull() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        assertEquals(MirrorOfferQueue.Add.INVALID, q.add("", "9", "1", json("1", "x")));
        assertEquals(MirrorOfferQueue.Add.INVALID, q.add("1", "9", "1", ""));
        for (int i = 1; i <= MirrorOfferQueue.MAX_PENDING; i++) q.add("1", "9", "" + i, json("" + i, "x"));
        assertEquals(MirrorOfferQueue.Add.FULL, q.add("1", "9", "999999", json("999999", "x")));
        assertEquals(MirrorOfferQueue.MAX_PENDING, q.size());
    }
}
