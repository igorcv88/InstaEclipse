package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import ps.reso.instaeclipse.ui.seekbar.SeekBarArt;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/** Removed Characters designs (30..37) move to the default once; the ring colour knows when a character draws the rings. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = android.app.Application.class)
public class GoneDesignsTest {

    private SharedPreferences prefs() {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences p = c.getSharedPreferences("gone_designs_test", Context.MODE_PRIVATE);
        p.edit().clear()
                .putInt("reelSeekBarStyle", 31)
                .putInt("seekBarRing", 37)
                .putInt("seekBarChat", 40)
                .putInt("seekBarLike", 0)
                .putInt("ringSpeed_33", 50)
                .putInt("ringSpeed_40", 70)
                .putInt("com.example.ig|seekBarFeed", 30)
                .putInt("feedCornerRadius", 32)
                .commit();
        return p;
    }

    @Test public void removedDesignsGoToTheDefault() {
        SharedPreferences p = prefs();
        assertTrue(SettingsManager.dropGoneDesigns(p));
        assertEquals(0, p.getInt("reelSeekBarStyle", -9));
        assertEquals(-1, p.getInt("seekBarRing", -9));
        assertEquals(-1, p.getInt("com.example.ig|seekBarFeed", -9));
        assertEquals(40, p.getInt("seekBarChat", -9));           // a music vibe stays
        assertEquals(0, p.getInt("seekBarLike", -9));
        assertFalse(p.contains("ringSpeed_33"));
        assertEquals(70, p.getInt("ringSpeed_40", -9));
        assertEquals(32, p.getInt("feedCornerRadius", -9));      // not a design setting
    }

    @Test public void runsOnlyOnce() {
        SharedPreferences p = prefs();
        SettingsManager.dropGoneDesigns(p);
        p.edit().putInt("reelSeekBarStyle", 35).commit();
        assertFalse(SettingsManager.dropGoneDesigns(p));
    }

    @Test public void cleanAndAvailability() {
        for (int s = 30; s <= 37; s++) {
            assertTrue(SeekBarArt.gone(s));
            assertFalse(SeekBarArt.available(s));
            assertEquals(0, SeekBarArt.clean(s, 0));
            assertEquals(-1, SeekBarArt.clean(s, -1));
        }
        assertFalse(SeekBarArt.gone(29));
        assertFalse(SeekBarArt.gone(38));
        assertEquals(38, SeekBarArt.clean(38, 0));
        assertEquals(-1, SeekBarArt.clean(-1, -1));
        assertEquals(0, SeekBarArt.clean(SeekBarArt.COUNT + 1, 0));
    }

    @Test public void ringColourIsOffWhileACharacterDrawsTheRings() {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences p = c.getSharedPreferences("ring_colour_test", Context.MODE_PRIVATE);
        p.edit().clear().putBoolean("syncCharacters", true).putInt("reelSeekBarStyle", 0).commit();
        assertFalse(FeatureFlags.ringIsCharacter(p));
        p.edit().putInt("reelSeekBarStyle", 2).commit();
        assertTrue(FeatureFlags.ringIsCharacter(p));
        p.edit().putInt("reelSeekBarStyle", 33).commit();            // a removed design is no character
        assertFalse(FeatureFlags.ringIsCharacter(p));
        p.edit().putBoolean("syncCharacters", false).putInt("reelSeekBarStyle", 2).putInt("seekBarRing", 0).commit();
        assertFalse(FeatureFlags.ringIsCharacter(p));                // the rings' own choice: Instagram's
        p.edit().putInt("seekBarRing", 40).commit();
        assertTrue(FeatureFlags.ringIsCharacter(p));
        p.edit().putInt("seekBarRing", -1).commit();                 // same as Characters
        assertTrue(FeatureFlags.ringIsCharacter(p));
    }
}
