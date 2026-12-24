package ps.reso.instaeclipse.utils.feature;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

public class DiagnosticReportTest {
    @Test public void countsWhatIsOnAndNamesWhatFailed() {
        DiagnosticReport r = DiagnosticReport.parse("InstaEclipse\n\nFEATURE HEALTH\n"
                + "INSTALLED | Hide ads | -\nFAILED | Stop videos autoplaying | not found\nNOT_EXERCISED | Lock | -\n"
                + "summary: runtime=0, installed=1, not_exercised=1, failed=1\n\nHOOK INSTALL ATTEMPTS\nFAILED | other | x\n");
        assertEquals(3, r.total);
        assertEquals(Collections.singletonList("Stop videos autoplaying"), r.failed);
    }

    @Test public void nothingToShowWithoutFeatures() {
        assertNull(DiagnosticReport.parse(null));
        assertNull(DiagnosticReport.parse(""));
        assertNull(DiagnosticReport.parse("FEATURE HEALTH\nsummary: failed=0"));
    }

    @Test public void pausedSweepOrSafeModeIsPausedAfterCrashes() {
        DiagnosticReport r = DiagnosticReport.parse("FEATURE HEALTH (enabled features)\n"
                + "summary: runtime=0, installed=0, not_exercised=0, failed=0\n\nHOOK INSTALL ATTEMPTS\n"
                + "\nSTARTUP GUARD\nDexKitInit: quarantined after 2 crashes\n\nInterpretation: x\n");
        assertTrue(r.pausedAfterCrashes);
        assertEquals(0, r.total);
        r = DiagnosticReport.parse("FEATURE HEALTH\nINSTALLED | Hide ads | -\nsummary: x\n\nSTARTUP GUARD\n"
                + "Safe mode: on (3 early crashes in a row)\n");
        assertTrue(r.pausedAfterCrashes);
    }

    @Test public void nothingPausedOrOnlyOneHookPaused() {
        DiagnosticReport r = DiagnosticReport.parse("FEATURE HEALTH\nINSTALLED | Hide ads | -\nsummary: x\n\n"
                + "STARTUP GUARD\n(no quarantine, safe mode off)\n");
        assertFalse(r.pausedAfterCrashes);
        r = DiagnosticReport.parse("FEATURE HEALTH\nINSTALLED | Hide ads | -\nsummary: x\n\n"
                + "STARTUP GUARD\nGhostHooks: quarantined\n");
        assertFalse(r.pausedAfterCrashes);
        assertNull(DiagnosticReport.parse("FEATURE HEALTH\nsummary: x\n\nSTARTUP GUARD\n(no quarantine, safe mode off)\n"));
    }
}
