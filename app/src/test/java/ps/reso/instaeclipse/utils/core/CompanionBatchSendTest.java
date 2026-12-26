package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.LinkedHashMap;
import java.util.Map;

/** A restore sent as one batch leaves the same trail as one broadcast per setting did. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class CompanionBatchSendTest {
    private static final String OFFICIAL = "com.instagram.android";
    private static final String CLONE = "com.instagramclone.android";
    private final Application app = ApplicationProvider.getApplicationContext();
    private SharedPreferences cache;

    @Before public void setup() {
        install(OFFICIAL);
        install(CLONE);
        cache = CommonUtils.companionCache(app);
    }

    private static Map<String, Object> restore() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("isGhostSeen", true);
        m.put("forceReelQuality", 1080);
        m.put("startupTab", "FEED");
        m.put("ringSpeed_7", 150);
        return m;
    }

    @Test public void everySettingIsSavedAndStampedForInstagramToTakeOver() {
        CommonUtils.broadcastBatchToInstagram(app, restore());
        long ts = cache.getLong("__ts_isGhostSeen", 0);
        assertTrue(ts > 0);
        for (Map.Entry<String, Object> e : restore().entrySet()) {
            assertEquals(e.getValue(), cache.getAll().get(e.getKey()));
            assertEquals("one stamp for the whole restore", ts, cache.getLong("__ts_" + e.getKey(), 0));
        }
        // An Instagram that missed the broadcast takes them over on its next start.
        Map<String, Object> export = InstagramCopies.exportFor(app, OFFICIAL);
        assertEquals(150, export.get("ringSpeed_7"));
        assertEquals(ts, export.get("__ts_ringSpeed_7"));
    }

    @Test public void withTwoInstagramsOnlyThePickedOneTakesItOver() {
        InstagramCopies.received(app, OFFICIAL, ig("isGhostSeen", false, 100));
        InstagramCopies.received(app, CLONE, ig("isGhostSeen", false, 100));
        CommonUtils.broadcastBatchToInstagram(app, restore());
        assertTrue(cache.getBoolean("isGhostSeen", false));
        assertEquals(true, InstagramCopies.exportFor(app, OFFICIAL).get("isGhostSeen"));
        assertFalse(InstagramCopies.exportFor(app, CLONE).containsKey("__ts_isGhostSeen"));
    }

    @Test public void nothingToSendIsFine() {
        CommonUtils.broadcastBatchToInstagram(app, new LinkedHashMap<>());
        CommonUtils.broadcastBatchToInstagram(app, null);
        assertFalse(cache.contains("__ts_isGhostSeen"));
    }

    private static Bundle ig(String key, boolean on, long changed) {
        Bundle b = new Bundle();
        b.putBoolean(key, on);
        b.putLong("__igts_" + key, changed);
        return b;
    }

    private void install(String pkg) {
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkg;
        pi.versionName = "459.0.0.39.68";
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.packageName = pkg;
        shadowOf(app.getPackageManager()).installPackage(pi);
    }
}
