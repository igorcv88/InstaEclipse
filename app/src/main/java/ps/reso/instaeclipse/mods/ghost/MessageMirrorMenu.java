package ps.reso.instaeclipse.mods.ghost;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.library.android.ConversationGalleryProvider;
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

    /** User action: Instagram pages the whole thread in; every page is offered to the mirror. */
    private static void loadAll(Activity a) {
        IeToast.makeText(a, I18n.t(a, R.string.mirror_loading_all), Toast.LENGTH_SHORT).show();
        JumpToFirstMessageHook.run(a, () -> IeToast.makeText(a,
                I18n.t(a, R.string.mirror_loaded_all), Toast.LENGTH_LONG).show());
    }

    private static void unavailable(Activity a) {
        IeToast.makeText(a, I18n.t(a, R.string.media_library_scope_unavailable), Toast.LENGTH_SHORT).show();
    }
}
