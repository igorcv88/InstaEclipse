package ps.reso.instaeclipse.library.android;

import android.app.Activity;

import java.lang.ref.WeakReference;

import ps.reso.instaeclipse.library.core.ImportRequest;

/**
 * The account and thread Instagram's own session and row models gave the rows of the Direct
 * activity in front. Share rows (posts, Reels) bind with no activity context and before the thread
 * header resolves; they are matched against this instead. Main thread.
 */
public final class DirectScreen {
    private static volatile WeakReference<Activity> activity = new WeakReference<>(null);
    private static volatile String account, thread;

    private DirectScreen() {}

    /** Runs (main thread) when this screen gets a new account/thread: rows waiting for it retry. */
    static volatile Runnable onChanged;

    public static void note(Activity host, String accountId, String threadId) {
        if (host == null || !ImportRequest.validKey(accountId) || !ImportRequest.validKey(threadId)) return;
        boolean changed = host != activity.get() || !accountId.equals(account) || !threadId.equals(thread);
        account = accountId;
        thread = threadId;
        activity = new WeakReference<>(host);
        Runnable listener = onChanged;
        if (changed && listener != null) listener.run();
    }

    static Activity activity() { return activity.get(); }

    static String account() { return account; }

    static String thread() { return thread; }

    /** The activity in front was bound to this account/thread; {@code row} null or that activity. */
    public static boolean shows(Activity row, String accountId, String threadId) {
        Activity bound = activity.get();
        if (bound == null || bound.isFinishing() || bound.isDestroyed() || !bound.hasWindowFocus()) return false;
        if (row != null && row != bound) return false;
        return accountId != null && threadId != null && accountId.equals(account) && threadId.equals(thread);
    }
}
