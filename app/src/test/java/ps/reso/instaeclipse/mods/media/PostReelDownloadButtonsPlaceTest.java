package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class PostReelDownloadButtonsPlaceTest {
    @Test public void onlyActionBarRowsAreTaken() {
        assertTrue(PostReelDownloadButtons.isBar("FeedItem[LITHO_MEDIA_UFI]"));
        assertTrue(PostReelDownloadButtons.isBar("compose_media_ufi"));
        assertFalse(PostReelDownloadButtons.isBar("media_header"));
        assertFalse(PostReelDownloadButtons.isBar((String) null));
    }

    @Test public void theNextControlBelowNestedSaveSkipsTinyCounters() {
        FrameLayout column = new FrameLayout(RuntimeEnvironment.getApplication());
        FrameLayout wrapper = new FrameLayout(column.getContext());
        View save = new View(column.getContext()), count = new View(column.getContext()), menu = new View(column.getContext());
        column.addView(wrapper);
        wrapper.addView(save);
        column.addView(count);
        column.addView(menu);
        wrapper.layout(0, 100, 48, 164);
        save.layout(0, 0, 48, 48);
        count.layout(0, 148, 48, 160);
        menu.layout(0, 168, 48, 216);
        assertEquals(menu, PostReelDownloadButtons.nextAction(column, save, 1f));
        menu.setVisibility(View.GONE);
        assertEquals(null, PostReelDownloadButtons.nextAction(column, save, 1f));
    }

    @Test public void theFullHeightWrapperOwnsTheReelControls() {
        FrameLayout outer = new FrameLayout(RuntimeEnvironment.getApplication());
        FrameLayout inner = new FrameLayout(outer.getContext());
        outer.addView(inner);
        outer.layout(0, 0, 132, 1107);
        inner.layout(0, 0, 132, 1107);
        assertEquals(inner, PostReelDownloadButtons.controls(outer));
        inner.layout(0, 0, 132, 132);
        assertEquals(outer, PostReelDownloadButtons.controls(outer));
    }

    @Test public void theColumnOpensAboveTheMenuAndClosesAgain() {
        FrameLayout column = new FrameLayout(RuntimeEnvironment.getApplication());
        View[] items = new View[4]; // like, save, menu, audio
        for (int i = 0; i < 4; i++) column.addView(items[i] = new View(column.getContext()));
        column.measure(View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        column.layout(0, 50, 100, 450);
        for (int i = 0; i < 4; i++) items[i].layout(0, i * 100, 100, i * 100 + 100);
        for (int twice = 0; twice < 2; twice++) PostReelDownloadButtons.openGap(column, items[2], 90);
        assertEquals(-90f, column.getTranslationY(), 0f);
        assertEquals("above the gap: moves with the column", 0f, items[1].getTranslationY(), 0f);
        assertEquals("the menu stays where it was", 90f, items[2].getTranslationY(), 0f);
        assertEquals(90f, items[3].getTranslationY(), 0f);
        assertEquals("still inside the column, to be touched", 540, column.getBottom());
        PostReelDownloadButtons.closeGap(column);
        assertEquals(0f, column.getTranslationY(), 0f);
        assertEquals(0f, items[2].getTranslationY(), 0f);
        assertEquals(450, column.getBottom());
    }
}
