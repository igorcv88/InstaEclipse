package ps.reso.instaeclipse.utils.backup;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.HashMap;
import java.util.Map;

import ps.reso.instaeclipse.ui.seekbar.RingArt;
import ps.reso.instaeclipse.utils.ipc.ModuleReplies;

import static org.junit.Assert.*;

/** "Keep the ring speed of each design" (ringSpeed_<design>, Sync off) survives backup and restore. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RingSpeedBackupTest {

    private int[] saved;

    @Before public void keep() { saved = RingArt.SPEEDS; }

    @After public void back() { RingArt.SPEEDS = saved; }

    @Test public void designNumbersAreRecognised() {
        assertEquals(7, ModuleReplies.ringSpeedDesign("ringSpeed_7"));
        assertEquals(45, ModuleReplies.ringSpeedDesign("ringSpeed_45"));
        assertEquals(-1, ModuleReplies.ringSpeedDesign("ringSpeed"));
        assertEquals(-1, ModuleReplies.ringSpeedDesign("ringSpeed_"));
        assertEquals(-1, ModuleReplies.ringSpeedDesign("ringSpeed_07"));
        assertEquals(-1, ModuleReplies.ringSpeedDesign("ringSpeed_-1"));
        assertEquals(-1, ModuleReplies.ringSpeedDesign("ringSpeed_1234"));
        assertEquals(-1, ModuleReplies.ringSpeedDesign(null));
        assertTrue(ModuleReplies.isPreferenceValue("ringSpeed_7", 0));
        assertTrue(ModuleReplies.isPreferenceValue("ringSpeed_7", -1));
        assertFalse(ModuleReplies.isPreferenceValue("ringSpeed_7", "150"));
        assertFalse(ModuleReplies.isPreferenceValue("ringSpeed_7", -2));
        assertTrue(ModuleReplies.isPreferenceUpdate("ps.reso.instaeclipse.ACTION_UPDATE_PREF_INT", "ringSpeed_7", 150));
    }

    @Test public void appBackupKeepsThemAndRestoreReadsThemBack() {
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("ringSpeed", 100);
        prefs.put("ringSpeed_7", 150);
        prefs.put("ringSpeed_21", 0);
        prefs.put("__ts_ringSpeed_7", 5L);
        Map<String, Object> backup = SettingsRestore.backupEntries(prefs);
        assertEquals(150, backup.get("ringSpeed_7"));
        assertEquals(0, backup.get("ringSpeed_21"));
        assertFalse(backup.containsKey("__ts_ringSpeed_7"));

        Map<String, Object> parsed = SettingsRestore.parse(new JSONObject(backup).toString());
        assertEquals(150, parsed.get("ringSpeed_7"));
        assertEquals(0, parsed.get("ringSpeed_21"));
        assertEquals(100, parsed.get("ringSpeed"));
    }

    @Test public void instagramBackupRoundTrips() throws Exception {
        int[] speeds = new int[46];
        java.util.Arrays.fill(speeds, -1);
        speeds[7] = 150;
        speeds[21] = 0;
        RingArt.SPEEDS = speeds;
        String json = SettingsBackupManager.toJson();
        JSONObject settings = new JSONObject(json).getJSONObject("settings");
        assertEquals(150, settings.getInt("ringSpeed_7"));
        assertEquals(0, settings.getInt("ringSpeed_21"));
        assertFalse(settings.has("ringSpeed_8"));

        RingArt.SPEEDS = new int[0];
        SettingsBackupManager.fromJson(json);
        assertEquals(150, RingArt.SPEEDS[7]);
        assertEquals(0, RingArt.SPEEDS[21]);
        assertEquals(-1, RingArt.SPEEDS[8]);
    }
}
