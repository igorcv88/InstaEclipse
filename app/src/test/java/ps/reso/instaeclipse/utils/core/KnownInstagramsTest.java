package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** The known Instagram names, the host check and the one-start-per-process claim. */
public class KnownInstagramsTest {
    private static final String SHELL = KnownInstagrams.INSTAGRAM_APP_CLASS;

    @After
    public void release() {
        KnownInstagrams.releaseClaimForTest();
    }

    @Test
    public void fixedKeepsTheEighteenNamesInOrder() {
        assertEquals(18, KnownInstagrams.FIXED.size());
        assertEquals("com.instagram.android", KnownInstagrams.FIXED.get(0));
        assertEquals("com.instaclone.android", KnownInstagrams.FIXED.get(17));
        assertSame(KnownInstagrams.FIXED, CommonUtils.SUPPORTED_PACKAGES);
        assertEquals(18, new HashSet<>(KnownInstagrams.FIXED).size());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void fixedCantBeChanged() {
        KnownInstagrams.FIXED.set(0, "com.example.other");
    }

    @Test
    public void aCopyUnderAnyNameIsAHostByInstagramsApplicationClass() {
        assertTrue(KnownInstagrams.isInstagramHost("com.eclipse.instagram", SHELL));
        assertTrue(KnownInstagrams.isInstagramHost("my.insta2", SHELL));
    }

    @Test
    public void anotherAppUnderAnotherNameIsNotAHost() {
        assertFalse(KnownInstagrams.isInstagramHost("com.example.app", "com.example.App"));
        assertFalse(KnownInstagrams.isInstagramHost("com.example.app", (String) null));
        assertFalse(KnownInstagrams.isInstagramHost(null, SHELL));
        assertFalse(KnownInstagrams.isInstagramHost("not a package", SHELL));
    }

    @Test
    public void theCompanionIsNeverAHost() {
        assertFalse(KnownInstagrams.isInstagramHost(CommonUtils.MY_PACKAGE_NAME, SHELL));
    }

    @Test
    public void fixedNamesStayHostsWhateverTheirClass() {
        // As before: a clone under a fixed name may wrap Instagram's application class.
        for (String pkg : KnownInstagrams.FIXED) {
            assertTrue(pkg, KnownInstagrams.isInstagramHost(pkg, "com.example.Wrapper"));
            assertTrue(pkg, KnownInstagrams.isInstagramHost(pkg, (String) null));
        }
    }

    @Test
    public void theSecondClaimInAProcessIsRefused() {
        assertNull(KnownInstagrams.claimedBy());
        assertTrue(KnownInstagrams.claimProcess("first"));
        assertTrue(KnownInstagrams.claimedBy().startsWith("first"));
        assertFalse(KnownInstagrams.claimProcess("second"));
        assertFalse(KnownInstagrams.claimProcess("first"));
        assertTrue(KnownInstagrams.claimedBy().startsWith("first"));
    }

    @Test
    public void theClaimIsSharedByEveryClassLoader() {
        // A System property, not a static: another class loader's copy of this class sees it.
        assertTrue(KnownInstagrams.claimProcess("installed module"));
        assertTrue(System.getProperty(KnownInstagrams.CLAIM_PROPERTY).startsWith("installed module"));
    }

    @Test
    public void storedClonesAreCleanedSortedAndNeverFixed() {
        List<String> got = KnownInstagrams.clonesFrom(new HashSet<>(Arrays.asList(
                "com.zeta.ig", "com.eclipse.instagram", "com.instagram.android", "bad name",
                CommonUtils.MY_PACKAGE_NAME, "nodots")));
        assertEquals(Arrays.asList("com.eclipse.instagram", "com.zeta.ig"), got);
        assertTrue(KnownInstagrams.clonesFrom(null).isEmpty());
    }

    @Test
    public void allIsFixedThenClonesWithoutDuplicates() {
        List<String> all = KnownInstagrams.merge(KnownInstagrams.FIXED,
                Arrays.asList("com.eclipse.instagram", "com.instagram.android"));
        assertEquals(19, all.size());
        assertEquals(KnownInstagrams.FIXED, all.subList(0, 18));
        assertEquals("com.eclipse.instagram", all.get(18));
        assertEquals(KnownInstagrams.FIXED, KnownInstagrams.merge(KnownInstagrams.FIXED, Collections.emptyList()));
    }

    @Test
    public void validNames() {
        assertTrue(KnownInstagrams.validName("com.eclipse.instagram"));
        assertTrue(KnownInstagrams.validName("com.Instander.android"));
        assertFalse(KnownInstagrams.validName("instagram"));
        assertFalse(KnownInstagrams.validName("com..x"));
        assertFalse(KnownInstagrams.validName("com.1x"));
        assertFalse(KnownInstagrams.validName("../evil"));
        assertFalse(KnownInstagrams.validName(null));
        assertFalse(KnownInstagrams.validName(CommonUtils.MY_PACKAGE_NAME));
    }

    @org.junit.Test public void onlyTheBuiltInCopyStartsInAPatchedApp() {
        org.junit.Assert.assertTrue(KnownInstagrams.builtIn("/data/user/0/com.example.ig/cache/lspatch/ps.reso.instaeclipse/1.apk"));
        org.junit.Assert.assertFalse(KnownInstagrams.builtIn("/data/app/~~x==/ps.reso.instaeclipse-y==/base.apk"));
        org.junit.Assert.assertFalse(KnownInstagrams.builtIn(null));
        android.content.pm.ApplicationInfo ai = new android.content.pm.ApplicationInfo();
        org.junit.Assert.assertFalse(KnownInstagrams.patchedHost(ai));
        ai.appComponentFactory = KnownInstagrams.PATCH_START_CLASS;
        org.junit.Assert.assertTrue(KnownInstagrams.patchedHost(ai));
        org.junit.Assert.assertFalse(KnownInstagrams.patchedHost(null));
    }
}
