package ps.reso.instaeclipse.library.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import ps.reso.instaeclipse.library.core.ImportRequest;

/** Holds decoded previews for exact message parts. Only a direct provider answer confirms a bind. */
final class InlineCopyCache {
    private static final long FIRST_INDEX_WAIT_MS = 60;
    private static final int PREFETCH = 24;

    record Key(String host, String account, String thread, String part, boolean fromMe) {
        Key(ImportRequest selection) {
            this(selection.packageName, selection.accountKey, selection.threadKey, selection.messageKey,
                    selection.fromMe);
        }
    }

    static final class Preview {
        final Key key;
        final Bitmap bitmap;
        final String revision;
        final boolean viewOnce;

        Preview(Key key, Bitmap bitmap, String revision, boolean viewOnce) {
            this.key = key;
            this.bitmap = bitmap;
            this.revision = revision;
            this.viewOnce = viewOnce;
        }

        boolean matches(Preview displayed) {
            return displayed != null && key.equals(displayed.key) && revision.equals(displayed.revision)
                    && viewOnce == displayed.viewOnce;
        }
    }

    static final class Query {
        final Key key;
        final long open, sequence;

        Query(Key key, long open, long sequence) {
            this.key = key;
            this.open = open;
            this.sequence = sequence;
        }
    }

    private record Cached(long open, Preview preview) {}

    private static final Object LOCK = new Object();
    private static final InlineLookupOrder<Key> ORDER = new InlineLookupOrder<>(2048);
    private static final LruCache<Key, Cached> PREVIEWS = new LruCache<Key, Cached>(budget()) {
        @Override protected int sizeOf(Key key, Cached value) {
            return Math.max(1, value.preview.bitmap.getAllocationByteCount());
        }
    };
    private static long indexOpen;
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

    static Preview cached(Context context, ImportRequest selection, long open, boolean wait) {
        Future<?> started = null;
        synchronized (LOCK) {
            if (!ORDER.enter(open)) return null;
            if (indexOpen != open) {
                try {
                    Context app = context.getApplicationContext();
                    started = BACKGROUND.submit(() -> load(app == null ? context : app, selection, open));
                    indexOpen = open;
                } catch (RejectedExecutionException busy) {
                    DirectTrace.summary("inline_index", "result=queue_full");
                }
            }
        }
        if (wait && started != null) {
            try {
                started.get(FIRST_INDEX_WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (TimeoutException late) {
                DirectTrace.summary("inline_index", "result=late");
            } catch (java.util.concurrent.ExecutionException failure) {
                DirectTrace.summary("inline_index", "result=failed");
            }
        }
        synchronized (LOCK) {
            if (!ORDER.enter(open)) return null;
            Cached value = PREVIEWS.get(new Key(selection));
            return value != null && value.open == open ? value.preview : null;
        }
    }

    static Query begin(ImportRequest selection, long open) {
        Key key = new Key(selection);
        synchronized (LOCK) {
            return new Query(key, open, ORDER.begin(key, open));
        }
    }

    static boolean complete(Query query, Preview preview) {
        synchronized (LOCK) {
            if (!ORDER.accepts(query.key, query.open, query.sequence)) return false;
            if (preview == null || !query.key.equals(preview.key)) {
                PREVIEWS.remove(query.key);
                return preview == null;
            }
            PREVIEWS.put(query.key, new Cached(query.open, preview));
            return true;
        }
    }

    private static void load(Context context, ImportRequest selection, long open) {
        Bundle result = context.getContentResolver().call(ConversationGalleryProvider.URI,
                ConversationGalleryProvider.INDEX_METHOD, null, scope(selection));
        if (result == null) return;
        ArrayList<String> keys = result.getStringArrayList(ConversationGalleryProvider.INDEX_KEYS);
        boolean[] directions = result.getBooleanArray(ConversationGalleryProvider.INDEX_FROM_ME);
        Bundle bundled = result.getBundle(ConversationGalleryProvider.INDEX_PREVIEWS);
        Bundle revisions = result.getBundle(ConversationGalleryProvider.INDEX_REVISIONS);
        ArrayList<String> viewOnce = result.getStringArrayList(ConversationGalleryProvider.INDEX_VIEW_ONCE);
        if (keys == null || directions == null || keys.size() != directions.length) return;
        for (int i = 0; i < keys.size() && i < PREFETCH; i++) {
            String part = keys.get(i);
            if (!ImportRequest.validKey(part)) continue;
            ImportRequest partSelection = ImportRequest.forMessage(selection.packageName, selection.accountKey,
                    selection.threadKey, part, directions[i]);
            Key key = new Key(partSelection);
            String slot = ConversationGalleryProvider.previewSlot(part, directions[i]);
            byte[] bytes = bundled == null ? null : bundled.getByteArray(slot);
            String revision = revisions == null ? null : revisions.getString(slot);
            if (bytes != null && revision != null) {
                warm(open, decode(key, bytes, revision, viewOnce != null && viewOnce.contains(slot)));
            } else {
                try {
                    BACKGROUND.execute(() -> prefetch(context, partSelection, open));
                } catch (RejectedExecutionException busy) {
                    DirectTrace.summary("inline_prefetch", "result=queue_full");
                    return;
                }
            }
        }
    }

    private static void prefetch(Context context, ImportRequest selection, long open) {
        synchronized (LOCK) {
            if (!ORDER.canWarm(new Key(selection), open)) return;
        }
        try {
            warm(open, fetchPreview(context, selection));
        } catch (RuntimeException failure) {
            DirectTrace.summary("inline_prefetch", "result=" + failure.getClass().getSimpleName());
        }
    }

    private static void warm(long open, Preview preview) {
        if (preview == null) return;
        synchronized (LOCK) {
            if (ORDER.canWarm(preview.key, open)) PREVIEWS.put(preview.key, new Cached(open, preview));
        }
    }

    private static Bundle scope(ImportRequest selection) {
        Bundle scope = new Bundle();
        scope.putString(ConversationGalleryProvider.ACCOUNT, selection.accountKey);
        scope.putString(ConversationGalleryProvider.THREAD, selection.threadKey);
        return scope;
    }

    static Preview fetchPreview(Context context, ImportRequest selection) {
        Bundle scope = scope(selection);
        scope.putString(ConversationGalleryProvider.MESSAGE, selection.messageKey);
        scope.putBoolean(ConversationGalleryProvider.FROM_ME, selection.fromMe);
        Bundle result = context.getContentResolver().call(ConversationGalleryProvider.URI,
                ConversationGalleryProvider.INLINE_METHOD, null, scope);
        return result == null ? null : decode(new Key(selection),
                result.getByteArray(ConversationGalleryProvider.INLINE_BYTES),
                result.getString(ConversationGalleryProvider.INLINE_REVISION),
                result.getBoolean(ConversationGalleryProvider.INLINE_VIEW_ONCE, false));
    }

    private static Preview decode(Key key, byte[] bytes, String revision, boolean viewOnce) {
        if (bytes == null || revision == null) return null;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bitmap == null) return null;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            return new Preview(key, bitmap, revision + ":"
                    + android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP),
                    viewOnce);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
