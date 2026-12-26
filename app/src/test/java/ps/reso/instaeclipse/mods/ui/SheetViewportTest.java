package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SheetViewportTest {
    @Test public void compactOnlyFullHeightOptions() {
        assertEquals(1995, GlassSheetHook.menuRest(2992, 2992));
        assertEquals(0, GlassSheetHook.menuRest(2992, 2039));
        assertEquals(0, GlassSheetHook.menuRest(2992, 1081));
        assertEquals(0, GlassSheetHook.menuRest(0, 0));
    }

    @Test public void portraitReelFillsExposedAreaWithoutZoom() {
        assertEquals(-216, GlassSheetHook.previewShift(216, 2560, 2992, 1200));
        assertEquals(-435, GlassSheetHook.previewShift(435, 2560, 2992, 1900));
        assertEquals(0, GlassSheetHook.previewShift(0, 2560, 2992, 1200));
    }

    @Test public void ignoreClosedSheetShortMediaAndOffscreenPages() {
        assertEquals(0, GlassSheetHook.previewShift(216, 2560, 2992, 2992));
        assertEquals(0, GlassSheetHook.previewShift(216, 2560, 2992, 2700));
        assertEquals(0, GlassSheetHook.previewShift(216, 1400, 2992, 1200));
        assertEquals(0, GlassSheetHook.previewShift(1700, 2560, 2992, 1200));
        assertEquals(0, GlassSheetHook.previewShift(-216, 2560, 2992, 1200));
    }
}
