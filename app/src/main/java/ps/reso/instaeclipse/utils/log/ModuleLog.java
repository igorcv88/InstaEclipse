package ps.reso.instaeclipse.utils.log;

import android.util.Log;

/**
 * Drop-in replacement for direct XposedBridge.log(...) calls: prefixes the caller's
 * class/method/line, still logs to logcat, and additionally appends to Logging's in-memory
 * ring buffer so the message shows up in InstaEclipse's in-app log viewer, not just adb logcat.
 *
 * Logs to logcat via android.util.Log rather than XposedBridge.log: LSPosed refuses to let a
 * module hook XposedBridge's own methods ("Do not allow hooking inner methods"), which is
 * what made the original auto-capture-via-hook approach a dead end, and Class.forName("de.robv
 * .android.xposed.XposedBridge") also fails under LSPosed's legacy-API compat even though a
 * direct compiled reference to XposedBridge works fine. android.util.Log has neither problem
 * and works identically in the companion app's own (un-hooked) process.
 */
public final class ModuleLog {

    private static final String TAG = "InstaEclipse";

    /** Verbose logging: on in debug and preview (tester) builds, where every line is written. Off in the
     *  release, which writes only caught failures ({@link #error}, {@link #errorOnce}, line with a Throwable). */
    public static volatile boolean verbose = ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG;

    private ModuleLog() {}

    /** Debug-only line: logs nothing unless {@link #verbose} is on. Use for high-frequency or
     *  sensitive PROBE/DEBUG output so it stays out of release logs by default. */
    public static void probe(String msg) {
        if (verbose) write(msg);
    }

    private static String getCallerInfo() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (int i = 2; i < stack.length; i++) {
            String cn = stack[i].getClassName();
            if (!cn.equals(ModuleLog.class.getName()) && !cn.equals(Logging.class.getName())
                    && !cn.equals(Thread.class.getName()) && !cn.startsWith("ps.reso.instaeclipse.compat.")) {
                String simpleName = cn.substring(cn.lastIndexOf('.') + 1);
                return "[" + simpleName + "." + stack[i].getMethodName() + ":" + stack[i].getLineNumber() + "] ";
            }
        }
        return "";
    }

    private static final java.util.Set<String> onceSeen = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Like {@link #line(String)}, but the same text is written only once per process. Verbose builds only. */
    public static void once(String msg) {
        if (verbose) onceThen(msg, false);
    }

    /** Like {@link #error(String)}, but the same text is written only once per process: for failures
     *  caught in draw or pre-draw callbacks, which would otherwise repeat on every frame. Always written. */
    public static void errorOnce(String msg) {
        onceThen(msg, true);
    }

    private static void onceThen(String msg, boolean always) {
        // Numbers (sizes, hashes) don't make a failure new, so they don't fill the set.
        if (onceSeen.size() < 256 && onceSeen.add(msg.replaceAll("\\d+", "#"))) write(msg);
    }

    /** Status and debug line: written only in verbose builds (debug and preview). The release keeps
     *  its log for failures: use {@link #error(String)} in catch blocks. */
    public static void line(String msg) {
        if (verbose) write(msg);
    }

    /** With a non-null Throwable this is a failure and is always written; with null it is a status line. */
    public static void line(String msg, Throwable t) {
        if (t != null || verbose) write(msg, t);
    }

    /** A caught failure: always written, also in the release build. */
    public static void error(String msg) {
        write(msg);
    }

    /** A caught failure with its stack trace: always written, also in the release build. */
    public static void error(String msg, Throwable t) {
        write(msg, t);
    }

    private static void write(String msg) {
        String formatted = LogRedact.line(getCallerInfo() + msg);
        Logging.append(formatted);
        Log.i(TAG, formatted);
    }

    private static void write(String msg, Throwable t) {
        String stackTraceStr = t != null ? Log.getStackTraceString(t) : "";
        String fullMsg = msg + (stackTraceStr.isEmpty() ? "" : "\n" + stackTraceStr);
        String formatted = LogRedact.line(getCallerInfo() + fullMsg);
        Logging.append(formatted);
        Log.i(TAG, formatted);
    }
}
