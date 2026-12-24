package ps.reso.instaeclipse.utils.patcher;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The checklist on the Patch page: the steps the worker really goes through, each waiting,
 * running, done, failed or stopped. Steps that don't apply to this run (Pack for a single apk,
 * Save when no copy was asked for) are skipped and not shown. Plain Java, so it can be tested.
 */
final class PatchSteps {
    enum Step { COPY, CHECK, PATCH, SIGN, PACK, SAVE }

    enum State { WAITING, RUNNING, DONE, FAILED, STOPPED, SKIPPED }

    private final State[] states = new State[Step.values().length];
    /** The running step's own progress 0..100, -1 while its length can't be told. */
    private final int[] percents = new int[states.length];
    /** A short line under the step: what it is doing now, or why it failed. */
    private final String[] details = new String[states.length];

    PatchSteps() {
        reset(false, false);
    }

    /** A new run. {@code bundle} and {@code save} are first guesses; {@link #plan} corrects them. */
    void reset(boolean bundle, boolean save) {
        for (int i = 0; i < states.length; i++) {
            states[i] = State.WAITING;
            percents[i] = -1;
            details[i] = null;
        }
        plan(bundle, save);
    }

    /** Pack only runs for a bundle, Save only when a copy was asked for. */
    void plan(boolean bundle, boolean save) {
        set(Step.PACK, bundle);
        set(Step.SAVE, save);
    }

    private void set(Step step, boolean wanted) {
        int i = step.ordinal();
        if (states[i] == State.WAITING || states[i] == State.SKIPPED) {
            states[i] = wanted ? State.WAITING : State.SKIPPED;
        }
    }

    /** {@code step} runs now; the steps before it are done. */
    void start(@NonNull Step step) {
        for (int i = 0; i < step.ordinal(); i++) {
            if (states[i] == State.RUNNING || states[i] == State.WAITING) {
                states[i] = State.DONE;
                percents[i] = -1;
                details[i] = null;
            }
        }
        int i = step.ordinal();
        if (states[i] != State.RUNNING) {
            states[i] = State.RUNNING;
            percents[i] = -1;
            details[i] = null;
        }
    }

    /** What the running step is doing, and how far it is (-1 when that can't be told). */
    void progress(@NonNull Step step, @Nullable String detail, int percent) {
        start(step);
        int i = step.ordinal();
        details[i] = detail;
        percents[i] = percent < 0 ? -1 : Math.min(100, percent);
    }

    /** The running step failed for {@code reason}; with none running, the first waiting one did. */
    void fail(@Nullable String reason) {
        Step at = current();
        if (at == null) at = firstWaiting();
        if (at == null) return;
        int i = at.ordinal();
        states[i] = State.FAILED;
        percents[i] = -1;
        details[i] = reason;
    }

    /** The user stopped it: the running step shows that, the rest stays waiting. */
    void stop(@Nullable String note) {
        Step at = current();
        if (at == null) at = firstWaiting();
        if (at == null) return;
        int i = at.ordinal();
        states[i] = State.STOPPED;
        percents[i] = -1;
        details[i] = note;
    }

    /** Everything that ran is done. */
    void finish() {
        for (int i = 0; i < states.length; i++) {
            if (states[i] == State.RUNNING || states[i] == State.WAITING) {
                states[i] = State.DONE;
                percents[i] = -1;
                details[i] = null;
            }
        }
    }

    @Nullable
    Step current() {
        for (Step s : Step.values()) if (states[s.ordinal()] == State.RUNNING) return s;
        return null;
    }

    @Nullable
    private Step firstWaiting() {
        for (Step s : Step.values()) if (states[s.ordinal()] == State.WAITING) return s;
        return null;
    }

    @Nullable
    Step failed() {
        for (Step s : Step.values()) if (states[s.ordinal()] == State.FAILED) return s;
        return null;
    }

    State state(@NonNull Step step) {
        return states[step.ordinal()];
    }

    int percent(@NonNull Step step) {
        return percents[step.ordinal()];
    }

    @Nullable
    String detail(@NonNull Step step) {
        return details[step.ordinal()];
    }

    /** The bar's value: the running step's real progress, else -1 (shown as running, no number). */
    int barPercent() {
        Step at = current();
        return at == null ? -1 : percents[at.ordinal()];
    }

    /** True once anything happened, so the page shows the list instead of the "not started" note. */
    boolean started() {
        for (State s : states) if (s != State.WAITING && s != State.SKIPPED) return true;
        return false;
    }
}
