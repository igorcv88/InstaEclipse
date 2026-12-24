package ps.reso.instaeclipse.utils.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The release log keeps caught failures only; debug and preview builds (verbose) keep every line. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ModuleLogReleaseTest {

    private boolean was;

    @Before public void setUp() { was = ModuleLog.verbose; Logging.clear(); }

    @After public void tearDown() { ModuleLog.verbose = was; Logging.clear(); }

    @Test public void releaseWritesOnlyFailures() {
        ModuleLog.verbose = false;
        ModuleLog.line("status-line");
        ModuleLog.line("status-null", null);
        ModuleLog.once("once-status");
        ModuleLog.probe("probe-line");
        ModuleLog.error("caught-failure");
        ModuleLog.error("caught-with-trace", new IllegalStateException("boom"));
        ModuleLog.line("line-with-trace", new IllegalArgumentException("bad"));
        ModuleLog.errorOnce("draw-failure 12");
        ModuleLog.errorOnce("draw-failure 34");
        String log = Logging.getSnapshot();
        assertFalse(log.contains("status-line"));
        assertFalse(log.contains("status-null"));
        assertFalse(log.contains("once-status"));
        assertFalse(log.contains("probe-line"));
        assertTrue(log.contains("caught-failure"));
        assertTrue(log.contains("caught-with-trace"));
        assertTrue(log.contains("IllegalStateException: boom"));
        assertTrue(log.contains("line-with-trace"));
        assertTrue(log.contains("IllegalArgumentException: bad"));
        assertEquals(1, count(log, "draw-failure"));
    }

    @Test public void verboseWritesEverything() {
        ModuleLog.verbose = true;
        ModuleLog.line("status-line");
        ModuleLog.line("status-null", null);
        ModuleLog.once("once-status 1");
        ModuleLog.once("once-status 2");
        ModuleLog.probe("probe-line");
        ModuleLog.error("caught-failure");
        String log = Logging.getSnapshot();
        assertTrue(log.contains("status-line"));
        assertTrue(log.contains("status-null"));
        assertEquals(1, count(log, "once-status"));
        assertTrue(log.contains("probe-line"));
        assertTrue(log.contains("caught-failure"));
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) n++;
        return n;
    }
}
