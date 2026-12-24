package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ps.reso.instaeclipse.utils.core.IgCompat.Status;

/** The version read from the file: a warning to pass, never a block. */
public class PatchVersionTest {

    @Test public void checkedVersionsGoOnWithoutAQuestion() {
        for (Status s : new Status[]{Status.TESTED, Status.CHECKED_OFFLINE, Status.UNTESTED_BUILD}) {
            assertFalse(s.name(), PatchVersion.judge("460.0.0.1", 100, s, null, -1).needsAnswer());
        }
    }

    @Test public void unsupportedVersionsAsk() {
        assertEquals(PatchVersion.Support.NEWER, PatchVersion.judge("470.0.0.1", 100, Status.NEWER, null, -1).support);
        assertEquals(PatchVersion.Support.NEWER, PatchVersion.judge("470.0.0.0.1", 100, Status.NEWER_ALPHA, null, -1).support);
        assertEquals(PatchVersion.Support.OLDER, PatchVersion.judge("300.0.0.1", 100, Status.OLDER, null, -1).support);
        assertTrue(PatchVersion.judge(null, 0, Status.UNKNOWN, null, -1).needsAnswer());
    }

    @Test public void olderThanTheInstalledOneAsks() {
        PatchVersion.Check c = PatchVersion.judge("459.0.0.1", 100, Status.TESTED, "460.0.0.1", 200);
        assertTrue(c.olderThanInstalled());
        assertTrue(c.needsAnswer());
        assertEquals("460.0.0.1", c.installedVersion);
    }

    @Test public void sameOrNewerThanInstalledDoesNot() {
        assertFalse(PatchVersion.judge("460.0.0.1", 200, Status.TESTED, "460.0.0.1", 200).needsAnswer());
        assertFalse(PatchVersion.judge("461.0.0.1", 300, Status.TESTED, "460.0.0.1", 200).needsAnswer());
        // Not installed at all: nothing to be older than.
        assertFalse(PatchVersion.judge("459.0.0.1", 100, Status.TESTED, null, -1).olderThanInstalled());
    }
}
