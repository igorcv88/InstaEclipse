package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public final class InboxSpacingHookTest {
    public interface Padding {}

    /** Same shape as Compose's PaddingValuesImpl on 460: the fields aren't in the constructor's order. */
    public static final class PaddingImpl implements Padding {
        final float bottom, top, end, start;

        public PaddingImpl(float start, float top, float end, float bottom) {
            this.start = start;
            this.top = top;
            this.end = end;
            this.bottom = bottom;
        }

        @Override public boolean equals(Object other) {
            return other instanceof PaddingImpl p && p.start == start && p.top == top && p.end == end && p.bottom == bottom;
        }

        @Override public int hashCode() { return Float.hashCode(top); }
    }

    static void small(Padding padding, StringBuilder state, String name) {}

    static void wide(int first, Padding padding, StringBuilder state, String name, int changed) {}

    static void other(int first, StringBuilder state, String name, int changed, int defaults) {}

    @Test public void allThreeGapsEndUpEqual() {
        float header = InboxSpacingHook.NATIVE_HEADER_TO_SEARCH + InboxSpacingHook.PAGE_TOP;
        float search = InboxSpacingHook.NATIVE_SEARCH_TO_NOTES + InboxSpacingHook.TRAY_TOP;
        float notes = InboxSpacingHook.NATIVE_NOTES_TO_LIST + InboxSpacingHook.TRAY_BOTTOM;
        assertEquals(header, search, 0f);
        assertEquals(search, notes, 0f);
    }

    @Test public void addsToTopAndBottomOnly() {
        InboxSpacingHook.Shifter shifter = new InboxSpacingHook.Shifter(PaddingImpl.class, 9f, 2f);
        assertEquals(new PaddingImpl(1f, 65f, 3f, 86f), shifter.shift(new PaddingImpl(1f, 56f, 3f, 84f)));
    }

    @Test public void neverGrowsItsOwnPaddingAgain() {
        InboxSpacingHook.Shifter shifter = new InboxSpacingHook.Shifter(PaddingImpl.class, 9f, 0f);
        Object once = shifter.shift(new PaddingImpl(0f, 56f, 0f, 84f));
        assertSame(once, shifter.shift(once));
        assertSame("an equal padding keeps its object, so Compose can skip the list", once,
                shifter.shift(new PaddingImpl(0f, 56f, 0f, 84f)));
        assertNotSame(once, shifter.shift(new PaddingImpl(0f, 60f, 0f, 84f)));
    }

    @Test public void picksTheOverloadTheOthersEndIn() throws Exception {
        assertEquals(InboxSpacingHookTest.class.getDeclaredMethod("wide", int.class, Padding.class,
                        StringBuilder.class, String.class, int.class),
                InboxSpacingHook.widest(InboxSpacingHookTest.class, PaddingImpl.class, StringBuilder.class));
    }
}
