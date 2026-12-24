package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;

/** A patched file that isn't installed is kept and offered again; it goes once installed or deleted. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LeftoverPatchTest {
    private final Context ctx = ApplicationProvider.getApplicationContext();

    @After public void reset() {
        LeftoverPatch.forget(ctx);
        PatchFlow f = PatchFlow.get(ctx);
        f.worker = null;
        f.installing = false;
        PatchFlow.end();
    }

    private static LeftoverPatch left(long code, long madeAt) {
        return new LeftoverPatch(new File("p.apks"), "com.instagram.android", "460.0.0.1", code, madeAt);
    }

    @Test public void nothingRememberedOrFileGoneOffersNothing() {
        assertEquals(LeftoverPatch.Offer.NONE, LeftoverPatch.judge(null, true, -1, false, 0));
        assertEquals(LeftoverPatch.Offer.NONE, LeftoverPatch.judge(left(5, 100), false, -1, false, 0));
    }

    @Test public void instagramRemovedOffersTheFile() {
        assertEquals(LeftoverPatch.Offer.OFFER, LeftoverPatch.judge(left(5, 100), true, -1, false, 0));
    }

    @Test public void metaInstagramStillThereOffersTheFile() {
        assertEquals(LeftoverPatch.Offer.OFFER, LeftoverPatch.judge(left(5, 100), true, 5, false, 200));
    }

    @Test public void samePatchedVersionInstalledBeforeThePatchStillOffers() {
        // Patched again (a newer InstaEclipse) over the same Instagram: not installed yet.
        assertEquals(LeftoverPatch.Offer.OFFER, LeftoverPatch.judge(left(5, 100), true, 5, true, 50));
    }

    @Test public void installedAfterItWasMadeCountsAsInstalled() {
        assertEquals(LeftoverPatch.Offer.INSTALLED, LeftoverPatch.judge(left(5, 100), true, 5, true, 150));
    }

    @Test public void otherPatchedVersionInstalledStillOffers() {
        assertEquals(LeftoverPatch.Offer.OFFER, LeftoverPatch.judge(left(5, 100), true, 4, true, 150));
    }

    @Test public void unknownMakeTimeNeverCountsAsInstalled() {
        assertEquals(LeftoverPatch.Offer.OFFER, LeftoverPatch.judge(left(5, 0), true, 5, true, 150));
    }

    @Test public void asksBeforeLeavingOnlyWithAnUninstalledFile() {
        assertTrue(LeftoverPatch.askBeforeLeaving(true, false, false));
        assertFalse(LeftoverPatch.askBeforeLeaving(false, false, false));
        assertFalse(LeftoverPatch.askBeforeLeaving(true, true, false));
        assertFalse(LeftoverPatch.askBeforeLeaving(true, false, true));
    }

    @Test public void rememberedSurvivesAndForgetClears() {
        File f = new File(ctx.getNoBackupFilesDir(), "patched/x.apks");
        LeftoverPatch.remember(ctx, f, "com.instagram.android", "460", 7);
        LeftoverPatch read = LeftoverPatch.read(ctx);
        assertNotNull(read);
        assertTrue(read.is(f));
        assertEquals("com.instagram.android", read.pkg);
        assertEquals("460", read.version);
        assertEquals(7, read.code);
        assertTrue(read.madeAt > 0);
        LeftoverPatch.forget(ctx);
        assertNull(LeftoverPatch.read(ctx));
    }

    @Test public void unknownPackageIsNotRemembered() {
        LeftoverPatch.remember(ctx, new File("x.apk"), null, "460", 7);
        assertNull(LeftoverPatch.read(ctx));
    }

    @Test public void aFinishedPatchIsRemembered() {
        PatchFlow f = PatchFlow.get(ctx);
        File apk = new File(ctx.getNoBackupFilesDir(), "patched/y.apks");
        f.onSuccess(apk, "com.instagram.android", "461", 9, null);
        LeftoverPatch read = LeftoverPatch.read(ctx);
        assertNotNull(read);
        assertTrue(read.is(apk));
        assertEquals(9, read.code);
    }

    private static final class Quiet implements PatchFlow.Screen {
        @Override public void changed() { }
        @Override public void onProgress(int percent) { }
        @Override public void onResult(@Nullable InstallProblem problem) { }
        @Override public void onStep(PatchSteps.Step step, @Nullable String detail, int percent) { }
        @Override public void onSuccess(File apk, String pkg, String v, long code, @Nullable PatchedCopy.Result copy) { }
        @Override public void onFailure(int statusRes, String detail) { }
        @Override public void onCancelled() { }
        @Override public void onMod(String packageName, String signer) { }
    }

    @Test public void aSecondScreenOnTopDoesNotEndTheFirstOnesFlow() {
        PatchFlow f = PatchFlow.get(ctx);
        Quiet first = new Quiet(), second = new Quiet();
        f.attach(first);
        f.attach(second);          // a second patcher screen opened on top
        f.detach(first);
        f.attach(first);           // the first one is back on top
        f.detach(second);
        PatchFlow.end(second);     // the second one closes
        assertEquals(f, PatchFlow.peek());
        assertTrue(f.attached(first));
        PatchFlow.end(first);      // the owner closes
        assertNull(PatchFlow.peek());
    }
}
