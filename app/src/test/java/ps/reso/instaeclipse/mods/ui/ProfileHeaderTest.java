package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.AppBarLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The header, tabs and grid of a profile, with the real app bar and list. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class ProfileHeaderTest {
    private static final int W = 1080, H = 2000, BIO = 300, BADGE = 90;
    private FrameLayout root, pager, header;
    private CoordinatorLayout page;
    private AppBarLayout appBar;
    private RecyclerView grid;
    private View bio;

    @Before public void profile() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        a.setTheme(com.google.android.material.R.style.Theme_MaterialComponents);
        root = new FrameLayout(a);
        page = new CoordinatorLayout(a);
        appBar = new AppBarLayout(a);
        header = new FrameLayout(a);
        bio = new View(a) {
            @Override protected void onMeasure(int w, int h) {
                setMeasuredDimension(MeasureSpec.getSize(w), BIO + getPaddingBottom());
            }
        };
        header.addView(bio, new FrameLayout.LayoutParams(-1, -2));
        header.setPadding(0, 0, 0, 400); // highlights
        appBar.addView(header, new AppBarLayout.LayoutParams(-1, -2));
        View tabs = new View(a);
        AppBarLayout.LayoutParams still = new AppBarLayout.LayoutParams(-1, 130);
        still.setScrollFlags(0);
        appBar.addView(tabs, still);
        page.addView(appBar, new CoordinatorLayout.LayoutParams(-1, -2));
        pager = new FrameLayout(a);
        grid = new RecyclerView(a);
        grid.setLayoutManager(new GridLayoutManager(a, 3));
        grid.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup p, int type) {
                View v = new View(p.getContext());
                v.setLayoutParams(new RecyclerView.LayoutParams(-1, 480));
                return new RecyclerView.ViewHolder(v) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int at) {}
            @Override public int getItemCount() { return 90; }
        });
        pager.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        CoordinatorLayout.LayoutParams below = new CoordinatorLayout.LayoutParams(-1, -1);
        below.setBehavior(new AppBarLayout.ScrollingViewBehavior());
        page.addView(pager, below);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        a.setContentView(root);
        lay();
    }

    private void lay() {
        root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, W, H);
    }

    private void collapse(int by) {
        page.onStartNestedScroll(pager, pager, View.SCROLL_AXIS_VERTICAL);
        page.onNestedPreScroll(pager, 0, by, new int[2]);
        page.onStopNestedScroll(pager);
    }

    private void grow(boolean hold) {
        if (hold) GlassPinnedBar.holdTabs(bio);
        bio.setPadding(0, 0, 0, BADGE);
        lay();
        root.getViewTreeObserver().dispatchOnGlobalLayout();
    }

    @Test public void aLineAddedAboveDoesNotPushTheTabsDown() {
        collapse(600);
        int tabs = appBar.getBottom(), top = pager.getTop();
        assertEquals(-600, appBar.getTop());
        grow(false);
        assertTrue("what the video shows", appBar.getBottom() > tabs);
        bio.setPadding(0, 0, 0, 0);
        lay();
        collapse(appBar.getBottom() - tabs);
        assertEquals(tabs, appBar.getBottom());
        grow(true);
        assertEquals(tabs, appBar.getBottom());
        assertEquals("the grid follows", top, pager.getTop());
        assertEquals("the page's own scrolling still works", View.SCROLL_AXIS_NONE, page.getNestedScrollAxes());
    }

    @Test public void theTabsStayWhereTheyStop() {
        collapse(5000);
        int tabs = appBar.getBottom();
        assertEquals(130, tabs);
        grow(true);
        assertEquals(tabs, appBar.getBottom());
    }

    @Test public void aLineInViewOpensNormally() {
        grow(true);
        assertEquals("nothing was scrolled", 0, appBar.getTop());
        bio.setPadding(0, 0, 0, 0);
        lay();
        collapse(100);
        int tabs = appBar.getBottom();
        grow(true);
        assertTrue("the bio is still in view", appBar.getBottom() > tabs);
    }

    private int rowY(View row) { return grid.getTop() + row.getTop(); }

    @Test public void theGridReachesUnderTheTitleWithoutMovingItsRows() {
        for (int scroll : new int[]{0, 70, 1300}) {
            grid.scrollBy(0, scroll - grid.computeVerticalScrollOffset());
            View row = grid.getChildAt(1);
            int y = rowY(row);
            GlassTopBarHook.GridViewport v = new GlassTopBarHook.GridViewport();
            v.update(grid, 350);
            assertEquals("scrolled " + scroll, -350, grid.getTop());
            assertEquals("scrolled " + scroll, y, rowY(row));
            grid.requestLayout();
            lay();                                  // the pager puts the grid back at its own top
            v.update(grid, 350);
            assertEquals("laid out again, scrolled " + scroll, y, rowY(row));
            v.clear();
            lay();
            assertEquals("put back, scrolled " + scroll, 0, grid.getTop());
            assertEquals("put back, scrolled " + scroll, y, rowY(row));
        }
    }

    @Test public void theGridStaysRaisedWhenItsPaddingIsSetAgain() {
        for (int scroll : new int[]{0, 70, 1300}) {
            grid.scrollBy(0, scroll - grid.computeVerticalScrollOffset());
            View row = grid.getChildAt(1);
            int y = rowY(row);
            GlassTopBarHook.GridViewport v = new GlassTopBarHook.GridViewport();
            v.update(grid, 350);
            grid.setPadding(0, 0, 0, 48);
            lay();
            v.update(grid, 350);
            assertEquals("scrolled " + scroll, -350, grid.getTop());
            assertEquals("scrolled " + scroll, y, rowY(row));
            v.clear();
            lay();
            assertEquals("put back, scrolled " + scroll, y, rowY(row));
        }
    }

    /** The jump in the recording: every row lower by exactly the extra space. */
    @Test public void rowsStayWhenTheReachChangesRightAfterALayout() {
        grid.scrollBy(0, 1300);
        View row = grid.getChildAt(1);
        int y = rowY(row);
        GlassTopBarHook.GridViewport v = new GlassTopBarHook.GridViewport();
        v.update(grid, 350);
        grid.requestLayout();
        lay();
        assertEquals("the page put it back", 0, grid.getTop());
        v.update(grid, 332);
        assertEquals(-332, grid.getTop());
        assertEquals(y, rowY(row));
        grid.requestLayout();
        lay();
        v.clear();
        lay();
        assertEquals(y, rowY(row));
    }

    @Test public void theGridIsRaisedInAnyParentWithoutScrollEvents() {
        pager.setClipChildren(false);
        pager.setPadding(0, 20, 0, 60);
        lay();
        grid.scrollBy(0, 1300);
        View row = grid.getChildAt(1);
        int y = rowY(row);
        int[] scrolls = {0};
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView r, int dx, int dy) { if (dy != 0) scrolls[0]++; }
        });
        GlassTopBarHook.GridViewport v = new GlassTopBarHook.GridViewport();
        v.update(grid, 350);
        assertEquals(20 - 350, grid.getTop());
        assertEquals(y, rowY(row));
        assertTrue("rows fill the part behind the title", grid.getChildAt(0).getTop() <= 0);
        assertTrue("nothing sharp over the tabs", pager.getClipChildren());
        v.clear();
        lay();
        assertEquals(y, rowY(row));
        assertFalse("as Instagram had it", pager.getClipChildren());
        assertEquals(0, scrolls[0]);
    }

    @Test public void roomKeptForTheClockDoesNotClipTheGlass() {
        root.setPadding(0, 96, 0, 0);
        java.util.Set<ViewGroup> opened = new java.util.HashSet<>();
        GlassTopBarHook.open(opened, appBar, root);
        assertFalse(root.getClipToPadding());
        assertFalse(root.getClipChildren());
        GlassTopBarHook.close(opened);
        assertTrue(root.getClipToPadding());
        assertTrue(root.getClipChildren());
    }

    @Test public void theClockStripOfAWindowOfItsOwnIsPutBack() {
        android.view.Window w = ((Activity) root.getContext()).getWindow();
        w.setStatusBarColor(Color.RED);
        Object one = new Object(), two = new Object();
        EdgeToEdgeHook.glassClock(w, one, true);
        EdgeToEdgeHook.glassClock(w, two, true);
        assertEquals(Color.TRANSPARENT, w.getStatusBarColor());
        EdgeToEdgeHook.glassClock(w, one, false);
        assertEquals("one profile over another", Color.TRANSPARENT, w.getStatusBarColor());
        EdgeToEdgeHook.glassClock(w, two, false);
        assertEquals(Color.RED, w.getStatusBarColor());
        assertFalse(EdgeToEdgeHook.owns(w));
    }

    @Test public void onlyAnOpaqueSharedBarCoversTheTitle() {
        int id = View.generateViewId();
        View title = new View(root.getContext());
        page.addView(title, new CoordinatorLayout.LayoutParams(-1, 127));
        FrameLayout shared = new FrameLayout(root.getContext());
        shared.setId(id);
        root.addView(shared, new FrameLayout.LayoutParams(-1, 127));
        lay();
        assertFalse("empty container", GlassTopBarHook.covered(title, id));
        shared.setBackgroundColor(Color.BLACK);
        assertTrue(GlassTopBarHook.covered(title, id));
        shared.setVisibility(View.GONE);
        assertFalse(GlassTopBarHook.covered(title, id));
        shared.setVisibility(View.VISIBLE);
        root.removeView(shared);
        root.addView(shared, 0);
        assertFalse("under the page", GlassTopBarHook.covered(title, id));
    }

    @Test public void yourOwnTabsStopUnderTheTitleToo() {
        // Screenshot: clock 96, title 127 high, tabs 130 high and scrolled away with the header.
        assertEquals(257, GlassPinnedBar.keep(96 - 130, 96 + 127, 127, 130, 900));
        assertEquals(0, GlassPinnedBar.keep(96 - 400, 96 + 127, 127, 130, 900));
    }
}
