package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import ps.reso.instaeclipse.utils.ghost.HiddenThreadStore;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = android.app.Application.class)
public class DataBackupTest {

    @Rule public TemporaryFolder dir = new TemporaryFolder();

    private static JSONObject msg(long t, String text) throws Exception {
        return new JSONObject().put("t", t).put("th", "100").put("m", text);
    }

    private static List<String> texts(byte[] json) throws Exception {
        JSONArray a = new JSONArray(new String(json, StandardCharsets.UTF_8));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i).getString("m"));
        return out;
    }

    private File phoneLog(JSONObject... items) throws Exception {
        File f = new File(dir.getRoot(), "ie_unsent_log.json");
        JSONArray a = new JSONArray();
        for (JSONObject o : items) a.put(o);
        Files.write(f.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static byte[] backup(JSONObject... items) {
        JSONArray a = new JSONArray();
        for (JSONObject o : items) a.put(o);
        return a.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Test public void restoreNeverDropsMessagesAlreadyOnThePhone() throws Exception {
        File phone = phoneLog(msg(1, "p1"), msg(2, "p2"), msg(3, "p3"));
        byte[] out = DataBackup.mergeUnsent(phone, backup(msg(0, "b0"), msg(2, "p2"), msg(4, "b4")), 2);
        // Over the limit: the phone's three stay, the restored extras go, oldest first.
        assertEquals(Arrays.asList("p1", "p2", "p3"), texts(out));
    }

    @Test public void restoredMessagesFillUpToTheLimitNewestKept() throws Exception {
        File phone = phoneLog(msg(5, "p5"));
        byte[] out = DataBackup.mergeUnsent(phone, backup(msg(1, "b1"), msg(2, "b2"), msg(3, "b3"), msg(5, "p5")), 3);
        assertEquals(Arrays.asList("b2", "b3", "p5"), texts(out));
    }

    @Test public void limitAboveTheOldCapKeepsEverything() throws Exception {
        JSONObject[] many = new JSONObject[1500];
        for (int i = 0; i < many.length; i++) many[i] = msg(i, "m" + i);
        byte[] out = DataBackup.mergeUnsent(new File(dir.getRoot(), "none.json"), backup(many), 5000);
        assertEquals(1500, texts(out).size());
    }

    @Test public void oldHiddenChatsGoIntoTheNewFileAndKeepThePhonesAccounts() throws Exception {
        String phone = "{\"version\":2,\"accounts\":{\"111\":{\"222\":\"Alice\"}},\"legacyUnassigned\":{\"333\":\"Kept\"}}";
        String merged = DataBackup.hiddenFromV1(phone, "{\"333\":\"Other\",\"444\":\"Bob\",\"bad\":5}".getBytes(StandardCharsets.UTF_8));
        HiddenThreadStore store = store(merged);
        assertTrue(store.isHidden("111", "222"));
        Map<String, String> legacy = store.legacyEntries();
        assertEquals("Kept", legacy.get("333"));
        assertEquals("Bob", legacy.get("444"));
        assertFalse(legacy.containsKey("bad"));
        assertNull(store.lastError());
    }

    @Test public void oldHiddenChatsOnAFreshPhone() throws Exception {
        HiddenThreadStore store = store(DataBackup.hiddenFromV1(null, "{\"444\":\"Bob\"}".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Bob", store.legacyEntries().get("444"));
        assertNull(store.lastError());
        // A damaged file on the phone is not built on.
        store = store(DataBackup.hiddenFromV1("not json", "{\"444\":\"Bob\"}".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Bob", store.legacyEntries().get("444"));
    }

    private static HiddenThreadStore store(String document) {
        return new HiddenThreadStore(new HiddenThreadStore.Storage() {
            public String read() { return document; }
            public String readLegacy() { return null; }
            public void write(String d) { }
        });
    }

    @Test public void backupTakesTheLiveFilesAndNoSecrets() throws Exception {
        String[] names = {"ie_unsent_log.json", "ie_hidden_threads_v2.json", "ie_hidden_threads.json", "ie_thread_names.json",
                "ie_read_receipt_whitelist.json", "ie_watchlist_1.json", "ie_followers_history_1.json", "ie_post_counts.json",
                "instaeclipse_prefs.xml", "instaeclipse_lockout.xml", "ie_story_cache.json", "ie_nonce", "release.p12"};
        File[] files = new File[names.length];
        for (int i = 0; i < names.length; i++) {
            files[i] = new File(dir.getRoot(), names[i]);
            Files.write(files[i].toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        }
        HashSet<String> picked = new HashSet<>();
        for (File f : DataBackup.backupFiles(files)) picked.add(f.getName());
        assertEquals(new HashSet<>(Arrays.asList("ie_unsent_log.json", "ie_hidden_threads_v2.json", "ie_thread_names.json",
                "ie_read_receipt_whitelist.json", "ie_watchlist_1.json", "ie_followers_history_1.json", "ie_post_counts.json")), picked);

        // Before the app wrote the new file, the old one is the only copy and goes in.
        File old = new File(dir.newFolder("old"), "ie_hidden_threads.json");
        Files.write(old.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals(1, DataBackup.backupFiles(new File[]{old}).size());
        // Old backups still restore it.
        assertTrue(DataBackup.included("ie_hidden_threads.json"));
    }

    @Test public void settingsFilesComeBackWithTheirTypes() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        SharedPreferences from = c.getSharedPreferences("from_test", Context.MODE_PRIVATE);
        from.edit().clear().putString("111", "222\n333").putStringSet("muted", new HashSet<>(Arrays.asList("bob", "alice")))
                .putBoolean("b", true).putInt("i", 7).putLong("l", 1L << 40).putFloat("f", 1.5f).commit();
        JSONObject json = new JSONObject(DataBackup.prefsToJson(from).toString());

        SharedPreferences to = c.getSharedPreferences("to_test", Context.MODE_PRIVATE);
        to.edit().clear().putString("999", "keep").putString("111", "old").commit();
        assertEquals(6, DataBackup.jsonToPrefs(json, to));
        assertEquals("222\n333", to.getString("111", null));
        assertEquals("keep", to.getString("999", null));
        assertEquals(new HashSet<>(Arrays.asList("bob", "alice")), to.getStringSet("muted", null));
        assertTrue(to.getBoolean("b", false));
        assertEquals(7, to.getInt("i", 0));
        assertEquals(1L << 40, to.getLong("l", 0));
        assertEquals(1.5f, to.getFloat("f", 0), 0f);
    }
}
