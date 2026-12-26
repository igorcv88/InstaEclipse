package ps.reso.instaeclipse.utils.ghost;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import ps.reso.instaeclipse.library.core.MirrorMessage;
import ps.reso.instaeclipse.utils.ghost.UnsentLog.Outcome;
import ps.reso.instaeclipse.xposedcompat.AndroidAppHelper;

/** The per-account SQLite history with 1.0.0's own messages, saved media, limits and backup. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class UnsentLogStoreTest {
    private static final String ME = "111", OTHER = "222", THREAD = "340282366841710300949128100000000000001";
    private Application app;

    @Before public void open() {
        app = ApplicationProvider.getApplicationContext();
        AndroidAppHelper.setCurrentApplication(app);
        UnsentLog.closeForTest();
        app.deleteDatabase("ie_unsent.db");
    }

    @After public void close() {
        UnsentLog.closeForTest();
        app.deleteDatabase("ie_unsent.db");
    }

    private static MirrorMessage message(String item, String sender, String text) throws Exception {
        return MirrorMessage.parseVerifiedScope(ME, THREAD, new JSONObject().put("item_id", item).put("user_id", sender)
                .put("item_type", "text").put("text", text).put("timestamp", 1_700_000_000_000_000L).toString());
    }

    private static List<String> texts() {
        List<String> out = new ArrayList<>();
        for (UnsentLog.Entry e : UnsentLog.page(ME, THREAD, Long.MAX_VALUE, 200)) out.add(e.text);
        Collections.reverse(out);
        return out;
    }

    @Test public void ownMessagesAreListedOnlyWhenSaidToBeOwn() throws Exception {
        assertEquals(Outcome.inserted, UnsentLog.record(message("1", OTHER, "theirs"), 10));
        assertEquals(Outcome.invalid_scope, UnsentLog.record(message("2", ME, "mine"), 11));
        assertEquals(Outcome.invalid_scope, UnsentLog.record(message("3", OTHER, "wrong"), 12, true));
        assertEquals(Outcome.inserted, UnsentLog.record(message("2", ME, "mine"), 11, true));
        assertEquals(Outcome.already_present, UnsentLog.record(message("2", ME, "mine"), 13, true));
        List<UnsentLog.Entry> all = UnsentLog.page(ME, THREAD, Long.MAX_VALUE, 10);
        assertEquals(2, all.size());
        assertTrue(all.get(0).own);
        assertFalse(all.get(1).own);
        // An own message is never put back into the chat.
        List<UnsentLog.Restorable> back = UnsentLog.restorable(ME, THREAD, 10);
        assertEquals(1, back.size());
        assertEquals("1", back.get(0).item());
    }

    @Test public void aSavedFileBelongsToItsEntry() throws Exception {
        UnsentLog.record(message("1", OTHER, "photo"), 10);
        assertTrue(UnsentLog.attach("1", "1.jpg"));
        assertEquals("1.jpg", UnsentLog.page(ME, THREAD, Long.MAX_VALUE, 10).get(0).media);
        assertFalse("the entry is gone", UnsentLog.attach("9", "9.jpg"));
    }

    @Test public void aFileTwoAccountsShareStaysUntilBothEntriesAreGone() throws Exception {
        String second = "333";
        UnsentLog.record(message("1", OTHER, "photo"), 10);
        UnsentLog.record(MirrorMessage.parseVerifiedScope(second, THREAD, new JSONObject().put("item_id", "1")
                .put("user_id", OTHER).put("item_type", "text").put("text", "photo")
                .put("timestamp", 1_700_000_000_000_000L).toString()), 10);
        java.io.File file = new java.io.File(app.getFilesDir(), "ie_unsent_media/1.jpg");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        java.nio.file.Files.write(file.toPath(), new byte[]{1});
        assertTrue(UnsentLog.attach("1", "1.jpg"));
        assertTrue(UnsentLog.delete(ME, null));
        assertTrue("the other account still has it", file.isFile());
        UnsentLog.Entry left = UnsentLog.page(second, THREAD, Long.MAX_VALUE, 10).get(0);
        assertEquals(UnsentLog.RemovalResult.REMOVED, UnsentLog.removeEntry(left, second));
        assertFalse(file.exists());
    }

    @Test public void theForksHistoryIsKeptWhenTheTableGrows() throws Exception {
        SQLiteDatabase old = app.openOrCreateDatabase("ie_unsent.db", Context.MODE_PRIVATE, null);
        old.execSQL("CREATE TABLE history (n INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT NOT NULL,"
                + " thread TEXT NOT NULL, item TEXT NOT NULL, sender TEXT NOT NULL, event INTEGER NOT NULL,"
                + " sent_us INTEGER NOT NULL, kind TEXT NOT NULL, body TEXT NOT NULL, json TEXT)");
        old.execSQL("CREATE UNIQUE INDEX verified ON history(account,thread,item,sender)"
                + " WHERE account<>'' AND sender<>'' AND thread<>'' AND item<>''");
        for (int i = 0; i < 1500; i++) old.execSQL("INSERT INTO history(account,thread,item,sender,event,sent_us,kind,body)"
                + " VALUES(?,?,?,?,?,0,'text',?)", new Object[]{ME, THREAD, "i" + i, OTHER, i, "m" + i});
        old.setVersion(2);
        old.close();
        UnsentLog.cleanUp(ME); // default settings: neither a limit nor an age
        assertEquals("nothing is dropped by the update", 1500, UnsentLog.exportRows().length());
        assertEquals("m1499", UnsentLog.page(ME, THREAD, Long.MAX_VALUE, 1).get(0).text);
    }

    @Test public void aBackupGoesBackInWithoutDuplicatesOrLosses() throws Exception {
        UnsentLog.record(message("1", OTHER, "a"), 10);
        UnsentLog.record(message("2", ME, "b"), 11, true);
        JSONArray backup = UnsentLog.exportRows();
        assertEquals("already there", 0, UnsentLog.importRows(backup));

        UnsentLog.closeForTest();
        app.deleteDatabase("ie_unsent.db");
        UnsentLog.record(message("3", OTHER, "on the phone"), 20);
        assertEquals(2, UnsentLog.importRows(backup));
        assertEquals(3, texts().size());
        assertTrue(texts().containsAll(Arrays.asList("a", "b", "on the phone")));
        assertEquals("Instagram's own message comes along", 2, UnsentLog.restorable(ME, THREAD, 10).size());
        for (UnsentLog.Restorable r : UnsentLog.restorable(ME, THREAD, 10)) assertTrue(r.json().contains("item_id"));
    }

    @Test public void anOldBackupWithoutAccountsIsKeptApart() throws Exception {
        JSONArray old = new JSONArray().put(new JSONObject().put("t", 5).put("th", THREAD).put("m", "legacy"));
        assertEquals(1, UnsentLog.importRows(old));
        assertEquals("restoring twice adds nothing", 0, UnsentLog.importRows(old));
        assertTrue("never shown as this account's", texts().isEmpty());
        assertEquals(1, UnsentLog.unassignedCount());
    }
}
