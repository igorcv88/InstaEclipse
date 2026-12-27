package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.RectF;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1000dp-h2000dp-mdpi")
public final class ReplyBarMotionTest {
    private static final int WIDTH = 1000, BUTTON = 100;

    private final ReplyBarMotion motion = new ReplyBarMotion();
    private FrameLayout page;
    private LinearLayout buttons;
    private View pill, like, comment, share;

    @Before public void bar() {
        // Otherwise a whole animation runs in its first frame.
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        page = new FrameLayout(activity);
        LinearLayout row = new LinearLayout(activity);
        pill = new View(activity);
        buttons = new LinearLayout(activity);
        for (int i = 0; i < 3; i++) buttons.addView(new View(activity), new LinearLayout.LayoutParams(BUTTON, BUTTON));
        like = buttons.getChildAt(0);
        comment = buttons.getChildAt(1);
        share = buttons.getChildAt(2);
        row.addView(pill, new LinearLayout.LayoutParams(0, BUTTON, 1f));
        row.addView(buttons, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, BUTTON));
        page.addView(row);
        activity.setContentView(page);
        story(true, true);
    }

    private void story(boolean canComment, boolean canShare) {
        comment.setVisibility(canComment ? View.VISIBLE : View.GONE);
        share.setVisibility(canShare ? View.VISIBLE : View.GONE);
        frame();
    }

    private void frame() {
        page.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, WIDTH, 2000);
        motion.update(page, pill, buttons, new RectF(0, 0, buttons.getWidth(), BUTTON));
    }

    private float pillEnd() { return pill.getRight() + motion.pillShift(); }

    private float likeAt() { return buttons.getLeft() + like.getLeft() + like.getTranslationX(); }

    private RectF glass() {
        RectF rest = new RectF(0, 0, buttons.getWidth(), BUTTON);
        motion.glassAt(rest);
        rest.offset(buttons.getLeft(), 0);
        return rest;
    }

    private static void after(long ms) {
        for (long at = 0; at < ms; at += 16) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
    }

    private void assertRest() {
        assertEquals(0f, motion.pillShift(), 0f);
        for (View v : new View[]{like, comment, share}) {
            assertEquals(0f, v.getTranslationX(), 0f);
            assertEquals(1f, v.getAlpha(), 0f);
        }
        assertFalse(motion.glassAt(new RectF(0, 0, 10, 10)));
    }

    @Test public void firstStoryIsStill() { assertRest(); }

    @Test public void expandsFromWhereItWasAndEndsInItsLayout() {
        story(false, false);
        assertEquals("the layout is final at once", 900, pill.getRight());
        assertEquals("but the first frame looks like the last one", 700f, pillEnd(), 0.5f);
        assertEquals(700f, likeAt(), 0.5f);
        assertEquals(700f, glass().left, 0.5f);
        assertEquals(1000f, glass().right, 0.5f);
        float last = pillEnd();
        StringBuilder ends = new StringBuilder();
        boolean between = false;
        for (int ms = 0; ms < 480; ms += 16) {
            after(16);
            ends.append(pillEnd()).append(' ');
            assertTrue("never back: " + ends, pillEnd() >= last);
            between |= pillEnd() > 710f && pillEnd() < 890f;
            last = pillEnd();
        }
        assertTrue("seen on the way: " + ends, between);
        assertEquals(900f, pillEnd(), 0f);
        assertRest();
    }

    @Test public void collapsesAndFadesTheNewButtonsIn() {
        story(false, false);
        after(500);
        story(true, true);
        assertEquals(900f, pillEnd(), 0.5f);
        assertEquals(900f, likeAt(), 0.5f);
        assertEquals(0f, comment.getAlpha(), 0f);
        after(500);
        assertEquals(700f, pillEnd(), 0f);
        assertRest();
    }

    @Test public void anotherChangeInTheMiddleDoesNotJump() {
        story(false, false);
        after(60);
        float seen = pillEnd(), like = likeAt();
        assertTrue("in the middle: " + seen, seen > 710f && seen < 890f);
        story(true, true);
        assertEquals(seen, pillEnd(), 1f);
        assertEquals(like, likeAt(), 1f);
        after(500);
        assertRest();
    }

    @Test public void sameButtonsAndHiddenBarsDoNotMove() {
        story(true, true);
        assertRest();
        motion.forget();
        story(false, false);
        assertRest();
    }
}
