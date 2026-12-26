package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MenuHoldTipTest {
    @Test public void keepsTryingWellPastSignIn() {
        long total = 2500; // the first try
        int attempt = 1;
        long delay;
        while ((delay = MenuHoldTip.nextDelay(attempt)) > 0) {
            total += delay;
            attempt++;
        }
        assertTrue("gives up too early: " + total, total >= 10 * 60_000L);
        assertTrue("never stops: " + total, total <= 30 * 60_000L);
    }

    @Test public void quickAtFirstThenSlower() {
        assertEquals(2500, MenuHoldTip.nextDelay(1));
        assertEquals(10_000, MenuHoldTip.nextDelay(10));
    }
}
