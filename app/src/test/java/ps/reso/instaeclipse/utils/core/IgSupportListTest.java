package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;

import ps.reso.instaeclipse.utils.core.IgCompat.Status;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
public class IgSupportListTest {
    private static final String LIST = "{\"version\":1,\"updated\":\"2026-12-22\",\"supported\":["
            + "{\"version\":\"460.0.0.30.74\",\"channel\":\"beta\",\"check\":\"device\"},"
            + "{\"version\":\"461.0.0.0.20\",\"channel\":\"alpha\",\"check\":\"offline\"},"
            + "{\"version\":\"462.0.0.1.1\",\"channel\":\"alpha\"},"          // not an alpha number: skipped
            + "{\"version\":\"../x\"},{\"version\":\"459.0.0.39.68\",\"channel\":\"beta\"}],"
            + "\"latest_released\":{\"stable\":\"459.0.0.39.68\",\"beta\":\"461.0.0.12.70\",\"alpha\":\"462.0.0.0.5\"},"
            + "\"recommended\":\"460.0.0.30.74\"}";

    @After public void clear() { IgCompat.setHosted(null); }

    @Test public void parsesAndSkipsBadEntries() {
        IgSupportList.Data d = IgSupportList.parse(LIST);
        assertNotNull(d);
        assertEquals(Arrays.asList("460.0.0.30.74", "459.0.0.39.68"), d.device);
        assertEquals(Arrays.asList("461.0.0.0.20"), d.offline);
        assertEquals("461.0.0.12.70", d.beta);
        assertEquals("462.0.0.0.5", d.alpha);
        assertEquals("460.0.0.30.74", d.recommended);
    }

    @Test public void rejectsOtherVersionsAndJunk() {
        assertNull(IgSupportList.parse("{\"version\":2,\"supported\":[]}"));
        assertNull(IgSupportList.parse("not json"));
        IgSupportList.Data d = IgSupportList.parse("{\"version\":1,\"recommended\":\"999.0.0.1.1\","
                + "\"latest_released\":{\"stable\":\"470.0.0.0.1\"}}");
        assertNotNull(d);
        assertNull(d.recommended);   // not in its own supported list
        assertNull(d.stable);        // an alpha number can't be the stable build
    }

    @Test public void hostedListFeedsTheCards() {
        IgCompat.setHosted(IgSupportList.parse(LIST));
        assertEquals(Status.TESTED, IgCompat.classify("460.0.0.30.74"));
        assertEquals(Status.CHECKED_OFFLINE, IgCompat.classify("461.0.0.0.20"));
        assertEquals("460.0.0.30.74", IgCompat.newerSupported("459.0.0.39.68"));
        assertEquals("460.0.0.30.74", IgCompat.newestSupported(false));
        // On the newest supported build, or on the new release itself: "461 is out".
        assertEquals("461.0.0.12.70", IgCompat.releasedUnsupported("460.0.0.30.74"));
        assertEquals("461.0.0.12.70", IgCompat.releasedUnsupported("461.0.0.12.70"));
        // Older than the newest supported: the "now supported" card speaks instead.
        assertNull(IgCompat.releasedUnsupported("459.0.0.39.68"));
        // Alpha users only hear about alphas.
        assertEquals("462.0.0.0.5", IgCompat.releasedUnsupported("461.0.0.0.20"));
    }

    @Test public void nothingToSayWhenTheNewestReleaseIsSupported() {
        IgCompat.setHosted(IgSupportList.parse(LIST.replace("461.0.0.12.70", "460.0.0.30.74")));
        assertNull(IgCompat.releasedUnsupported("460.0.0.30.74"));
        IgCompat.setHosted(null);
        assertNull(IgCompat.releasedUnsupported("460.0.0.30.74"));
        // This fork is made for 454, so without the hosted list 460 is newer than what was checked.
        assertEquals(Status.NEWER, IgCompat.classify("460.0.0.30.74"));
    }
}
