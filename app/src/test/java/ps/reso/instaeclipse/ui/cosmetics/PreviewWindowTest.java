package ps.reso.instaeclipse.ui.cosmetics;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PreviewWindowTest {

    @Test public void rowsOnScreenAndOneScreenAroundAreNear() {
        // screen shows 1000..1800 (height 800): near is 200..2600
        assertTrue(PreviewWindow.near(1200, 1300, 1000, 800));     // on screen
        assertTrue(PreviewWindow.near(150, 250, 1000, 800));       // just above the band
        assertTrue(PreviewWindow.near(2500, 2700, 1000, 800));     // just below
        assertFalse(PreviewWindow.near(0, 200, 1000, 800));        // ends where the band starts
        assertFalse(PreviewWindow.near(2600, 2700, 1000, 800));    // starts where it ends
        assertFalse(PreviewWindow.near(0, 100, 0, 0));             // not laid out yet
    }

    @Test public void topOfTheListLoadsTwoScreens() {
        assertTrue(PreviewWindow.near(0, 100, 0, 800));
        assertTrue(PreviewWindow.near(1500, 1700, 0, 800));
        assertFalse(PreviewWindow.near(1600, 1700, 0, 800));
    }
}
