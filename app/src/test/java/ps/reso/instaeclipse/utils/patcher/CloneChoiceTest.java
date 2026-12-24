package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.patcher.CloneChoice.Preset;
import ps.reso.instaeclipse.utils.patcher.CloneRename.Problem;

/** "Install as a separate app": which package the patcher works on, and what it says about a name. */
public class CloneChoiceTest {
    private static final String OFFICIAL = InstagramSignature.PACKAGE;
    private static final String COPY = "com.eclipse.instagram";

    @Test public void onTheCopyIsAlwaysTheTarget() {
        // Even with an official file patched or asked for, nothing points at the official Instagram.
        assertEquals(COPY, CloneChoice.targetPackage(true, COPY, OFFICIAL, OFFICIAL, OFFICIAL));
        assertEquals(COPY, CloneChoice.targetPackage(true, COPY, null, null, null));
    }

    @Test public void offIsAsBefore() {
        assertEquals("a.b", CloneChoice.targetPackage(false, COPY, "a.b", "c.d", "e.f"));
        assertEquals("c.d", CloneChoice.targetPackage(false, COPY, null, "c.d", "e.f"));
        assertEquals("e.f", CloneChoice.targetPackage(false, COPY, null, null, "e.f"));
        assertEquals(OFFICIAL, CloneChoice.targetPackage(false, COPY, null, null, null));
    }

    @Test public void onWithoutANameYetFallsBack() {
        // The name is checked before patching; until then the screen reads what it read before.
        assertEquals(OFFICIAL, CloneChoice.targetPackage(true, "", null, null, null));
        assertEquals(OFFICIAL, CloneChoice.targetPackage(true, null, null, null, null));
    }

    @Test public void theCopyIsMadeFromTheOneOnThePhone() {
        assertEquals(OFFICIAL, CloneChoice.sourcePackage(true, COPY, null, OFFICIAL));
        assertEquals(OFFICIAL, CloneChoice.sourcePackage(true, COPY, null, null));
        // Patching the copy again (Home's "Patch it again") reads the official app, never the copy:
        // its original was renamed and no longer carries Meta's signature.
        assertEquals(OFFICIAL, CloneChoice.sourcePackage(true, COPY, COPY, OFFICIAL));
        assertEquals(OFFICIAL, CloneChoice.sourcePackage(true, COPY, COPY, COPY));
        // Off: what is patched is what is replaced.
        assertEquals("x.y", CloneChoice.sourcePackage(false, "x.y", COPY, OFFICIAL));
    }

    @Test public void askedPackageSetsTheSwitch() {
        assertEquals(Preset.ON, CloneChoice.preset(COPY, true, true));
        assertEquals(Preset.OFF, CloneChoice.preset(OFFICIAL, true, false));
        assertEquals(Preset.OFF, CloneChoice.preset(OFFICIAL, true, true));
        assertEquals(Preset.OFF, CloneChoice.preset("com.instaprime.android", true, false));
        assertEquals(Preset.KEEP, CloneChoice.preset("com.some.app", false, false));
        assertEquals(Preset.KEEP, CloneChoice.preset(null, false, false));
    }

    @Test public void filePatchedForAnotherNameIsStale() {
        assertTrue(CloneChoice.stale(OFFICIAL, COPY));
        assertFalse(CloneChoice.stale(COPY, COPY));
        assertFalse(CloneChoice.stale(null, COPY));
    }

    @Test public void everyProblemHasItsOwnLine() {
        assertEquals(0, CloneChoice.problemText(Problem.NONE));
        assertEquals(0, CloneChoice.problemText(null));
        assertEquals(R.string.patch_clone_err_empty, CloneChoice.problemText(Problem.EMPTY));
        assertEquals(R.string.patch_clone_err_invalid, CloneChoice.problemText(Problem.INVALID));
        assertEquals(R.string.patch_clone_err_official, CloneChoice.problemText(Problem.OFFICIAL));
        assertEquals(R.string.patch_clone_err_ours, CloneChoice.problemText(Problem.OURS));
        assertEquals(R.string.patch_clone_err_taken, CloneChoice.problemText(Problem.TAKEN));
        Set<Integer> seen = new HashSet<>();
        for (Problem p : Problem.values()) {
            if (p == Problem.NONE) continue;
            int text = CloneChoice.problemText(p);
            assertNotEquals(p.name(), 0, text);
            assertTrue(p.name() + " shares its text", seen.add(text));
        }
    }

    @Test public void typedNameIsTrimmed() {
        assertEquals("com.a.b", CloneChoice.clean("  com.a.b \n"));
        assertEquals("", CloneChoice.clean(null));
    }
}
