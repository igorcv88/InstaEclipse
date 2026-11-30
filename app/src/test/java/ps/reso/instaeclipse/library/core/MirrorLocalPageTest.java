package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.List;

/** Answering Instagram's own older-page request from the mirror (native history, offline). */
public class MirrorLocalPageTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private static final long T0 = 1_700_000_000_000_000L;

    private MessageMirror filled(int n) throws Exception {
        MessageMirror m = new MessageMirror(new JdbcSql(folder.newFile("m.db")), () -> 1L);
        List<MirrorMessage> batch = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = String.format("%05d", i);
            batch.add(MirrorMessage.parse("1", "9", "{\"item_id\":\"" + id + "\",\"item_type\":\"text\",\"user_id\":\"7\","
                    + "\"timestamp\":" + (T0 + i * 1_000_000L) + ",\"text\":\"m" + i + "\"}"));
            if (batch.size() == MessageMirror.MAX_BATCH) { m.upsert("1", "9", batch); batch = new ArrayList<>(); }
        }
        if (!batch.isEmpty()) m.upsert("1", "9", batch);
        return m;
    }

    @Test public void pageIsStrictlyOlderThanTheBoundaryNewestFirst() throws Exception {
        MessageMirror m = filled(50);
        MessageMirror.LocalPage p = m.pageBefore("1", "9", "00030", 10);
        assertTrue(p.boundaryKnown);
        assertTrue(p.more);
        assertEquals(10, p.rows.size());
        assertEquals("00029", p.rows.get(0).itemId);
        assertEquals("00020", p.rows.get(9).itemId);
    }

    @Test public void walkingPagesReachesTheStartWithoutGapsOrDuplicates() throws Exception {
        MessageMirror m = filled(437);
        String boundary = "00436";
        List<String> seen = new ArrayList<>();
        MessageMirror.LocalPage p;
        do {
            p = m.pageBefore("1", "9", boundary, 20);
            for (MessageMirror.Row r : p.rows) seen.add(r.itemId);
            if (!p.rows.isEmpty()) boundary = p.rows.get(p.rows.size() - 1).itemId;
        } while (p.more);
        assertEquals(436, seen.size());
        for (int i = 0; i < seen.size(); i++) assertEquals(String.format("%05d", 435 - i), seen.get(i));
    }

    @Test public void unknownBoundaryAnswersNothing() throws Exception {
        MessageMirror m = filled(5);
        MessageMirror.LocalPage p = m.pageBefore("1", "9", "99999", 10);
        assertFalse(p.boundaryKnown);
        assertTrue(p.rows.isEmpty());
        // Another account or thread never shares a boundary.
        assertFalse(m.pageBefore("2", "9", "00004", 10).boundaryKnown);
        assertFalse(m.pageBefore("1", "8", "00004", 10).boundaryKnown);
    }

    @Test public void unsentMessagesAreNotServedBackAsLive() throws Exception {
        MessageMirror m = filled(10);
        m.markUnsent("1", "9", "00007");
        MessageMirror.LocalPage p = m.pageBefore("1", "9", "00009", 3);
        assertEquals("00008", p.rows.get(0).itemId);
        assertEquals("00006", p.rows.get(1).itemId);
        assertEquals("00005", p.rows.get(2).itemId);
        assertTrue(p.more);
    }

    @Test public void startOfConversationHasNoMore() throws Exception {
        MessageMirror m = filled(3);
        MessageMirror.LocalPage p = m.pageBefore("1", "9", "00002", 10);
        assertEquals(2, p.rows.size());
        assertFalse(p.more);
    }
}
