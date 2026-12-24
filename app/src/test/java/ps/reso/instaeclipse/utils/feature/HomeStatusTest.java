package ps.reso.instaeclipse.utils.feature;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HomeStatusTest {
    private static HomeStatus.Facts meta() {
        HomeStatus.Facts f = new HomeStatus.Facts();
        f.checked = true;
        f.hasInstagram = true;
        f.metaInstagram = true;
        return f;
    }

    @Test public void metaInstagramWithoutFrameworkIsNotSetUp() {
        assertEquals(HomeStatus.NOT_SET_UP, HomeStatus.of(meta()));
    }

    @Test public void aPatchedCopyOrAnEarlierAnswerIsNoAlarm() {
        HomeStatus.Facts f = meta();
        f.patchedCopy = true;
        assertEquals(HomeStatus.NOT_SEEN, HomeStatus.of(f));
        f = meta();
        f.answeredBefore = true;
        assertEquals(HomeStatus.NOT_SEEN, HomeStatus.of(f));
    }

    @Test public void notRunningIsNoAlarm() {
        HomeStatus.Facts f = meta();
        f.framework = true;
        f.inScope = true;
        assertEquals(HomeStatus.NOT_SEEN, HomeStatus.of(f));
        f.inScope = null; // scope unreadable
        assertEquals(HomeStatus.NOT_SEEN, HomeStatus.of(f));
    }

    @Test public void frameworkWithoutInstagramTickedIsNotActive() {
        HomeStatus.Facts f = meta();
        f.framework = true;
        f.inScope = false;
        assertEquals(HomeStatus.NOT_ACTIVE, HomeStatus.of(f));
        f.answeredBefore = true; // the scope says so now
        assertEquals(HomeStatus.NOT_ACTIVE, HomeStatus.of(f));
    }

    @Test public void openedFromHomeWithoutAnswerIsNotActiveUnlessItAnsweredBefore() {
        HomeStatus.Facts f = meta();
        f.framework = true;
        f.inScope = true;
        f.openedNoAnswer = true;
        assertEquals(HomeStatus.NOT_ACTIVE, HomeStatus.of(f));
        f.answeredBefore = true; // frozen or slow, but it ran InstaEclipse
        assertEquals(HomeStatus.NOT_SEEN, HomeStatus.of(f));
    }

    @Test public void patchedInstagramNeverGetsFrameworkAdvice() {
        HomeStatus.Facts f = meta();
        f.metaInstagram = false;
        f.framework = true;
        f.inScope = false;
        f.openedNoAnswer = true;
        assertEquals(HomeStatus.NOT_SEEN, HomeStatus.of(f));
    }

    @Test public void answersWin() {
        HomeStatus.Facts f = meta();
        f.confirmed = true;
        assertEquals(HomeStatus.WORKING, HomeStatus.of(f));
        f.health = DiagnosticReport.parse("FEATURE HEALTH\nFAILED | Hide ads | x\nsummary: failed=1\n");
        assertEquals(HomeStatus.SOME_FAILED, HomeStatus.of(f));
        f.health = DiagnosticReport.parse("FEATURE HEALTH\nsummary: failed=0\n\nSTARTUP GUARD\n"
                + "DexKitInit: crashed twice\n\nInterpretation: x\n");
        assertEquals(HomeStatus.PAUSED_AFTER_CRASHES, HomeStatus.of(f));
        f.frameworkTooOld = true;
        assertEquals(HomeStatus.FRAMEWORK_TOO_OLD, HomeStatus.of(f));
    }

    @Test public void beforeTheCheck() {
        HomeStatus.Facts f = new HomeStatus.Facts();
        assertEquals(HomeStatus.CHECKING, HomeStatus.of(f));
        f.checked = true;
        assertEquals(HomeStatus.NO_INSTAGRAM, HomeStatus.of(f));
    }
}
