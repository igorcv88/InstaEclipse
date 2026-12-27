package ps.reso.instaeclipse.mods.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.instagram.model.direct.DirectThreadKey;

import org.junit.Test;

/** The shapes the hooks are found by, as Instagram 460 has them. */
public class LocalReadKeeperTest {
    @SuppressWarnings("unused") static class Summary {
        public DirectThreadKey key() { return null; }
        public boolean seen(String user, String item, String sender) { return false; }
        public boolean marker(Object marker, String user, String item) { return false; }
        public static boolean other(String a, String b, String c) { return false; }
    }
    @SuppressWarnings("unused") static class Ambiguous extends Summary {
        public DirectThreadKey key() { return null; }
        public boolean one(String a, String b, String c) { return false; }
        public boolean two(String a, String b, String c) { return false; }
    }
    @SuppressWarnings("unused") static class Nameless {
        public boolean seen(String user, String item, String sender) { return false; }
    }
    @SuppressWarnings("unused") static class Entry {
        public void recount() {}
        public int unseen(Object marker, int limit) { return 0; }
        public int sum(int a, int b) { return 0; }
        public void add(Object message) {}
        public static void shared() {}
    }

    @Test public void findsTheOneReadQuestionOfAThreadSummary() {
        assertEquals("seen", LocalReadKeeper.seenQuestion(Summary.class).getName());
        assertNull(LocalReadKeeper.seenQuestion(Ambiguous.class));
        assertNull("names no thread", LocalReadKeeper.seenQuestion(Nameless.class));
    }

    @Test public void countsOnlyInsideTheEntrysOwnWork() throws Exception {
        assertTrue(LocalReadKeeper.counts(Entry.class.getDeclaredMethod("recount")));
        assertTrue(LocalReadKeeper.counts(Entry.class.getDeclaredMethod("unseen", Object.class, int.class)));
        assertFalse(LocalReadKeeper.counts(Entry.class.getDeclaredMethod("sum", int.class, int.class)));
        assertFalse(LocalReadKeeper.counts(Entry.class.getDeclaredMethod("add", Object.class)));
        assertFalse(LocalReadKeeper.counts(Entry.class.getDeclaredMethod("shared")));
    }

    @Test public void aShownCopyWaitsForTheReplyOnlyWhileSeenIsHidden() {
        // hide seen, after reply/reaction, seen after keep, hide opened, whitelisted
        assertTrue(SeenAfterKeepPolicy.waitsForReply(true, true, false, false, false));
        assertFalse(SeenAfterKeepPolicy.waitsForReply(false, true, false, false, false));
        assertFalse(SeenAfterKeepPolicy.waitsForReply(true, false, false, false, false));
        assertFalse(SeenAfterKeepPolicy.waitsForReply(true, true, true, true, false));
        assertFalse(SeenAfterKeepPolicy.waitsForReply(true, true, false, true, false));
        assertFalse(SeenAfterKeepPolicy.waitsForReply(true, true, false, false, true));
    }
}
