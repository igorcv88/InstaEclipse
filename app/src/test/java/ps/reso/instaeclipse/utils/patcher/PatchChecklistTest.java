package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ps.reso.instaeclipse.utils.patcher.PatchSteps.State;
import ps.reso.instaeclipse.utils.patcher.PatchSteps.Step;

/** The Patch page checklist: real steps, honest progress, a failed step keeps its reason. */
public class PatchChecklistTest {

    @Test public void aSingleApkHasNoPackStep() {
        PatchSteps s = new PatchSteps();
        s.reset(false, false);
        assertEquals(State.SKIPPED, s.state(Step.PACK));
        assertEquals(State.SKIPPED, s.state(Step.SAVE));
        assertFalse(s.started());
    }

    @Test public void thePlanCorrectsTheGuess() {
        PatchSteps s = new PatchSteps();
        s.reset(false, true);
        s.start(Step.CHECK);
        s.plan(true, true);
        assertEquals(State.WAITING, s.state(Step.PACK));
        assertEquals(State.WAITING, s.state(Step.SAVE));
    }

    @Test public void startingAStepFinishesTheOnesBefore() {
        PatchSteps s = new PatchSteps();
        s.reset(true, false);
        s.progress(Step.COPY, null, 40);
        assertEquals(40, s.barPercent());
        s.start(Step.PATCH);
        assertEquals(State.DONE, s.state(Step.COPY));
        assertEquals(State.DONE, s.state(Step.CHECK));
        assertEquals(State.RUNNING, s.state(Step.PATCH));
        assertEquals(Step.PATCH, s.current());
        // Patching has no real measure: shown as running, not as a made-up number.
        assertEquals(-1, s.barPercent());
    }

    @Test public void unknownLengthStaysUnknown() {
        PatchSteps s = new PatchSteps();
        s.progress(Step.PATCH, "Part 1 of 1: Reading Instagram…", -1);
        assertEquals(-1, s.percent(Step.PATCH));
        assertEquals("Part 1 of 1: Reading Instagram…", s.detail(Step.PATCH));
        s.progress(Step.SIGN, null, 150);
        assertEquals(100, s.percent(Step.SIGN));
    }

    @Test public void aFailureLandsOnTheRunningStepWithItsReason() {
        PatchSteps s = new PatchSteps();
        s.reset(true, true);
        s.start(Step.SIGN);
        s.fail("The signing key can't be read");
        assertEquals(State.FAILED, s.state(Step.SIGN));
        assertEquals(Step.SIGN, s.failed());
        assertEquals("The signing key can't be read", s.detail(Step.SIGN));
        assertEquals(State.WAITING, s.state(Step.PACK));
        assertNull(s.current());
    }

    @Test public void aFailureBeforeAnyStepLandsOnTheFirst() {
        PatchSteps s = new PatchSteps();
        s.fail("No room");
        assertEquals(State.FAILED, s.state(Step.COPY));
    }

    @Test public void stopMarksTheRunningStep() {
        PatchSteps s = new PatchSteps();
        s.start(Step.PATCH);
        s.stop("Stopped");
        assertEquals(State.STOPPED, s.state(Step.PATCH));
        assertEquals(State.WAITING, s.state(Step.SIGN));
    }

    @Test public void finishTicksEverythingThatRan() {
        PatchSteps s = new PatchSteps();
        s.reset(false, true);
        s.start(Step.SAVE);
        s.finish();
        for (Step step : new Step[]{Step.COPY, Step.CHECK, Step.PATCH, Step.SIGN, Step.SAVE}) {
            assertEquals(step.name(), State.DONE, s.state(step));
        }
        assertEquals(State.SKIPPED, s.state(Step.PACK));
        assertTrue(s.started());
    }
}
