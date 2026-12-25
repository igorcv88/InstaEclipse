package ps.reso.instaeclipse.library.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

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
}
