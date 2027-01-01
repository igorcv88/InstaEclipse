package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** A top bar that stays, what its glass covers, and the buttons on it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class GlassPinnedBarTest {
    private FrameLayout frame, outer, bar;
    private View icon;

    @Before public void views() {
        Context c = RuntimeEnvironment.getApplication();
        frame = new FrameLayout(c);
        outer = new FrameLayout(c);
        bar = new FrameLayout(c);
        icon = new View(c);
        frame.addView(outer);
        outer.addView(bar);
        bar.addView(icon);
    }

    @Test public void longPressFindsBothCardsWithoutResourceIds() {
        FrameLayout root = new FrameLayout(frame.getContext());
        FrameLayout menu = new FrameLayout(frame.getContext());
        View preview = new android.widget.ImageView(frame.getContext());
        root.addView(preview);
        root.addView(menu);
        for (int i = 0; i < 3; i++) menu.addView(new View(frame.getContext()));
        root.layout(0, 0, 709, 1536);
        preview.layout(9, 762, 700, 862);
        menu.layout(18, 879, 226, 1139);
        for (int i = 0; i < 3; i++) menu.getChildAt(i).layout(0, i * 84, 208, i * 84 + 84);
        java.util.List<View> menus = new java.util.ArrayList<>(), rows = new java.util.ArrayList<>();
        GlassMenuHook.collectCards(root, 709, 2f, menus, rows, 0);
        assertEquals(java.util.List.of(menu), menus);
        assertEquals(java.util.List.of(preview), rows);
        menus.clear();
        rows.clear();
        menu.setVisibility(View.GONE);
        GlassMenuHook.collectCards(root, 709, 2f, menus, rows, 0);
        assertTrue(menus.isEmpty());
    }

    @Test public void onlyCenteredReelInsetsAreFilled() {
        assertEquals(2992f / 2560f, GlassSheetHook.previewFill(216, 2560, 2992), .0001f);
        assertEquals(1f, GlassSheetHook.previewFill(0, 2560, 2992), 0f);
        assertEquals(1f, GlassSheetHook.previewFill(900, 1192, 2992), 0f);
    }

    @Test public void reelCommentsLeaveTheFullSizeLayerBehindTheSheet() {
        outer.layout(0, 0, 1440, 3120);
        outer.setScaleX(.66f);
        outer.setScaleY(.66f);
        outer.setTranslationY(-480f);
        assertTrue(GlassSheetHook.expandPreview(outer, 1440, 3120));
        assertEquals(1f, outer.getScaleX(), 0f);
        assertEquals(1f, outer.getScaleY(), 0f);
        assertEquals(0f, outer.getTranslationY(), 0f);
        assertFalse(GlassSheetHook.expandPreview(outer, 1440, 3120));
    }

    @Test public void onlyPageSizedLayersLoseTheirOutline() {
        outer.layout(0, 0, 1440, 2560);
        assertFalse("does not clip", GlassSheetHook.clipsPreview(outer, 1440, 2992));
        outer.setClipToOutline(true);
        assertTrue("a 9:16 page in a tall pager", GlassSheetHook.clipsPreview(outer, 1440, 2992));
        outer.layout(0, 0, 120, 120);
        assertFalse("an avatar stays round", GlassSheetHook.clipsPreview(outer, 1440, 2992));
    }

    @Test public void commentFallbackPreservesChildClicksAndReleasesOnClose() {
        GlassSheetHook.CommentOverlay overlay = new GlassSheetHook.CommentOverlay(bar, true);
        bar.layout(0, 0, 400, 600);
        icon.layout(0, 0, 80, 80);
        icon.setClickable(true);
        overlay.guardTouch(true);
        assertTrue(bar.isClickable());
        android.view.MotionEvent event = android.view.MotionEvent.obtain(10, 10,
                android.view.MotionEvent.ACTION_DOWN, 25f, 25f, 0);
        try {
            assertTrue(bar.dispatchTouchEvent(event));
            assertTrue(icon.isPressed());
            event.setAction(android.view.MotionEvent.ACTION_CANCEL);
            bar.dispatchTouchEvent(event);
            event.setLocation(300f, 500f);
            event.setAction(android.view.MotionEvent.ACTION_DOWN);
            assertTrue(bar.dispatchTouchEvent(event));
            event.setAction(android.view.MotionEvent.ACTION_CANCEL);
            bar.dispatchTouchEvent(event);
        } finally {
            event.recycle();
            overlay.guardTouch(false);
        }
        assertFalse(bar.isClickable());
        bar.setOnClickListener(view -> {});
        overlay.guardTouch(true);
        overlay.guardTouch(false);
        assertTrue(bar.isClickable());
    }

    @Test public void squareReelExpandsWithoutChangingItsAspectRatio() {
        outer.layout(0, 0, 1440, 1440);
        outer.setScaleX(.60f);
        outer.setScaleY(.60f);
        outer.setTranslationY(-480f);
        assertTrue(GlassSheetHook.expandPreview(outer, 1440, 3120));
        assertEquals(1f, outer.getScaleX(), 0f);
        assertEquals(1f, outer.getScaleY(), 0f);
        assertEquals(0f, outer.getTranslationY(), 0f);
    }

    @Test public void previewExcludesSmallAndNonUniformLayers() {
        outer.layout(0, 0, 600, 700);
        outer.setScaleX(.6f);
        outer.setScaleY(.6f);
        assertFalse(GlassSheetHook.expandPreview(outer, 1440, 3120));
        outer.layout(0, 0, 1440, 3120);
        outer.setScaleY(1f);
        assertFalse(GlassSheetHook.expandPreview(outer, 1440, 3120));
        assertEquals(.6f, outer.getScaleX(), 0f);
    }

    @Test public void aBarScrolledAwayComesBackWithItsIcons() {
        GlassPinnedBar p = new GlassPinnedBar();
        icon.setAlpha(0.8f);
        assertFalse(p.hold(bar, frame, true));
        bar.setTranslationY(-130);
        bar.setAlpha(0);
        icon.setAlpha(0);
        icon.setVisibility(View.INVISIBLE);
        assertTrue(p.hold(bar, frame, true));
        assertEquals(0, bar.getTranslationY(), 0);
        assertEquals(1, bar.getAlpha(), 0);
        assertEquals("as it was, not simply solid", 0.8f, icon.getAlpha(), 0.001f);
        assertEquals(View.VISIBLE, icon.getVisibility());
        assertFalse(p.hold(bar, frame, true));
    }

    @Test public void whatInstagramHidesInAStillBarStaysHidden() {
        GlassPinnedBar p = new GlassPinnedBar();
        icon.setVisibility(View.INVISIBLE);
        p.hold(bar, frame, true);
        outer.setTranslationY(-50);
        assertTrue(p.hold(bar, frame, true));
        assertEquals(0, outer.getTranslationY(), 0);
        assertEquals(View.INVISIBLE, icon.getVisibility());
    }

    /** A profile fades the small name in its bar while the page scrolls. */
    @Test public void aProfilesTitleFadesAsInstagramWants() {
        GlassPinnedBar p = new GlassPinnedBar();
        p.hold(bar, frame, false);
        bar.setTranslationY(-50);
        icon.setAlpha(0.2f);
        assertTrue(p.hold(bar, frame, false));
        assertEquals(0, bar.getTranslationY(), 0);
        assertEquals(0.2f, icon.getAlpha(), 0.001f);
    }

    @Test public void profileViewportSurvivesPostReturnWithoutStackingInsets() {
        frame.layout(0, 0, 709, 1200);
        outer.layout(0, 0, 709, 1200);
        outer.setPadding(0, 8, 0, 0);
        bar.layout(0, 8, 709, 308);
        GlassTopBarHook.GridViewport viewport = new GlassTopBarHook.GridViewport();
        viewport.update(outer, 220);
        assertEquals(228, outer.getPaddingTop());
        assertEquals(-220, outer.getTop());
        for (int i = 0; i < 2; i++) {
            outer.setClipToPadding(true);
            viewport.onReturn();
            viewport.update(outer, 220);
            assertEquals(228, outer.getPaddingTop());
            assertFalse(outer.getClipToPadding());
            assertEquals(-220, outer.getTop());
            assertEquals(1200, outer.getBottom());
        }
        outer.setPadding(0, 8, 0, 0);
        viewport.onReturn();
        assertEquals(0, outer.getTop());
        viewport.update(outer, 220);
        assertEquals(228, outer.getPaddingTop());
        assertEquals(-220, outer.getTop());
        viewport.clear();
        assertEquals(8, outer.getPaddingTop());
        assertEquals(0, outer.getTop());
        assertTrue(outer.getClipToPadding());
    }

    @Test public void insetGridExtendsBehindTheClockAcrossRebinds() {
        frame.layout(0, 0, 1440, 2800);
        outer.layout(0, 16, 1440, 2700);
        bar.layout(0, 0, 1440, 640);
        GlassTopBarHook.GridViewport viewport = new GlassTopBarHook.GridViewport();
        for (int i = 0; i < 2; i++) {
            outer.setPadding(0, 8, 0, 0);
            outer.setClipToPadding(true);
            viewport.update(outer, 441);
            assertEquals(-425, outer.getTop());
            assertEquals(2700, outer.getBottom());
            assertEquals(449, outer.getPaddingTop());
            assertFalse(outer.getClipToPadding());
        }
        viewport.clear();
        assertEquals(16, outer.getTop());
        assertEquals(8, outer.getPaddingTop());
        org.junit.Assert.assertNull(outer.getClipBounds());
    }

    @Test public void returningScrolledGridKeepsItsWindowAnchor() {
        FrameLayout grid = new FrameLayout(frame.getContext()) {
            @Override public boolean canScrollVertically(int direction) { return direction < 0; }
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                // Like a restored list, retain the existing child anchor.
            }
        };
        frame.addView(grid);
        View row = new View(frame.getContext());
        grid.addView(row);
        frame.layout(0, 0, 709, 1200);
        grid.layout(0, 0, 709, 1200);
        row.layout(0, -75, 709, 225);
        GlassTopBarHook.GridViewport viewport = new GlassTopBarHook.GridViewport();
        frame.setClipChildren(false);
        for (int i = 0; i < 2; i++) {
            viewport.onReturn();
            viewport.update(grid, 220);
            assertEquals(-220, grid.getTop());
            assertEquals(-75, grid.getTop() + row.getTop());
            assertEquals(220, grid.getPaddingTop());
            assertEquals(220, grid.getClipBounds().top);
        }
        viewport.clear();
        assertEquals(0, grid.getTop());
        assertEquals(-75, row.getTop());
        org.junit.Assert.assertNull(grid.getClipBounds());
        assertFalse(frame.getClipChildren());
    }

    @Test public void fullBleedTabsIncludeTheStatusStripOnce() {
        assertEquals(152, GlassPinnedBar.keep(-9, 143, 81, 900, 62));
        assertEquals(143, GlassPinnedBar.keep(0, 143, 81, 900, 62));
        assertEquals(0, GlassPinnedBar.keep(143, 143, 81, 900, 62));
        assertEquals(0, GlassPinnedBar.keep(-400, 143, 81, 900, 62));
    }

    @Test public void tabsStopUnderTheBar() {
        assertEquals("they would end where the bar began", 130, GlassPinnedBar.keep(96, 226, 130, 900));
        assertEquals(0, GlassPinnedBar.keep(226, 226, 130, 900));
        assertEquals("not laid out as thought", 0, GlassPinnedBar.keep(-400, 226, 130, 900));
        assertEquals(60, GlassPinnedBar.keep(96, 226, 130, 60));
    }

    @Test public void theGlassReachesTheTopOnlyWhereThePageDoes() {
        assertEquals(96, GlassTopBarHook.over(96, 0, 3));
        assertEquals("the page starts below the clock", 0, GlassTopBarHook.over(96, 96, 3));
        assertEquals(0, GlassTopBarHook.over(600, 0, 3));
        assertEquals("nothing over a page at its start", 0, GlassTopBarHook.under(0, 14, 3));
        assertEquals(42, GlassTopBarHook.under(500, 14, 3));
    }

    @Test public void clippingIsPutBack() {
        java.util.Set<ViewGroup> opened = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        outer.setClipChildren(false);
        GlassTopBarHook.open(opened, bar, frame);
        assertFalse(frame.getClipChildren());
        GlassTopBarHook.close(opened);
        assertTrue(frame.getClipChildren());
        assertFalse("was open before", outer.getClipChildren());
    }

    @Test public void dropsNeverTouch() {
        assertEquals(60, GlassDrops.radius(new float[]{80, 900}, 1080, 200, 3), 0.01f);
        assertEquals(45.5f, GlassDrops.radius(new float[]{800, 900}, 1080, 200, 3), 0.01f);
        assertEquals("too close for glass each", 0, GlassDrops.radius(new float[]{850, 900}, 1080, 200, 3), 0);
    }
}
