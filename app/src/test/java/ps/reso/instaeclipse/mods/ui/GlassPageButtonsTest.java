package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Which fills of a profile header, and which odd ones of a chat, become what glass. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class GlassPageButtonsTest {
    @Test public void greyButtonsAreGlassAndTheOthersInstagrams() {
        assertTrue(GlassPageButtons.grey(0xFF25292E, Color.BLACK));
        assertTrue(GlassPageButtons.grey(0xFF363636, Color.BLACK));
        assertTrue("pressed: the same grey, half gone", GlassPageButtons.grey(0x80363636, Color.BLACK));
        assertTrue(GlassPageButtons.grey(0xFFEFEFEF, Color.WHITE));
        assertFalse("Follow", GlassPageButtons.grey(0xFF4A5DF9, Color.BLACK));
        assertFalse("a white button on black", GlassPageButtons.grey(Color.WHITE, Color.BLACK));
        assertFalse("the page itself", GlassPageButtons.grey(Color.BLACK, Color.BLACK));
        assertFalse(GlassPageButtons.grey(0, Color.BLACK));
    }

    /** The old look laid 12% white over the grey and a 25% white line around it. */
    @Test public void noWhiteIsAdded() {
        assertTrue(Color.red(GlassPageButtons.body(0xFF363636, Color.BLACK)) < 0x36);
        assertTrue(Color.red(GlassPageButtons.body(0xFF262626, Color.BLACK)) <= 0x12);
        int light = Color.red(GlassPageButtons.body(0xFFEFEFEF, Color.WHITE));
        assertTrue(light >= 0xEF && light < 0xF5);
    }

    @Test public void aBackgroundIsReadWithoutBeingChanged() {
        GradientDrawable shape = new GradientDrawable();
        assertSame(shape, GlassPageButtons.leaf(shape));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[0], shape);
        states.setState(new int[0]);
        states.selectDrawable(0);
        assertSame(states.getCurrent(), GlassPageButtons.leaf(states));
        assertNull("several layers stay Instagram's", GlassPageButtons.leaf(
                new LayerDrawable(new Drawable[]{shape, new ColorDrawable(1)})));
        assertNull(GlassPageButtons.leaf(null));
        assertFalse("a badge", GlassPageButtons.fits(30, 30, 1440, false, 3.5f));
        assertFalse("a section", GlassPageButtons.fits(1400, 200, 1440, false, 3.5f));
        assertTrue(GlassPageButtons.fits(600, 120, 1440, false, 3.5f));
        assertTrue("a card is taller", GlassPageButtons.fits(500, 760, 1440, true, 3.5f));
    }

    @Test public void theButtonsOwnPaintingIsTaken() {
        GlassPageButtons.Fill f = new GlassPageButtons.Fill();
        Paint p = new Paint();
        p.setColor(0xFF25292E);
        f.drawRoundRect(new RectF(0, 0, 300, 110), 28, 28, p);
        assertTrue(f.plain);
        assertEquals(1, f.fills);
        assertEquals(28f, f.radius, 0f);
        assertEquals(0xFF25292E, f.colour);
    }

    /** Measured on a phone: the milky bubble was a clear one (17) under 27% white (81). */
    @Test public void aWhiteVeilOverABubbleIsKnown() {
        int veil = 0x45FFFFFF;
        assertEquals(81, Color.red(GlassBubbleHook.over(veil, Color.alpha(veil) / 255f, Color.rgb(17, 17, 17))), 1);
        assertTrue(GlassBubbleHook.isVeil(veil));
        assertFalse("a bubble's own fill", GlassBubbleHook.isVeil(0xFFEFEFEF));
        assertFalse("a dark scrim over a picture", GlassBubbleHook.isVeil(0x66000000));
        assertFalse("a coloured highlight", GlassBubbleHook.isVeil(0x664A5DF9));
        assertFalse("nothing", GlassBubbleHook.isVeil(0x00FFFFFF));
    }

    @Test public void aReactionPillIsOnePiece() {
        RectF border = new RectF(0, 0, 100, 84), pill = new RectF(7, 7, 93, 77);
        assertTrue(GlassComposeRows.ringed(border, pill, 3.5f));
        assertFalse("two pills side by side", GlassComposeRows.ringed(border, new RectF(110, 0, 200, 84), 3.5f));
        assertFalse("a quote in a bubble", GlassComposeRows.ringed(new RectF(0, 0, 900, 400), new RectF(10, 10, 890, 390), 3.5f));
    }
}
