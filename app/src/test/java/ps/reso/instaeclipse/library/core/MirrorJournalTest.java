package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.List;

/** Process death between "queued" and "stored" must not lose the queued messages. */
public class MirrorJournalTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static MirrorOfferQueue.Entry e(String item, String text) {
        return MirrorOfferQueue.entry("1", "9", item, "{\"item_id\":\"" + item + "\",\"text\":\"" + text + "\"}");
    }

    @Test public void pendingSurvivesARestartAndNewestJsonWins() throws Exception {
        File f = new File(folder.getRoot(), "j");
        MirrorJournal j = new MirrorJournal(f);
        j.append(Arrays.asList(e("10", "a"), e("11", "b")));
        j.append(Arrays.asList(e("10", "edited")));
        // "Restart": a fresh queue is rebuilt from the file.
        MirrorOfferQueue q = new MirrorOfferQueue();
        assertEquals(2, q.restore(new MirrorJournal(f).load()));
        List<MirrorOfferQueue.Entry> batch = q.batches().get(0);
        assertEquals("10", batch.get(0).itemId);
        assertTrue(batch.get(0).json.contains("edited"));
        assertEquals("11", batch.get(1).itemId);
    }

    @Test public void tornTailKeepsEveryCompleteRecord() throws Exception {
        File f = new File(folder.getRoot(), "j");
        MirrorJournal j = new MirrorJournal(f);
        j.append(Arrays.asList(e("10", "a"), e("11", "b"), e("12", "c")));
        long full = f.length();
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            raf.setLength(full - 7); // died while writing the last record
        }
        List<MirrorOfferQueue.Entry> back = new MirrorJournal(f).load();
        assertEquals(2, back.size());
        assertEquals("11", back.get(1).itemId);
    }

    @Test public void corruptRecordStopsReplayInsteadOfInventingData() throws Exception {
        File f = new File(folder.getRoot(), "j");
        MirrorJournal j = new MirrorJournal(f);
        j.append(Arrays.asList(e("10", "a")));
        long first = f.length();
        j.append(Arrays.asList(e("11", "b")));
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            raf.seek(first + 10);
            raf.write(0x7f); // flipped byte inside the second payload
        }
        List<MirrorOfferQueue.Entry> back = new MirrorJournal(f).load();
        assertEquals(1, back.size());
        assertEquals("10", back.get(0).itemId);
    }

    @Test public void rewriteAndResetFollowTheQueue() throws Exception {
        File f = new File(folder.getRoot(), "j");
        MirrorJournal j = new MirrorJournal(f);
        j.append(Arrays.asList(e("10", "a"), e("11", "b")));
        j.rewrite(Arrays.asList(e("11", "b")));
        assertEquals(1, j.load().size());
        j.reset();
        assertEquals(0, j.load().size());
        assertEquals(0, j.size());
    }

    @Test public void missingFileIsEmpty() {
        assertEquals(0, new MirrorJournal(new File(folder.getRoot(), "none")).load().size());
    }
}
