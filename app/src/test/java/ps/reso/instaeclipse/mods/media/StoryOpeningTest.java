package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.Map;

import ps.reso.instaeclipse.utils.ui.ResIds;

/** The page as 460 opens it: next to the viewer, painted grey again in every frame. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class StoryOpeningTest {
    private static final int GREY = 0xFF0C1014;
    private static final String[] NAMES = {"reel_viewer_animator", "animated_profile_picture", "reel_viewer_media_layout",
            "reel_view_group", "reel_item_toolbar_footer_container", "message_composer_container",
            "viewer_reel_item_toolbar_container", "reel_viewer_media_container", "comment_background",
            "comment_profile_imageview"};

    static final class Animator {
        final ViewGroup content, group;

        Animator(ViewGroup content, ViewGroup group) {
            this.content = content;
            this.group = group;
        }
    }

    private Map<String, Integer> ids;
    private View decor;
    private ViewGroup content, group, page, story, footer;
    private View pill;

    @SuppressWarnings("unchecked")
    @Before public void open() throws Exception {
        Field cache = ResIds.class.getDeclaredField("IDS");
        cache.setAccessible(true);
        ids = (Map<String, Integer>) cache.get(null);
        for (int i = 0; i < NAMES.length; i++) ids.put(NAMES[i], 0x7f990000 + i);

        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        decor = activity.getWindow().getDecorView();
        content = activity.findViewById(android.R.id.content);
        content.addView(new FrameLayout(activity));
        group = new FrameLayout(activity);
        page = new FrameLayout(activity);
        story = view(new FrameLayout(activity), "reel_view_group");
        footer = view(new FrameLayout(activity), "reel_item_toolbar_footer_container");
        pill = view(new View(activity), "message_composer_container");
        footer.addView(pill);
        story.addView(view(new FrameLayout(activity), "reel_viewer_media_layout"), new FrameLayout.LayoutParams(1080, 1920));
        story.addView(footer, new FrameLayout.LayoutParams(1080, 150));
        page.addView(story);
        group.addView(page);
        content.addView(group);
        content.setTag(ids.get("reel_viewer_animator"), new Animator(content, group));
    }

    @After public void forgetIds() { for (String name : NAMES) ids.remove(name); }

    private <T extends View> T view(T view, String name) {
        view.setId(ids.get(name));
        return view;
    }

    private void frame(int color, boolean fullScreen) {
        group.setBackgroundColor(color);
        page.setBackgroundColor(GREY);
        story.setBackgroundColor(GREY);
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, 1080, 2340);
        FullScreenStoryHook.opening(decor, fullScreen);
    }

    private static int color(View view) { return ((ColorDrawable) view.getBackground()).getColor(); }

    private void assertBlack(int alpha) {
        assertEquals(alpha << 24, color(group));
        assertEquals(Color.BLACK, color(page));
        assertEquals(Color.BLACK, color(story));
    }

    @Test public void findsTheGroupWithoutKnowingItsLayout() {
        assertSame(group, StoryOpening.group(decor));
        assertSame(page, StoryOpening.pages(decor).get(0));
        content.removeView(group);
        assertNull(StoryOpening.group(decor));
    }

    @Test public void everyFrameIsBlackOnSomebodyElsesStory() {
        for (int alpha : new int[]{0x01, 0x40, 0x80, 0xFF}) {
            frame(alpha << 24 | GREY & 0xFFFFFF, true);
            assertBlack(alpha);
        }
        assertEquals(1f, footer.getAlpha(), 0f);
    }

    @Test public void everyFrameIsBlackOnYourOwnStory() {
        pill.setVisibility(View.GONE);
        for (int alpha : new int[]{0x01, 0x40, 0x80, 0xFF}) {
            frame(alpha << 24 | GREY & 0xFFFFFF, true);
            assertBlack(alpha);
        }
        assertEquals("the lone Send", 0f, footer.getAlpha(), 0f);
        pill.setVisibility(View.VISIBLE);
        frame(GREY, true);
        assertEquals("the page is used again", 1f, footer.getAlpha(), 0f);
    }

    @Test public void amoledAloneChangesOnlyTheColour() {
        pill.setVisibility(View.GONE);
        frame(GREY, false);
        assertBlack(0xFF);
        assertEquals(1f, footer.getAlpha(), 0f);
        assertEquals(0f, footer.getTranslationY(), 0f);
    }
}
