package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import ps.reso.instaeclipse.R;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class FollowBadgeTest {
    @Test public void theBoxIsSeeThroughWithAClearLine() {
        for (boolean dark : new boolean[]{true, false}) {
            FollowBadge.Look l = FollowBadge.look(true, true, dark);
            assertTrue(Color.alpha(l.fill()) < 0x30);
            assertTrue(Color.alpha(l.line()) >= 2 * Color.alpha(l.fill()));
            assertFalse("the profile's button glass must leave it alone",
                    GlassPageButtons.grey(l.fill(), dark ? Color.BLACK : Color.WHITE));
        }
        assertEquals(R.drawable.m3_user_check, FollowBadge.look(true, false, true).glyph());
        assertEquals(R.drawable.m3_user, FollowBadge.look(false, true, true).glyph());
        assertEquals(R.drawable.m3_user_x, FollowBadge.look(false, false, true).glyph());
        assertNotEquals(FollowBadge.look(true, true, true).text(), FollowBadge.look(true, true, false).text());
    }

    @Test public void theBoxIsAsWideAsItsText() {
        FollowBadge b = new FollowBadge(RuntimeEnvironment.getApplication());
        b.show("Follows you", true, false, true);
        b.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        b.layout(0, 0, b.getMeasuredWidth(), b.getMeasuredHeight());
        assertTrue(b.box().getWidth() < 900);
        assertEquals(0, b.box().getLeft());
        assertTrue("space before the bio", b.getHeight() > b.box().getHeight());
        assertTrue(b.box().getBackground() instanceof GradientDrawable);
        assertEquals("Follows you", b.box().getText().toString());
    }
}
