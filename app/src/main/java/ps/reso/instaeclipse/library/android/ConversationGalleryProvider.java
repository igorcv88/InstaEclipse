package ps.reso.instaeclipse.library.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ThumbnailUtils;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import android.os.SystemClock;

import ps.reso.instaeclipse.library.core.DirectConsolidation;
import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.library.core.LibraryItem;
import ps.reso.instaeclipse.library.core.MediaLibrary;
import ps.reso.instaeclipse.utils.core.IpcSecurity;

/** Issues only scoped launch capabilities. No catalogue or media bytes cross IPC. */
public final class ConversationGalleryProvider extends ContentProvider {
    public static final Uri URI = Uri.parse("content://ps.reso.instaeclipse.media_library");
    public static final String TOKEN = "library_token";
    public static final String ACCOUNT = "library_account";
    public static final String THREAD = "library_thread";
    public static final String MESSAGE = "library_message";
    public static final String FROM_ME = "library_from_me";
    public static final String PACKAGE = "library_package";
    public static final String ENABLED = "directMediaLibrary";
    /** Separate, off by default: consolidation of conventional Direct media from Instagram's cache. */
    static final String INLINE_METHOD = "inline_preview";
    /** Which of these received items have a kept copy (positional booleans). No bytes, no paths. */
    static final String HAS_COPY_METHOD = "inline_has";
    static final String INLINE_REVISION = "inline_revision";
    static final String INDEX_REVISIONS = "index_revisions";
    static final String INLINE_BYTES = "preview";
    /** The kept copy is a view-once or replayable item. */
    static final String INLINE_VIEW_ONCE = "view_once";
    /** One conversation's messages with an inline copy: parallel KEYS and FROM_ME arrays. */
    static final String INDEX_METHOD = "inline_index";
    static final String INDEX_KEYS = "keys";
    static final String INDEX_FROM_ME = "from_me";
    static final int INDEX_LIMIT = 2000;
    /** messageKey → encoded preview, for the newest copies already encoded in the module. */
    static final String INDEX_PREVIEWS = "previews";
    static final String INDEX_VIEW_ONCE = "view_once_keys";
    private static final int INDEX_BUNDLE_SCAN = 24;
    /** Binder transactions are capped at 1 MB for the whole process: keep the bundle well below. */
    private static final int INDEX_BUNDLE_BYTES = 480 * 1024;
    private static final java.util.concurrent.ExecutorService WARM = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(4),
            task -> new Thread(task, "ie-inline-warm"), new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    /** Encoded previews by content hash: a preview is never regenerated from the file while cached. */
    private static final android.util.LruCache<String, byte[]> PREVIEWS = new android.util.LruCache<String, byte[]>(8 << 20) {
        @Override protected int sizeOf(String key, byte[] value) { return value.length; }
    };
    private static final int PREVIEW_SIZE = 256;
    private static final int MAX_PREVIEW_BYTES = 128 * 1024;

    public static final String CONSOLIDATION = "directMediaConsolidation";

    public static boolean enabled(Context context) {
        return ps.reso.instaeclipse.utils.core.CommonUtils.companionCache(context)
                .getBoolean(ENABLED, false);
    }

    public static boolean consolidationEnabled(Context context) {
        return enabled(context) && ps.reso.instaeclipse.utils.core.CommonUtils.companionCache(context)
                .getBoolean(CONSOLIDATION, false);
    }

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context context = getContext();
        String caller = IpcSecurity.supportedCallerPackage(context, Binder.getCallingUid());
        if (caller == null) throw new SecurityException("Unsupported media library caller");
        if (DirectOfferContract.METHOD.equals(method)) return offer(context, caller, extras);
        if (INDEX_METHOD.equals(method)) return index(context, caller, extras);
        if (MirrorContract.METHOD.equals(method)) return mirror(context, extras);
        if (MirrorContract.UNSENT_METHOD.equals(method)) return mirrorUnsent(context, extras);
        if (MirrorContract.PAGE_METHOD.equals(method)) return mirrorPage(context, extras);
        if (MirrorContract.LATEST_METHOD.equals(method)) return mirrorLatest(context, extras);
        if ("mirror_open".equals(method)) return mirrorToken(context, caller, extras);
        if (HAS_COPY_METHOD.equals(method)) return hasCopies(context, caller, extras);
        boolean preview = INLINE_METHOD.equals(method);
        if ((!preview && !"gallery".equals(method)) || extras == null || !enabled(context)) return null;
        String account = extras.getString(ACCOUNT);
        String thread = extras.getString(THREAD);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread)) return null;
        String message = extras.getString(MESSAGE);
        boolean fromMe = extras.getBoolean(FROM_ME);
        if (message == null ? fromMe : !ImportRequest.validKey(message)) return null;
        if (preview) {
            if (message == null) return null;
            return preview(context, ImportRequest.forMessage(caller, account, thread, message, fromMe));
        }
        Bundle result = new Bundle();
        result.putString(TOKEN, GalleryAccess.issue(new GalleryAccess.Grant(caller, account, thread, message,
                fromMe, SystemClock.elapsedRealtime())));
        return result;
    }

    private static Bundle hasCopies(Context context, String caller, Bundle extras) {
        if (extras == null) return null;
        String account = extras.getString(ACCOUNT), thread = extras.getString(THREAD);
        java.util.ArrayList<String> items = extras.getStringArrayList(MirrorContract.ITEMS);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread) || items == null
                || items.isEmpty() || items.size() > MirrorContract.LATEST_MAX) return null;
        try {
            MediaLibrary library = MediaLibraryRuntime.get(context);
            boolean[] found = new boolean[items.size()];
            for (int i = 0; i < found.length; i++) {
                String item = items.get(i);
                found[i] = ImportRequest.validKey(item)
                        && library.inlineCopy(ImportRequest.forMessage(caller, account, thread, item, false)) != null;
            }
            Bundle reply = new Bundle();
            reply.putBooleanArray(MirrorContract.ITEMS, found);
            return reply;
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    /** A bounded preview only. The source file and original bytes stay in the companion. */
    private static Bundle preview(Context context, ImportRequest scope) {
        try {
            MediaLibrary library = MediaLibraryRuntime.get(context);
            LibraryItem copy = library.inlineCopy(scope);
            if (copy == null) {
                DirectTrace.event(scope.accountKey, scope.threadKey, scope.messageKey,
                        "inline_lookup", "result=no_eligible_copy from_me=" + scope.fromMe);
                return null;
            }
            if (copy.sha256 == null) return null;
            File file = library.fileOf(copy);
            if (!file.isFile() || file.length() != copy.sizeBytes) return null;
            byte[] encoded = PREVIEWS.get(copy.sha256);
            if (encoded == null) {
                Bitmap thumbnail = thumbnail(file, "video".equals(copy.mediaKind));
                if (thumbnail == null) return null;
                try {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    if (!thumbnail.compress(Bitmap.CompressFormat.JPEG, 85, bytes)
                            || bytes.size() > MAX_PREVIEW_BYTES) return null;
                    encoded = bytes.toByteArray();
                } finally {
                    thumbnail.recycle();
                }
                if (copy.sha256 != null) PREVIEWS.put(copy.sha256, encoded);
            }
            LibraryItem current = library.inlineCopy(scope);
            if (current == null || !revision(copy).equals(revision(current))) return null;
            Bundle result = new Bundle();
            result.putByteArray(INLINE_BYTES, encoded);
            result.putString(INLINE_REVISION, revision(copy));
            result.putBoolean(INLINE_VIEW_ONCE, copy.viewOnce);
            DirectTrace.event(scope.accountKey, scope.threadKey, scope.messageKey, "inline_lookup",
                    "result=preview from_me=" + scope.fromMe);
            return result;
        } catch (IOException | RuntimeException failure) {
            DirectTrace.event(scope.accountKey, scope.threadKey, scope.messageKey,
                    "inline_lookup", "result=" + failure.getClass().getSimpleName());
            return null;
        }
    }

    /** One-use capability to open one saved conversation; works with the library switch off. */
    private static Bundle mirrorToken(Context context, String caller, Bundle extras) {
        if (extras == null || !MessageMirrorRuntime.enabled(context)) return null;
        String account = extras.getString(ACCOUNT);
        String thread = extras.getString(THREAD);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread)) return null;
        Bundle result = new Bundle();
        result.putString(TOKEN, GalleryAccess.issue(new GalleryAccess.Grant(caller, account, thread, null,
                false, SystemClock.elapsedRealtime())));
        return result;
    }

    /** One page of one thread for the offline mirror. Idempotent per item id; never deletes. */
    /** Binder transactions are capped at 1 MB per process: a local page stays well below. */
    private static final int PAGE_CHARS = 200_000;

    private static Bundle mirrorPage(Context context, Bundle extras) {
        Bundle reply = new Bundle();
        if (extras == null || !MessageMirrorRuntime.enabled(context)) return reply;
        String account = extras.getString(ACCOUNT), thread = extras.getString(THREAD);
        String before = extras.getString(MirrorContract.ITEM);
        int limit = Math.max(1, Math.min(extras.getInt(MirrorContract.LIMIT, 20), 50));
        try {
            ps.reso.instaeclipse.library.core.MessageMirror.LocalPage page =
                    MessageMirrorRuntime.get(context).pageBefore(account, thread, before, limit);
            java.util.ArrayList<String> items = new java.util.ArrayList<>();
            int chars = 0;
            boolean cut = false;
            for (ps.reso.instaeclipse.library.core.MessageMirror.Row r : page.rows) {
                if (chars + r.json.length() > PAGE_CHARS && !items.isEmpty()) { cut = true; break; }
                items.add(r.json);
                chars += r.json.length();
            }
            reply.putStringArrayList(MirrorContract.ITEMS, items);
            reply.putBoolean(MirrorContract.BOUNDARY_KNOWN, page.boundaryKnown);
            reply.putBoolean(MirrorContract.MORE, page.more || cut);
            DirectTrace.summary("mirror_page", "stage=answered boundary_known=" + page.boundaryKnown
                    + " items=" + items.size() + " more=" + (page.more || cut));
        } catch (IOException | RuntimeException failure) {
            DirectTrace.summary("mirror_page", "result=" + failure.getClass().getSimpleName());
        }
        return reply;
    }

    private static Bundle mirrorLatest(Context context, Bundle extras) {
        Bundle reply = new Bundle();
        if (extras == null || !MessageMirrorRuntime.enabled(context)) return reply;
        String account = extras.getString(ACCOUNT), thread = extras.getString(THREAD);
        java.util.ArrayList<String> items = extras.getStringArrayList(MirrorContract.ITEMS);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread) || items == null
                || items.size() > MirrorContract.LATEST_MAX) return reply;
        try {
            ps.reso.instaeclipse.library.core.MessageMirror store = MessageMirrorRuntime.get(context);
            java.util.ArrayList<String> out = new java.util.ArrayList<>(items.size());
            int chars = 0;
            for (String item : items) {
                String json = "";
                if (ImportRequest.validKey(item)) {
                    // The messages row holds every stored message; revisions only exist after edits.
                    json = store.latestJson(account, thread, item);
                    if (json == null) {
                        java.util.List<String> revisions = store.revisions(account, thread, item);
                        if (!revisions.isEmpty()) json = revisions.get(revisions.size() - 1);
                    }
                }
                if (json == null || chars + json.length() > PAGE_CHARS) json = "";
                chars += json.length();
                out.add(json);
            }
            reply.putStringArrayList(MirrorContract.ITEMS, out);
            int found = 0;
            for (String json : out) if (!json.isEmpty()) found++;
            DirectTrace.summary("mirror_latest", "found=" + found + " of=" + items.size());
        } catch (IOException | RuntimeException failure) {
            DirectTrace.summary("mirror_latest", "result=" + failure.getClass().getSimpleName());
        }
        return reply;
    }

    private static Bundle mirrorUnsent(Context context, Bundle extras) {
        Bundle reply = new Bundle();
        if (extras == null || !MessageMirrorRuntime.enabled(context)) return reply;
        String account = extras.getString(ACCOUNT), thread = extras.getString(THREAD);
        String item = extras.getString(MirrorContract.ITEM);
        try {
            boolean marked = MessageMirrorRuntime.get(context).recordIncomingUnsent(
                    account, thread, item, extras.getString(MirrorContract.UNSENT_SENDER));
            reply.putBoolean(MirrorContract.MARKED, marked);
            DirectTrace.summary("mirror_unsent", "stage=persisted marked=" + marked);
        } catch (IOException | RuntimeException failure) {
            DirectTrace.summary("mirror_unsent", "result=" + failure.getClass().getSimpleName());
        }
        return reply;
    }

    private static Bundle mirror(Context context, Bundle extras) {
        Bundle reply = new Bundle();
        reply.putBoolean(MirrorContract.ACCEPTED, false);
        if (extras == null || !MessageMirrorRuntime.enabled(context)) return reply;
        String account = extras.getString(ACCOUNT);
        String thread = extras.getString(THREAD);
        java.util.ArrayList<String> items = extras.getStringArrayList(MirrorContract.ITEMS);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread) || items == null
                || items.size() > ps.reso.instaeclipse.library.core.MessageMirror.MAX_BATCH) return reply;
        // Positional: a JSON that cannot be parsed stays in its slot (null) so the host learns which
        // exact item was rejected; every other slot is answered by the store.
        java.util.List<ps.reso.instaeclipse.library.core.MirrorMessage> messages = new java.util.ArrayList<>(items.size());
        for (String json : items) {
            messages.add(ps.reso.instaeclipse.library.core.MirrorMessage.parse(account, thread, json));
        }
        try {
            ps.reso.instaeclipse.library.core.MessageMirror store = MessageMirrorRuntime.get(context);
            ps.reso.instaeclipse.library.core.MessageMirror.Upsert result = store.upsert(account, thread, messages);
            String title = extras.getString(MirrorContract.TITLE);
            String participants = extras.getString(MirrorContract.PARTICIPANTS);
            if (title != null || participants != null) store.describeThread(account, thread, title, participants);
            reply.putByteArray(MirrorContract.STATUS, result.status);
            reply.putBoolean(MirrorContract.ACCEPTED, result.refused == 0);
            reply.putInt(MirrorContract.INSERTED, result.inserted);
            reply.putInt(MirrorContract.UPDATED, result.updated);
            DirectTrace.summary("mirror_offer", "stage=persisted items=" + items.size() + " inserted=" + result.inserted
                    + " updated=" + result.updated + " unchanged=" + result.unchanged
                    + " partial=" + result.partial + " rejected=" + result.refused);
        } catch (IOException | RuntimeException failure) {
            DirectTrace.summary("mirror_offer", "result=" + failure.getClass().getSimpleName());
        }
        return reply;
    }

    /** Keys only, no bytes: which bubbles of the open conversation the rows can replace. */
    private static String revision(LibraryItem item) {
        return item.uuid + ":" + item.sha256 + ":" + item.viewOnce;
    }

    static String previewSlot(String messageKey, boolean fromMe) {
        return (fromMe ? "1:" : "0:") + messageKey;
    }

    private static Bundle index(Context context, String caller, Bundle extras) {
        if (extras == null || !enabled(context)) return null;
        String account = extras.getString(ACCOUNT);
        String thread = extras.getString(THREAD);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread)) return null;
        try {
            java.util.List<MediaLibrary.InlineKey> keys = MediaLibraryRuntime.get(context)
                    .inlineIndex(caller, account, thread, INDEX_LIMIT);
            java.util.ArrayList<String> messages = new java.util.ArrayList<>(keys.size());
            boolean[] fromMe = new boolean[keys.size()];
            for (int i = 0; i < keys.size(); i++) {
                messages.add(keys.get(i).messageKey);
                fromMe[i] = keys.get(i).fromMe;
            }
            Bundle result = new Bundle();
            result.putStringArrayList(INDEX_KEYS, messages);
            result.putBooleanArray(INDEX_FROM_ME, fromMe);
            // Previews already encoded in this process ride along (no file work on the binder
            // thread); the newest others are encoded in the background so the rows' own lookups hit.
            Bundle previews = new Bundle();
            Bundle revisions = new Bundle();
            java.util.ArrayList<String> viewOnce = new java.util.ArrayList<>();
            int bytes = 0, bundled = 0;
            java.util.List<ImportRequest> warm = new java.util.ArrayList<>();
            MediaLibrary library = MediaLibraryRuntime.get(context);
            for (int i = 0; i < keys.size() && i < INDEX_BUNDLE_SCAN; i++) {
                ImportRequest scope = ImportRequest.forMessage(caller, account, thread, keys.get(i).messageKey,
                        keys.get(i).fromMe);
                LibraryItem copy = library.inlineCopy(scope);
                byte[] encoded = copy == null || copy.sha256 == null ? null : PREVIEWS.get(copy.sha256);
                if (encoded == null) {
                    if (copy != null && warm.size() < INDEX_BUNDLE_SCAN) warm.add(scope);
                    continue;
                }
                if (bytes + encoded.length > INDEX_BUNDLE_BYTES) break;
                String slot = previewSlot(scope.messageKey, scope.fromMe);
                previews.putByteArray(slot, encoded);
                revisions.putString(slot, revision(copy));
                if (copy.viewOnce) viewOnce.add(slot);
                bytes += encoded.length;
                bundled++;
            }
            result.putBundle(INDEX_PREVIEWS, previews);
            result.putBundle(INDEX_REVISIONS, revisions);
            result.putStringArrayList(INDEX_VIEW_ONCE, viewOnce);
            if (!warm.isEmpty()) WARM.execute(() -> {
                for (ImportRequest scope : warm) preview(context, scope);
            });
            DirectTrace.summary("inline_index", "result=ok count=" + keys.size() + " bundled=" + bundled
                    + " warming=" + warm.size());
            return result;
        } catch (IOException | RuntimeException failure) {
            DirectTrace.summary("inline_index", "result=" + failure.getClass().getSimpleName());
            return null;
        }
    }

    private static Bitmap thumbnail(File file, boolean video) throws IOException {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            Size size = new Size(PREVIEW_SIZE, PREVIEW_SIZE);
            return video ? ThumbnailUtils.createVideoThumbnail(file, size, null)
                    : ThumbnailUtils.createImageThumbnail(file, size, null);
        }
        if (video) return ThumbnailUtils.createVideoThumbnail(file.getPath(),
                android.provider.MediaStore.Video.Thumbnails.MINI_KIND);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        bounds.inJustDecodeBounds = false;
        bounds.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / bounds.inSampleSize > PREVIEW_SIZE * 2) {
            bounds.inSampleSize *= 2;
        }
        return BitmapFactory.decodeFile(file.getPath(), bounds);
    }

    /** Records one page of the scanner's offers and starts the worker. No bytes cross IPC. */
    private static Bundle offer(Context context, String caller, Bundle extras) {
        Bundle reply = new Bundle();
        reply.putBoolean(DirectOfferContract.ACCEPTED, false);
        if (extras == null || !consolidationEnabled(context)) return reply;
        java.util.List<ps.reso.instaeclipse.library.core.DirectConsolidation.Offer> offers =
                ps.reso.instaeclipse.library.core.DirectConsolidation.decode(extras.getString(ACCOUNT),
                        extras.getString(THREAD), extras.getStringArrayList(DirectOfferContract.KEYS),
                        extras.getStringArrayList(DirectOfferContract.KINDS),
                        extras.getStringArrayList(DirectOfferContract.URLS),
                        extras.getStringArrayList(DirectOfferContract.FLAGS),
                        extras.getLongArray(DirectOfferContract.TIMESTAMPS));
        if (offers == null) return reply;
        boolean explicit = extras.getBoolean(DirectOfferContract.EXPLICIT, false);
        String account = extras.getString(ACCOUNT);
        String thread = extras.getString(THREAD);
        try {
            DirectConsolidation consolidation = new DirectConsolidation(MediaLibraryRuntime.get(context), DirectTrace.PROGRESS);
            if (explicit || DirectTrace.enabled()) {
                DirectConsolidation.OfferReport report = consolidation.offerWithReport(caller, account, thread, offers);
                reply.putInt(DirectOfferContract.DISCOVERED, report.discovered);
                reply.putInt(DirectOfferContract.QUEUED, report.queued);
                reply.putInt(DirectOfferContract.ALREADY_STORED, report.alreadyStored);
                reply.putInt(DirectOfferContract.SKIPPED, report.skipped);
            } else {
                consolidation.offer(caller, account, thread, offers, false);
            }
        } catch (java.io.IOException | RuntimeException failure) {
            return reply;
        }
        // Only a scan the user started clears a pause; automatic capture respects it.
        DirectConsolidationWorker.kick(context, explicit, false);
        reply.putBoolean(DirectOfferContract.ACCEPTED, true);
        return reply;
    }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] args, String sort) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
