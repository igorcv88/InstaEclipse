package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Events that end a step wait for the next screen when none is open. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PatchFlowTest {
    @After public void reset() {
        PatchFlow f = PatchFlow.get(ApplicationProvider.getApplicationContext());
        f.worker = null;
        f.installing = false;
        PatchFlow.end();
    }

    private static final class Seen implements PatchFlow.Screen {
        final List<String> events = new ArrayList<>();
        @Override public void changed() { events.add("changed"); }
        @Override public void onProgress(int percent) { events.add("install " + percent); }
        @Override public void onResult(@Nullable InstallProblem problem) { events.add("result " + (problem == null)); }
        @Override public void onStep(PatchSteps.Step step, @Nullable String detail, int percent) { events.add("progress"); }
        @Override public void onSuccess(File apk, String pkg, String v, long code, @Nullable PatchedCopy.Result copy) { events.add("success " + v); }
        @Override public void onFailure(int statusRes, String detail) { events.add("failure"); }
        @Override public void onCancelled() { events.add("cancelled"); }
        @Override public void onMod(String packageName, String signer) { events.add("mod"); }
    }

    @Test public void endingEventsWaitForTheNextScreen() {
        PatchFlow f = PatchFlow.get(ApplicationProvider.getApplicationContext());
        Seen first = new Seen();
        f.attach(first);
        f.detach(first);
        f.onSuccess(new File("x.apks"), "com.instagram.android", "460", 1, null);
        f.onResult(null);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(first.events.isEmpty());
        assertEquals("460", f.patchedVersion);
        assertNull(f.worker);
        Seen next = new Seen();
        f.attach(next);
        assertEquals(List.of("success 460", "result true"), next.events);
    }

    @Test public void busyFlowIsKept() {
        PatchFlow f = PatchFlow.get(ApplicationProvider.getApplicationContext());
        f.installing = true;
        PatchFlow.end();
        assertTrue(f == PatchFlow.get(ApplicationProvider.getApplicationContext()));
        f.installing = false;
        PatchFlow.end();
        assertTrue(f != PatchFlow.get(ApplicationProvider.getApplicationContext()));
    }

    @Test public void aFailureGoesOnTheRunningStepWithWhatToDoNext() {
        android.content.Context ctx = ApplicationProvider.getApplicationContext();
        PatchFlow f = PatchFlow.get(ctx);
        f.begin(new ApkPatchWorker(ctx, f), true, false, List.of("Phone: test"));
        assertEquals("Phone: test", f.log.get(0).substring(10));
        org.junit.Assert.assertNotNull(PatchFlow.interrupted(ctx));
        f.onStep(PatchSteps.Step.CHECK, null, -1);
        assertEquals(PatchSteps.State.RUNNING, f.checks.state(PatchSteps.Step.CHECK));
        assertEquals(PatchSteps.State.DONE, f.checks.state(PatchSteps.Step.COPY));
        f.onFailure(ps.reso.instaeclipse.R.string.patch_err_key, null);
        assertEquals(PatchSteps.State.FAILED, f.checks.state(PatchSteps.Step.CHECK));
        assertEquals(ctx.getString(ps.reso.instaeclipse.R.string.patch_err_key), f.checks.detail(PatchSteps.Step.CHECK));
        assertEquals(InstallProblem.Next.RESTORE_KEY, f.problemNext);
        assertNull(f.worker);
        // Ended on its own: nothing to explain on the next start.
        assertNull(PatchFlow.interrupted(ctx));
    }

    @Test public void stepEventsAfterTheEndAreIgnored() {
        android.content.Context ctx = ApplicationProvider.getApplicationContext();
        PatchFlow f = PatchFlow.get(ctx);
        f.begin(new ApkPatchWorker(ctx, f), false, false, List.of());
        f.onStep(PatchSteps.Step.PATCH, "Reading", -1);
        f.onCancelled();
        f.onStep(PatchSteps.Step.SIGN, null, 50);
        assertEquals(PatchSteps.State.STOPPED, f.checks.state(PatchSteps.Step.PATCH));
        assertEquals(PatchSteps.State.WAITING, f.checks.state(PatchSteps.Step.SIGN));
        assertEquals(-1, f.percent);
    }

    @Test public void spaceAndMemoryGetPlainReasons() {
        android.content.Context ctx = ApplicationProvider.getApplicationContext();
        assertEquals(ctx.getString(ps.reso.instaeclipse.R.string.patcher_err_memory),
                PatchFlow.reason(ctx, ps.reso.instaeclipse.R.string.patcher_err_memory, "OutOfMemoryError"));
        assertEquals(InstallProblem.Next.FREE_SPACE, PatchFlow.next(ps.reso.instaeclipse.R.string.patcher_err_full));
        assertEquals(InstallProblem.Next.TRY_AGAIN, PatchFlow.next(ps.reso.instaeclipse.R.string.patcher_err_memory));
        assertEquals(InstallProblem.Next.OTHER_FILE, PatchFlow.next(ps.reso.instaeclipse.R.string.patcher_err_file_gone));
    }
}
