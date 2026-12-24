package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The old "ask before" keys count once; afterwards a switched-off row stays off. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = android.app.Application.class)
public class ConfirmKeysMigrationTest {

    private SharedPreferences prefs() {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences p = c.getSharedPreferences("confirm_test", Context.MODE_PRIVATE);
        p.edit().clear().commit();
        return p;
    }

    @Test public void oldKeysCarryOverOnceAndAreDropped() {
        SharedPreferences p = prefs();
        p.edit().putBoolean("confirmFollow", true).putBoolean("confirm_refresh", true)
                .putBoolean("confirmFollows", false).commit();
        assertTrue(SettingsManager.migrateConfirmKeys(p));
        assertTrue(p.getBoolean("confirmFollows", false));
        assertTrue(p.getBoolean("confirmFeedRefresh", false));
        assertFalse(p.contains("confirmFollow"));
        assertFalse(p.contains("confirmUnfollow"));
        assertFalse(p.contains("confirm_refresh"));
    }

    @Test public void switchedOffRowStaysOffAfterTheMigration() {
        SharedPreferences p = prefs();
        p.edit().putBoolean("confirmUnfollow", true).commit();
        SettingsManager.migrateConfirmKeys(p);
        // The user turns the row off; an old key written again later (older save code) no longer counts.
        p.edit().putBoolean("confirmFollows", false).putBoolean("confirmFollow", true).commit();
        assertFalse(SettingsManager.migrateConfirmKeys(p));
        assertFalse(p.getBoolean("confirmFollows", true));
    }

    @Test public void nothingOldKeepsTheRowsAsTheyAre() {
        SharedPreferences p = prefs();
        p.edit().putBoolean("confirmFollows", true).commit();
        SettingsManager.migrateConfirmKeys(p);
        assertTrue(p.getBoolean("confirmFollows", false));
        assertFalse(p.getBoolean("confirmFeedRefresh", true));
    }
}
