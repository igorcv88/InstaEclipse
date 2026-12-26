package ps.reso.instaeclipse.library.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class DirectComposeLazyPreviewTest {
    @Test public void onlyEphemeralKindsAreMatched() {
        assertTrue(DirectComposeLazyPreview.isEphemeralKind("EXPIRING_MEDIA"));
        assertTrue(DirectComposeLazyPreview.isEphemeralKind("VISUAL_MEDIA"));
        assertFalse(DirectComposeLazyPreview.isEphemeralKind("MEDIA"));
        assertFalse(DirectComposeLazyPreview.isEphemeralKind("TEXT"));
        assertFalse(DirectComposeLazyPreview.isEphemeralKind("XMA_CLIPS_SHARE"));
        assertFalse(DirectComposeLazyPreview.isEphemeralKind(null));
    }

    @Test public void compactPillStaysStrictlyInsideRowBoundsAndAlignsByDirection() {
        float dp = 3f;
        int hostWidth = 1440;
        // 56dp-tall "(1) Photo" pill row
        int[] incoming = DirectComposeLazyPreview.bubbleRect(hostWidth, 600f, 768f, dp, 800, 1200, false);
        assertNotNull(incoming);
        assertEquals(Math.round(48f * dp), incoming[0]);
        assertTrue(incoming[1] >= 600);
        assertTrue(incoming[3] <= 768);
        assertTrue(incoming[2] - incoming[0] >= Math.round(156f * dp));
        assertTrue(incoming[2] <= hostWidth - Math.round(8f * dp));

        int[] outgoing = DirectComposeLazyPreview.bubbleRect(hostWidth, 600f, 768f, dp, 800, 1200, true);
        assertNotNull(outgoing);
        assertEquals(hostWidth - Math.round(8f * dp), outgoing[2]);
        assertEquals(incoming[2] - incoming[0], outgoing[2] - outgoing[0]);
        assertEquals(incoming[1], outgoing[1]);
        assertEquals(incoming[3], outgoing[3]);
    }

    @Test public void tallTilePreservesAspectWithinBounds() {
        float dp = 3f;
        int hostWidth = 1440;
        // 240dp-tall tile with 3:4 portrait image -> width ~180dp
        int[] rect = DirectComposeLazyPreview.bubbleRect(hostWidth, 200f, 920f, dp, 900, 1200, false);
        assertNotNull(rect);
        int w = rect[2] - rect[0];
        assertTrue(w >= Math.round(170f * dp) && w <= Math.round(190f * dp));
        assertTrue(rect[1] >= 200);
        assertTrue(rect[3] <= 920);
    }

    @Test public void tinyOrOffscreenSliceReturnsNull() {
        assertNull(DirectComposeLazyPreview.bubbleRect(1440, 100f, 140f, 3f, 800, 800, false));
        assertNull(DirectComposeLazyPreview.bubbleRect(0, 100f, 400f, 3f, 800, 800, false));
        assertNull(DirectComposeLazyPreview.bubbleRect(1440, 400f, 300f, 3f, 800, 800, false));
    }
}
