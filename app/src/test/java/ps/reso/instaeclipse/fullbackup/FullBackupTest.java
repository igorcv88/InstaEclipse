package ps.reso.instaeclipse.fullbackup;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Application;
import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import ps.reso.instaeclipse.analyzer.AnalyzerStore;
import ps.reso.instaeclipse.library.android.AndroidSql;
import ps.reso.instaeclipse.library.android.MediaLibraryRuntime;
import ps.reso.instaeclipse.library.android.MessageMirrorRuntime;
import ps.reso.instaeclipse.library.core.LibraryException;
import ps.reso.instaeclipse.library.core.MirrorMessage;
import ps.reso.instaeclipse.library.core.Sql;
import ps.reso.instaeclipse.mediacenter.MediaIndexDb;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.UnsentLog;
import ps.reso.instaeclipse.utils.history.HistoryStore;
import ps.reso.instaeclipse.xposedcompat.AndroidAppHelper;

/** The whole way of a full backup: out of a phone, through the encrypted file, into an empty or a used one. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class FullBackupTest {
    private static final char[] PASSWORD = "a long password".toCharArray();
    private static final String ME = "111", OTHER = "222", THREAD = "340282366841710300949128100000000000001";
    private Application app;
    private File files;

    @Before public void open() {
        app = ApplicationProvider.getApplicationContext();
        files = app.getFilesDir();
        AndroidAppHelper.setCurrentApplication(app);
        // Each store is opened once per process, and every test has a data folder of its own.
        ReflectionHelpers.setStaticField(AnalyzerStore.class, "instance", null);
        ReflectionHelpers.setStaticField(MediaIndexDb.class, "instance", null);
        ReflectionHelpers.setStaticField(MessageMirrorRuntime.class, "instance", null);
        ReflectionHelpers.setStaticField(MediaLibraryRuntime.class, "instance", null);
        ReflectionHelpers.setStaticField(HistoryStore.class, "shared", null);
        ReflectionHelpers.callStaticMethod(UnsentLog.class, "closeForTest");
    }

    private byte[] backup(boolean withInstagram) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (BackupZip zip = BackupFile.create(out, PASSWORD, more -> { })) {
            zip.put(BackupFile.MANIFEST, 0, true, o -> o.write(BackupFile.manifest("test", 5)));
            if (withInstagram) {
                SideBackup ig = new SideBackup(app, true);
                ig.write(zip, BackupFile.IG);
                assertEquals(Collections.emptySet(), ig.failed);
            }
            SideBackup side = new SideBackup(app, false);
            side.write(zip, BackupFile.APP);
            assertEquals(Collections.emptySet(), side.failed);
            zip.text(BackupFile.END, "{}");
        }
        return out.toByteArray();
    }

    /** @return the two sides after everything was put back. */
    private SideBackup[] restore(byte[] file) throws Exception {
        SideBackup ig = new SideBackup(app, true), side = new SideBackup(app, false);
        BackupFile.read(new ByteArrayInputStream(file), PASSWORD, (name, time, in) -> {
            if (name.startsWith(BackupFile.IG)) ig.read(name.substring(3), time, in);
            else side.read(name.substring(4), time, in);
        });
        ig.finish();
        side.finish();
        assertEquals(Collections.emptySet(), ig.failed);
        assertEquals(Collections.emptySet(), side.failed);
        return new SideBackup[]{ig, side};
    }

    private void file(String path, String text) throws Exception {
        File f = new File(files, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private String file(String path) throws Exception {
        File f = new File(files, path);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
    }

    private static void wipe(File dir) {
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) { if (f.isDirectory()) wipe(f); else f.delete(); }
    }

    private static MirrorMessage message(String item, String text) throws Exception {
        return MirrorMessage.parseVerifiedScope(ME, THREAD, new JSONObject().put("item_id", item).put("user_id", OTHER)
                .put("item_type", "text").put("text", text).put("timestamp", 1_700_000_000_000_000L).toString());
    }

    private static long count(Sql sql, String table) {
        return Sql.Rows.getLong(sql.query("SELECT COUNT(*) AS n FROM " + table).get(0), "n");
    }

    private static void empty(Sql sql, String... tables) { for (String t : tables) sql.exec("DELETE FROM " + t); }

    // ---- the app ----

    @Test public void theAppsHalfComesBackWholeAndOnlyOnce() throws Exception {
        Sql mirror = MessageMirrorRuntime.get(app).sql();
        MessageMirrorRuntime.get(app).upsert(ME, THREAD, Arrays.asList(message("1", "first"), message("2", "second")));
        MessageMirrorRuntime.get(app).upsert(ME, THREAD, Collections.singletonList(message("2", "second, edited")));
        mirror.update("UPDATE messages SET unsent_at=9 WHERE item_id='1'");
        long revisions = count(mirror, "revisions");
        Sql center = AndroidSql.over(MediaIndexDb.get(app).getWritableDatabase());
        // A row before it, so the numbers of the two phones differ.
        center.exec("INSERT INTO items(name,saved_at) VALUES('gone',1)");
        center.exec("DELETE FROM items");
        center.exec("INSERT INTO items(name,saved_at,retry,locked,locked_path) VALUES('a.jpg',1,'https://signed',1,?)",
                "/data/user/0/elsewhere/files/locked/7_a.jpg");
        center.exec("INSERT INTO collections(name,created) VALUES('Trip',1)");
        center.exec("INSERT INTO collection_items(coll,item,added) SELECT c.id,i.id,3 FROM collections c, items i");
        Sql analyzer = AndroidSql.over(AnalyzerStore.get(app).getWritableDatabase());
        analyzer.exec("INSERT INTO people(account,list,uid,username) VALUES('111','followers','5','kept')");
        analyzer.exec("INSERT INTO events(account,ts,type,uid) VALUES('111',4,'gone','5')");
        analyzer.exec("INSERT INTO events(account,ts,type,uid) VALUES('111',4,'gone','6')");
        Sql library = MediaLibraryRuntime.get(app).sql();
        library.exec("INSERT INTO accounts(package_name,account_key,created_at) VALUES('com.instagram.android','111',1)");
        library.exec("INSERT INTO direct_items(account_id,thread_key,message_key,from_me,media_kind,view_once,discovered_at,last_seen_at,state)"
                + " SELECT id,'t','m',0,'image',1,1,1,'unavailable' FROM accounts");
        file("locked/7_a.jpg", "locked picture");
        file("ie_wallpapers/own/mine.webp", "wallpaper");
        file(BackupStores.CHARACTER, "character");
        file("instaeclipse_companion.log", "a log");
        file("signing/patch-key.p12", "a key");
        app.getSharedPreferences("analyzer_settings", Context.MODE_PRIVATE).edit().putInt("keepDays", 90).commit();
        CommonUtils.companionCache(app).edit().putBoolean("isGhostSeen", true).putString("downloaderCustomUri", "content://x").commit();

        byte[] file = backup(false);

        empty(mirror, "messages", "revisions", "threads", "unsent_events");
        empty(center, "items", "collections", "collection_items");
        empty(analyzer, "people", "events");
        empty(library, "direct_items", "accounts");
        wipe(files);
        app.getSharedPreferences("analyzer_settings", Context.MODE_PRIVATE).edit().clear().commit();
        CommonUtils.companionCache(app).edit().clear().commit();

        restore(file);
        restore(file); // nothing twice

        assertEquals(2, count(mirror, "messages"));
        assertEquals(revisions, count(mirror, "revisions"));
        assertEquals(1, mirror.query("SELECT 1 FROM messages WHERE item_id='1' AND unsent_at=9").size());
        var item = center.query("SELECT * FROM items").get(0);
        assertEquals("a.jpg", item.get("name"));
        assertNull("an expired signed address has no place in a backup", item.get("retry"));
        assertEquals(new File(files, "locked/7_a.jpg").getPath(), item.get("locked_path"));
        assertEquals("locked picture", file("locked/7_a.jpg"));
        assertEquals("the collection holds the same file under this phone's numbers", 1, center.query(
                "SELECT 1 FROM collection_items x JOIN items i ON i.id=x.item JOIN collections c ON c.id=x.coll WHERE i.name='a.jpg' AND c.name='Trip'").size());
        assertEquals(1, count(center, "collection_items"));
        assertEquals(1, count(analyzer, "people"));
        assertEquals(2, count(analyzer, "events"));
        assertEquals(1, library.query("SELECT 1 FROM direct_items d JOIN accounts a ON a.id=d.account_id WHERE a.account_key='111'").size());
        assertEquals("wallpaper", file("ie_wallpapers/own/mine.webp"));
        assertEquals("character", file(BackupStores.CHARACTER));
        assertNull(file("instaeclipse_companion.log"));
        assertNull(file("signing/patch-key.p12"));
        assertEquals(90, app.getSharedPreferences("analyzer_settings", Context.MODE_PRIVATE).getInt("keepDays", 0));
        assertTrue(CommonUtils.companionCache(app).getBoolean("isGhostSeen", false));
        assertNull("a folder grant belongs to the phone", CommonUtils.companionCache(app).getString("downloaderCustomUri", null));
    }

    @Test public void aNewerPeopleListOnThePhoneIsNotMixedWithAnOldOne() throws Exception {
        Sql analyzer = AndroidSql.over(AnalyzerStore.get(app).getWritableDatabase());
        empty(analyzer, "people");
        analyzer.exec("INSERT INTO people(account,list,uid,username) VALUES('111','followers','5','left since')");
        analyzer.exec("INSERT INTO people(account,list,uid,username) VALUES('111','following','8','other list')");
        byte[] file = backup(false);
        empty(analyzer, "people");
        analyzer.exec("INSERT INTO people(account,list,uid,username) VALUES('111','followers','6','new')");
        restore(file);
        assertEquals(0, analyzer.query("SELECT 1 FROM people WHERE uid='5'").size());
        assertEquals(1, analyzer.query("SELECT 1 FROM people WHERE uid='8'").size());
    }

    // ---- Instagram ----

    @Test public void instagramsHalfComesBackWholeAndOnlyOnce() throws Exception {
        SettingsManager.init(app);
        UnsentLog.record(message("1", "deleted one"), 10);
        UnsentLog.record(message("3", "deleted three"), 30);
        Sql unsent = AndroidSql.over(UnsentLog.forBackup()), history = AndroidSql.over(HistoryStore.get(app).database());
        unsent.update("UPDATE history SET media='1.jpg' WHERE item='1'");
        HistoryStore.get(app).note(ME, "p", "77", "someone", null, 50);
        file("ie_unsent_media/1.jpg", "deleted picture");
        file("ie_history/previews/111/77.jpg", "preview");
        file("ie_stories/someone/9.mp4", "story");
        file("ie_story_cache.json", new JSONArray().put(new JSONObject().put("id", "9").put("at", 9)
                .put("path", "/data/user/0/com.instagram.android/files/ie_stories/someone/9.mp4")).toString());
        file("ie_hidden_threads_v2.json", "{\"version\":2}");
        file("ie_followers_history_111.json", "{\"a\":1}");
        file(BackupStores.CONFIG, "{\"x\":1}");
        file(BackupStores.FONT, "font");
        file("session.json", "Instagram's own");
        app.getSharedPreferences("ie_pinned_chats", Context.MODE_PRIVATE).edit().putString("k", "v").commit();
        FeatureFlags.customFontPath = new File(files, BackupStores.FONT).getPath();
        FeatureFlags.isGhostTyping = true;
        FeatureFlags.lockDirectPasscode = "THE-HASH";
        FeatureFlags.lockDirectSalt = "THE-SALT";
        Set<String> names = new HashSet<>();
        StringBuilder texts = new StringBuilder();
        byte[] file = backup(true);
        BackupFile.read(new ByteArrayInputStream(file), PASSWORD, (name, time, in) -> {
            names.add(name);
            texts.append(SideBackup.text(in));
        });
        assertFalse("only our own files", names.contains("ig/files/session.json"));
        assertFalse("the passcode never travels", texts.toString().contains("THE-"));

        // The used phone: one message deleted later, one the backup has too, a newer story.
        empty(unsent, "history");
        empty(history, "seen");
        wipe(files);
        app.getSharedPreferences("ie_pinned_chats", Context.MODE_PRIVATE).edit().clear().commit();
        FeatureFlags.customFontPath = "";
        FeatureFlags.isGhostTyping = false;
        UnsentLog.record(message("2", "deleted two"), 20);
        UnsentLog.record(message("3", "deleted three"), 31);
        file("ie_story_cache.json", new JSONArray().put(new JSONObject().put("id", "12").put("at", 12).put("path", "/new")).toString());

        restore(file);
        restore(file);

        StringBuilder order = new StringBuilder();
        for (UnsentLog.Entry e : UnsentLog.page(ME, THREAD, Long.MAX_VALUE, 50)) order.append(e.text).append('|');
        assertEquals("newest first, wherever it came from", "deleted three|deleted two|deleted one|", order.toString());
        assertEquals("1.jpg", unsent.query("SELECT media FROM history WHERE item='1'").get(0).get("media"));
        assertEquals("deleted picture", file("ie_unsent_media/1.jpg"));
        assertEquals("preview", file("ie_history/previews/111/77.jpg"));
        assertEquals(1, count(history, "seen"));
        JSONArray stories = new JSONArray(file("ie_story_cache.json"));
        assertEquals(2, stories.length());
        assertEquals("its path is this phone's", new File(files, "ie_stories/someone/9.mp4").getPath(), stories.getJSONObject(0).getString("path"));
        assertEquals("story", file("ie_stories/someone/9.mp4"));
        assertEquals("{\"version\":2}", file("ie_hidden_threads_v2.json"));
        assertEquals("{\"a\":1}", file("ie_followers_history_111.json"));
        assertEquals("the same Instagram version", "{\"x\":1}", file(BackupStores.CONFIG));
        assertEquals("v", app.getSharedPreferences("ie_pinned_chats", Context.MODE_PRIVATE).getString("k", null));
        assertTrue(FeatureFlags.isGhostTyping);
        assertEquals(new File(files, BackupStores.FONT).getPath(), FeatureFlags.customFontPath);
        FeatureFlags.lockDirectPasscode = FeatureFlags.lockDirectSalt = "";
    }

    @Test public void developerOptionsOfAnotherInstagramVersionStayOut() throws Exception {
        SideBackup side = new SideBackup(app, true);
        side.read(SideBackup.START, 0, new ByteArrayInputStream("{\"version\":454}".getBytes()));
        side.read("files/" + BackupStores.CONFIG, 0, new ByteArrayInputStream("{}".getBytes()));
        assertNull(file(BackupStores.CONFIG));
        assertFalse(side.report().getBoolean("config"));
    }

    @Test public void nothingIsWrittenOutsideOurOwnFiles() throws Exception {
        for (String bad : new String[]{"../evil", "ie_unsent_media/../../evil", "/etc/evil", "session.json", "ie_unsent_media/", "ie_stories//x",
                "ie_watch_../x.json", "ie_stories/a\\b", "shared_prefs/x.xml", "signing/patch-key.p12"}) {
            assertFalse(bad, BackupStores.isFile(true, bad));
            assertFalse(bad, BackupStores.isFile(false, bad));
        }
        SideBackup side = new SideBackup(app, true);
        side.read("files/../evil", 0, new ByteArrayInputStream(new byte[]{1}));
        assertFalse(new File(files.getParentFile(), "evil").exists());
        assertEquals("/x", BackupStores.relocate("/x", files));
        assertEquals("/a/files/../b", BackupStores.relocate("/a/files/../b", files));
    }

    @Test public void oneDamagedStoreDoesNotStopTheOthers() throws Exception {
        SideBackup side = new SideBackup(app, false);
        side.read("db/analyzer", 0, new ByteArrayInputStream(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}));
        side.read("files/" + BackupStores.CHARACTER, 0, new ByteArrayInputStream(new byte[]{1}));
        assertEquals(Collections.singleton("analyzer"), side.failed);
        assertTrue(new File(files, BackupStores.CHARACTER).isFile());
    }

    /** A dump that breaks off half way leaves the database as it was. */
    @Test public void aDatabaseComesBackWholeOrNotAtAll() throws Exception {
        Sql mirror = MessageMirrorRuntime.get(app).sql();
        MessageMirrorRuntime.get(app).upsert(ME, THREAD, Arrays.asList(message("1", "first"), message("2", "second")));
        ByteArrayOutputStream dump = new ByteArrayOutputStream();
        TableDump.write(mirror, BackupStores.mirror(), dump);
        empty(mirror, "messages", "revisions", "threads", "unsent_events");
        byte[] half = Arrays.copyOf(dump.toByteArray(), dump.size() - 40);
        try {
            TableDump.read(mirror, BackupStores.mirror(), new ByteArrayInputStream(half));
            fail();
        } catch (EOFException expected) { }
        assertEquals(0, count(mirror, "messages"));
        assertTrue(TableDump.read(mirror, BackupStores.mirror(), new ByteArrayInputStream(dump.toByteArray())) > 0);
        assertEquals(2, count(mirror, "messages"));
    }

    // ---- the file ----

    private static byte[] small(boolean ended) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (BackupZip zip = BackupFile.create(out, PASSWORD, more -> { })) {
            zip.put(BackupFile.MANIFEST, 0, true, o -> o.write(BackupFile.manifest("test", 5)));
            zip.text("app/files/x", "private words");
            zip.text("app/end.json", "{\"rows\":3}");
            if (ended) zip.text(BackupFile.END, "{}");
        }
        return out.toByteArray();
    }

    private static void rejected(byte[] file, char[] password, Class<? extends IOException> why) {
        try {
            BackupFile.read(new ByteArrayInputStream(file), password, null);
        } catch (IOException e) {
            assertTrue(e.toString(), why.isInstance(e));
            return;
        }
        fail("accepted");
    }

    @Test public void aWrongPasswordOrADamagedFileIsFoundBeforeAnythingChanges() throws Exception {
        byte[] file = small(true);
        BackupFile.Info info = BackupFile.read(new ByteArrayInputStream(file), PASSWORD, null);
        assertEquals(5, info.created());
        assertEquals(3, info.app.getInt("rows"));
        assertFalse(info.hasInstagram());
        assertFalse(new String(file, StandardCharsets.ISO_8859_1).contains("private"));
        assertFalse(new String(file, StandardCharsets.ISO_8859_1).contains("manifest"));
        rejected(file, "a long passworD".toCharArray(), LibraryException.class);
        byte[] changed = file.clone();
        changed[file.length - 20] ^= 1;
        rejected(changed, PASSWORD, LibraryException.class);
        rejected(Arrays.copyOf(file, file.length - 1), PASSWORD, LibraryException.class);
        rejected(small(false), PASSWORD, EOFException.class);
        rejected("{\"settings\":{}} not a backup, but long enough to have a header".getBytes(), PASSWORD, LibraryException.class);
    }

    @Test public void whatCanShrinkShrinksAndPhotosAreNotTriedTwice() throws Exception {
        byte[] text = String.join("", Collections.nCopies(40_000, "the same words ")).getBytes();
        byte[] photo = new byte[600_000];
        new Random(1).nextBytes(photo);
        assertTrue(BackupZip.worthCompressing(new BufferedInputStream(new ByteArrayInputStream(text))));
        assertFalse(BackupZip.worthCompressing(new BufferedInputStream(new ByteArrayInputStream(photo))));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (BackupZip zip = BackupFile.create(out, PASSWORD, more -> { })) {
            zip.put(BackupFile.MANIFEST, 0, true, o -> o.write(BackupFile.manifest("test", 5)));
            zip.stream("app/files/text", 0, new ByteArrayInputStream(text));
            zip.stream("app/files/photo", 1_600_000_000_000L, new ByteArrayInputStream(photo));
            zip.text("app/end.json", "{}");
            zip.text(BackupFile.END, "{}");
        }
        assertTrue("size " + out.size(), out.size() < photo.length + 20_000);
        List<String> seen = new java.util.ArrayList<>();
        BackupFile.read(new ByteArrayInputStream(out.toByteArray()), PASSWORD, (name, time, in) -> {
            ByteArrayOutputStream back = new ByteArrayOutputStream();
            BackupZip.copy(in, back);
            assertArrayEquals(name, name.endsWith("text") ? text : photo, back.toByteArray());
            if (name.endsWith("photo")) assertEquals(1_600_000_000_000L, time);
            seen.add(name);
        });
        assertEquals(2, seen.size());
    }

    @Test public void theHalfFromInstagramArrivesUnchanged() throws Exception {
        file("ie_unsent_media/5.jpg", "picture");
        ByteArrayOutputStream pipe = new ByteArrayOutputStream();
        SideBackup ig = new SideBackup(app, true);
        try (BackupZip zip = new BackupZip(pipe, true, more -> { })) { ig.write(zip, ""); }
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new ByteArrayInputStream(pipe.toByteArray()));
        String last = null;
        boolean picture = false;
        for (java.util.zip.ZipEntry e; (e = in.getNextEntry()) != null; ) {
            last = e.getName();
            if (last.equals("files/ie_unsent_media/5.jpg")) picture = "picture".equals(SideBackup.text(in));
        }
        assertEquals("its list of what it has comes last: without it, it broke off", SideBackup.END, last);
        assertTrue(picture);
        assertNotNull(ig.report());
    }
}
