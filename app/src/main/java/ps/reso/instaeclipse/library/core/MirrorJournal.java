package ps.reso.instaeclipse.library.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Instagram-process checkpoint of the mirror queue: every queued message JSON is appended here
 * before it is offered, and the file is emptied once the module answered for everything. After a
 * process death the pending messages are re-queued, so a crash between "seen" and "stored" loses
 * nothing. Lives in Instagram's no-backup directory (the same content Instagram already caches).
 *
 * <p>Record: {@code int length, bytes payload, int crc32(payload)}; payload holds four
 * length-prefixed UTF-8 strings (account, thread, item, json). A torn or corrupt tail (the process
 * died mid-write) ends the replay; every complete record before it is recovered. Later records of
 * the same item replace earlier ones.</p>
 */
public final class MirrorJournal {
    /** Above this size the journal is rewritten from the queue's pending snapshot. */
    public static final long COMPACT_BYTES = 4L << 20;
    private static final int MAX_RECORD = 4 * MirrorMessage.MAX_JSON_CHARS + 4096;

    private final File file;

    public MirrorJournal(File file) { this.file = file; }

    public synchronized void append(Collection<MirrorOfferQueue.Entry> entries) throws IOException {
        if (entries.isEmpty()) return;
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file, true)))) {
            for (MirrorOfferQueue.Entry e : entries) write(out, e);
        }
    }

    /** Replaces the journal with exactly {@code entries} (atomic rename). */
    public synchronized void rewrite(Collection<MirrorOfferQueue.Entry> entries) throws IOException {
        if (entries.isEmpty()) {
            reset();
            return;
        }
        File tmp = new File(file.getPath() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp, false)))) {
            for (MirrorOfferQueue.Entry e : entries) write(out, e);
        }
        if (!tmp.renameTo(file)) {
            if (!file.delete() || !tmp.renameTo(file)) throw new IOException("journal rename");
        }
    }

    public synchronized void reset() {
        if (file.exists() && !file.delete()) {
            try (FileOutputStream truncate = new FileOutputStream(file, false)) {
                truncate.getFD().sync();
            } catch (IOException ignored) {
                // Worst case the next start re-offers what was already stored: the module answers unchanged.
            }
        }
    }

    public synchronized long size() { return file.length(); }

    /** Every complete record, newest JSON per item, in first-seen order. */
    public synchronized List<MirrorOfferQueue.Entry> load() {
        LinkedHashMap<String, MirrorOfferQueue.Entry> byKey = new LinkedHashMap<>();
        if (!file.isFile()) return new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            while (true) {
                int length;
                try {
                    length = in.readInt();
                } catch (EOFException end) {
                    break;
                }
                if (length <= 0 || length > MAX_RECORD) break;
                byte[] payload = new byte[length];
                in.readFully(payload);
                int crc = in.readInt();
                CRC32 check = new CRC32();
                check.update(payload);
                if ((int) check.getValue() != crc) break;
                MirrorOfferQueue.Entry e = parse(payload);
                if (e == null) break;
                byKey.put(e.key(), e);
            }
        } catch (IOException | RuntimeException torn) {
            // A torn tail: keep what was read.
        }
        return new ArrayList<>(byKey.values());
    }

    private static void write(DataOutputStream out, MirrorOfferQueue.Entry e) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(e.json.length() + 64);
        DataOutputStream payload = new DataOutputStream(bytes);
        for (String s : new String[] {e.accountKey, e.threadKey, e.itemId, e.json}) {
            byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
            payload.writeInt(utf8.length);
            payload.write(utf8);
        }
        payload.flush();
        byte[] data = bytes.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(data);
        out.writeInt(data.length);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }

    private static MirrorOfferQueue.Entry parse(byte[] payload) throws IOException {
        DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(payload));
        String[] parts = new String[4];
        for (int i = 0; i < 4; i++) {
            int n = in.readInt();
            if (n < 0 || n > payload.length) return null;
            byte[] utf8 = new byte[n];
            in.readFully(utf8);
            parts[i] = new String(utf8, StandardCharsets.UTF_8);
        }
        if (!ImportRequest.validKey(parts[0]) || !ImportRequest.validKey(parts[1])
                || !ImportRequest.validKey(parts[2]) || parts[3].isEmpty()) return null;
        return MirrorOfferQueue.entry(parts[0], parts[1], parts[2], parts[3]);
    }
}
