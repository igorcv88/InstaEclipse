package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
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

public class MessageMirrorTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private long now = 1_000L;

    private MessageMirror mirror(File db) {
        return new MessageMirror(new JdbcSql(db), () -> now);
    }

    private static String json(String id, String type, String text, long micros) {
        return "{\"item_id\":\"" + id + "\",\"item_type\":\"" + type + "\",\"user_id\":\"7\",\"timestamp\":" + micros
                + (text == null ? "" : ",\"text\":\"" + text + "\"") + ",\"client_context\":\"c" + id + "\"}";
    }

    private static MirrorMessage msg(String account, String thread, String id, String type, String text, long micros) {
        return MirrorMessage.parse(account, thread, json(id, type, text, micros));
    }

    @Test public void everyItemTypeIsKeptInOrder() throws Exception {
        MessageMirror m = mirror(folder.newFile("a.db"));
        MessageMirror.Upsert r = m.upsert("1", "9", Arrays.asList(
                msg("1", "9", "30", "reaction", null, 1_700_000_003_000_000L),
                msg("1", "9", "10", "text", "oi", 1_700_000_001_000_000L),
                msg("1", "9", "20", "action_log", null, 1_700_000_002_000_000L),
                msg("1", "9", "40", "xma_reel_share", null, 1_700_000_004_000_000L)));
        assertEquals(4, r.inserted);
        List<MessageMirror.Row> rows = m.thread("1", "9");
        assertEquals(Arrays.asList("10", "20", "30", "40"), ids(rows));
        assertEquals("oi", rows.get(0).text);
        assertEquals(json("10", "text", "oi", 1_700_000_001_000_000L), rows.get(0).json);
    }

    @Test public void sameJsonIsUnchangedAndEditUpdatesInPlace() throws Exception {
        MessageMirror m = mirror(folder.newFile("b.db"));
        m.upsert("1", "9", Collections.singletonList(msg("1", "9", "10", "text", "oi", 5L * 1_000_000_000_000L)));
        MessageMirror.Upsert again = m.upsert("1", "9",
                Collections.singletonList(msg("1", "9", "10", "text", "oi", 5L * 1_000_000_000_000L)));
        assertEquals(1, again.unchanged);
        now = 2_000L;
        MessageMirror.Upsert edit = m.upsert("1", "9",
                Collections.singletonList(msg("1", "9", "10", "text", "olá", 5L * 1_000_000_000_000L)));
        assertEquals(1, edit.updated);
        MessageMirror.Row row = m.thread("1", "9").get(0);
        assertEquals("olá", row.text);
        assertEquals(2_000L, row.editedAt);
    }

    @Test public void nothingIsEverDeletedByLaterPages() throws Exception {
        MessageMirror m = mirror(folder.newFile("c.db"));
        m.upsert("1", "9", Arrays.asList(msg("1", "9", "10", "text", "a", 1_000_000_000_000_000L),
                msg("1", "9", "11", "text", "b", 1_000_000_001_000_000L)));
        // Instagram later shows only one of them (the other was unsent or pruned).
        m.upsert("1", "9", Collections.singletonList(msg("1", "9", "11", "text", "b", 1_000_000_001_000_000L)));
        assertEquals(2, m.thread("1", "9").size());
    }

    @Test public void scopeIsIsolated() throws Exception {
        MessageMirror m = mirror(folder.newFile("d.db"));
        MessageMirror.Upsert r = m.upsert("1", "9", Arrays.asList(
                msg("1", "9", "10", "text", "mine", 1_000_000_000_000_000L),
                msg("2", "9", "11", "text", "other account", 1_000_000_000_000_000L),
                msg("1", "8", "12", "text", "other thread", 1_000_000_000_000_000L)));
        assertEquals(1, r.inserted);
        assertEquals(2, r.refused);
        assertTrue(m.thread("1", "8").isEmpty());
        assertTrue(m.thread("2", "9").isEmpty());
    }

    @Test public void survivesReopenAndListsThreads() throws Exception {
        File db = folder.newFile("e.db");
        MessageMirror first = mirror(db);
        first.upsert("1", "9", Collections.singletonList(msg("1", "9", "10", "text", "a", 1_000_000_000_000_000L)));
        first.describeThread("1", "9", "Ana", "{\"7\":\"ana\"}");
        first.describeThread("1", "9", null, null);
        MessageMirror reopened = mirror(db);
        assertEquals(1, reopened.thread("1", "9").size());
        List<MessageMirror.ThreadSummary> threads = reopened.threads();
        assertEquals(1, threads.size());
        assertEquals("Ana", threads.get(0).title);
        assertEquals(1, threads.get(0).count);
        assertEquals("a", threads.get(0).lastText);
        assertEquals("{\"7\":\"ana\"}", reopened.participants("1", "9"));
    }

    @Test public void parseRefusesForeignOrBrokenJson() {
        assertNull(MirrorMessage.parse("1", "9", "{not json"));
        assertNull(MirrorMessage.parse("1", "9", "{\"item_type\":\"text\"}"));
        assertNull(MirrorMessage.parse("1", "9", "{\"item_id\":\"5\",\"thread_id\":\"8\"}"));
        assertNull(MirrorMessage.parse("", "9", json("5", "text", "x", 1)));
        MirrorMessage seconds = MirrorMessage.parse("1", "9", "{\"item_id\":\"5\",\"timestamp\":1700000000}");
        assertNotNull(seconds);
        assertEquals(1_700_000_000_000_000L, seconds.timestampMicros);
        assertEquals("unknown", seconds.itemType);
    }

    @Test(expected = IllegalArgumentException.class)
    public void oversizedBatchIsRefused() throws Exception {
        MessageMirror m = mirror(folder.newFile("f.db"));
        List<MirrorMessage> many = new ArrayList<>();
        for (int i = 0; i <= MessageMirror.MAX_BATCH; i++) many.add(msg("1", "9", "" + (i + 1), "text", "x", 1));
        m.upsert("1", "9", many);
    }

    @Test public void compressionRoundTrips() {
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 2000; i++) big.append("ação ").append(i);
        assertEquals(big.toString(), MessageMirror.inflate(MessageMirror.deflate(big.toString())));
    }

    private static List<String> ids(List<MessageMirror.Row> rows) {
        List<String> out = new ArrayList<>();
        for (MessageMirror.Row r : rows) out.add(r.itemId);
        return out;
    }
}
