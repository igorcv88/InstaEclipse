package ps.reso.instaeclipse.utils.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import ps.reso.instaeclipse.utils.ghost.LocalReadState.Receipt;

public class LocalReadStateTest {
    private static final String ME = "100", OTHER = "200", CHAT = "340282366841710300949128137443944319108";
    private static final String OLD = "31000000000000000000000000000000001", NEW = "31000000000000000000000000000000002",
            NEWER = "31000000000000000000000000000000003";
    private final LocalReadState state = new LocalReadState();

    @Test public void aReadCoversEverythingUpToItAndNothingAfter() {
        assertTrue(state.read(ME, CHAT, NEW, OTHER));
        assertTrue(state.hasRead(ME, CHAT, OLD));
        assertTrue(state.hasRead(ME, CHAT, NEW));
        assertFalse("a new message is unread", state.hasRead(ME, CHAT, NEWER));
        assertFalse(state.hasRead(ME, "999", OLD));
        assertFalse("another account on this phone", state.hasRead(OTHER, CHAT, OLD));
        assertFalse("going back in the chat changes nothing", state.read(ME, CHAT, OLD, OTHER));
        assertTrue(state.hasRead(ME, CHAT, NEW));
    }

    @Test public void idsWithoutAnOrderCoverOnlyThemselves() {
        state.read(ME, CHAT, "mid.$abcdef", OTHER);
        assertTrue(state.hasRead(ME, CHAT, "mid.$abcdef"));
        assertFalse(state.hasRead(ME, CHAT, "mid.$aaaaaa"));
        assertFalse(state.hasRead(ME, CHAT, OLD));
    }

    @Test public void ownLocalAndBrokenMessagesAreNoReads() {
        assertFalse(state.read(ME, CHAT, NEW, ME));
        assertFalse(state.read(ME, CHAT, "local_1", OTHER));
        assertFalse(state.read(ME, CHAT, null, OTHER));
        assertFalse(state.read(null, CHAT, NEW, OTHER));
        assertFalse(state.read(ME, "a|b", NEW, OTHER));
        assertFalse(state.knows(ME));
    }

    @Test public void receiptTurnsGreenOnlyOnTheServersYes() {
        state.read(ME, CHAT, NEW, OTHER);
        assertEquals(Receipt.HELD, state.receiptOf(NEW, 0));
        state.sending(ME, CHAT, NEW, 0);
        assertEquals("sent off is not accepted", Receipt.SENDING, state.receiptOf(NEW, 1));
        assertFalse(state.answered(ME, CHAT, NEW, false));
        assertEquals(Receipt.FAILED, state.receiptOf(NEW, 2));
        state.sending(ME, CHAT, NEW, 3);
        assertTrue(state.answered(ME, CHAT, NEW, true));
        assertEquals(Receipt.SENT, state.receiptOf(NEW, 4));
        assertEquals("only the newest read message has a mark", Receipt.NONE, state.receiptOf(OLD, 4));
    }

    @Test public void aNewMessageIsHeldAgainAfterAnAcceptedReceipt() {
        state.read(ME, CHAT, OLD, OTHER);
        state.answered(ME, CHAT, OLD, true);
        state.read(ME, CHAT, NEW, OTHER);
        assertEquals(Receipt.HELD, state.receiptOf(NEW, 0));
        assertEquals(Receipt.NONE, state.receiptOf(OLD, 0));
        // The late answer to an older receipt says nothing about the new message.
        state.answered(ME, CHAT, OLD, true);
        assertEquals(Receipt.HELD, state.receiptOf(NEW, 0));
    }

    @Test public void aReceiptThatIsNeverAnsweredFallsBackToHeld() {
        state.read(ME, CHAT, NEW, OTHER);
        state.sending(ME, CHAT, NEW, 0);
        assertEquals(Receipt.SENDING, state.receiptOf(NEW, LocalReadState.SENDING_MS - 1));
        assertEquals(Receipt.HELD, state.receiptOf(NEW, LocalReadState.SENDING_MS));
        // and a late yes still counts
        state.answered(ME, CHAT, NEW, true);
        assertEquals(Receipt.SENT, state.receiptOf(NEW, LocalReadState.SENDING_MS + 1));
    }

    @Test public void aFailureAfterAYesDoesNotTakeItBack() {
        state.read(ME, CHAT, NEW, OTHER);
        state.answered(ME, CHAT, NEW, true);
        state.answered(ME, CHAT, NEW, false);
        assertEquals(Receipt.SENT, state.receiptOf(NEW, 0));
    }

    @Test public void unsentNamesWhatIsLeftToAcknowledge() {
        state.read(ME, CHAT, NEW, OTHER);
        List<LocalReadState.Read> held = state.unsent(CHAT);
        assertEquals(1, held.size());
        assertEquals(NEW, held.get(0).item());
        assertEquals(OTHER, held.get(0).sender());
        state.answered(ME, CHAT, NEW, true);
        assertTrue(state.unsent(CHAT).isEmpty());
    }

    @Test public void survivesARestartAndDamagedLines() {
        state.read(ME, CHAT, NEW, OTHER);
        state.answered(ME, CHAT, OLD, true);
        state.read(ME, "77", OLD, OTHER);
        state.answered(ME, "77", OLD, true);
        state.view(ME, CHAT, OLD);
        List<String> threads = new java.util.ArrayList<>(state.saveThreads());
        threads.add("broken");
        threads.add("|||||");
        LocalReadState again = new LocalReadState();
        again.restore(threads, state.saveViewed());
        assertTrue(again.hasRead(ME, CHAT, NEW));
        assertEquals(Receipt.HELD, again.receiptOf(NEW, 0));
        assertEquals(Receipt.SENT, again.receiptOf(OLD, 0));
        assertTrue(again.hasViewed(ME, CHAT, OLD));
        assertEquals(state.saveThreads(), again.saveThreads());
    }

    @Test public void staysBounded() {
        for (int i = 0; i < LocalReadState.MAX_THREADS + 5; i++) state.read(ME, "9" + i, NEW + i, OTHER);
        assertEquals(LocalReadState.MAX_THREADS, state.saveThreads().size());
        assertFalse(state.hasRead(ME, "90", NEW + 0));
        for (int i = 0; i < LocalReadState.MAX_VIEWED + 5; i++) state.view(ME, CHAT, "1" + i);
        assertEquals(LocalReadState.MAX_VIEWED, state.saveViewed().size());
    }

    @Test public void viewedPhotosAreCountedOnce() {
        assertTrue(state.view(ME, CHAT, NEW));
        assertFalse(state.view(ME, CHAT, NEW));
        assertFalse(state.hasViewed(ME, CHAT, NEWER));
    }
}
