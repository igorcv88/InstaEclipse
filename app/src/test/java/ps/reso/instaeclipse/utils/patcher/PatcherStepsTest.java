package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;

import ps.reso.instaeclipse.R;

/** The patcher's pages: one at a time, the main action always in the bar, the page kept across screens. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w360dp-h640dp-xxhdpi")
public class PatcherStepsTest {

    @After public void reset() {
        PatchFlow.end();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static View find(PatcherActivity a, int text) {
        ArrayList<View> out = new ArrayList<>();
        a.getWindow().getDecorView().findViewsWithText(out, a.getString(text), View.FIND_VIEWS_WITH_TEXT);
        for (View v : out) if (v.isShown()) return v;
        return out.isEmpty() ? null : out.get(0);
    }

    /** Views on hidden pages aren't found at all, so not found counts as not shown. */
    private static boolean shown(PatcherActivity a, int text) {
        View v = find(a, text);
        return v != null && v.isShown();
    }

    private static PatchFlow picked() {
        PatchFlow f = PatchFlow.get(ApplicationProvider.getApplicationContext());
        f.sourceName = "instagram-460.0.0.12.34.apks";
        f.sourceUri = Uri.parse("content://test/" + f.sourceName);
        return f;
    }

    @Test public void nothingPickedNextWaits() {
        ActivityController<PatcherActivity> c = Robolectric.buildActivity(PatcherActivity.class).setup();
        idle();
        PatcherActivity a = c.get();
        View next = find(a, R.string.patch_next);
        assertTrue(next != null && next.isShown());
        assertFalse(next.isEnabled());
        assertTrue(shown(a, R.string.patch_state_pick));
        assertFalse(shown(a, R.string.patch_what));
        c.pause().stop().destroy();
    }

    @Test public void nextOpensOptionsAndBackReturns() {
        picked();
        ActivityController<PatcherActivity> c = Robolectric.buildActivity(PatcherActivity.class).setup();
        idle();
        PatcherActivity a = c.get();
        View next = find(a, R.string.patch_next);
        assertTrue(next.isEnabled());
        assertTrue(shown(a, R.string.patch_pick_file));
        next.performClick();
        idle();
        assertTrue(shown(a, R.string.patch_what));
        assertFalse(shown(a, R.string.patch_pick_file));
        assertTrue(shown(a, R.string.patch_start));
        a.getOnBackPressedDispatcher().onBackPressed();
        idle();
        assertTrue(shown(a, R.string.patch_pick_file));
        assertFalse(a.isFinishing());
        c.pause().stop().destroy();
    }

    @Test public void pageSurvivesANewScreen() {
        picked().stage = PatchFlow.Stage.OPTIONS;
        ActivityController<PatcherActivity> c = Robolectric.buildActivity(PatcherActivity.class).setup();
        idle();
        c.recreate();
        idle();
        assertTrue(shown(c.get(), R.string.patch_what));
        c.pause().stop().destroy();
    }

    @Test public void versionFromTheFileNameIsShown() {
        picked();
        ActivityController<PatcherActivity> c = Robolectric.buildActivity(PatcherActivity.class).setup();
        idle();
        PatcherActivity a = c.get();
        assertTrue(shown(a, R.string.patch_source_label));
        ArrayList<View> out = new ArrayList<>();
        a.getWindow().getDecorView().findViewsWithText(out, "Instagram 460.0.0.12.34", View.FIND_VIEWS_WITH_TEXT);
        assertFalse(out.isEmpty());
        c.pause().stop().destroy();
    }

    @Test public void lastRowScrollsAboveTheBar() {
        ActivityController<PatcherActivity> c = Robolectric.buildActivity(PatcherActivity.class).setup();
        idle();
        PatcherActivity a = c.get();
        View next = find(a, R.string.patch_next);
        View bar = (View) next.getParent().getParent();
        ViewGroup root = (ViewGroup) bar.getParent();
        NestedScrollView scroll = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            if (root.getChildAt(i) instanceof NestedScrollView s) scroll = s;
        }
        assertTrue(scroll != null && bar.getHeight() > 0);
        assertTrue("page padding " + scroll.getPaddingBottom() + " under bar " + bar.getHeight(),
                scroll.getPaddingBottom() >= bar.getHeight());
        assertEquals(root.getHeight() - root.getPaddingBottom(), bar.getBottom());
        assertTrue(((TextView) next).getText().length() > 0);
        c.pause().stop().destroy();
    }
}
