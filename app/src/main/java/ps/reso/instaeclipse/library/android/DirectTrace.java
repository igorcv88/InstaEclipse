package ps.reso.instaeclipse.library.android;

import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import ps.reso.instaeclipse.library.core.DirectProgress;

/** Opt-in logcat trace. No IDs, URLs, content or paths are emitted. */
public final class DirectTrace {
    static final String TAG = "IEDirectTrace";
    static final DirectProgress PROGRESS = DirectTrace::event;

    private DirectTrace() {}

    public static void event(String account, String thread, String part, String stage, String detail) {
        if (!enabled()) return;
        Log.d(TAG, "thread=" + alias(account, thread) + " part=" + alias(account, thread, part)
                + " stage=" + stage + " " + detail);
    }

    static void summary(String stage, String detail) {
        if (enabled()) Log.d(TAG, "stage=" + stage + " " + detail);
    }

    /** The counts of glass message bubbles, for the test script. */
    public static void glass(String status) { summary("glass", status); }

    public static boolean enabled() {
        return Log.isLoggable(TAG, Log.DEBUG);
    }

    /** Why an install failed: type, message (class or member names) and cause, for the release log. */
    static String reason(Throwable failure) {
        Throwable cause = failure.getCause();
        return cause == null || cause == failure ? failure.toString() : failure + " <- " + cause;
    }

    static String alias(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            // Keep aliases consistent in the host and companion during the same test day.
            digest.update(Long.toString(System.currentTimeMillis() / 86_400_000L)
                    .getBytes(StandardCharsets.UTF_8));
            for (String value : values) {
                digest.update((byte) 0);
                if (value != null) digest.update(value.getBytes(StandardCharsets.UTF_8));
            }
            byte[] bytes = digest.digest();
            StringBuilder result = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                result.append(Character.forDigit((bytes[i] >>> 4) & 15, 16));
                result.append(Character.forDigit(bytes[i] & 15, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
