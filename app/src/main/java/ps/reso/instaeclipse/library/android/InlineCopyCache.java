package ps.reso.instaeclipse.library.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import ps.reso.instaeclipse.library.core.ImportRequest;

/**
 * Instagram process. Makes a kept copy replace its bubble in the bind itself, before the frame
 * is drawn, instead of one IPC round trip and a decode after the native bubble already showed.
 *
 * <ul>
 *   <li>Previews: decoded bitmaps by message (account, thread, message id), with the direction
 *       the copy was found under. A message id has one sender, so the key needs no direction.
 *       Bitmaps here are shared with the rows and are never recycled; the GC frees them.</li>
 *   <li>Conversation index: the module's list of messages that have a copy, fetched once per
 *       conversation open (stale-while-revalidate). The first open of a conversation in this
 *       process waits for it on the main thread for at most {@link #FIRST_INDEX_WAIT_MS}.</li>
 *   <li>Prefetch: the newest indexed previews are decoded in the background as soon as the
 *       index arrives, so the bubbles on the first screen usually hit the cache.</li>
 * </ul>
 * The index is a hint for early hiding and prefetch only. What a row shows still comes from the
 * module's own lookup for that exact message; a stale hint is corrected by that lookup.
 */
final class InlineCopyCache {
    static final long FIRST_INDEX_WAIT_MS = 60;
    private static final int PREFETCH = 24;

    static final class Preview {
        final Bitmap bitmap;
        final boolean fromMe;
        /** Conversation generation in which the module last confirmed this copy. */
        final long confirmed;

        Preview(Bitmap bitmap, boolean fromMe, long confirmed) {
            this.bitmap = bitmap;
            this.fromMe = fromMe;
            this.confirmed = confirmed;
        }
    }

    private static final class Index {
        final Map<String, Boolean> keys;
        final long generation;

        Index(Map<String, Boolean> keys, long generation) {
            this.keys = keys;
            this.generation = generation;
        }
    }

    private static final LruCache<String, Preview> PREVIEWS = new LruCache<String, Preview>(budget()) {
        @Override protected int sizeOf(String key, Preview value) {
            return Math.max(1, value.bitmap.getAllocationByteCount());
        }
    };
    /** Index of the most recently opened conversations only (each holds up to 2000 keys). */
    private static final int MAX_INDEXES = 16;
    private static final Map<String, Index> INDEXES = Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, Index>(32, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Index> eldest) {
                    return size() > MAX_INDEXES;
                }
            });
    private static final Map<String, Future<?>> LOADING = new ConcurrentHashMap<>();
    /** Conversations whose first index fetch the main thread already waited for (once only). */
    private static final java.util.Set<String> WAITED = ConcurrentHashMap.newKeySet();
    /** Index fetches and prefetch; never the rows' own lookups (DirectInlinePreview.READS). */
    private static final ThreadPoolExecutor BACKGROUND = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), task -> new Thread(task, "ie-direct-inline-prefetch"));

    static {
        BACKGROUND.allowCoreThreadTimeOut(true);
    }

    private InlineCopyCache() {}

    private static int budget() {
        long max = Runtime.getRuntime().maxMemory();
        return (int) Math.max(4L << 20, Math.min(24L << 20, max / 16));
    }

    private static String conversation(String account, String thread) {
        return account + '|' + thread;
    }

    private static String message(String account, String thread, String message) {
        return account + '|' + thread + '|' + message;
    }

    static Preview preview(String account, String thread, String messageKey) {
        return PREVIEWS.get(message(account, thread, messageKey));
    }

    /** The module just answered this exact lookup with a copy, during conversation {@code generation}. */
    static void remember(ImportRequest selection, Bitmap bitmap, long generation) {
        PREVIEWS.put(message(selection.accountKey, selection.threadKey, selection.messageKey),
                new Preview(bitmap, selection.fromMe, generation));
        Index index = INDEXES.get(conversation(selection.accountKey, selection.threadKey));
        if (index != null) index.keys.put(selection.messageKey, selection.fromMe);
    }

    /** The module answered "no copy" for this exact message: drop what this process believed. */
    static void forget(ImportRequest selection) {
        PREVIEWS.remove(message(selection.accountKey, selection.threadKey, selection.messageKey));
        Index index = INDEXES.get(conversation(selection.accountKey, selection.threadKey));
        if (index != null) index.keys.remove(selection.messageKey);
    }

    /**
     * Whether the conversation index lists this message, and under which direction; null when it
     * does not or no index is known. Starts (or refreshes, once per conversation open) the index;
     * with {@code wait}, the first fetch in this process is awaited briefly. Main thread.
     */
    static Boolean indexed(Context context, String account, String thread, long generation, String messageKey,
                           boolean wait) {
        String scope = conversation(account, thread);
        Index index = INDEXES.get(scope);
        if (index == null || index.generation != generation) {
            Future<?> pending = fetch(context, account, thread, generation);
            if (wait && index == null && pending != null && WAITED.add(scope)) {
                long started = android.os.SystemClock.uptimeMillis();
                try {
                    // Once per conversation and process: a few frames at most, to know which
                    // bubbles to hide before the first frame instead of flashing them.
                    pending.get(FIRST_INDEX_WAIT_MS, TimeUnit.MILLISECONDS);
                    DirectTrace.summary("inline_index", "result=awaited main_thread_ms="
                            + (android.os.SystemClock.uptimeMillis() - started));
                } catch (TimeoutException late) {
                    DirectTrace.summary("inline_index", "result=late main_thread_ms="
                            + (android.os.SystemClock.uptimeMillis() - started));
                } catch (Exception failure) {
                    DirectTrace.summary("inline_index", "result=" + failure.getClass().getSimpleName());
                }
                index = INDEXES.get(scope);
            }
        }
        return index == null ? null : index.keys.get(messageKey);
    }

    private static Future<?> fetch(Context context, String account, String thread, long generation) {
        String scope = conversation(account, thread);
        Future<?> running = LOADING.get(scope);
        if (running != null && !running.isDone()) return running;
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            Future<?> started = BACKGROUND.submit(() -> {
                try {
                    Bundle[] bundled = new Bundle[1];
                    Map<String, Boolean> keys = load(app, account, thread, bundled);
                    if (keys == null) return;
                    // Previews that came with the index are module answers of this open: they are
                    // remembered before the index is published, so a row that sees the index hits.
                    int decoded = rememberBundled(account, thread, keys, bundled[0], generation);
                    INDEXES.put(scope, new Index(keys, generation));
                    if (decoded > 0) DirectTrace.summary("inline_index", "result=bundled decoded=" + decoded);
                    prefetch(app, account, thread, keys, generation);
                } catch (RuntimeException failure) {
                    DirectTrace.summary("inline_index", "result=" + failure.getClass().getSimpleName());
                } finally {
                    LOADING.remove(scope);
                }
            });
            LOADING.put(scope, started);
            return started;
        } catch (RejectedExecutionException busy) {
            DirectTrace.summary("inline_index", "result=queue_full");
            return null;
        }
    }

    private static int rememberBundled(String account, String thread, Map<String, Boolean> keys, Bundle previews,
                                       long generation) {
        if (previews == null) return 0;
        Bundle bytes = previews.getBundle(ConversationGalleryProvider.INDEX_PREVIEWS);
        ArrayList<String> viewOnce = previews.getStringArrayList(ConversationGalleryProvider.INDEX_VIEW_ONCE);
        if (bytes == null) return 0;
        int decoded = 0;
        for (String message : bytes.keySet()) {
            Boolean fromMe = keys.get(message);
            byte[] encoded = bytes.getByteArray(message);
            if (fromMe == null || encoded == null || !ImportRequest.validKey(message)) continue;
            Bitmap bitmap = BitmapFactory.decodeByteArray(encoded, 0, encoded.length);
            if (bitmap == null) continue;
            if (viewOnce != null && viewOnce.contains(message)) {
                ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.noteViewOnce(account, thread, message);
            }
            PREVIEWS.put(message(account, thread, message), new Preview(bitmap, fromMe, generation));
            decoded++;
        }
        return decoded;
    }

    private static Map<String, Boolean> load(Context context, String account, String thread, Bundle[] previews) {
        Bundle scope = new Bundle();
        scope.putString(ConversationGalleryProvider.ACCOUNT, account);
        scope.putString(ConversationGalleryProvider.THREAD, thread);
        Bundle result = context.getContentResolver().call(ConversationGalleryProvider.URI,
                ConversationGalleryProvider.INDEX_METHOD, null, scope);
        if (result == null) return null;
        previews[0] = result;
        ArrayList<String> keys = result.getStringArrayList(ConversationGalleryProvider.INDEX_KEYS);
        boolean[] fromMe = result.getBooleanArray(ConversationGalleryProvider.INDEX_FROM_ME);
        if (keys == null || fromMe == null || keys.size() != fromMe.length) return null;
        // Newest first, as the module sent them; kept for prefetch order.
        Map<String, Boolean> index = Collections.synchronizedMap(new java.util.LinkedHashMap<>());
        for (int i = 0; i < keys.size(); i++) {
            if (ImportRequest.validKey(keys.get(i))) index.put(keys.get(i), fromMe[i]);
        }
        // Copies trashed or lost since the last open must not keep showing from memory.
        synchronized (PREVIEWS) {
            String prefix = conversation(account, thread) + '|';
            for (String cached : new ArrayList<>(PREVIEWS.snapshot().keySet())) {
                if (cached.startsWith(prefix) && !index.containsKey(cached.substring(prefix.length()))) {
                    PREVIEWS.remove(cached);
                }
            }
        }
        DirectTrace.summary("inline_index", "result=loaded count=" + index.size());
        return index;
    }

    private static void prefetch(Context context, String account, String thread, Map<String, Boolean> keys,
                                 long generation) {
        List<String> newest = new ArrayList<>(PREFETCH);
        List<Boolean> directions = new ArrayList<>(PREFETCH);
        synchronized (keys) {
            for (Map.Entry<String, Boolean> entry : keys.entrySet()) {
                if (newest.size() >= PREFETCH) break;
                newest.add(entry.getKey());
                directions.add(entry.getValue());
            }
        }
        for (int i = 0; i < newest.size(); i++) {
            if (preview(account, thread, newest.get(i)) != null) continue;
            ImportRequest selection = ImportRequest.forMessage(DirectStoreScanner.HOST, account, thread,
                    newest.get(i), directions.get(i));
            try {
                BACKGROUND.execute(() -> {
                    if (preview(account, thread, selection.messageKey) != null) return;
                    try {
                        Bitmap bitmap = fetchPreview(context, selection);
                        if (bitmap != null) remember(selection, bitmap, generation);
                    } catch (RuntimeException failure) {
                        DirectTrace.summary("inline_prefetch", "result=" + failure.getClass().getSimpleName());
                    }
                });
            } catch (RejectedExecutionException busy) {
                return;
            }
        }
    }

    /** One exact lookup in the module; null when it keeps no copy for this message and direction. */
    static Bitmap fetchPreview(Context context, ImportRequest selection) {
        Bundle scope = new Bundle();
        scope.putString(ConversationGalleryProvider.ACCOUNT, selection.accountKey);
        scope.putString(ConversationGalleryProvider.THREAD, selection.threadKey);
        scope.putString(ConversationGalleryProvider.MESSAGE, selection.messageKey);
        scope.putBoolean(ConversationGalleryProvider.FROM_ME, selection.fromMe);
        Bundle result = context.getContentResolver().call(ConversationGalleryProvider.URI,
                ConversationGalleryProvider.INLINE_METHOD, null, scope);
        byte[] bytes = result == null ? null : result.getByteArray(ConversationGalleryProvider.INLINE_BYTES);
        if (bytes != null && result.getBoolean(ConversationGalleryProvider.INLINE_VIEW_ONCE, false)) {
            ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.noteViewOnce(
                    selection.accountKey, selection.threadKey, selection.messageKey);
        }
        return bytes == null ? null : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    }
}
