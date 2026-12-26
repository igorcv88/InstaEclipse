package ps.reso.instaeclipse.fullbackup;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;

/**
 * The app's end of the pipe to Instagram. Instagram can be frozen or closed at any moment, and a
 * plain read or write would then wait for good, even after the stream was closed: these wait in short
 * turns, and ask in between whether waiting still makes sense.
 */
final class PipeStreams {
    /** Throws when the wait has to end. {@code idle}: awake time since the other side last moved. */
    interface Patience { void check(long idle) throws IOException; }

    private static final int TURN_MS = 500;
    /** A pipe that says it is ready takes this much without blocking (PIPE_BUF). */
    private static final int SAFE_WRITE = 4096;

    private PipeStreams() { }

    private static void await(ParcelFileDescriptor pipe, int what, Patience patience) throws IOException {
        long since = android.os.SystemClock.uptimeMillis();
        StructPollfd poll = new StructPollfd();
        poll.fd = pipe.getFileDescriptor();
        poll.events = (short) what;
        while (true) {
            patience.check(android.os.SystemClock.uptimeMillis() - since);
            try {
                // Also "ready" when the other end is closed: the read or write then says so.
                if (Os.poll(new StructPollfd[]{poll}, TURN_MS) > 0) return;
            } catch (ErrnoException e) {
                if (e.errno != OsConstants.EINTR) throw new IOException(e);
            }
        }
    }

    static InputStream input(ParcelFileDescriptor pipe, Patience patience) {
        return new InputStream() {
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (len == 0) return 0;
                await(pipe, OsConstants.POLLIN, patience);
                try {
                    int n = Os.read(pipe.getFileDescriptor(), b, off, len);
                    return n == 0 ? -1 : n;
                } catch (ErrnoException e) { throw new IOException(e); }
            }
            @Override public void close() throws IOException { pipe.close(); }
        };
    }

    static OutputStream output(ParcelFileDescriptor pipe, Patience patience) {
        return new OutputStream() {
            @Override public void write(int b) throws IOException { write(new byte[]{(byte) b}, 0, 1); }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                while (len > 0) {
                    await(pipe, OsConstants.POLLOUT, patience);
                    try {
                        int n = Os.write(pipe.getFileDescriptor(), b, off, Math.min(len, SAFE_WRITE));
                        off += n;
                        len -= n;
                    } catch (ErrnoException e) {
                        if (e.errno == OsConstants.EINTR) continue;
                        throw new IOException(e);
                    } catch (InterruptedIOException e) { throw new IOException(e); }
                }
            }
            @Override public void close() throws IOException { pipe.close(); }
        };
    }
}
