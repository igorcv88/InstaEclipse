package ps.reso.instaeclipse.mods.ghost;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.library.android.ConversationGalleryProvider;
import ps.reso.instaeclipse.library.android.DirectMirrorCapture;
import ps.reso.instaeclipse.library.core.MirrorOfferQueue;
import ps.reso.instaeclipse.library.core.NativePages;
import ps.reso.instaeclipse.library.core.SaveConversationOutcome;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.library.android.MirrorContract;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * Thread header entries of the offline mirror: open this conversation as saved (whole, offline),
 * and save the whole conversation now by scrolling to its first message (pages pass the capture).
 */
final class MessageMirrorMenu {
    private static final ThreadPoolExecutor REQUESTS = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(2), task -> new Thread(task, "ie-mirror-open"));

    private MessageMirrorMenu() {}

    static void inject(Activity a) {
        if (!FeatureFlags.directMessageMirror) return;
        if (!ThreadHeaderMenu.has(a, "mirror")) {
            ThreadHeaderMenu.add(a, "mirror", I18n.t(a, R.string.mirror_open), () -> open(a));
        }
        if (!ThreadHeaderMenu.has(a, "mirror_all")) {
            ThreadHeaderMenu.add(a, "mirror_all", I18n.t(a, R.string.mirror_load_all), () -> loadAll(a));
        }
    }

    private static void open(Activity a) {
        CurrentConversation.Snapshot conversation = CurrentConversation.resolve(a);
        if (conversation == null) {
            unavailable(a);
            return;
        }
        Bundle scope = new Bundle();
        scope.putString(ConversationGalleryProvider.ACCOUNT, conversation.accountId);
        scope.putString(ConversationGalleryProvider.THREAD, conversation.threadId);
        try {
            REQUESTS.execute(() -> {
                Bundle reply = null;
                try {
                    reply = a.getContentResolver().call(ConversationGalleryProvider.URI, "mirror_open", null, scope);
                } catch (RuntimeException ignored) {
                    // The module is missing or the option is off in it.
                }
                String token = reply == null ? null : reply.getString(ConversationGalleryProvider.TOKEN);
                a.runOnUiThread(() -> launch(a, conversation, token));
            });
        } catch (RejectedExecutionException busy) {
            unavailable(a);
        }
    }

    private static void launch(Activity a, CurrentConversation.Snapshot conversation, String token) {
        if (a.isFinishing() || a.isDestroyed() || !CurrentConversation.revalidate(a, conversation)) return;
        if (token == null) {
            unavailable(a);
            return;
        }
        try {
            a.startActivity(new Intent().setClassName("ps.reso.instaeclipse",
                            "ps.reso.instaeclipse.library.ui.ConversationGalleryEntry")
                    .putExtra(ConversationGalleryProvider.TOKEN, token)
                    .putExtra(MirrorContract.OPEN_MIRROR, true));
        } catch (RuntimeException missing) {
            unavailable(a);
        }
    }

    /**
     * User action: Instagram pages the whole thread in; every page is offered to the mirror. The
     * report distinguishes "the top was reached" from "the scroll stopped", and "seen" from
     * "stored": it waits (bounded) for the mirror to answer for everything this run queued.
     */
    private static void loadAll(Activity a) {
        CurrentConversation.Snapshot conversation = CurrentConversation.resolve(a);
        if (conversation == null) {
            unavailable(a);
            return;
        }
        MirrorOfferQueue.Stats before = DirectMirrorCapture.stats(conversation.accountId, conversation.threadId);
        IeToast.makeText(a, I18n.t(a, R.string.mirror_loading_all), Toast.LENGTH_SHORT).show();
        JumpToFirstMessageHook.run(a, scroll -> settle(a, conversation, before, scroll, SystemClock.uptimeMillis()));
    }

    private static final long SETTLE_MS = 30_000L;

    private static void settle(Activity a, CurrentConversation.Snapshot conversation, MirrorOfferQueue.Stats before,
                               SaveConversationOutcome.Scroll scroll, long started) {
        if (scroll == SaveConversationOutcome.Scroll.STOPPED_BY_USER) return;
        DirectMirrorCapture.flushSoon();
        MirrorOfferQueue.Stats now = DirectMirrorCapture.stats(conversation.accountId, conversation.threadId).since(before);
        NativePages.Coverage pages = NativePages.coverage(conversation.accountId, conversation.threadId);
        boolean waiting = now.pending > 0 && SystemClock.uptimeMillis() - started < SETTLE_MS
                && (scroll == SaveConversationOutcome.Scroll.TOP_REACHED || pages.reachedStart);
        if (waiting && !a.isDestroyed()) {
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> settle(a, conversation, before, scroll, started), 500);
            return;
        }
        SaveConversationOutcome outcome = SaveConversationOutcome.of(scroll, now, pages.reachedStart);
        ModuleLog.line("(InstaEclipse | Mirror) save_whole scroll=" + scroll + " native_pages=" + pages.pages
                + " server_start=" + pages.reachedStart + " result=" + outcome.result
                + " stored=" + outcome.stored + " pending=" + outcome.pending + " rejected=" + outcome.rejected
                + " overflow=" + outcome.overflow);
        if (a.isDestroyed()) return;
        String text;
        switch (outcome.result) {
            case SAVED:
                text = I18n.t(a, R.string.mirror_save_saved, (int) outcome.stored);
                break;
            case SAVED_WITH_GAPS:
                text = I18n.t(a, R.string.mirror_save_gaps, (int) outcome.stored,
                        (int) (outcome.rejected + outcome.overflow));
                break;
            case PENDING:
                text = I18n.t(a, R.string.mirror_save_pending, (int) outcome.stored, outcome.pending);
                break;
            default:
                text = I18n.t(a, R.string.mirror_save_interrupted, (int) outcome.stored);
        }
        IeToast.makeText(a, text, Toast.LENGTH_LONG).show();
    }

    private static void unavailable(Activity a) {
        IeToast.makeText(a, I18n.t(a, R.string.media_library_scope_unavailable), Toast.LENGTH_SHORT).show();
    }
}
