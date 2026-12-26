package ps.reso.instaeclipse.fullbackup;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes the entries of a full backup. What is compressed already (photos, videos) is stored as it
 * is: trying again costs time and saves nothing. A {@code raw} one compresses nothing: it only
 * crosses from Instagram to the app, which compresses while encrypting.
 */
final class BackupZip implements AutoCloseable {
    interface Body { void write(OutputStream out) throws IOException; }
    interface Progress { void bytes(long more) throws IOException; }

    private static final int SAMPLE = 64 * 1024;
    private final Sink sink;
    private final ZipOutputStream zip;
    private final boolean raw;
    private final Progress progress;

    BackupZip(OutputStream out, boolean raw, Progress progress) {
        sink = new Sink(out);
        zip = new ZipOutputStream(sink);
        this.raw = raw;
        this.progress = progress;
    }

    /** The destination failed (full, closed, cancelled): nothing after that makes sense. */
    boolean broken() { return sink.failed; }

    void put(String name, long time, boolean compress, Body body) throws IOException {
        zip.setLevel(compress && !raw ? Deflater.DEFAULT_COMPRESSION : Deflater.NO_COMPRESSION);
        ZipEntry entry = new ZipEntry(name);
        if (time > 0) entry.setTime(time);
        zip.putNextEntry(entry);
        try {
            body.write(new FilterOutputStream(zip) {
                @Override public void write(byte[] b, int off, int len) throws IOException {
                    zip.write(b, off, len);
                    count(len);
                }
                @Override public void write(int b) throws IOException { zip.write(b); count(1); }
                @Override public void close() { /* the archive goes on after this entry */ }
            });
        } finally {
            if (!sink.failed) zip.closeEntry();
        }
    }

    private void count(long n) throws IOException {
        try { progress.bytes(n); } catch (IOException stop) { sink.failed = true; throw stop; }
    }

    void text(String name, String text) throws IOException {
        put(name, 0, true, out -> out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    void file(String name, File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            stream(name, file.lastModified(), in);
        }
    }

    /** Copies {@code source}, compressed when its beginning says it is worth it. {@code source} stays open. */
    void stream(String name, long time, InputStream source) throws IOException {
        BufferedInputStream in = new BufferedInputStream(source, SAMPLE);
        boolean compress = !raw && worthCompressing(in);
        put(name, time, compress, out -> copy(in, out));
    }

    static boolean worthCompressing(BufferedInputStream in) throws IOException {
        in.mark(SAMPLE);
        byte[] sample = new byte[SAMPLE];
        int n = 0;
        for (int r; n < SAMPLE && (r = in.read(sample, n, SAMPLE - n)) > 0; ) n += r;
        in.reset();
        if (n == 0) return false;
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(sample, 0, n);
            deflater.finish();
            byte[] buffer = new byte[16 * 1024];
            long out = 0;
            while (!deflater.finished()) out += deflater.deflate(buffer);
            return out < n * 9L / 10;
        } finally {
            deflater.end();
        }
    }

    static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        for (int n; (n = in.read(buffer)) > 0; ) { out.write(buffer, 0, n); total += n; }
        return total;
    }

    @Override public void close() throws IOException { zip.close(); }

    /** Reads one entry without closing the archive it is in. */
    static InputStream entryOf(InputStream zip) {
        return new FilterInputStream(zip) {
            @Override public void close() { }
        };
    }

    private static final class Sink extends FilterOutputStream {
        volatile boolean failed;
        Sink(OutputStream out) { super(out); }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            try { out.write(b, off, len); } catch (IOException e) { failed = true; throw e; }
        }
        @Override public void write(int b) throws IOException {
            try { out.write(b); } catch (IOException e) { failed = true; throw e; }
        }
    }
}
