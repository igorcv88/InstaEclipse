package ps.reso.instaeclipse.library.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import android.graphics.Bitmap;
import android.graphics.Color;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class EphemeralBadgeTest {
    @Test public void badgeTellsEphemeralFromPermanent() {
        assertNull(EphemeralBadge.of(null, false));
        assertEquals(EphemeralBadge.ONCE, EphemeralBadge.of(null, true));
        assertEquals(EphemeralBadge.ONCE, EphemeralBadge.of("once", true));
        assertEquals(EphemeralBadge.REPLAY, EphemeralBadge.of("replayable", true));
        assertNull(EphemeralBadge.of("permanent", false));
    }

    private static Bitmap photo(EphemeralBadge badge, int width, int height, float dp) {
        Bitmap source = Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888);
        source.eraseColor(0xFF3A7BD5);
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        DirectInlinePreview.RoundedPhoto photo = new DirectInlinePreview.RoundedPhoto(source, 16f * dp);
        photo.badge(badge, dp);
        photo.setBounds(0, 0, width, height);
        photo.draw(new android.graphics.Canvas(out));
        return out;
    }

    @Test public void sitsInTheTopCornerOfTheEphemeralPhotoOnly() {
        float dp = 3f;
        int w = 480, h = 855;
        int plain = photo(null, w, h, dp).getPixel(w - Math.round(21 * dp), Math.round(9 * dp));
        assertEquals(0xFF3A7BD5, plain);
        for (EphemeralBadge badge : EphemeralBadge.values()) {
            Bitmap marked = photo(badge, w, h, dp);
            assertNotEquals(plain, marked.getPixel(w - Math.round(21 * dp), Math.round(9 * dp)));
            assertEquals("the photo itself stays clear", plain, marked.getPixel(w / 2, h / 2));
            assertEquals(plain, marked.getPixel(Math.round(21 * dp), Math.round(21 * dp)));
        }
    }

    /** The head sits at the top start of the ring, with its corner as the tip and both barbs behind it. */
    @Test public void replayArrowPointsAlongItsRing() {
        float dp = 10f;
        Bitmap marked = photo(EphemeralBadge.REPLAY, 1600, 2850, dp);
        float r = 13f * dp, cx = 1600 - 8f * dp - r, cy = 8f * dp + r, u = r * 0.52f / 9f;
        float[][] drawn = {{-9f, -4f}, {-9f, -8f}, {-5f, -4f}, {0f, -9f}, {9f, 0f}, {0f, 9f}, {-9f, 0f}};
        for (float[] at : drawn)
            assertEquals(at[0] + "," + at[1], Color.WHITE, marked.getPixel(Math.round(cx + at[0] * u), Math.round(cy + at[1] * u)));
        float[][] clear = {{0f, 0f}, {9f, -9f}, {-9f, 9f}, {-9f, -2f}};
        for (float[] at : clear)
            assertNotEquals(at[0] + "," + at[1], Color.WHITE, marked.getPixel(Math.round(cx + at[0] * u), Math.round(cy + at[1] * u)));
    }

    @Test public void fitsAnUnexpandedPreview() {
        Bitmap small = photo(EphemeralBadge.ONCE, 120, 150, 3f);
        assertEquals(0xFF3A7BD5, small.getPixel(20, 75));
        assertEquals(255, Color.alpha(small.getPixel(60, 75)));
    }
}
