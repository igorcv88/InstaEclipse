package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.*;

import org.junit.Test;

public class LayoutFightsTest {

    @Test
    public void aFewChangesAreFine() {
        LayoutFights f = new LayoutFights();
        Object v = new Object();
        for (int i = 0; i < LayoutFights.MAX; i++) assertEquals(LayoutFights.OK, f.note(v, "top padding 264>327", i * 16L));
        assertFalse(f.stopped(v, "top padding 264>327"));
    }

    @Test
    public void changeOnEveryFrameIsStoppedOnceAndStaysStopped() {
        LayoutFights f = new LayoutFights();
        Object v = new Object();
        int stoppedNow = 0;
        for (int i = 0; i < 60; i++) {
            int r = f.note(v, "top padding 264>327", i * 16L);
            if (i < LayoutFights.MAX) assertEquals(LayoutFights.OK, r);
            if (r == LayoutFights.STOPPED_NOW) stoppedNow++;
        }
        assertEquals(1, stoppedNow);
        assertTrue(f.stopped(v, "top padding 264>327"));
        assertEquals(LayoutFights.STOPPED, f.note(v, "top padding 264>327", 100_000L));
    }

    @Test
    public void slowChangesNeverStop() {
        LayoutFights f = new LayoutFights();
        Object v = new Object();
        // A tab switch now and then: never a fight.
        for (int i = 0; i < 100; i++) assertEquals(LayoutFights.OK, f.note(v, "bottom margin 0>126", i * 400L));
    }

    @Test
    public void kindsAndViewsAreCountedApart() {
        LayoutFights f = new LayoutFights();
        Object a = new Object(), b = new Object();
        for (int i = 0; i <= LayoutFights.MAX; i++) f.note(a, "top padding 264>327", i);
        assertTrue(f.stopped(a, "top padding 264>327"));
        assertEquals(LayoutFights.OK, f.note(a, "top margin 0>63", 20));
        assertEquals(LayoutFights.OK, f.note(b, "top padding 264>327", 20));
    }

    @Test
    public void tabBarPaddedForTheButtonsIsNotLiftedAgain() {
        // IG 459 on Android 17, three buttons: the bar's own padding is the 126 px of the buttons.
        assertTrue(EdgeToEdgeHook.padsForButtons(126, 126));
        // S24 Ultra: 180 px buttons, 180 px padding.
        assertTrue(EdgeToEdgeHook.padsForButtons(180, 180));
        // Android 13: no padding, the bar is lifted.
        assertFalse(EdgeToEdgeHook.padsForButtons(0, 144));
        // No navigation bar inset known.
        assertFalse(EdgeToEdgeHook.padsForButtons(0, 0));
    }
}
