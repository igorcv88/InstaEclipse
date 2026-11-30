package ps.reso.instaeclipse.mods.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The shape of Instagram 454's X.0ZbD, reproduced without Instagram. */
public class MutationCallbacksTest {
    static final class Telemetry {}
    static final class Error {}

    interface Callback {
        Telemetry CDj();
        Telemetry DVE();
        void Fso(Error error, String message);
    }

    interface Ambiguous {
        void a(Error e, String s);
        void b(Error e, String s);
    }

    static final class Dispatcher implements Callback {
        final List<String> calls = new ArrayList<>();
        final Telemetry telemetry = new Telemetry();
        @Override public Telemetry CDj() { calls.add("CDj"); return telemetry; }
        @Override public Telemetry DVE() { calls.add("DVE"); return telemetry; }
        @Override public void Fso(Error error, String message) { calls.add(error == null ? "ok" : "fail"); }
    }

    @Test public void acknowledgeReportsSuccessSoTheQueueMovesOn() {
        Dispatcher d = new Dispatcher();
        assertTrue(MutationCallbacks.acknowledge(d, Callback.class));
        assertEquals(List.of("ok"), d.calls);
    }

    @Test public void acknowledgeFindsTheInterfaceFromTheInstance() {
        Dispatcher d = new Dispatcher();
        assertTrue(MutationCallbacks.acknowledge(d, null));
        assertEquals(List.of("ok"), d.calls);
    }

    @Test public void ambiguousCallbackIsNeverGuessed() {
        assertNull(MutationCallbacks.completion(Ambiguous.class));
        assertFalse(MutationCallbacks.acknowledge(null, Callback.class));
    }

    @Test public void observingForwardsAndReportsTheRealOutcomeOnce() {
        Dispatcher d = new Dispatcher();
        List<Boolean> outcomes = new ArrayList<>();
        Callback wrapped = (Callback) MutationCallbacks.observing(Callback.class, d, null, outcomes::add);
        assertNotNull(wrapped);
        assertSame(d.telemetry, wrapped.CDj());
        wrapped.Fso(new Error(), "timeout");
        wrapped.Fso(null, null);
        assertEquals(List.of("CDj", "fail", "ok"), d.calls);
        assertEquals(List.of(false), outcomes);
    }

    @Test public void standaloneCallbackAnswersTelemetryWithTheHeldObject() {
        Telemetry held = new Telemetry();
        List<Boolean> outcomes = new ArrayList<>();
        Callback own = (Callback) MutationCallbacks.observing(Callback.class, null, held, outcomes::add);
        assertSame(held, own.DVE());
        own.Fso(null, null);
        assertEquals(List.of(true), outcomes);
    }
}
