package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import ps.reso.instaeclipse.utils.dialog.IeDialog;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/** Unit tests for Story Creator toolbar glass, unified etched search pills, Mention footer clip, and glass IeDialog. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "xxhdpi", application = Application.class)
public class GlassStoryCreatorAndSheetTest {

    @After
    public void tearDown() {
        GlassSheetHook.restoreBubbles();
        GlassSheetHook.searchRowId = 0;
        GlassSheetHook.rowSearchEditId = 0;
        GlassSheetHook.searchEditId = 0;
        GlassSheetHook.searchBarContainerId = 0;
        GlassSheetHook.searchBarRowId = 0;
        GlassSheetHook.assetSearchInputRowId = 0;
        FeatureFlags.glassSheets = false;
        FeatureFlags.glassMenus = false;
    }

    @Test
    public void storyCreatorToolbarPredicateMatchesButtonsAndRejectsAccentsAndCards() {
        float d = 3f;
        Paint darkDisc = new Paint();
        darkDisc.setStyle(Paint.Style.FILL);
        darkDisc.setColor(0x99262626);

        assertTrue("44dp circular tool button",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 22 * d, 22 * d, true, darkDisc, d));
        assertTrue("44x26dp expand/collapse chevron pill",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 26 * d, 13 * d, 13 * d, true, darkDisc, d));
        assertTrue("clipped square layer for CircleShape",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 22 * d, 22 * d, false, darkDisc, d));

        assertFalse("sharp non-pill card rejected",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 4 * d, 4 * d, true, darkDisc, d));
        assertFalse("oversized sheet/container rejected",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 200 * d, 200 * d, 100 * d, 100 * d, true, darkDisc, d));
        assertFalse("tiny icon dot rejected",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 12 * d, 12 * d, 6 * d, 6 * d, true, darkDisc, d));

        Paint accentBlue = new Paint(darkDisc);
        accentBlue.setColor(0xFF4A5DF9);
        assertFalse("saturated brand accent kept",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 22 * d, 22 * d, true, accentBlue, d));

        Paint whiteIcon = new Paint(darkDisc);
        whiteIcon.setColor(0xFFFFFFFF);
        assertFalse("white foreground icon kept",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 22 * d, 22 * d, true, whiteIcon, d));

        Paint faintRipple = new Paint(darkDisc);
        faintRipple.setColor(0x20000000);
        assertFalse("faint ripple ignored",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 22 * d, 22 * d, true, faintRipple, d));

        Paint stroke = new Paint(darkDisc);
        stroke.setStyle(Paint.Style.STROKE);
        assertFalse("stroke paint ignored",
                GlassStoryCreatorHook.isToolbarButtonFill(0, 0, 44 * d, 44 * d, 22 * d, 22 * d, true, stroke, d));
    }

    @Test
    public void glassSearchBarsStyleBothMentionAndAssetPickerAndRestoreCleanly() {
        Context ctx = RuntimeEnvironment.getApplication();
        GlassSheetHook.searchBarContainerId = 1001;
        GlassSheetHook.searchBarRowId = 1002;
        GlassSheetHook.assetSearchInputRowId = 1003;
        GlassSheetHook.rowSearchEditId = 1004;
        GlassSheetHook.searchRowId = 1005;
        GlassSheetHook.searchEditId = 1006;

        // 1. Stickers / Music asset_picker search hierarchy
        FrameLayout sheet = new FrameLayout(ctx);
        sheet.layout(0, 0, 1440, 2560);

        LinearLayout container = new LinearLayout(ctx);
        container.setId(GlassSheetHook.searchBarContainerId);
        Drawable origWrapper = new ColorDrawable(0xFF1C1E21);
        container.setBackground(origWrapper);
        container.layout(0, 0, 1440, 168);

        EditText assetSearch = new EditText(ctx);
        assetSearch.setId(GlassSheetHook.rowSearchEditId);
        Drawable origAssetBg = new ColorDrawable(0xFF262626);
        assetSearch.setBackground(origAssetBg);
        assetSearch.layout(48, 36, 1392, 132);
        container.addView(assetSearch);
        sheet.addView(container);

        // 2. Mention picker search hierarchy
        FrameLayout mentionRow = new FrameLayout(ctx);
        mentionRow.setId(GlassSheetHook.searchRowId);
        Drawable origMentionRowBg = new ColorDrawable(0xFF2B2F36);
        mentionRow.setBackground(origMentionRowBg);
        mentionRow.layout(48, 6, 1392, 114);

        EditText innerEdit = new EditText(ctx);
        innerEdit.setId(GlassSheetHook.searchEditId);
        Drawable origInnerBg = new ColorDrawable(0xFF2B2F36);
        innerEdit.setBackground(origInnerBg);
        innerEdit.layout(144, 0, 1344, 108);
        mentionRow.addView(innerEdit);
        sheet.addView(mentionRow);

        GlassSheetHook.styleSearchBars(sheet, 0xFF1C1E21, 1440, 0, false);

        assertNull("opaque search wrapper stripped", container.getBackground());
        assertTrue("Stickers/Music search gets unified glass pill",
                assetSearch.getBackground() instanceof GradientDrawable);
        assertTrue("Mention search_row gets unified glass pill",
                mentionRow.getBackground() instanceof GradientDrawable);
        assertNull("inner search_edit_text cleared to avoid double grey box", innerEdit.getBackground());

        GlassSheetHook.restoreBubbles();
        assertSame("asset search original restored", origAssetBg, assetSearch.getBackground());
        assertSame("mention row original restored", origMentionRowBg, mentionRow.getBackground());
    }

    @Test
    public void musicSelectedTrackRowAndComposeVibesCardsBecomeTranslucentGlass() {
        Context ctx = RuntimeEnvironment.getApplication();
        GlassSheetHook.trackContainerId = 2001;

        FrameLayout picker = new FrameLayout(ctx);
        picker.layout(0, 0, 1440, 2560);

        LinearLayout trackRow = new LinearLayout(ctx);
        trackRow.setId(GlassSheetHook.trackContainerId);
        ColorDrawable selectedBg = new ColorDrawable(0xFF262B31);
        trackRow.setBackground(selectedBg);
        trackRow.layout(0, 0, 1440, 182);
        picker.addView(trackRow);

        GlassSheetHook.styleAssetPickerRows(picker, 0xFF1C1F24, 1440, 0);
        assertEquals("selected music row softened to translucent glass", 0x26FFFFFF, selectedBg.getColor());

        GlassSheetHook.restoreBubbles();
        assertEquals("selected music row original color restored", 0xFF262B31, selectedBg.getColor());
        GlassSheetHook.trackContainerId = 0;

        float d = 3f;
        Paint darkCard = new Paint();
        darkCard.setStyle(Paint.Style.FILL);
        darkCard.setColor(0xFF1F2429);
        assertTrue("Music Vibes card matched",
                GlassStoryCreatorHook.isAssetPickerCardFill(0, 0, 210 * d, 84 * d, 16 * d, 16 * d, darkCard, d, 480 * d));
        assertTrue("Music unselected tab chip matched",
                GlassStoryCreatorHook.isAssetPickerCardFill(0, 0, 90 * d, 34 * d, 17 * d, 17 * d, darkCard, d, 480 * d));
        assertFalse("Full-width sheet layer rejected",
                GlassStoryCreatorHook.isAssetPickerCardFill(0, 0, 470 * d, 100 * d, 24 * d, 24 * d, darkCard, d, 480 * d));

        Paint whiteSelectedChip = new Paint(darkCard);
        whiteSelectedChip.setColor(0xFFFFFFFF);
        assertFalse("Selected white 'For you' chip preserved",
                GlassStoryCreatorHook.isAssetPickerCardFill(0, 0, 90 * d, 34 * d, 17 * d, 17 * d, whiteSelectedChip, d, 480 * d));
    }

    @Test
    public void collapsedMentionFooterClipsScrollingListUsingVisualTranslationY() {
        Context ctx = RuntimeEnvironment.getApplication();
        FrameLayout container = new FrameLayout(ctx);
        container.layout(0, 0, 1440, 2670);

        ListView list = new ListView(ctx);
        list.layout(0, 0, 1440, 2670);
        container.addView(list);

        View topHeader = new View(ctx);
        topHeader.layout(0, 0, 1440, 120);
        container.addView(topHeader);

        View toggleFooter = new View(ctx);
        toggleFooter.layout(0, 2321, 1440, 2466);
        container.addView(toggleFooter);

        View actionFooter = new View(ctx);
        actionFooter.layout(0, 2466, 1440, 2670);
        container.addView(actionFooter);

        // Expanded sheet (translationY = 0): clipped right at toggleFooter.top (2321), ignoring topHeader.
        assertEquals(2321, GlassSheetHook.overlappingFooterTop(container, 0, list, 1440));
        GlassSheetHook.clipListsAboveFooters(container, 1440, 0);
        assertEquals(new Rect(0, 0, 1440, 2321), list.getClipBounds());

        // Collapsed sheet: IG translates sticky footer upward by -1160px over the RecyclerView.
        toggleFooter.setTranslationY(-1160f);
        actionFooter.setTranslationY(-1160f);
        assertEquals(1161, GlassSheetHook.overlappingFooterTop(container, 0, list, 1440));
        GlassSheetHook.clipListsAboveFooters(container, 1440, 0);
        assertEquals(new Rect(0, 0, 1440, 1161), list.getClipBounds());

        // Keyboard open / searching: list shrinks above footer, translationY resets -> clip cleared.
        toggleFooter.setTranslationY(0f);
        actionFooter.setTranslationY(0f);
        list.layout(0, 0, 1440, 1200);
        toggleFooter.layout(0, 1200, 1440, 1345);
        actionFooter.layout(0, 1345, 1440, 1549);
        assertEquals(-1, GlassSheetHook.overlappingFooterTop(container, 0, list, 1440));
        GlassSheetHook.clipListsAboveFooters(container, 1440, 0);
        assertNull("clip cleared when list no longer overlaps footer", list.getClipBounds());
    }

    @Test
    public void ieDialogUsesGlassPaletteInsideInstagramWhenGlassEnabled() {
        Context igCtx = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override
            public String getPackageName() {
                return "com.instagram.android";
            }
        };

        FeatureFlags.glassSheets = false;
        FeatureFlags.glassMenus = false;
        IeDialog plain = new IeDialog(igCtx);
        assertFalse("glass off when flags disabled", plain.glass);

        FeatureFlags.glassSheets = true;
        IeDialog glassDialog = new IeDialog(igCtx);
        assertTrue("glass on inside IG when glassSheets enabled", glassDialog.glass);
        assertTrue("etched translucent field alpha", Color.alpha(glassDialog.field) < 0x40);
        assertNotNull(glassDialog.dialog());
    }
}
