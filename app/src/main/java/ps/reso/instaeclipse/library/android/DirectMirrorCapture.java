package ps.reso.instaeclipse.library.android;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import ps.reso.instaeclipse.library.core.MirrorOfferQueue;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Instagram process. Every Direct message model {@link DirectLiveCapture} sees (rows of the open
 * thread's whole snapshot and every thread page Instagram fetches) is serialized with Instagram's own
 * serializer and offered to the module's offline mirror, whatever its type. Nothing is fetched here.
 */
public final class DirectMirrorCapture {
    private static final long FLUSH_DELAY_MS = 2_000L;
    private static final MirrorOfferQueue QUEUE = new MirrorOfferQueue();
    /**
     * Model instances already serialized (item id + identity), most recent last. Instagram rebuilds
     * the rows of the whole thread on every change with the same model objects; an edit or a new
     * reaction produces a new model, which is serialized again.
     */
    private static final Map<String, Boolean> SEEN = Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, Boolean>(1024, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > 20_000;
                }
            });
    /** Threads whose title and participants were already sent in this process. */
    private static final java.util.Set<String> DESCRIBED = Collections.synchronizedSet(new java.util.HashSet<>());

    /** Serializes a message model to Instagram's JSON; null when unavailable. */
    interface Serializer { String json(Object model) throws ReflectiveOperationException; }

    private static volatile Context context;
    private static volatile Serializer serializer;
    private static Handler worker;
    private static boolean flushScheduled;

    private DirectMirrorCapture() {}

    static synchronized void install(Context hostContext, Serializer json) {
        context = hostContext;
        serializer = json;
        if (worker == null) {
            HandlerThread thread = new HandlerThread("ie-direct-mirror");
            thread.start();
            worker = new Handler(thread.getLooper());
        }
    }

    static boolean enabled() {
        return FeatureFlags.directMessageMirror && serializer != null;
    }

    /** Called on the hook's thread with one message model of a known account and thread. */
    static void offer(Object model, String account, String thread, String itemId) {
        if (!enabled() || model == null) return;
        String seenKey = itemId + '@' + System.identityHashCode(model);
        if (SEEN.put(seenKey, Boolean.TRUE) != null) return;
        try {
            String json = serializer.json(model);
            MirrorOfferQueue.Add added = QUEUE.add(account, thread, itemId, json);
            if (added == MirrorOfferQueue.Add.QUEUED) scheduleFlush();
            else if (added == MirrorOfferQueue.Add.FULL) ModuleLog.line("(IE|Mirror) queue full");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            SEEN.remove(seenKey);
            ModuleLog.line("(IE|Mirror) serialize skipped: " + failure.getClass().getSimpleName());
        }
    }

    private static synchronized void scheduleFlush() {
        if (flushScheduled || worker == null) return;
        flushScheduled = worker.postDelayed(DirectMirrorCapture::flush, FLUSH_DELAY_MS);
    }

    private static void flush() {
        try {
            for (List<MirrorOfferQueue.Entry> batch : QUEUE.batches()) {
                if (!FeatureFlags.directMessageMirror) {
                    QUEUE.clear();
                    SEEN.clear();
                    DESCRIBED.clear();
                    return;
                }
                boolean ok = send(batch);
                int dropped = QUEUE.finish(batch, ok);
                if (!ok || dropped > 0) {
                    ModuleLog.line("(IE|Mirror) offer " + (ok ? "accepted" : "refused") + " rows=" + batch.size()
                            + " dropped=" + dropped);
                }
                if (!ok) break;
            }
        } catch (RuntimeException | LinkageError failure) {
            ModuleLog.line("(IE|Mirror) flush failed: " + failure);
        } finally {
            synchronized (DirectMirrorCapture.class) {
                flushScheduled = false;
                if (QUEUE.hasPending()) scheduleFlush();
            }
        }
    }

    private static boolean send(List<MirrorOfferQueue.Entry> batch) {
        MirrorOfferQueue.Entry first = batch.get(0);
        ArrayList<String> items = new ArrayList<>(batch.size());
        for (MirrorOfferQueue.Entry e : batch) items.add(e.json);
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, first.accountKey);
        extras.putString(ConversationGalleryProvider.THREAD, first.threadKey);
        extras.putStringArrayList(MirrorContract.ITEMS, items);
        String scope = first.accountKey + '|' + first.threadKey;
        boolean describing = !DESCRIBED.contains(scope) && describe(first.threadKey, extras);
        try {
            Bundle reply = context.getContentResolver().call(ConversationGalleryProvider.URI,
                    MirrorContract.METHOD, null, extras);
            boolean ok = reply != null && reply.getBoolean(MirrorContract.ACCEPTED, false);
            if (ok && describing) DESCRIBED.add(scope);
            return ok;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Title and participants of the thread, when Instagram's live store for it is known. */
    private static boolean describe(String thread, Bundle extras) {
        boolean participants = false;
        try {
            String title = ps.reso.instaeclipse.utils.ghost.ThreadNames.resolve(thread);
            if (title != null && !title.isEmpty()) extras.putString(MirrorContract.TITLE, title);
            Map<String, String> names = ps.reso.instaeclipse.mods.ghost.ChatExportHook.participantsOf(thread);
            if (names != null && !names.isEmpty()) {
                extras.putString(MirrorContract.PARTICIPANTS, new JSONObject(names).toString());
                participants = true;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Names are optional: the conversation is kept without them.
        }
        // Retry the names with the next page until Instagram's store for the thread is known.
        return participants;
    }
}
