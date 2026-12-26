package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SheetViewportTest {
    @Test public void titleApproachesTabsWithoutASnap() {
        assertEquals(0f, GlassTopBarHook.approach(200, 168), 0f);
        assertEquals(.5f, GlassTopBarHook.approach(84, 168), .001f);
        assertEquals(1f, GlassTopBarHook.approach(-2, 168), 0f);
        assertEquals(0f, GlassTopBarHook.approach(0, 0), 0f);
    }

    @Test public void onlyCorrectTallPreviewCrops() {
        assertEquals(true, GlassSheetHook.previewCrop(216, 2560, 2992));
        assertEquals(false, GlassSheetHook.previewCrop(0, 2560, 2992));
        assertEquals(false, GlassSheetHook.previewCrop(216, 900, 2992));
        assertEquals(false, GlassSheetHook.previewCrop(1000, 1992, 2992));
    }

    @Test public void compactOnlyFullHeightOptions() {
        assertEquals(1104, GlassSheetHook.menuRest(2992, 2992, 2920, 93));
        assertEquals(0, GlassSheetHook.menuRest(2992, 2992, 2181, 832));
        assertEquals(0, GlassSheetHook.menuRest(2992, 2992, 2013, 1000));
        assertEquals(0, GlassSheetHook.menuRest(2992, 2992, 0, 0));
        assertEquals(0, GlassSheetHook.menuRest(2992, 2039, 2039, 0));
        assertEquals(0, GlassSheetHook.menuRest(0, 0, 0, 0));
    }

    @Test public void profileBandsUseTheSameWindowOrigin() {
        assertEquals(-313f, GlassTopBarHook.edgeOffset(128, 441), 0f);
        assertEquals(-145f, GlassTopBarHook.edgeOffset(296, 441), 0f);
        assertEquals(-168f, GlassTopBarHook.edgeOffset(128, 296), 0f);
        assertEquals(0f, GlassTopBarHook.edgeOffset(441, 441), 0f);
    }

    @Test public void onlyRightAlignedProfilePopupMatches() {
        org.junit.Assert.assertTrue(GlassMenuHook.rightMenu(1440,810,630,1704,296,296,3));
        org.junit.Assert.assertFalse(GlassMenuHook.rightMenu(1440,0,900,526,272,296,3));
        org.junit.Assert.assertFalse(GlassMenuHook.rightMenu(1440,0,1440,2992,128,296,3));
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
