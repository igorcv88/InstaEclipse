package ps.reso.instaeclipse.library.android;

import org.junit.Test;

import java.util.List;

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

    @Test public void compactFallbackStaysProportionalInsideRowBoundsAndAlignsByDirection() {
        float dp = 3f;
        int hostWidth = 1440;
        // 56dp-tall unexpanded "(1) Photo" pill row
        int[] incoming = DirectComposeLazyPreview.bubbleRect(hostWidth, 600f, 768f, dp, 800, 1200, false);
        assertNotNull(incoming);
        assertEquals(Math.round(48f * dp), incoming[0]);
        assertTrue(incoming[1] >= 600);
        assertTrue(incoming[3] <= 768);
        int h = incoming[3] - incoming[1];
        int w = incoming[2] - incoming[0];
        assertTrue("compact fallback should stay square/proportional, not a wide strip", w >= h && w <= Math.round(h * 1.4f));

        int[] outgoing = DirectComposeLazyPreview.bubbleRect(hostWidth, 600f, 768f, dp, 800, 1200, true);
        assertNotNull(outgoing);
        assertEquals(hostWidth - Math.round(8f * dp), outgoing[2]);
        assertEquals(w, outgoing[2] - outgoing[0]);
        assertEquals(incoming[1], outgoing[1]);
        assertEquals(incoming[3], outgoing[3]);
    }

    @Test public void desiredBubbleHeightClampsBetween140And340DpPlusGap() {
        float dp = 3f;
        // Square image: 240dp + 8dp gap = 248dp
        assertEquals(Math.round(248f * dp), DirectComposeLazyPreview.desiredBubbleHeight(dp, 1000, 1000));
        // Very wide image clamps to 140dp + 8dp gap = 148dp
        assertEquals(Math.round(148f * dp), DirectComposeLazyPreview.desiredBubbleHeight(dp, 3000, 500));
        // Very tall portrait clamps to 340dp + 8dp gap = 348dp
        assertEquals(Math.round(348f * dp), DirectComposeLazyPreview.desiredBubbleHeight(dp, 500, 3000));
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

    @Test public void expanderExtractsRowIdsAndComputesVerticalBounds() {
        List<String> ids = ComposeLazyRowExpander.extractRowIds(
                "DIRECT_THREAD_MESSAGE_LIST:DIRECT_THREAD_MESSAGE_ROW:340282366841710301244276037270778405606:0");
        assertTrue(ids.contains("340282366841710301244276037270778405606"));
        assertTrue(ComposeLazyRowExpander.extractRowIds("MessageKey(id=340282366841710301244276037270778405606)")
                .contains("340282366841710301244276037270778405606"));
        assertTrue(ComposeLazyRowExpander.extractRowIds("OTHER_KEY:123").isEmpty());

        float[] reversed = ComposeLazyRowExpander.expandedVerticalBounds(600f, 732f, 900, true);
        assertEquals(-168f, reversed[0], 0.01f);
        assertEquals(732f, reversed[1], 0.01f);

        float[] normal = ComposeLazyRowExpander.expandedVerticalBounds(600f, 732f, 900, false);
        assertEquals(600f, normal[0], 0.01f);
        assertEquals(1500f, normal[1], 0.01f);
    }

    @Test public void tinyOrOffscreenSliceReturnsNull() {
        assertNull(DirectComposeLazyPreview.bubbleRect(1440, 100f, 140f, 3f, 800, 800, false));
        assertNull(DirectComposeLazyPreview.bubbleRect(0, 100f, 400f, 3f, 800, 800, false));
        assertNull(DirectComposeLazyPreview.bubbleRect(1440, 400f, 300f, 3f, 800, 800, false));
    }
}
