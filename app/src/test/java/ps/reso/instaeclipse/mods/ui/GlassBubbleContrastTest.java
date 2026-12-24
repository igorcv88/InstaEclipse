package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Glass messages keep text at WCAG AA over any backdrop the clamp lets through. */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 33, application = android.app.Application.class)
public class GlassBubbleContrastTest {

    private static final int[] TINTS = {
            0xFF262626, 0xFFEFEFEF, 0xFF3797F0, 0xFF7B4DFF, 0xFF5851DB, 0xFFC13584,
            0xFFFFD60A, 0xFF34C759, 0xFFFFFFFF, 0xFF000000, 0xFF9A3D58, 0xFF8E8E93};

    @Test public void contrastOfBlackOnWhiteIs21() {
        assertEquals(21.0, GlassBubbleHook.contrast(Color.BLACK, Color.WHITE), 0.01);
    }

    @Test public void everyTintCarriesAaTextInBothModes() {
        for (boolean dark : new boolean[]{true, false}) {
            for (int raw : TINTS) {
                int tint = GlassBubbleHook.readableTint(raw, dark);
                int text = GlassBubbleHook.textFor(tint, dark);
                float a = GlassBubbleHook.alphaFor(tint, text, dark);
                double worst = GlassBubbleHook.worstContrast(text, tint, a, dark);
                assertTrue(String.format("#%08X dark=%b -> #%08X a=%.2f worst=%.2f", raw, dark, tint, a, worst),
                        worst >= GlassBubbleHook.AA);
            }
        }
    }

    @Test public void darkBubblesStayGlassy() {
        // Instagram's dark received bubble needs no more than the base opacity
        int tint = GlassBubbleHook.readableTint(0xFF262626, true);
        assertEquals(GlassBubbleHook.BASE_ALPHA, GlassBubbleHook.alphaFor(tint, Color.WHITE, true), 0.001f);
    }

    @Test public void instagramBlueKeepsWhiteText() {
        int tint = GlassBubbleHook.readableTint(0xFF3797F0, false);
        assertEquals(Color.WHITE, GlassBubbleHook.textFor(tint, false));
    }

    @Test public void clampKeepsBackdropInBand() {
        float[] m = GlassBubbleHook.clampMatrix(true).getArray();
        int white = Math.round(255 * m[0] + m[4]);
        assertTrue(GlassBubbleHook.luminance(Color.rgb(white, white, white)) <= GlassBubbleHook.DARK_HI + 0.01);
        float[] l = GlassBubbleHook.clampMatrix(false).getArray();
        int black = Math.round(l[4]);
        assertTrue(GlassBubbleHook.luminance(Color.rgb(black, black, black)) >= GlassBubbleHook.LIGHT_LO - 0.01);
    }

    /** A shared comment's footer fills its own clipped layer with a plain rect: that rect turns to glass. */
    @Test public void layerFillingRectIsGlass() {
        float d = 2.625f;
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(0xFF2C2029);
        assertTrue(GlassBubbleHook.Fills.fillsLayer(0, 0, 576, 156, 576, 156, 0, 0));
        assertTrue(GlassBubbleHook.Fills.isGlassFill(p, 576, 156, 0, GlassBubbleHook.Fills.SHAPE_RECT, 1080, d));
    }

    /** 459 draws the comment footer at 60%; it is glass, a small translucent button over media is not. */
    @Test public void translucentCardRectIsGlassButNotSmallButtons() {
        float d = 2.625f;
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(0x99191B1E);
        assertTrue(GlassBubbleHook.Fills.isGlassFill(p, 587, 156, 0, GlassBubbleHook.Fills.SHAPE_RECT, 1080, d));
        assertTrue(!GlassBubbleHook.Fills.isGlassFill(p, 114, 114, 0, GlassBubbleHook.Fills.SHAPE_RECT, 1080, d));
        assertTrue(!GlassBubbleHook.Fills.isGlassFill(p, 587, 156, 40, GlassBubbleHook.Fills.SHAPE_RRECT, 1080, d));
    }

    /** Rects that are only part of their layer, gradient scrims and full-width rows stay as they are. */
    @Test public void otherRectsStayOpaque() {
        float d = 2.625f;
        // a grid cell inside a profile card's layer
        assertTrue(!GlassBubbleHook.Fills.fillsLayer(0, 0, 240, 240, 720, 636, 240, 156));
        assertTrue(!GlassBubbleHook.Fills.fillsLayer(0, 0, 240, 240, 720, 636, 0, 0));
        android.graphics.Paint scrim = new android.graphics.Paint();
        scrim.setShader(new android.graphics.LinearGradient(0, 0, 0, 10, 0x00000000, 0xFF000000, android.graphics.Shader.TileMode.CLAMP));
        assertTrue(!GlassBubbleHook.Fills.isGlassFill(scrim, 480, 852, 0, GlassBubbleHook.Fills.SHAPE_RECT, 1080, d));
        android.graphics.Paint row = new android.graphics.Paint();
        row.setColor(0xFF2C2029);
        assertTrue(!GlassBubbleHook.Fills.isGlassFill(row, 1080, 300, 0, GlassBubbleHook.Fills.SHAPE_RECT, 1080, d));
        // a hairline divider
        assertTrue(!GlassBubbleHook.Fills.isGlassFill(row, 576, 3, 0, GlassBubbleHook.Fills.SHAPE_RECT, 1080, d));
    }

    /** A card part over its own picture keeps AA text over anything, still see-through. */
    @Test public void cardPartOverPictureStaysReadableAndGlassy() {
        for (int t : TINTS) {
            int tint = GlassBubbleHook.readableTintAny(t);
            int text = GlassBubbleHook.textFor(tint, true);
            float a = GlassBubbleHook.alphaOverAny(tint, text);
            assertTrue("alpha " + a + " for " + Integer.toHexString(t), a <= GlassBubbleHook.TARGET_ALPHA + 0.03f);
            assertTrue(GlassBubbleHook.worstContrastAny(text, tint, a) >= GlassBubbleHook.AA);
        }
    }
}
