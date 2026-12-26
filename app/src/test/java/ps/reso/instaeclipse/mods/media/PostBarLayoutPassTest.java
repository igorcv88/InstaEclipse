package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class PostBarLayoutPassTest {

    static class WithLayout {
        protected void onLayout(boolean changed, int l, int t, int r, int b) {}
        protected void onMeasure(int w, int h) {}
    }

    /** The 454 post bar host. */
    static class MeasureOnly {
        protected void onMeasure(int w, int h) {}
    }

    static class Neither {}

    @Test public void prefersOnLayoutAndFallsBackToOnMeasure() throws Exception {
        assertEquals("onLayout", PostReelDownloadButtons.layoutPass(WithLayout.class).getName());
        assertEquals("onMeasure", PostReelDownloadButtons.layoutPass(MeasureOnly.class).getName());
        assertThrows(NoSuchMethodException.class, () -> PostReelDownloadButtons.layoutPass(Neither.class));
    }
}
