package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ps.reso.instaeclipse.utils.core.IgCompat.Status;

public class IgCompatTest {
    private static final String NEWEST = "460.0.0.30.74";                // newest checked stable
    private static final String PREVIOUS = "459.0.0.39.68";              // still supported, phone-tested
    private static final int MAX = IgCompat.major(NEWEST);
    private static final String TARGET = NEWEST;
    private static final int MIN = 447;

    /** The rules, on upstream's lists (this fork's own list has two builds). */
    @Before public void lists() {
        IgCompat.setListsForTest(new String[]{NEWEST, PREVIOUS}, new String[]{NEWEST, PREVIOUS,
                "455.0.0.8.72", "452.0.0.33.64", "451.0.0.20.80", "447.0.0.1.81",
                "458.0.0.0.67", "458.0.0.0.57", "457.0.0.55.73"});
    }

    @After public void reset() { IgCompat.setListsForTest(null, null); }

    @Test public void thisForkIsMadeForItsTargetAnd460() {
        IgCompat.setListsForTest(null, null);
        String target = ExportBrand.TARGET_INSTAGRAM;
        assertEquals("454.0.0.0.55", target);
        assertEquals("not run on a phone yet", Status.CHECKED_OFFLINE, IgCompat.classify(target));
        assertEquals("nobody on the target is sent to a newer Instagram", null, IgCompat.newerSupported(target));
        assertEquals("460 has its names in IgNames", Status.CHECKED_OFFLINE, IgCompat.classify("460.0.0.30.74"));
        assertEquals("its Direct library stays off", Status.UNTESTED_BUILD, IgCompat.classify(PREVIOUS));
        assertEquals(target, IgCompat.recommendedFor(target));
        assertEquals(target, IgCompat.recommendedFor("458.0.0.0.67"));
        assertEquals("460.0.0.30.74", IgCompat.recommendedFor("460.0.0.30.74"));
        assertEquals("454.0.0.0.55, 460.0.0.30.74 (offline hook check; no device test)", IgCompat.evidenceSummary());
    }

    @Test public void phoneTestedBuildsAreTested() {
        assertEquals(Status.TESTED, IgCompat.classify(TARGET));
        assertEquals(Status.TESTED, IgCompat.classify(" " + TARGET + " "));
        assertEquals(Status.TESTED, IgCompat.classify(PREVIOUS));
    }

    @Test public void checkedBuildsAreCheckedOfflineNotTested() {
        assertEquals(Status.CHECKED_OFFLINE, IgCompat.classify("455.0.0.8.72"));
        assertEquals(Status.CHECKED_OFFLINE, IgCompat.classify("458.0.0.0.67"));
        assertEquals(Status.CHECKED_OFFLINE, IgCompat.classify("457.0.0.55.73"));
        assertEquals(Status.CHECKED_OFFLINE, IgCompat.classify("458.0.0.0.57"));
        assertTrue(IgCompat.isVerified(Status.CHECKED_OFFLINE));
        assertTrue(IgCompat.isVerified(Status.TESTED));
        assertFalse(IgCompat.isVerified(Status.UNTESTED_BUILD));
    }

    @Test public void sameMajorOtherBuild() {
        // 458.0.0.0.72 is the newest public alpha (Nov 2026) but has no hook-verify report.
        assertEquals(Status.UNTESTED_BUILD, IgCompat.classify("458.0.0.0.72"));
        assertEquals(Status.UNTESTED_BUILD, IgCompat.classify("457.0.0.0.26"));
        assertEquals(Status.UNTESTED_BUILD, IgCompat.classify(MAX + ".1.0.9.99"));
    }

    @Test public void newerStableAndAlpha() {
        assertEquals(Status.NEWER, IgCompat.classify((MAX + 1) + ".0.0.40.71"));
        assertEquals(Status.NEWER_ALPHA, IgCompat.classify((MAX + 1) + ".0.0.0.67"));
    }

    @Test public void older() {
        assertEquals(Status.OLDER, IgCompat.classify((MIN - 3) + ".0.0.51.72"));
    }

    @Test public void unparseable() {
        assertEquals(Status.UNKNOWN, IgCompat.classify(null));
        assertEquals(Status.UNKNOWN, IgCompat.classify("beta"));
    }

    @Test public void alphaUsersAreOfferedTheCheckedAlpha() {
        // Regression: 0.9.0 told 458 alpha users to leave the testing programme and install 457.
        assertEquals("458.0.0.0.67", IgCompat.recommendedFor("458.0.0.0.72"));
        assertEquals("458.0.0.0.67", IgCompat.recommendedFor((MAX + 1) + ".0.0.0.5"));
        assertEquals("458.0.0.0.67", IgCompat.recommendedFor("458.0.0.0.67"));
    }

    @Test public void stableUsersAreOfferedTheCheckedStable() {
        assertEquals("457.0.0.55.73", IgCompat.recommendedFor("457.0.0.12.34"));
        assertEquals(NEWEST, IgCompat.recommendedFor((MAX + 1) + ".0.0.40.71"));
        assertEquals("455.0.0.8.72", IgCompat.recommendedFor("455.0.0.51.72"));
        assertEquals(NEWEST, IgCompat.recommendedFor("453.0.0.46.80"));
        assertEquals(TARGET, IgCompat.recommendedFor(TARGET));
    }

    @Test public void sameMajorWinsOverChannel() {
        // A 457 alpha has no checked 457 alpha; the checked 457 stable shares its major.
        assertEquals("457.0.0.55.73", IgCompat.recommendedFor("457.0.0.0.26"));
        // A 458 stable has no checked 458 stable; the checked 458 alpha shares its major.
        assertEquals("458.0.0.0.67", IgCompat.recommendedFor("458.0.0.40.71"));
    }

    @Test public void unknownVersionGetsTheCheckedStable() {
        assertEquals(NEWEST, IgCompat.recommendedFor(null));
    }

    @Test public void evidenceSummaryIsHonest() {
        String s = IgCompat.evidenceSummary();
        assertEquals("460.0.0.30.74, 459.0.0.39.68 (device-tested); "
                + "460.0.0.30.74, 459.0.0.39.68, 455.0.0.8.72, 452.0.0.33.64, 451.0.0.20.80, 447.0.0.1.81, "
                + "458.0.0.0.67, 458.0.0.0.57, 457.0.0.55.73 (offline hook check)", s);
        assertFalse(s, s.contains("no device test"));
    }

    @Test public void versionCompare() {
        assertTrue(IgCompat.compare("458.0.0.0.72", "458.0.0.0.67") > 0);
        assertTrue(IgCompat.compare("457.0.0.55.73", "458.0.0.0.1") < 0);
        assertEquals(0, IgCompat.compare("1.2", "1.2.0"));
    }

    @Test public void alphaPattern() {
        assertTrue(IgCompat.isAlpha("458.0.0.0.67"));
        assertFalse(IgCompat.isAlpha("457.0.0.55.73"));
        assertFalse(IgCompat.isAlpha("456.0.0.24.78"));
    }

    @Test
    public void anUpdateCanAddVersions() {
        try {
            IgCompat.setFromUpdate("999.0.0.1.2,../x,,999.0.0.3.4");
            assertEquals(Status.CHECKED_OFFLINE, IgCompat.classify("999.0.0.3.4"));
            assertEquals(Status.UNTESTED_BUILD, IgCompat.classify("999.0.0.9.9"));
            assertEquals(Status.TESTED, IgCompat.classify(TARGET));
        } finally {
            IgCompat.setFromUpdate(null);
        }
        assertEquals(Status.NEWER, IgCompat.classify("999.0.0.3.4"));
    }

    @Test public void newerSupportedStable() {
        assertEquals(NEWEST, IgCompat.newerSupported("455.0.0.8.72"));
        assertEquals(NEWEST, IgCompat.newerSupported(" 447.0.0.1.81 "));
        assertEquals(NEWEST, IgCompat.newerSupported("440.0.0.12.34"));
        // A stable user is never pointed at the newer 458 alpha builds.
        assertEquals(NEWEST, IgCompat.newerSupported("457.0.0.55.73"));
        assertEquals(NEWEST, IgCompat.newerSupported(MAX + ".0.0.1.1"));
    }

    @Test public void nothingNewerForTheNewest() {
        assertEquals(null, IgCompat.newerSupported(NEWEST));
        assertEquals(NEWEST, IgCompat.newerSupported(PREVIOUS));
        assertEquals(null, IgCompat.newerSupported((MAX + 1) + ".0.0.40.71"));
        assertEquals(null, IgCompat.newerSupported(MAX + ".0.0.40.1"));
        assertEquals(null, IgCompat.newerSupported(null));
        assertEquals(null, IgCompat.newerSupported("beta"));
        assertEquals(null, IgCompat.newerSupported("?"));
    }

    @Test public void newerSupportedAlphaStaysAlpha() {
        assertEquals("458.0.0.0.67", IgCompat.newerSupported("458.0.0.0.57"));
        assertEquals("458.0.0.0.67", IgCompat.newerSupported("455.0.0.0.10"));
        // The checked stable 459 is newer, but an alpha user is not told to leave the testing programme.
        assertEquals(null, IgCompat.newerSupported("458.0.0.0.67"));
        assertEquals(null, IgCompat.newerSupported("458.0.0.0.72"));
    }

    @Test public void newerSupportedSeesVersionsFromAnUpdate() {
        try {
            IgCompat.setFromUpdate(PREVIOUS + "," + (MAX + 1) + ".0.0.30.5," + (MAX + 2) + ".0.0.0.9");
            assertEquals((MAX + 1) + ".0.0.30.5", IgCompat.newerSupported("455.0.0.8.72"));
            assertEquals((MAX + 1) + ".0.0.30.5", IgCompat.newerSupported(PREVIOUS));
            assertEquals((MAX + 2) + ".0.0.0.9", IgCompat.newerSupported("458.0.0.0.67"));
            assertEquals(null, IgCompat.newerSupported((MAX + 1) + ".0.0.30.5"));
        } finally {
            IgCompat.setFromUpdate(null);
        }
        assertEquals(null, IgCompat.newerSupported(NEWEST));
        assertEquals(NEWEST, IgCompat.newerSupported(PREVIOUS));
    }
}
