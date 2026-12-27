package ps.reso.instaeclipse.mods.ui.theme;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 33, application = android.app.Application.class)
public class OledSurfaceTest {
    @Test public void convertsNeutralDarkFillsOnly() {
        assertTrue(IgThemeHook.darkSurface(0xff0c1014));
        assertTrue(IgThemeHook.darkSurface(0xff2c3138));
        assertFalse(IgThemeHook.darkSurface(0x662c3138));
        assertFalse(IgThemeHook.darkSurface(0xff00355b));
        assertFalse(IgThemeHook.darkSurface(0xffdddddd));
        assertFalse(IgThemeHook.darkSurface(0xff000000));
    }

    @Test public void storyFadeKeepsAlphaAndSkipsNonNeutralColors() {
        for (int alpha = 1; alpha <= 255; alpha++) {
            int mask = alpha << 24;
            org.junit.Assert.assertEquals(mask, IgThemeHook.storyFill(mask | 0x0c1014));
            org.junit.Assert.assertEquals(mask, IgThemeHook.storyFill(mask));
        }
        for (int color : new int[]{0x000c1014, 0x6600355b, 0x66dddddd}) {
            org.junit.Assert.assertEquals(color, IgThemeHook.storyFill(color));
        }
    }

    @Test public void listRowsUseOnlyWideDarkPageFills() {
        for (int color : new int[]{0xff0c1013, 0xff0c1014, 0xff0a0e11, 0xff0a1015, 0xff0d1114}) {
            assertTrue(IgThemeHook.pageRect(color, 0, 1440, 192, 1440, 3));
            assertFalse(IgThemeHook.pageRect(color, 12, 1440, 192, 1440, 3));
            assertFalse(IgThemeHook.pageRect(color, 0, 1000, 192, 1440, 3));
            assertFalse(IgThemeHook.pageRect(color, 0, 1440, 20, 1440, 3));
        }
        for (int color : new int[]{0xff303437, 0xff262930, 0x660c1014, 0xff4155ff, 0xff000000})
            assertFalse(IgThemeHook.pageRect(color, 0, 1440, 192, 1440, 3));
    }
}
