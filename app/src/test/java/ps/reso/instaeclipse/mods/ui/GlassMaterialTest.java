package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.Shape;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class GlassMaterialTest {

    private static final Paint P = new Paint();

    /** An app-defined shape, like Messenger's bubble. */
    private static final class Bubble extends Shape {
        @Override public void draw(Canvas c, Paint p) { c.drawRoundRect(new RectF(0, 0, 200, 100), 40, 40, p); }
    }

    @Test
    public void clearGlassHasNoPagePigment() {
        GlassConfig.Params p = GlassConfig.Params.preset(GlassConfig.Style.LIQUID);
        int dark = GlassLook.wash(0xFF262A33, true, p, 0, 0f), light = GlassLook.wash(0xFFE0E0E0, false, p, 0, 0f);
        assertEquals(Color.BLACK, dark | 0xFF000000);
        assertEquals(Color.WHITE, light | 0xFF000000);
        assertTrue("thin wash", Color.alpha(dark) < 64);
    }

    @Test
    public void refractionNeverReachesOutsideThePiece() {
        for (int r : new int[]{0, 40, 72, 100}) {
            GlassConfig.Params.Builder b = GlassConfig.Params.preset(GlassConfig.Style.LIQUID).toBuilder();
            b.refraction = r;
            GlassLens.Look k = GlassLens.look(b.build(), 120, 120, 60, 3f, 0, false);
            assertTrue(k.shift <= k.band && k.band <= 60);
        }
    }

    @Test
    public void tintFilterKeepsTheBrightestChannel() {
        assertArrayEquals(new float[]{1, 1, 1}, GlassLens.filter(Color.GRAY), 0.001f);
        assertEquals(1f, GlassLens.filter(0xFF2060FF)[2], 0.001f);
        assertTrue(GlassLens.filter(0xFF2060FF)[0] < 0.1f);
    }

    @Test
    public void bubblesAreRecognisedByStructure() {
        Shape shape = new Bubble();
        ShapeDrawable a = new ShapeDrawable(shape), b = new ShapeDrawable(shape), c = new ShapeDrawable(shape);
        ShapeDrawable[] parts = GlassClassicBubbles.parts(new LayerDrawable(new Drawable[]{a, b, c}));
        assertNotNull(parts);
        assertSame(a, parts[0]);
        assertEquals(3, parts.length);
        assertNull(GlassClassicBubbles.parts(new ColorDrawable(Color.RED)));
        assertNull("different shapes", GlassClassicBubbles.parts(
                new LayerDrawable(new Drawable[]{new ShapeDrawable(new Bubble()), new ShapeDrawable(new Bubble())})));
    }

    @Test
    public void probeReadsEveryWayABubbleIsDrawn() {
        GlassClassicBubbles.Probe one = new GlassClassicBubbles.Probe();
        one.drawRoundRect(new RectF(0, 0, 200, 100), 30, 30, P);
        assertArrayEquals(new float[]{30, 30, 30, 30}, one.radii(), 0.01f);

        // top and bottom half, each clipped, on a rect that is too tall for its half
        GlassClassicBubbles.Probe two = new GlassClassicBubbles.Probe();
        two.clipRect(new RectF(0, 0, 200, 50));
        two.drawRoundRect(new RectF(0, 0, 200, 90), 40, 40, P);
        two.clipRect(new RectF(0, 50, 200, 100));
        two.drawRoundRect(new RectF(0, 10, 200, 100), 8, 8, P);
        assertArrayEquals(new float[]{40, 40, 8, 8}, two.radii(), 0.01f);

        // four corners
        GlassClassicBubbles.Probe four = new GlassClassicBubbles.Probe();
        float[][] q = {{0, 0, 100, 50, 40}, {100, 0, 200, 50, 41}, {100, 50, 200, 100, 9}, {0, 50, 100, 100, 42}};
        for (float[] k : q) {
            four.clipRect(new RectF(k[0], k[1], k[2], k[3]));
            four.drawRoundRect(new RectF(0, 0, 200, 100), k[4], k[4], P);
        }
        assertArrayEquals(new float[]{40, 41, 9, 42}, four.radii(), 0.01f);

        GlassClassicBubbles.Probe path = new GlassClassicBubbles.Probe();
        path.drawPath(new Path(), P);
        assertNull(path.radii());
    }

    @Test
    public void deepeningIsTheShareOfBlack() {
        assertEquals(0f, GlassClassicBubbles.deepening(0xFF804020, 0xFF804020, Color.WHITE), 0.001f);
        assertEquals(0.5f, GlassClassicBubbles.deepening(0xFF804020, 0xFF402010, Color.WHITE), 0.02f);
    }

    @Test
    public void navGapFillsOnlyWhatIsMissing() {
        assertEquals(30, GlassTabBarHook.navGap(3120, 0, 3120, 30));    // flush with the edge
        assertEquals(10, GlassTabBarHook.navGap(3120, 0, 3100, 30));    // 20 already there
        assertEquals(0, GlassTabBarHook.navGap(3120, 0, 3000, 30));     // far away
        assertEquals(30, GlassTabBarHook.navGap(3120, 144, 2976, 30));  // on top of the three buttons
    }
}
