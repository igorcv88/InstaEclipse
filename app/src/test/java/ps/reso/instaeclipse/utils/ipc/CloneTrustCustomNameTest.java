package ps.reso.instaeclipse.utils.ipc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

import ps.reso.instaeclipse.utils.core.KnownInstagrams;
import ps.reso.instaeclipse.utils.patcher.PatchKey;

/** A copy under a name of the user's choice is trusted only by this phone's key or the user's approval. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CloneTrustCustomNameTest {
    private static final String CLONE = "com.eclipse.instagram";
    private static final byte[] OWN_CERT = { 1, 2, 3, 4 };
    private static final byte[] OTHER_CERT = { 9, 8, 7, 6 };
    private static final String SHARED = PatchKey.SHARED_SHA256;
    private static final String OWN = SHARED.replace('c', 'd');
    private static final String OTHER = SHARED.replace('c', 'e');

    @After
    public void reset() {
        CloneTrust.ownKeyForTest(ApplicationProvider.getApplicationContext(), null);
    }

    private static void install(Context ctx, String pkg, String appClass, byte[] cert) {
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkg;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.packageName = pkg;
        pi.applicationInfo.className = appClass;
        SigningInfo si = Shadow.newInstanceOf(SigningInfo.class);
        shadowOf(si).setSignatures(new Signature[] { new Signature(cert) });
        pi.signingInfo = si;
        pi.signatures = new Signature[] { new Signature(cert) };
        shadowOf(ctx.getPackageManager()).installPackage(pi);
    }

    @Test
    public void anInstagramUnderAnotherNameIsPinnableAnotherAppIsNot() {
        Context ctx = ApplicationProvider.getApplicationContext();
        install(ctx, CLONE, KnownInstagrams.INSTAGRAM_APP_CLASS, OWN_CERT);
        install(ctx, "com.example.app", "com.example.App", OWN_CERT);
        assertTrue(CloneTrust.isPinnable(ctx, CLONE));
        assertFalse(CloneTrust.isPinnable(ctx, "com.example.app"));
        assertFalse(CloneTrust.isPinnable(ctx, "com.not.installed"));
    }

    @Test
    public void customNameWithThisPhonesKeyIsTrusted() {
        Context ctx = ApplicationProvider.getApplicationContext();
        install(ctx, CLONE, KnownInstagrams.INSTAGRAM_APP_CLASS, OWN_CERT);
        String sha = CloneTrust.signerSha256(ctx, CLONE);
        assertEquals(64, sha.length());
        CloneTrust.ownKeyForTest(ctx, sha);
        assertTrue(CloneTrust.isTrusted(ctx, CLONE));
        assertTrue(CompanionBridge.isTrustedHost(ctx, CLONE));
    }

    @Test
    public void customNameWithAnotherKeyIsRefusedEvenWhenRemembered() {
        Context ctx = ApplicationProvider.getApplicationContext();
        install(ctx, CLONE, KnownInstagrams.INSTAGRAM_APP_CLASS, OTHER_CERT);
        install(ctx, "com.other.ig", KnownInstagrams.INSTAGRAM_APP_CLASS, OWN_CERT);
        CloneTrust.ownKeyForTest(ctx, CloneTrust.signerSha256(ctx, "com.other.ig"));
        KnownInstagrams.remember(ctx, CLONE, "Work");
        assertFalse(CloneTrust.isTrusted(ctx, CLONE));
        assertFalse(CompanionBridge.isTrustedHost(ctx, CLONE));
        // An app that isn't Instagram never gets this far, whatever its key.
        install(ctx, "com.example.app", "com.example.App", OWN_CERT);
        assertFalse(CloneTrust.isTrusted(ctx, "com.example.app"));
    }

    @Test
    public void theTrustRule() {
        // This phone's key: trusted without a pin.
        assertEquals(CloneTrust.Trust.OWN_KEY, CloneTrust.decide(OWN, OWN, null, false, true));
        // Another key, not approved: refused.
        assertEquals(CloneTrust.Trust.NONE, CloneTrust.decide(OTHER, OWN, null, false, true));
        assertEquals(CloneTrust.Trust.NONE, CloneTrust.decide(OTHER, null, null, false, true));
        // Approved by the user (pinned to exactly that signer): trusted once Android confirms it.
        assertEquals(CloneTrust.Trust.PINNED, CloneTrust.decide(OTHER, OWN, OTHER, false, true));
        // Approved for a different signer: refused.
        assertEquals(CloneTrust.Trust.NONE, CloneTrust.decide(OTHER, OWN, OWN, false, true));
        // The public key is never "this phone's key".
        assertEquals(CloneTrust.Trust.NONE, CloneTrust.decide(SHARED, SHARED, null, false, true));
    }
}
