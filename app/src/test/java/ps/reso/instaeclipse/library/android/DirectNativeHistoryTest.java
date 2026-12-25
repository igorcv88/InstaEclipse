package ps.reso.instaeclipse.library.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** The shapes looked for, against classes built like Instagram's request manager. */
public class DirectNativeHistoryTest {
    enum Reason { DIRECT_THREAD_VIEW_LOAD_MORE_FROM_NETWORK }
    interface Request { String thread(); }
    interface Network { void go(); void cancel(); }
    static class Outcome { static Good none() { return new Good(); } }
    static final class Good extends Outcome {}
    interface Pending {
        Network make();
        int listeners();
        Long seq();
        boolean sent();
        void finish(Outcome o, boolean ok, boolean empty);
        void send();
        void hold(Network n);
        void drop(String why);
    }
    static class Base implements Pending {
        Network held;
        public Network make() { return null; }
        public int listeners() { return 0; }
        public Long seq() { return null; }
        public boolean sent() { return held != null; }
        public void finish(Outcome o, boolean ok, boolean empty) {}
        public void send() {}
        public void hold(Network n) { held = n; }
        public void drop(String why) {}
    }
    static final class Page extends Base implements Request { public String thread() { return "1"; } }

    static class Marker {}
    static class Response {}
    static class Manager {
        final Request page(Reason r, Long seq, String thread, String oldest, String previous, boolean first) { return null; }
        final Request byPeople(Reason r, Long seq, List<String> people) { return null; }
        static void apply(Marker m, Reason r, Manager g, Request q, Response s, String a, String b, String c, List<?> l, Runnable done, boolean first) {}
    }

    @Test
    public void findsTheRequestAndMergeMethods() {
        assertEquals("page", DirectNativeHistory.requestMethod(Manager.class).getName());
        assertEquals("apply", DirectNativeHistory.applyMethod(Manager.class, DirectNativeHistory.requestMethod(Manager.class)).getName());
        assertNull(DirectNativeHistory.requestMethod(Base.class));
        assertNull(DirectNativeHistory.applyMethod(Base.class, null));
    }

    /** 460 dropped two texts from the merge method and says whether the page is an older one. */
    static class Manager460 {
        final Request page(Reason r, Long seq, String thread, String oldest, String previous, boolean first) { return null; }
        static void apply(Marker m, Reason r, Manager460 g, Request q, Response s, String thread, List<?> l, Runnable done, boolean first, boolean older) {}
    }

    @Test
    public void ordersTheMergeArgumentsForEitherBuild() {
        Class<?>[] old = DirectNativeHistory.applyMethod(Manager.class, DirectNativeHistory.requestMethod(Manager.class)).getParameterTypes();
        Class<?>[] now = DirectNativeHistory.applyMethod(Manager460.class, DirectNativeHistory.requestMethod(Manager460.class)).getParameterTypes();
        assertEquals(Runnable.class, DirectNativeHistory.doneType(old));
        assertEquals(Runnable.class, DirectNativeHistory.doneType(now));
        org.junit.Assert.assertArrayEquals(new Object[] {"m", "r", "g", "q", "s", "oldest", "thread", "id", null, "done", false},
                DirectNativeHistory.applyArgs(old, "m", "r", "g", "q", "s", "oldest", "thread", "id", "done", false));
        org.junit.Assert.assertArrayEquals(new Object[] {"m", "r", "g", "q", "s", "thread", null, "done", false, true},
                DirectNativeHistory.applyArgs(now, "m", "r", "g", "q", "s", "oldest", "thread", "id", "done", false));
    }

    @Test
    public void findsWhatEveryPendingRequestHas() {
        DirectNativeHistory.Snapshot s = DirectNativeHistory.Snapshot.of(new Page());
        assertNotNull(s);
        assertEquals("make", s.build().getName());
        assertEquals("hold", s.setSent().getName());
        assertEquals("sent", s.sent().getName());
        assertEquals("finish", s.finish().getName());
        assertEquals("none", s.ok().getName());
        assertNull(DirectNativeHistory.Snapshot.of("text"));
    }

    @Test
    public void looksUpTheOldestMessageNotTheServersCursor() {
        assertEquals("123", DirectNativeHistory.boundary("123", "QVFEb3BhcXVl"));
        assertEquals("456", DirectNativeHistory.boundary(null, "456"));
        assertNull(DirectNativeHistory.boundary(null, "QVFEb3BhcXVl"));
        assertNull(DirectNativeHistory.boundary(null, "MINCURSOR"));
    }

    /** Sending waits while any request of that manager is being answered, and goes on after the last. */
    @Test
    public void holdsSendingUntilTheLastRequestIsAnswered() {
        DirectNativeHistory.Holds holds = new DirectNativeHistory.Holds();
        Object manager = new Object(), other = new Object();
        assertFalse("nothing is held by default", holds.skip(manager));
        holds.add(manager);
        assertFalse("nothing was skipped: nothing to resume", holds.remove(manager));
        holds.add(manager);
        holds.add(manager);
        assertTrue(holds.skip(manager));
        assertFalse("another account's manager is not touched", holds.skip(other));
        assertFalse(holds.remove(manager));
        assertTrue("one request is still being answered", holds.skip(manager));
        assertTrue("sending goes on", holds.remove(manager));
        assertFalse(holds.skip(manager));
        assertFalse("ended twice", holds.remove(manager));
    }
}
