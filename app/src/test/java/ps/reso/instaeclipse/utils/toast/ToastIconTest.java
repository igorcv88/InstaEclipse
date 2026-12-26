package ps.reso.instaeclipse.utils.toast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import android.content.Context;

import ps.reso.instaeclipse.R;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ToastIconTest {

    @Test
    public void namesGiveTheRightGlyph() {
        assertEquals(ToastIcon.FOLLOWS, ToastIcon.forName("ig_toast_follows_you"));
        assertEquals(ToastIcon.NOT_FOLLOWS, ToastIcon.forName("ig_toast_not_follows_you"));
        assertEquals(ToastIcon.DOWNLOAD, ToastIcon.forName("ig_toast_downloading_photo"));
        assertEquals(ToastIcon.DOWNLOAD, ToastIcon.forName("ig_toast_photo_saved"));
        assertEquals(ToastIcon.DOWNLOAD, ToastIcon.forName("ig_toast_all_items_saved"));
        assertEquals(ToastIcon.ERROR, ToastIcon.forName("ig_toast_download_failed"));
        assertEquals(ToastIcon.ERROR, ToastIcon.forName("ie_dl_err_offline"));
        assertEquals(ToastIcon.ERROR, ToastIcon.forName("ig_toast_story_url_not_found"));
        assertEquals(ToastIcon.COPY, ToastIcon.forName("ig_toast_image_copied"));
        assertEquals(ToastIcon.GHOST, ToastIcon.forName("ig_toast_ghost_enabled"));
        assertEquals(ToastIcon.SEEN, ToastIcon.forName("ig_toast_seen_sent"));
        assertNull(ToastIcon.forName("something_else"));
        assertNull(ToastIcon.forName(null));
    }

    @Test
    public void filledTemplatesAreRecognised() {
        assertTrue(ToastIcon.matches("%1$s saved to %2$s", "photo.jpg saved to Download") > 0);
        assertTrue(ToastIcon.matches("Downloading %d items", "Downloading 4 items") > 0);
        assertEquals(0, ToastIcon.matches("Downloading %d items", "Uploading 4 items"));
        assertEquals(0, ToastIcon.matches("%s", "anything"));
        assertEquals(0, ToastIcon.matches("plain", "plain"));
    }

    @Test
    public void ownAppTextsResolveByTheirText() {
        Context ctx = RuntimeEnvironment.getApplication();
        assertEquals(ToastIcon.ERROR, ToastIcon.of(ctx, ctx.getString(R.string.ig_toast_download_failed)));
        assertEquals(ToastIcon.INFO, ToastIcon.of(ctx, "zzz"));
    }

    @Test
    public void aRememberedStringIsFoundInALongerMessage() {
        ToastIcon.remember("Fake copied text", R.string.ig_toast_comment_copied);
        assertEquals(ToastIcon.COPY, ToastIcon.of(null, "Fake copied text @someone"));
    }

    @Test
    public void relayedNamesAreChecked() {
        assertEquals(ToastIcon.DOWNLOAD, ToastIcon.parse("DOWNLOAD"));
        assertNull(ToastIcon.parse("download; rm"));
        assertNull(ToastIcon.parse(null));
    }
}
