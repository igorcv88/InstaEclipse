package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SheetViewportTest {
    @Test public void selfProfileAcrossTwoPostReturns() {
        assertEquals(140, GlassTopBarHook.tabShift(0, 140, 80));
        assertEquals(0, GlassTopBarHook.tabShift(140, 140, 80));
        assertEquals(true, GlassTopBarHook.dockedGap(0, 80));
        assertEquals(true, GlassTopBarHook.dockedGap(68, 80));
        assertEquals(false, GlassTopBarHook.dockedGap(450, 80));
        assertEquals(0, GlassTopBarHook.tabShift(-400, 140, 80));
    }

    @Test public void commentContextMenuDimensions() {
        assertEquals(true, GlassMenuHook.menuSize(208, 260, 709, 2f));
        assertEquals(false, GlassMenuHook.menuSize(691, 100, 709, 2f));
        assertEquals(false, GlassMenuHook.menuSize(208, 80, 709, 2f));
        assertEquals(true, GlassMenuHook.adjacent(762, 862, 879, 1139, 2f));
    }

    @Test public void onlyLiftNeutralSelectionBackgrounds() {
        int grey = 0xff262626, icon = 0xffff4250, text = 0xffeeeeee;
        assertEquals(grey, GlassMenuHook.neutralFill(new int[]{text, grey, icon, grey, grey}));
        assertEquals(0, GlassMenuHook.neutralFill(new int[]{icon, icon, grey}));
        assertEquals(0, GlassMenuHook.neutralFill(new int[]{text, grey, icon, grey}));
        assertEquals(0, GlassMenuHook.neutralFill(new int[]{0, 0, grey}));
    }

    @Test public void commentPopupCanBeAboveOrBelowSelection() {
        assertEquals(true, GlassMenuHook.adjacent(856, 956, 974, 1234, 2f));
        assertEquals(true, GlassMenuHook.adjacent(856, 956, 570, 838, 2f));
        assertEquals(false, GlassMenuHook.adjacent(0, 1536, 974, 1234, 2f));
        assertEquals(false, GlassMenuHook.adjacent(200, 400, 974, 1234, 2f));
    }

    @Test public void storyEndsMatchSingleHeart() {
        assertEquals(26f, GlassStoryBarHook.capsuleHalf(0f, 52f, 0f), 0f);
        assertEquals(46f, GlassStoryBarHook.capsuleHalf(40f, 52f, 40f), 0f);
        assertEquals(66f, GlassStoryBarHook.capsuleHalf(80f, 52f, 40f), 0f);
    }

    @Test public void restoreOnlyAnInsetThatInstagramRemoved() {
        assertEquals(true, GlassTopBarHook.lostInset(8, 8, 441));
        assertEquals(false, GlassTopBarHook.lostInset(449, 8, 441));
        assertEquals(false, GlassTopBarHook.lostInset(20, 8, 441));
        assertEquals(false, GlassTopBarHook.lostInset(8, 8, 0));
    }

    @Test public void reelOffsetsExcludeSmallControlsAndAdjacentPages() {
        assertEquals(true, GlassSheetHook.previewOffset(-480, 1440, 1440, 2992, true));
        assertEquals(false, GlassSheetHook.previewOffset(-480, 300, 1440, 2992, true));
        assertEquals(false, GlassSheetHook.previewOffset(-2600, 2992, 1440, 2992, true));
        assertEquals(false, GlassSheetHook.previewOffset(300, 1440, 1440, 2992, true));
    }

    @Test public void profileGapIsFilledOnlyDuringDocking() {
        assertEquals(25, GlassTopBarHook.bridge(321 - 296, 168));
        assertEquals(39, GlassTopBarHook.bridge(335 - 296, 168));
        assertEquals(84, GlassTopBarHook.bridge(84, 168));
        assertEquals(63, GlassTopBarHook.bridge(126, 168));
        assertEquals(0, GlassTopBarHook.bridge(168, 168));
        assertEquals(0, GlassTopBarHook.bridge(-1, 168));
    }

    @Test public void profileRejectsNeighbouringPagerLists() {
        org.junit.Assert.assertFalse(GlassTopBarHook.onProfilePage(-1440, 1440, 1440));
        org.junit.Assert.assertFalse(GlassTopBarHook.onProfilePage(1440, 1440, 1440));
        org.junit.Assert.assertTrue(GlassTopBarHook.onProfilePage(0, 1440, 1440));
        org.junit.Assert.assertFalse(GlassTopBarHook.onProfilePage(0, 476, 1440));
    }

    @Test public void profileIncludesClockOnlyForSmallInsets() {
        assertEquals(128, GlassTopBarHook.clockReach(128, 3f));
        assertEquals(0, GlassTopBarHook.clockReach(441, 3f));
        assertEquals(-441, GlassTopBarHook.viewportY(0, 128 + 168 + 145));
    }

    @Test public void reelEdgeIsBoundedToTheUpperQuarter() {
        assertEquals(648, GlassSheetHook.previewEdge(216, 2992));
        assertEquals(748, GlassSheetHook.previewEdge(500, 2992));
        assertEquals(0, GlassSheetHook.previewEdge(0, 2992));
        assertEquals(0, GlassSheetHook.previewEdge(900, 2992));
    }

    @Test public void extendedViewportPreservesRealCellPositionsInBothDirections() {
        int reach = 441;
        int origin = GlassTopBarHook.viewportY(440, reach);
        for (int scroll : new int[]{0, 70, 640, 641, 700, 641, 640, 70, 0}) {
            assertEquals(440 - scroll, origin + reach - scroll);
            assertEquals(1081 - scroll, origin + reach + 641 - scroll);
        }
        assertEquals(3120, origin + 2680 + reach);
    }

    @Test public void textureTranslationExcludesLetterboxedOrRotatedContent() {
        org.junit.Assert.assertTrue(GlassSheetHook.textureGap(216f,1f,2560));
        org.junit.Assert.assertFalse(GlassSheetHook.textureGap(0f,1f,2560));
        org.junit.Assert.assertFalse(GlassSheetHook.textureGap(216f,.75f,2560));
        org.junit.Assert.assertFalse(GlassSheetHook.textureGap(2560f,-1f,2560));
    }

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
        int margin = 96;
        assertEquals(313f, GlassTopBarHook.sampleY(128 - margin, 441, 0) - margin, 0f);
        assertEquals(145f, GlassTopBarHook.sampleY(296 - margin, 441, 0) - margin, 0f);
        // An avatar 64 px below the inbox title stays below it.
        assertEquals(232f, GlassTopBarHook.sampleY(128 - margin, 296, 0) + 64 - margin, 0f);
        // An attached row scrolled up by 207 px overlaps the tabs by 62 px.
        assertEquals(-62f, GlassTopBarHook.sampleY(296 - margin, 441 - 207, 0) - margin, 0f);
        assertEquals(0f, GlassTopBarHook.sampleY(441, 441, 0), 0f);
    }

    @Test public void analysisIsCompactAndLeftAnchored() {
        org.junit.Assert.assertTrue(GlassMenuHook.analysisMenu(1440,0,900,526,272,296,3));
        org.junit.Assert.assertFalse(GlassMenuHook.analysisMenu(1440,0,900,1704,272,296,3));
        org.junit.Assert.assertFalse(GlassMenuHook.analysisMenu(1440,0,900,526,600,296,3));
        org.junit.Assert.assertFalse(GlassMenuHook.analysisMenu(1440,810,630,1704,296,296,3));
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
