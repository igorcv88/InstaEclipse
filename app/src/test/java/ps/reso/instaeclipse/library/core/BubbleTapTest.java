package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BubbleTapTest {
    private static BubbleTap bubble() { return new BubbleTap(100, 10, 340, 250, 24f); }

    @Test public void stillTapInsideOpens() {
        BubbleTap t = bubble();
        assertTrue(t.down(150, 50));
        assertTrue(t.up(155, 52));
    }

    @Test public void downOutsideIsNotTaken() {
        BubbleTap t = bubble();
        assertFalse(t.down(50, 50));
        assertFalse(t.up(150, 50));
    }

    @Test public void cancelledGestureNeverOpens() {
        BubbleTap t = bubble();
        t.down(150, 50);
        t.cancel(); // RecyclerView intercepted to scroll
        assertFalse(t.up(150, 50));
    }

    @Test public void scrollThatComesBackIsNotATap() {
        BubbleTap t = bubble();
        t.down(150, 50);
        t.move(150, 200);
        assertFalse(t.up(150, 52));
    }

    @Test public void upOutsideDoesNotOpen() {
        BubbleTap t = bubble();
        t.down(335, 50);
        assertFalse(t.up(345, 50));
    }

    @Test public void eachGestureStartsFresh() {
        BubbleTap t = bubble();
        t.down(150, 50);
        t.cancel();
        assertTrue(t.down(150, 50));
        assertTrue(t.up(150, 50));
    }
}
