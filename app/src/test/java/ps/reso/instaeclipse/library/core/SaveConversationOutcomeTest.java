package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

/** 6ed3cf34 reported "conversation loaded" whenever the scroll loop ended, for any reason. */
public class SaveConversationOutcomeTest {
    private static MirrorOfferQueue queueWith(int pending, int stored) {
        MirrorOfferQueue q = new MirrorOfferQueue();
        for (int i = 0; i < pending + stored; i++) q.add("1", "9", "" + i, "{\"item_id\":\"" + i + "\"}");
        if (stored > 0) {
            List<MirrorOfferQueue.Entry> batch = q.batches().get(0).subList(0, stored);
            byte[] ok = new byte[stored];
            java.util.Arrays.fill(ok, MirrorOfferQueue.Ack.STORED);
            q.finish(batch, MirrorOfferQueue.Ack.of(ok));
        }
        return q;
    }

    @Test public void stalledScrollIsNeverReportedAsSaved() {
        MirrorOfferQueue q = queueWith(0, 3);
        for (SaveConversationOutcome.Scroll s : new SaveConversationOutcome.Scroll[] {
                SaveConversationOutcome.Scroll.STALLED, SaveConversationOutcome.Scroll.TIMEOUT,
                SaveConversationOutcome.Scroll.DETACHED, SaveConversationOutcome.Scroll.NO_LIST,
                SaveConversationOutcome.Scroll.STOPPED_BY_USER}) {
            assertEquals(s.name(), SaveConversationOutcome.Result.INTERRUPTED,
                    SaveConversationOutcome.of(s, q.stats("1", "9")).result);
        }
    }

    @Test public void topReachedWithMessagesStillQueuedIsPending() {
        MirrorOfferQueue q = queueWith(2, 3);
        SaveConversationOutcome o = SaveConversationOutcome.of(SaveConversationOutcome.Scroll.TOP_REACHED, q.stats("1", "9"));
        assertEquals(SaveConversationOutcome.Result.PENDING, o.result);
        assertEquals(2, o.pending);
        assertEquals(3, o.stored);
    }

    @Test public void topReachedAndSettledIsSaved() {
        MirrorOfferQueue q = queueWith(0, 3);
        assertEquals(SaveConversationOutcome.Result.SAVED,
                SaveConversationOutcome.of(SaveConversationOutcome.Scroll.TOP_REACHED, q.stats("1", "9")).result);
    }

    @Test public void overflowIsAGapNotSuccess() {
        MirrorOfferQueue q = new MirrorOfferQueue();
        for (int i = 0; i <= MirrorOfferQueue.MAX_PENDING; i++) q.add("1", "9", "" + i, "{\"item_id\":\"" + i + "\"}");
        for (List<MirrorOfferQueue.Entry> b : q.batches()) {
            byte[] ok = new byte[b.size()];
            java.util.Arrays.fill(ok, MirrorOfferQueue.Ack.STORED);
            q.finish(b, MirrorOfferQueue.Ack.of(ok));
        }
        assertEquals(SaveConversationOutcome.Result.SAVED_WITH_GAPS,
                SaveConversationOutcome.of(SaveConversationOutcome.Scroll.TOP_REACHED, q.stats("1", "9")).result);
    }

    @Test public void serverSaidStartCompletesAStalledScrollButNotAUserStop() {
        MirrorOfferQueue q = queueWith(0, 3);
        assertEquals(SaveConversationOutcome.Result.SAVED, SaveConversationOutcome.of(
                SaveConversationOutcome.Scroll.STALLED, q.stats("1", "9"), true).result);
        assertEquals(SaveConversationOutcome.Result.INTERRUPTED, SaveConversationOutcome.of(
                SaveConversationOutcome.Scroll.STOPPED_BY_USER, q.stats("1", "9"), true).result);
        assertEquals(SaveConversationOutcome.Result.INTERRUPTED, SaveConversationOutcome.of(
                SaveConversationOutcome.Scroll.STALLED, q.stats("1", "9"), false).result);
    }
}
