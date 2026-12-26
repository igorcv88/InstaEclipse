package ps.reso.instaeclipse.library.android;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.library.core.MirrorJournal;
import ps.reso.instaeclipse.library.core.MirrorObservations;
import ps.reso.instaeclipse.library.core.MirrorOfferQueue;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Instagram process. Every Direct message model {@link DirectLiveCapture} sees (rows of the open
 * thread's whole snapshot and every thread page Instagram fetches) is serialized with Instagram's own
 * serializer and offered to the module's offline mirror, whatever its type. Nothing is fetched here.
 *
 * <p>Stages, each traced ({@code mirror_stage}): observed → queued (journaled in Instagram's
 * no-backup directory) → offered → stored / rejected by the module, item by item. An offer the
 * module could not answer stays queued and journaled, and is retried with a growing delay; a process
 * death re-queues the journal on the next start.</p>
 */
public final class DirectMirrorCapture {
    private static final long FLUSH_DELAY_MS = 750L;
    private static final long JOURNAL_DELAY_MS = 150L;
    private static final MirrorOfferQueue QUEUE = new MirrorOfferQueue();
    /**
     * Model instances already queued (item id + identity). Instagram rebuilds the rows of the whole
     * thread on every change with the same model objects; an edit or a new reaction produces a new
     * model, which is serialized again. A refused (queue full) model is serialized again next time.
     */
    private static final MirrorObservations SEEN = new MirrorObservations(20_000);
    /** Threads whose title and participants were already sent in this process. */
    private static final java.util.Set<String> DESCRIBED =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    /** Queued but not yet journaled. */
    private static final ConcurrentLinkedQueue<MirrorOfferQueue.Entry> UNJOURNALED = new ConcurrentLinkedQueue<>();

    /** Serializes a message model to Instagram's JSON; null when unavailable. */
    public static ps.reso.instaeclipse.library.core.MirrorMessage historyModel(
            Object model, String account, String thread) {
        Serializer current = serializer;
        if (current == null) return null;
        try {
            return ps.reso.instaeclipse.library.core.MirrorMessage.parseVerifiedScope(account, thread, current.json(model));
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    interface Serializer { String json(Object model) throws ReflectiveOperationException; }

    private static volatile Context context;
    private static volatile Serializer serializer;
    private static volatile MirrorJournal journal;
    private static final Runnable FLUSH = DirectMirrorCapture::flush;
    private static Handler worker;
    private static boolean flushScheduled, journalScheduled;

    private DirectMirrorCapture() {}

    static synchronized void install(Context hostContext, Serializer json) {
        context = hostContext;
        serializer = json;
        if (worker == null) {
            HandlerThread thread = new HandlerThread("ie-direct-mirror");
            thread.start();
            worker = new Handler(thread.getLooper());
            worker.post(DirectMirrorCapture::recover);
        }
    }

    static boolean enabled() {
        return FeatureFlags.directMessageMirror && serializer != null;
    }

    /** Pending/stored counters of one conversation, for the "save whole conversation" report. */
    public static MirrorOfferQueue.Stats stats(String account, String thread) {
        return QUEUE.stats(account, thread);
    }

    /** Asks for an immediate flush (the save button waits for the queue to settle). */
    public static synchronized void flushSoon() {
        if (worker == null) return;
        worker.removeCallbacks(FLUSH);
        flushScheduled = worker.post(FLUSH);
    }

    private static MirrorJournal journal() {
        MirrorJournal current = journal;
        if (current != null) return current;
        Context ctx = context;
        if (ctx == null) return null;
        File dir = ctx.getNoBackupFilesDir();
        journal = current = new MirrorJournal(new File(dir, "ie_direct_mirror.journal"));
        return current;
    }

    /** Worker thread, once per process: pending messages of a previous process are offered again. */
    private static void recover() {
        MirrorJournal j = journal();
        if (j == null) return;
        if (!FeatureFlags.directMessageMirror) {
            j.reset();
            return;
        }
        List<MirrorOfferQueue.Entry> recovered = j.load();
        if (recovered.isEmpty()) return;
        int restored = QUEUE.restore(recovered);
        DirectTrace.summary("mirror_stage", "stage=recovered entries=" + recovered.size() + " restored=" + restored);
        scheduleFlush(0);
    }

    /** Called on the hook's thread with one message model of a known account and thread. */
    static void offer(Object model, String account, String thread, String itemId) {
        if (!enabled() || model == null) return;
        String seenKey = itemId + '@' + System.identityHashCode(model);
        if (!SEEN.shouldSerialize(seenKey)) return;
        MirrorOfferQueue.Add added;
        String json;
        try {
            json = serializer.json(model);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            ModuleLog.line("(InstaEclipse | Mirror) serialize skipped: " + failure.getClass().getSimpleName());
            DirectTrace.event(account, thread, itemId, "mirror_stage", "stage=observed result=serialize_failed");
            return;
        }
        added = QUEUE.add(account, thread, itemId, json);
        SEEN.settle(seenKey, added);
        if (added == MirrorOfferQueue.Add.QUEUED) {
            UNJOURNALED.add(MirrorOfferQueue.entry(account, thread, itemId, json));
            scheduleJournal();
            scheduleFlush(FLUSH_DELAY_MS);
        } else if (added == MirrorOfferQueue.Add.FULL) {
            DirectTrace.event(account, thread, itemId, "mirror_stage", "stage=observed result=queue_full");
        } else if (added == MirrorOfferQueue.Add.INVALID) {
            DirectTrace.event(account, thread, itemId, "mirror_stage", "stage=observed result=invalid");
        }
    }

    private static synchronized void scheduleJournal() {
        if (journalScheduled || worker == null) return;
        journalScheduled = worker.postDelayed(DirectMirrorCapture::writeJournal, JOURNAL_DELAY_MS);
    }

    private static void writeJournal() {
        synchronized (DirectMirrorCapture.class) { journalScheduled = false; }
        List<MirrorOfferQueue.Entry> batch = new ArrayList<>();
        for (MirrorOfferQueue.Entry e; (e = UNJOURNALED.poll()) != null; ) batch.add(e);
        MirrorJournal j = journal();
        if (j == null || batch.isEmpty()) return;
        try {
            if (j.size() > MirrorJournal.COMPACT_BYTES) j.rewrite(QUEUE.pendingEntries());
            else j.append(batch);
        } catch (IOException failure) {
            DirectTrace.summary("mirror_stage", "stage=journal result=" + failure.getClass().getSimpleName());
        }
    }

    private static synchronized void scheduleFlush(long delayMs) {
        if (flushScheduled || worker == null) return;
        flushScheduled = worker.postDelayed(FLUSH, delayMs);
    }

    private static void flush() {
        synchronized (DirectMirrorCapture.class) { flushScheduled = false; }
        try {
            if (!FeatureFlags.directMessageMirror) {
                QUEUE.clear();
                SEEN.clear();
                DESCRIBED.clear();
                UNJOURNALED.clear();
                MirrorJournal j = journal();
                if (j != null) j.reset();
                return;
            }
            writeJournal();
            for (List<MirrorOfferQueue.Entry> batch : QUEUE.batches()) {
                MirrorOfferQueue.Ack ack = send(batch);
                MirrorOfferQueue.Result r = QUEUE.finish(batch, ack);
                MirrorOfferQueue.Entry first = batch.get(0);
                DirectTrace.event(first.accountKey, first.threadKey, null, "mirror_stage",
                        "stage=offered rows=" + batch.size() + " stored=" + r.stored + " rejected=" + r.rejected
                                + " retry=" + r.retried);
                if (r.stored == 0 && r.rejected == 0) break; // module unavailable: back off
            }
            MirrorJournal j = journal();
            if (j != null) {
                try {
                    if (!QUEUE.hasPending() && UNJOURNALED.isEmpty()) j.reset();
                    else if (j.size() > MirrorJournal.COMPACT_BYTES) j.rewrite(QUEUE.pendingEntries());
                } catch (IOException failure) {
                    DirectTrace.summary("mirror_stage", "stage=journal result=" + failure.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            ModuleLog.line("(InstaEclipse | Mirror) flush failed: " + failure);
        } finally {
            if (QUEUE.hasPending()) scheduleFlush(Math.max(FLUSH_DELAY_MS, QUEUE.retryDelayMs()));
        }
    }

    /**
     * The other side unsent a message: the mirror keeps it and records when. Best effort: when the
     * page offer arrives later the module can still mark the message by its verified sender.
     */
    public static void markUnsent(String account, String thread, String item, String sender) {
        if (context == null || !FeatureFlags.directMessageMirror || !ImportRequest.validKey(account)
                || !ImportRequest.validKey(thread) || !ImportRequest.validKey(item)
                || !ImportRequest.validKey(sender) || account.equals(sender)) return;
        Context app = context;
        try {
            UNSENT.execute(() -> {
                Bundle extras = new Bundle();
                extras.putString(ConversationGalleryProvider.ACCOUNT, account);
                extras.putString(ConversationGalleryProvider.THREAD, thread);
                extras.putString(MirrorContract.ITEM, item);
                extras.putString(MirrorContract.UNSENT_SENDER, sender);
                Bundle reply = null;
                try {
                    reply = app.getContentResolver().call(ConversationGalleryProvider.URI,
                            MirrorContract.UNSENT_METHOD, null, extras);
                } catch (RuntimeException unavailable) {
                    // Module gone: the stored copy stays as it was.
                }
                DirectTrace.event(account, thread, item, "mirror_stage", "stage=unsent marked="
                        + (reply != null && reply.getBoolean(MirrorContract.MARKED)));
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) {
            DirectTrace.summary("mirror_stage", "stage=unsent result=busy");
        }
    }

    private static final java.util.concurrent.ThreadPoolExecutor UNSENT = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(64),
            task -> new Thread(task, "ie-mirror-unsent"));

    private static MirrorOfferQueue.Ack send(List<MirrorOfferQueue.Entry> batch) {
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
            if (reply == null) return MirrorOfferQueue.Ack.UNANSWERED;
            byte[] status = reply.getByteArray(MirrorContract.STATUS);
            if (status != null && status.length == batch.size()) {
                if (describing) DESCRIBED.add(scope);
                return MirrorOfferQueue.Ack.of(status);
            }
            return MirrorOfferQueue.Ack.UNANSWERED;
        } catch (RuntimeException unavailable) {
            return MirrorOfferQueue.Ack.UNANSWERED;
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
        return participants;
    }
}
