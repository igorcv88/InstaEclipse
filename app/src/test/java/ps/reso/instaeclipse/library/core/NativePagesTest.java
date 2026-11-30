package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

public class NativePagesTest {
    @Before public void reset() { NativePages.clear(); }

    @Test public void startIsReachedOnlyWhenAPageSaysNothingOlder() {
        NativePages.record("1", "9", 20, true);
        assertFalse(NativePages.coverage("1", "9").reachedStart);
        NativePages.record("1", "9", 7, false);
        NativePages.Coverage c = NativePages.coverage("1", "9");
        assertTrue(c.reachedStart);
        assertEquals(2, c.pages);
        assertEquals(27, c.messages);
    }

    @Test public void accountsAndThreadsAreSeparate() {
        NativePages.record("1", "9", 5, false);
        assertFalse(NativePages.coverage("2", "9").reachedStart);
        assertFalse(NativePages.coverage("1", "8").reachedStart);
    }
}
