package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.atomic.AtomicInteger;

import ps.reso.instaeclipse.BuildConfig;

/**
 * Home's Updates row kept "OTA 2" after the update was switched off, stopped or blocked, until the
 * app was reopened. Home and the Updates page read the same number, and hear when it changes.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
public class OtaInUseTest {
    private Context ctx;

    @Before public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        ctx.getSharedPreferences("ota_seen", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void noUpdateSeenIsNone() {
        assertEquals(0, CompanionPrefs.otaInUse(ctx));
        assertFalse(CompanionPrefs.version(ctx).contains("OTA"));
    }

    @Test public void followsWhatInstagramLastSaid() {
        CompanionPrefs.setOta(ctx, 2, null);
        assertEquals(2, CompanionPrefs.otaInUse(ctx));
        assertTrue(CompanionPrefs.version(ctx).endsWith("OTA 2"));
        // switched off, stopped by a crash or blocked by the server: Instagram answers 0
        CompanionPrefs.setOta(ctx, 0, null);
        assertEquals(0, CompanionPrefs.otaInUse(ctx));
        assertFalse(CompanionPrefs.version(ctx).contains("OTA"));
    }

    @Test public void anUpdateForAnOlderAppVersionDoesNotCount() {
        ctx.getSharedPreferences("ota_seen", Context.MODE_PRIVATE).edit()
                .putInt("ota", 3).putInt("app", BuildConfig.VERSION_CODE - 1).commit();
        assertEquals(0, CompanionPrefs.otaInUse(ctx));
    }

    @Test public void watchersHearTheChangeUntilUnwatched() {
        AtomicInteger calls = new AtomicInteger();
        SharedPreferences.OnSharedPreferenceChangeListener l = CompanionPrefs.watchOta(ctx, calls::incrementAndGet);
        CompanionPrefs.setOta(ctx, 2, "460.0.0.30.74");
        ShadowLooper.idleMainLooper();
        assertTrue(calls.get() > 0);
        int before = calls.get();
        CompanionPrefs.unwatchOta(ctx, l);
        CompanionPrefs.setOta(ctx, 0, null);
        ShadowLooper.idleMainLooper();
        assertEquals(before, calls.get());
    }

    @Test public void otherKeysInTheSameFileDoNotCallWatchers() {
        AtomicInteger calls = new AtomicInteger();
        SharedPreferences.OnSharedPreferenceChangeListener l = CompanionPrefs.watchOta(ctx, calls::incrementAndGet);
        ctx.getSharedPreferences("ota_seen", Context.MODE_PRIVATE).edit().putString("people", "x").commit();
        ShadowLooper.idleMainLooper();
        assertEquals(0, calls.get());
        CompanionPrefs.unwatchOta(ctx, l);
    }
}
