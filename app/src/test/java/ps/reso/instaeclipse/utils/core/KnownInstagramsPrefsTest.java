package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

/** Copies made here are remembered in the companion and forgotten again. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class KnownInstagramsPrefsTest {
    @Test
    public void rememberAndForget() {
        Context ctx = ApplicationProvider.getApplicationContext();
        assertEquals(CommonUtils.MY_PACKAGE_NAME, ctx.getPackageName());
        assertTrue(KnownInstagrams.clones(ctx).isEmpty());
        assertEquals(KnownInstagrams.FIXED, KnownInstagrams.all(ctx));

        KnownInstagrams.remember(ctx, "com.eclipse.instagram", " Work ");
        KnownInstagrams.remember(ctx, "com.instagram.android", null); // fixed: not a clone
        KnownInstagrams.remember(ctx, "bad name", "x");
        assertEquals(Collections.singletonList("com.eclipse.instagram"), KnownInstagrams.clones(ctx));
        assertEquals(19, KnownInstagrams.all(ctx).size());
        assertEquals("com.eclipse.instagram", KnownInstagrams.all(ctx).get(18));
        assertTrue(KnownInstagrams.isKnown(ctx, "com.eclipse.instagram"));
        assertTrue(KnownInstagrams.isKnown(ctx, "com.instafel.android"));
        assertFalse(KnownInstagrams.isKnown(ctx, "com.example.other"));
        assertEquals("Work", KnownInstagrams.label(ctx, "com.eclipse.instagram"));
        assertEquals("Official", KnownInstagrams.label(ctx, "com.instagram.android"));

        KnownInstagrams.forget(ctx, "com.eclipse.instagram");
        assertTrue(KnownInstagrams.clones(ctx).isEmpty());
        assertFalse(KnownInstagrams.isKnown(ctx, "com.eclipse.instagram"));
        assertEquals("Eclipse", KnownInstagrams.label(ctx, "com.eclipse.instagram"));
    }

    @Test
    public void beingRememberedIsNotBeingTrusted() {
        Context ctx = ApplicationProvider.getApplicationContext();
        KnownInstagrams.remember(ctx, "com.eclipse.instagram", "Work");
        assertFalse(ps.reso.instaeclipse.utils.ipc.CompanionBridge.isTrustedHost(ctx, "com.eclipse.instagram"));
    }

    @Test
    public void nothingOutsideTheCompanion() {
        assertTrue(KnownInstagrams.clones(null).isEmpty());
        assertEquals(KnownInstagrams.FIXED, KnownInstagrams.all(null));
        assertTrue(KnownInstagrams.isKnown(null, "com.instagram.android"));
    }
}
