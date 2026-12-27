package ps.reso.instaeclipse.mods.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

import ps.reso.instaeclipse.utils.ghost.LocalReadState.Receipt;
import ps.reso.instaeclipse.utils.ui.Contrast;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SeenReceiptMarkTest {
    private static final float DP = 3f;
    private static final int W = 720, H = 120;

    private static SeenReceiptMark mark(boolean dark) {
        return new SeenReceiptMark(DP, DP, dark, r -> switch (r) {
            case SENT -> "Visto confirmado";
            case SENDING -> "Enviando visto";
            case FAILED -> "Visto não enviado";
            default -> "Visto retido";
        });
    }

    private static Bitmap draw(SeenReceiptMark mark, boolean dark, boolean rtl, long now) {
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        out.eraseColor(dark ? 0xFF000000 : 0xFFFFFFFF);
        mark.draw(new Canvas(out), rtl ? 30 : W - 30, H - 25, rtl, now);
        return out;
    }

    @Test public void saysTheNameThenClosesToTheGlyph() {
        SeenReceiptMark mark = mark(true);
        assertFalse("nothing to say", mark.draw(new Canvas(Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888)), 0, 9, false, 0));
        assertTrue(mark.set(Receipt.HELD, 0, false));
        assertFalse("same state", mark.set(Receipt.HELD, 5, false));
        int x = W - 30 - Math.round(60 * DP), y = H - 25 - Math.round(3 * DP);
        assertNotEquals("open", 0xFF000000, draw(mark, true, false, 1000).getPixel(x, y));
        assertEquals("closed", 0xFF000000, draw(mark, true, false, 5000).getPixel(x, y));
        assertFalse("at rest it asks for no more frames",
                mark.draw(new Canvas(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)), W - 30, H, false, 5000));
    }

    @Test public void statesDifferInShapeNotOnlyInColour() {
        SeenReceiptMark held = mark(true), sent = mark(true);
        held.set(Receipt.HELD, 0, true);
        sent.set(Receipt.SENT, 0, true);
        float size = SeenReceiptMark.SIZE_DP * DP;
        int cx = Math.round(W - 30 - size / 2), cy = Math.round(H - 25 - size / 2);
        // A little below the middle: inside the filled pupil, beside the stroke of the struck eye.
        int px = cx - Math.round(1.6f * DP), py = cy + Math.round(0.6f * DP);
        assertEquals(SeenReceiptMark.colour(Receipt.SENT, true), draw(sent, true, false, 9000).getPixel(px, py));
        assertNotEquals(SeenReceiptMark.colour(Receipt.HELD, true), draw(held, true, false, 9000).getPixel(px, py));
    }

    @Test public void coloursAreReadableOnTheMark() {
        for (boolean dark : new boolean[]{true, false})
            for (Receipt r : new Receipt[]{Receipt.HELD, Receipt.SENDING, Receipt.SENT, Receipt.FAILED})
                assertTrue(r + " dark=" + dark, Contrast.ratio(SeenReceiptMark.colour(r, dark),
                        SeenReceiptMark.surface(dark) | 0xFF000000) >= 4.5);
    }

    /** Every state in one picture, for a look; written only with -Pie.screenshots=true. */
    @Test public void sheet() throws Exception {
        Receipt[] states = {Receipt.HELD, Receipt.SENDING, Receipt.SENT, Receipt.FAILED};
        Bitmap sheet = Bitmap.createBitmap(W * 2, H * states.length * 2, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        for (int t = 0; t < 2; t++) for (int i = 0; i < states.length; i++) {
            SeenReceiptMark mark = mark(t == 0);
            mark.set(i == 2 ? Receipt.SENDING : Receipt.NONE, 0, true);
            mark.set(states[i], 10_000, false);
            canvas.drawBitmap(draw(mark, t == 0, false, 10_250), 0, H * (i + t * states.length), null);
            canvas.drawBitmap(draw(mark, t == 0, false, i == 1 ? 11_400 : 16_000), W, H * (i + t * states.length), null);
        }
        assertNotEquals(sheet.getPixel(5, 5), sheet.getPixel(5, H * states.length + 5));
        String path = System.getProperty("instaeclipse.screenshotDir");
        if (path == null) return;
        File dir = new File(path);
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, "seen_receipt.png"))) {
            sheet.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
