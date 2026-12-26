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

    static class FakePlaceableBase {
        int a00; // width
        int a01; // height
        long a02; // packed IntSize
        int a03 = 2; // small layout state flag that collides with item.index == 2
    }

    static final class FakeMeasurePassDelegate extends FakePlaceableBase {
        FakeMeasurePassDelegate(int w, int h) {
            this.a00 = w;
            this.a01 = h;
            this.a02 = (((long) w) << 32) | (h & 0xFFFFFFFFL);
        }
    }

    static final class FakeMeasuredItem {
        int a00; // index
        int a01; // beforePadding
        int a02; // afterPadding
        int a03; // spacing
        int a04; // size
        int a05; // mainAxisSizeWithSpacings
        int a06; // crossAxisSize
        int a07 = Integer.MIN_VALUE; // offset
        int a08 = Integer.MIN_VALUE; // mainAxisLayoutSize
        int a09 = 0; // minMainAxisOffset
        int a10 = 1; // span

        FakeMeasuredItem(int index, int before, int after, int spacing, int size, int cross) {
            this.a00 = index;
            this.a01 = before;
            this.a02 = after;
            this.a03 = spacing;
            this.a04 = size;
            this.a05 = size + spacing;
            this.a06 = cross;
        }
    }

    @Test public void resolvesSizeAndSpacedFieldsOnObfuscatedMeasuredItem() throws Exception {
        FakeMeasurePassDelegate placeable = new FakeMeasurePassDelegate(1440, 132);
        // index == 2 collides with FakePlaceableBase.a03 == 2; must never pick index.
        FakeMeasuredItem item = new FakeMeasuredItem(2, 0, 0, 12, 132, 1440);
        Object[] args = new Object[] { 2, List.of(placeable), true, true, 0, 0, 12, "key" };
        java.lang.reflect.Field[] fields = ComposeLazyRowExpander.resolveSizeFields(item, args, List.of(placeable));
        assertNotNull(fields);
        assertEquals(2, fields.length);
        assertEquals(132, fields[0].getInt(item));
        assertEquals(144, fields[1].getInt(item));

        // Also works when spacing == 0 (both fields equal 132).
        FakeMeasuredItem zeroSpacing = new FakeMeasuredItem(2, 0, 0, 0, 132, 1440);
        Object[] argsZero = new Object[] { 2, List.of(placeable), true, true, 0, 0, 0, "key" };
        java.lang.reflect.Field[] fieldsZero = ComposeLazyRowExpander.resolveSizeFields(zeroSpacing, argsZero, List.of(placeable));
        assertNotNull(fieldsZero);
        assertEquals(2, fieldsZero.length);
        assertEquals(132, fieldsZero[0].getInt(zeroSpacing));
        assertEquals(132, fieldsZero[1].getInt(zeroSpacing));
    }

    @Test public void tinyOrOffscreenSliceReturnsNull() {
        assertNull(DirectComposeLazyPreview.bubbleRect(1440, 100f, 140f, 3f, 800, 800, false));
        assertNull(DirectComposeLazyPreview.bubbleRect(0, 100f, 400f, 3f, 800, 800, false));
        assertNull(DirectComposeLazyPreview.bubbleRect(1440, 400f, 300f, 3f, 800, 800, false));
    }

    @Test public void topClippedRowPreservesFullHeightAndWidth() {
        // Photo scrolling off top of host: ComposeChatRows clips top to 0, bottom=450.
        float[] bounds = DirectComposeLazyPreview.resolveVerticalBounds(0f, 450f, 2000, 12f, 1044, true);
        assertEquals(450f - 1044f, bounds[0], 0.01f);
        assertEquals(450f, bounds[1], 0.01f);
        int[] fullRect = DirectComposeLazyPreview.bubbleRect(1080, 500f, 1544f, 3f, 900, 1600, false);
        int[] clippedRect = DirectComposeLazyPreview.bubbleRect(1080, bounds[0], bounds[1], 3f, 900, 1600, false);
        assertNotNull(fullRect);
        assertNotNull(clippedRect);
        assertEquals(fullRect[2] - fullRect[0], clippedRect[2] - clippedRect[0]);
    }

    @Test public void bottomClippedRowExtendsDownwardWithoutOverlappingAbove() {
        // Photo peeking in at bottom of host: top=1880, bottom=2000 (hostHeight=2000).
        // Must anchor to rowTop (1880) and extend downward, NEVER upward over messages above.
        float[] bounds = DirectComposeLazyPreview.resolveVerticalBounds(1880f, 2000f, 2000, 12f, 1044, true);
        assertEquals(1880f, bounds[0], 0.01f);
        assertEquals(1880f + 1044f, bounds[1], 0.01f);
    }

    @Test public void unclippedRowExpandsAccordingToReverseLayout() {
        float[] rev = DirectComposeLazyPreview.resolveVerticalBounds(1506f, 1644f, 2000, 12f, 1044, true);
        assertEquals(600f, rev[0], 0.01f);
        assertEquals(1644f, rev[1], 0.01f);

        float[] fwd = DirectComposeLazyPreview.resolveVerticalBounds(600f, 738f, 2000, 12f, 1044, false);
        assertEquals(600f, fwd[0], 0.01f);
        assertEquals(1644f, fwd[1], 0.01f);
    }
}
