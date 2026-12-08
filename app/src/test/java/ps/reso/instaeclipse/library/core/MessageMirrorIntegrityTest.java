package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Integrity of the offline mirror: nothing known is lost, nothing of another scope leaks in. */
public class MessageMirrorIntegrityTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private long now = 1_000L;

    private MessageMirror mirror(File db) { return new MessageMirror(new JdbcSql(db), () -> now); }

    private static String full(String id, String text, long micros) {
        return "{\"item_id\":\"" + id + "\",\"item_type\":\"text\",\"user_id\":\"7\",\"timestamp\":" + micros
                + ",\"text\":\"" + text + "\"}";
    }

    private static MirrorMessage parse(String json) { return MirrorMessage.parse("1", "9", json); }

    @Test public void version2MigrationPreservesUnsentRowsAndRevisions() throws Exception {
        File db = folder.newFile("v2.db");
        MessageMirror original = mirror(db);
        original.upsert("1", "9", Collections.singletonList(parse(full("10", "original", 1L))));
        assertTrue(original.markUnsent("1", "9", "10"));
        try (JdbcSql legacy = new JdbcSql(db)) {
            legacy.exec("DROP TABLE unsent_events");
            legacy.setUserVersion(2);
        }
        MessageMirror migrated = mirror(db);
        assertEquals(now, migrated.thread("1", "9").get(0).unsentAt);
        assertEquals(1, migrated.revisions("1", "9", "10").size());
        assertTrue(migrated.recordIncomingUnsent("1", "9", "11", "7"));
    }

    @Test public void incomingUnsendBeforeFirstOfferSurvivesReopenAndLaterObservations() throws Exception {
        File db = folder.newFile("unsent-first.db");
        MessageMirror before = mirror(db);
        assertFalse(before.recordIncomingUnsent("1", "9", "10", "1"));
        assertTrue(before.recordIncomingUnsent("1", "9", "10", "7"));
        now += 5_000L;
        MessageMirror after = mirror(db);
        after.upsert("1", "9", Collections.singletonList(parse(full("10", "first", 1L))));
        after.upsert("1", "9", Collections.singletonList(parse(full("10", "later", 1L))));
        assertEquals(1_000L, after.thread("1", "9").get(0).unsentAt);
        assertEquals(1, after.deleteThread("1", "9"));
        after.upsert("1", "9", Collections.singletonList(parse(full("10", "resynced", 1L))));
        assertEquals(0L, after.thread("1", "9").get(0).unsentAt);
    }

    @Test public void unsentEventCannotMarkTheSameIdFromAnotherSenderOrAccount() throws Exception {
        MessageMirror m = mirror(folder.newFile("unsent-scope.db"));
        assertTrue(m.recordIncomingUnsent("1", "9", "10", "8"));
        assertTrue(m.recordIncomingUnsent("2", "9", "10", "7"));
        m.upsert("1", "9", Collections.singletonList(parse(full("10", "first", 1L))));
        assertEquals(0L, m.thread("1", "9").get(0).unsentAt);
    }

    @Test public void incompleteRepresentationNeverReplacesAComplete() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        m.upsert("1", "9", Collections.singletonList(parse(full("10", "oi", 1_700_000_000_000_000L))));
        // A later copy without sender and timestamp (e.g. a thin row model).
        String thin = "{\"item_id\":\"10\",\"item_type\":\"text\"}";
        MessageMirror.Upsert r = m.upsert("1", "9", Collections.singletonList(parse(thin)));
        assertEquals(1, r.partial);
        MessageMirror.Row row = m.thread("1", "9").get(0);
        assertEquals(full("10", "oi", 1_700_000_000_000_000L), row.json);
        assertEquals("oi", row.text);
        // The thin copy is not lost either: it is kept as a revision.
        assertEquals(2, m.revisions("1", "9", "10").size());
    }

    @Test public void everyDistinctVersionIsKeptAsARevision() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        long t = 1_700_000_000_000_000L;
        for (String text : new String[] {"a", "b", "a", "b", "c"}) {
            now++;
            m.upsert("1", "9", Collections.singletonList(parse(full("10", text, t))));
        }
        List<String> revisions = m.revisions("1", "9", "10");
        assertEquals(3, revisions.size());
        assertTrue(m.thread("1", "9").get(0).json.contains("\"c\""));
    }

    @Test public void statusIsReportedPerItemAndInvalidIsRejected() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        List<MirrorMessage> page = new ArrayList<>();
        page.add(parse(full("10", "a", 1L)));
        page.add(null);                                        // could not be parsed
        page.add(MirrorMessage.parse("1", "8", full("11", "b", 1L))); // another thread
        page.add(parse(full("10", "a", 1L)));                   // duplicate in the same page
        MessageMirror.Upsert r = m.upsert("1", "9", page);
        assertArrayEquals(new byte[] {MirrorOfferQueue.Ack.STORED, MirrorOfferQueue.Ack.REJECTED,
                MirrorOfferQueue.Ack.REJECTED, MirrorOfferQueue.Ack.STORED}, r.status);
        assertEquals(1, r.inserted);
        assertEquals(1, r.unchanged);
        assertEquals(2, r.refused);
    }

    @Test public void version1DatabaseIsMigratedWithoutLosingRows() throws Exception {
        File db = folder.newFile("v1.db");
        JdbcSql sql = new JdbcSql(db);
        sql.inTransaction(() -> {
            sql.exec("CREATE TABLE messages(account_key TEXT NOT NULL, thread_key TEXT NOT NULL, item_id TEXT NOT NULL,"
                    + "client_context TEXT, sender_id TEXT, item_type TEXT NOT NULL,"
                    + "timestamp_us INTEGER NOT NULL, text TEXT, json BLOB NOT NULL, json_sha TEXT NOT NULL,"
                    + "first_seen INTEGER NOT NULL, updated_at INTEGER NOT NULL, edited_at INTEGER,"
                    + "PRIMARY KEY(account_key, thread_key, item_id))");
            sql.exec("CREATE TABLE threads(account_key TEXT NOT NULL, thread_key TEXT NOT NULL, title TEXT,"
                    + " participants_json TEXT, updated_at INTEGER NOT NULL, PRIMARY KEY(account_key, thread_key))");
            String json = full("10", "antigo", 5L);
            sql.insert("INSERT INTO messages VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)", "1", "9", "10", null, "7", "text",
                    5L, "antigo", MessageMirror.deflate(json), MessageMirror.sha256(json), 1L, 1L, null);
            sql.setUserVersion(1);
            return null;
        });
        MessageMirror m = mirror(db);
        MessageMirror.Row row = m.thread("1", "9").get(0);
        assertEquals("antigo", row.text);
        assertEquals(0, row.unsentAt);
        // The new revision table works on migrated rows.
        m.upsert("1", "9", Collections.singletonList(parse(full("10", "novo", 5L))));
        assertEquals(2, m.revisions("1", "9", "10").size());
    }

    @Test public void pagesWalkTheWholeThreadThroughTheIndexWithoutGaps() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        int total = 2_500;
        List<MirrorMessage> batch = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            // Same timestamp for neighbours: ordering must still be total (item id breaks ties).
            batch.add(parse(full(String.format("%06d", i), "m" + i, 1_000L + i / 3)));
            if (batch.size() == MessageMirror.MAX_BATCH) { m.upsert("1", "9", batch); batch.clear(); }
        }
        if (!batch.isEmpty()) m.upsert("1", "9", batch);
        List<String> seen = new ArrayList<>();
        MessageMirror.Cursor cursor = null;
        while (true) {
            List<MessageMirror.Row> page = m.olderPage("1", "9", cursor, 300);
            if (page.isEmpty()) break;
            for (MessageMirror.Row r : page) seen.add(r.itemId);
            cursor = MessageMirror.Cursor.of(page.get(page.size() - 1));
        }
        assertEquals(total, seen.size());
        assertEquals(String.format("%06d", total - 1), seen.get(0));
        assertEquals(String.format("%06d", 0), seen.get(total - 1));
        assertEquals(total, m.count("1", "9"));
        assertTrue("paging must use the order index", m.explainOlderPage().contains("messages_order"));
    }

    @Test public void deletingAConversationRemovesOnlyThatConversation() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        m.upsert("1", "9", Collections.singletonList(parse(full("10", "a", 1L))));
        m.upsert("1", "8", Collections.singletonList(MirrorMessage.parse("1", "8", full("11", "b", 1L))));
        m.upsert("2", "9", Collections.singletonList(MirrorMessage.parse("2", "9", full("12", "c", 1L))));
        m.describeThread("1", "9", "Ana", null);
        assertEquals(1, m.deleteThread("1", "9"));
        assertEquals(0, m.count("1", "9"));
        assertNull(m.title("1", "9"));
        assertEquals(0, m.revisions("1", "9", "10").size());
        assertEquals(1, m.count("1", "8"));
        assertEquals(1, m.count("2", "9"));
    }

    @Test public void accountsNeverSeeEachOthersThreads() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        m.upsert("1", "9", Collections.singletonList(parse(full("10", "a", 1L))));
        m.upsert("2", "9", Collections.singletonList(MirrorMessage.parse("2", "9", full("10", "outra", 1L))));
        assertEquals("a", m.thread("1", "9").get(0).text);
        assertEquals("outra", m.thread("2", "9").get(0).text);
        List<MessageMirror.ThreadSummary> mine = m.threads("1");
        assertEquals(1, mine.size());
        assertEquals("1", mine.get(0).accountKey);
    }

    @Test public void unsentIsRecordedAndTheContentKept() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        m.upsert("1", "9", Collections.singletonList(parse(full("10", "a", 1L))));
        now = 5_000L;
        assertTrue(m.markUnsent("1", "9", "10"));
        assertFalse(m.markUnsent("1", "9", "missing"));
        MessageMirror.Row row = m.thread("1", "9").get(0);
        assertEquals(5_000L, row.unsentAt);
        assertEquals("a", row.text);
    }

    @Test public void coverageCountsWhatIsActuallyStored() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        m.upsert("1", "9", Arrays.asList(parse(full("10", "a", 1_700_000_000_000_003L)), parse(full("11", "b", 1_700_000_000_000_001L))));
        Map<String, Long> c = m.coverage("1", "9");
        assertEquals(Long.valueOf(2), c.get("messages"));
        assertEquals(Long.valueOf(1_700_000_000_000_001L), c.get("oldest_us"));
        assertEquals(Long.valueOf(1_700_000_000_000_003L), c.get("newest_us"));
    }
}
