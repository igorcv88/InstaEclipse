package ps.reso.instaeclipse.library.android;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;

import org.luckypray.dexkit.DexKitBridge;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.library.core.BubbleTap;
import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.mods.ghost.ComposeChatRows;
import ps.reso.instaeclipse.mods.ghost.GhostPermanentViewHook;
import ps.reso.instaeclipse.utils.core.IgNames;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.ghost.CurrentThreadTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Inline kept-copy previews for ephemeral Direct bubbles ({@code EXPIRING_MEDIA} /
 * {@code VISUAL_MEDIA}) when Instagram renders the conversation with its full-screen Compose
 * {@code LazyColumn} ({@code id/direct_thread_lazy_column_host}) instead of the classic
 * {@code RecyclerView} ({@code id/message_list}).
 *
 * <p>Rows are queried through Instagram's own {@link ComposeChatRows} anchor lookup on the host
 * view. Kept copies are drawn inside each row's exact vertical bounds on the host overlay so
 * neighboring messages are never overlapped, and taps open the copy in {@link DirectGalleryLauncher}
 * while preserving native list scrolling.</p>
 */
final class DirectComposeLazyPreview {
    private static final String EXTRA_CANCEL_EVENT = "ie_compose_lazy_cancel";
    private static final int MAX_ATTACH_TRIES = 12;
    private static final long ATTACH_RETRY_MS = 250L;
    /** Left edge of a received photo: 48dp for the avatar's column plus 8dp of margin. */
    private static final float INCOMING_START_DP = 56f;

    private static ClassLoader hostLoader;
    private static Class<?> modelClass;
    private static Field typeField, senderField, modelThreadField, threadKeyIdField;
    private static Method serverIdMethod, clientContextMethod;
    private static Field visualField;
    private static boolean installed;

    private static final Map<View, LazyOverlay> OVERLAYS = new WeakHashMap<>();
    private static final Set<Method> TOUCH_HOOKED = new HashSet<>();
    private static Handler mainHandler;

    private DirectComposeLazyPreview() {}

    static synchronized void install(DexKitBridge bridge, ClassLoader loader) throws ReflectiveOperationException {
        if (installed) return;
        if (bridge == null || !ComposeChatRows.install(bridge, loader)) {
            DirectTrace.summary("inline_lazy_install", "result=no_row_lookup");
            return;
        }
        Class<?> model = DirectLibraryHook.hostClass(loader, IgNames.c("X.01hK"));
        Class<?> base = DirectLibraryHook.hostClass(loader, IgNames.c("X.0DKm"));
        Field type = field(base, IgNames.m("0DKm.A0V"));
        Field sender = field(base, "A1D");
        if (sender.getType() != String.class) throw new NoSuchFieldException("X.0DKm sender");
        Method serverId = model.getMethod("A0o");
        Method clientContext = model.getMethod("A0n");
        if (serverId.getReturnType() != String.class || clientContext.getReturnType() != String.class) {
            throw new NoSuchMethodException("X.01hK ids");
        }
        Field modelThread = field(base, IgNames.m("0DKm.A0T"));
        Field threadKeyId = field(modelThread.getType(), "A00");

        hostLoader = loader;
        modelClass = model;
        typeField = type;
        senderField = sender;
        serverIdMethod = serverId;
        clientContextMethod = clientContext;
        modelThreadField = modelThread;
        threadKeyIdField = threadKeyId;
        installed = true;
        visualField = optionalVisual(model);
        ComposeSwipeOffsets.install(bridge, loader);

        CurrentThreadTracker.install(loader);
        CurrentThreadTracker.addScreenListener(screen -> {
            if (FeatureFlags.directMediaLibrary) attachWhenReady(new WeakReference<>(screen), 0);
        });
        ModuleLog.line("(InstaEclipse | MediaLibrary) compose lazy inline installed");
    }

    private static Field optionalVisual(Class<?> model) {
        for (Class<?> owner = model; owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            try {
                Field visual = field(owner, "A0J");
                if (visual.getType().getName().equals(IgNames.c("X.02jG"))) return visual;
            } catch (ReflectiveOperationException absent) { /* the badge then only knows "view once" */ }
        }
        return null;
    }

    /** What the sender chose, before "Unlimited View Once" made the message look permanent. */
    private static String originalMode(Object message) {
        try {
            return visualField == null ? null : GhostPermanentViewHook.originalMode(visualField.get(message));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    private static void ensureExpanderInstalled() {
        ClassLoader loader = hostLoader;
        if (loader != null && !ComposeLazyRowExpander.isInstalled()) {
            ComposeLazyRowExpander.install(loader);
        }
    }

    private static void attachWhenReady(WeakReference<View> screenRef, int tries) {
        View screen = screenRef.get();
        if (screen == null || !FeatureFlags.directMediaLibrary) return;
        View host = ComposeChatRows.hostIn(screen);
        if (host == null) {
            if (tries < MAX_ATTACH_TRIES) {
                if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
                mainHandler.postDelayed(() -> attachWhenReady(screenRef, tries + 1), ATTACH_RETRY_MS);
            }
            return;
        }
        if (!OVERLAYS.containsKey(host)) {
            if (!installTouchHook(host)) return;
            LazyOverlay overlay = new LazyOverlay(host);
            OVERLAYS.put(host, overlay);
            DirectTrace.summary("inline_lazy", "result=host_attached");
        }
        host.invalidate();
    }

    private static boolean installTouchHook(View host) {
        try {
            Method dispatch = host.getClass().getMethod("dispatchTouchEvent", MotionEvent.class);
            if (TOUCH_HOOKED.contains(dispatch)) return true;
            XposedBridge.hookMethod(dispatch, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    JitGuard.tick(param.method);
                    if (Looper.myLooper() != Looper.getMainLooper()) return;
                    if (!(param.thisObject instanceof View view) || !(param.args[0] instanceof MotionEvent event)) return;
                    LazyOverlay overlay = OVERLAYS.get(view);
                    if (overlay == null) return;
                    MotionEvent replacement = overlay.onTouch(event);
                    if (replacement != null) {
                        param.setObjectExtra(EXTRA_CANCEL_EVENT, replacement);
                        param.args[0] = replacement;
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object extra = param.getObjectExtra(EXTRA_CANCEL_EVENT);
                    if (extra instanceof MotionEvent synthetic) synthetic.recycle();
                }
            });
            TOUCH_HOOKED.add(dispatch);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            DirectTrace.summary("inline_lazy", "result=touch_dispatch_unavailable");
            return false;
        }
    }

    static boolean isEphemeralKind(String kind) {
        return "EXPIRING_MEDIA".equals(kind) || "VISUAL_MEDIA".equals(kind);
    }

    private static boolean isEphemeralMessage(Object message) {
        if (message == null || !modelClass.isInstance(message)) return false;
        try {
            Object kind = typeField.get(message);
            String name = kind instanceof Enum<?> e ? e.name() : String.valueOf(kind);
            return isEphemeralKind(name);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }

    /** Same target photo bubble height as DirectInlinePreview.applyCompose (140dp..340dp + 8dp gap). */
    static int desiredBubbleHeight(float density, int bitmapWidth, int bitmapHeight) {
        if (density <= 0f) return 0;
        int width = Math.round(240f * density);
        int height = Math.round(width * (float) Math.max(1, bitmapHeight) / Math.max(1, bitmapWidth));
        height = Math.max(Math.round(140f * density), Math.min(Math.round(340f * density), height));
        int gap = Math.round(4f * density);
        return height + 2 * gap;
    }

    /**
     * Computes {@code {left, top, right, bottom}} in host coordinates for an ephemeral row, staying
     * strictly inside {@code [rowTop, rowBottom]} so adjacent Compose rows are never overlapped.
     * Returns {@code null} when the visible slice is too small to render or tap cleanly.
     *
     * @param overNativePhoto Instagram draws the photo itself in this row, over its full height
     */
    static int[] bubbleRect(int hostWidth, float rowTop, float rowBottom, float density,
                            int bitmapWidth, int bitmapHeight, boolean fromMe) {
        return bubbleRect(hostWidth, 0f, rowTop, 0f, rowBottom, density, bitmapWidth, bitmapHeight, fromMe, false);
    }

    static int[] bubbleRect(int hostWidth, float rowLeft, float rowTop, float rowRight, float rowBottom,
                            float density, int bitmapWidth, int bitmapHeight, boolean fromMe,
                            boolean overNativePhoto) {
        float rowHeight = rowBottom - rowTop;
        if (hostWidth <= 0 || density <= 0f || rowHeight < Math.round(20f * density)) return null;
        boolean tall = rowHeight >= Math.round(100f * density);
        // Cover all of Instagram's own photo, or it shows around ours.
        int pad = overNativePhoto ? 0 : Math.round(2f * density);
        int top = Math.round(rowTop) + pad;
        int bottom = Math.round(rowBottom) - pad;
        int availHeight = bottom - top;
        if (availHeight <= 0) return null;

        int edge = Math.round(8f * density);
        int incomingStart = Math.round((tall ? INCOMING_START_DP : 48f) * density);
        int maxWidth = Math.min(Math.round(240f * density), Math.max(1, hostWidth - incomingStart - edge));
        int width;
        if (tall) {
            int aspectW = (int) Math.ceil(availHeight * (double) Math.max(1, bitmapWidth) / Math.max(1, bitmapHeight));
            int minTileW = Math.min(maxWidth, Math.round(140f * density));
            width = Math.max(minTileW, Math.min(maxWidth, aspectW));
        } else {
            // Compact unexpanded fallback: keep a proportional thumbnail rather than a flat ribbon.
            int aspectW = Math.round(availHeight * (float) Math.max(1, bitmapWidth) / Math.max(1, bitmapHeight));
            int minW = Math.min(maxWidth, availHeight);
            int maxCompactW = Math.min(maxWidth, Math.round(availHeight * 1.4f));
            width = Math.max(minW, Math.min(maxCompactW, aspectW));
        }
        int left, right;
        float rowWidth = rowRight - rowLeft;
        if (rowWidth > 0f && rowWidth < hostWidth * 0.85f) {
            // Bubble-tight bounds from Compose: anchor directly to the bubble edge so swipes stay locked 1:1.
            width = Math.max(width, Math.min(maxWidth, Math.round(rowWidth)));
            if (fromMe) {
                right = Math.round(rowRight);
                left = right - width;
            } else {
                left = Math.round(rowLeft);
                right = left + width;
            }
        } else {
            int dx = rowWidth >= hostWidth * 0.85f ? Math.round(rowLeft) : 0;
            if (fromMe) {
                right = hostWidth - edge + dx;
                left = Math.max(edge + dx, right - width);
            } else {
                left = incomingStart + dx;
                right = Math.min(hostWidth - edge + dx, left + width);
            }
        }
        if (right <= left) return null;
        return new int[] { left, top, right, bottom };
    }

    /**
     * Resolves unclipped vertical bounds {@code {top, bottom}} for a row whose visible bounds from
     * {@link ComposeChatRows} may be clipped at the top or bottom edge of the host viewport.
     *
     * <ul>
     *   <li>Bottom-clipped rows anchor to {@code rowTop} and extend downward so they never overlap
     *       messages above.</li>
     *   <li>Top-clipped rows anchor to {@code rowBottom} and extend upward so the photo keeps its
     *       full height and width while scrolling out instead of shrinking.</li>
     *   <li>Unclipped rows inside the viewport fall back to
     *       {@link ComposeLazyRowExpander#expandedVerticalBounds}.</li>
     * </ul>
     */
    static float[] resolveVerticalBounds(float rowTop, float rowBottom, int hostHeight,
                                         float edgeSlop, int fullHeightPx, boolean reverseLayout) {
        float rowHeight = rowBottom - rowTop;
        if (fullHeightPx <= 0 || rowHeight >= fullHeightPx) {
            return new float[] { rowTop, rowBottom };
        }
        boolean clippedTop = rowTop <= edgeSlop;
        boolean clippedBottom = hostHeight > 0 && rowBottom >= hostHeight - edgeSlop;
        if (clippedBottom && !clippedTop) {
            return new float[] { rowTop, rowTop + fullHeightPx };
        }
        if (clippedTop && !clippedBottom) {
            return new float[] { rowBottom - fullHeightPx, rowBottom };
        }
        if (clippedTop && clippedBottom) {
            return new float[] { rowTop, rowBottom };
        }
        return ComposeLazyRowExpander.expandedVerticalBounds(rowTop, rowBottom, fullHeightPx, reverseLayout);
    }

    private static boolean isAllDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static void requestRemeasure(View view) {
        ComposeLazyRowExpander.forceLazyRemeasure();
        view.requestLayout();
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getClass().getName().endsWith("AndroidComposeView")
                        || child instanceof android.view.ViewGroup) {
                    child.requestLayout();
                }
            }
        }
        view.invalidate();
    }

    private static final class Entry {
        final ImportRequest selection;
        final String clientContext;
        final int generation;
        final String originalMode;
        InlineCopyCache.Preview displayed;
        Bitmap drawableBitmap;
        DirectInlinePreview.RoundedPhoto drawable;
        boolean presentedReported;
        float lastRowHeight;
        float fullRowHeight;
        int remeasureAttempts;
        long lastRemeasureMs;

        Entry(ImportRequest selection, String clientContext, int generation, String originalMode) {
            this.originalMode = originalMode;
            this.selection = selection;
            this.clientContext = clientContext;
            this.generation = generation;
        }

        DirectInlinePreview.RoundedPhoto photoDrawable(float radius) {
            InlineCopyCache.Preview current = displayed;
            if (current == null || current.bitmap == null) return null;
            if (drawable == null || drawableBitmap != current.bitmap) {
                drawableBitmap = current.bitmap;
                drawable = new DirectInlinePreview.RoundedPhoto(current.bitmap, radius);
            }
            drawable.badge(EphemeralBadge.of(originalMode, current.viewOnce), radius / 16f);
            return drawable;
        }
    }

    private static final class Rendered {
        final Entry entry;
        final int left, top, right, bottom;

        Rendered(Entry entry, int[] rect) {
            this.entry = entry;
            this.left = rect[0];
            this.top = rect[1];
            this.right = rect[2];
            this.bottom = rect[3];
        }

        boolean sameAs(Rendered other) {
            return other != null && entry == other.entry
                    && entry.displayed == other.entry.displayed
                    && left == other.left && top == other.top
                    && right == other.right && bottom == other.bottom;
        }
    }

    private static final class LazyOverlay extends Drawable
            implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private static final long FOREGROUND_CHECK_INTERVAL_MS = 250L;
        private static final long EMPTY_SCAN_INTERVAL_MS = 50L;

        private final View host;
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF strokeRect = new RectF();
        private final Map<String, Entry> entries = new HashMap<>();
        private final Map<Object, Entry> messageCache = new IdentityHashMap<>();
        private List<Rendered> rendered = Collections.emptyList();
        private long currentOpenId = -1L;
        private int nextGeneration;
        private Activity currentActivity;
        private CurrentConversation.Snapshot currentForeground;
        private long lastForegroundCheckMs;
        private long lastEmptyScanMs;
        private int lastVisibleCount;
        private long perfWindowStartMs;
        private long perfTotalNs;
        private long perfMaxNs;
        private int perfFrames;
        private BubbleTap activeTap;
        private Entry activeEntry;

        LazyOverlay(View host) {
            this.host = host;
            float dp = host.getResources().getDisplayMetrics().density;
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(Math.max(1f, dp));
            border.setColor(0x38FFFFFF);
            host.getOverlay().add(this);
            host.addOnAttachStateChangeListener(this);
            if (host.isAttachedToWindow()) onViewAttachedToWindow(host);
        }

        private void invalidateOverlay() {
            int w = host.getWidth(), h = host.getHeight();
            if (w > 0 && h > 0) setBounds(0, 0, w, h);
            invalidateSelf();
        }

        @Override public void onViewAttachedToWindow(View v) {
            host.getViewTreeObserver().addOnPreDrawListener(this);
            ComposeSwipeOffsets.onReply(this::onNativeReply);
        }

        @Override public void onViewDetachedFromWindow(View v) {
            host.getViewTreeObserver().removeOnPreDrawListener(this);
            resetState(false);
        }

        private void resetState(boolean invalidate) {
            boolean hadAnything = !entries.isEmpty() || !rendered.isEmpty();
            entries.clear();
            messageCache.clear();
            rendered = Collections.emptyList();
            currentOpenId = -1L;
            currentActivity = null;
            currentForeground = null;
            lastForegroundCheckMs = 0L;
            lastEmptyScanMs = 0L;
            lastVisibleCount = 0;
            activeTap = null;
            activeEntry = null;
            ComposeLazyRowExpander.clear();
            if (invalidate && hadAnything) invalidateOverlay();
        }

        private void hideRendered() {
            if (!rendered.isEmpty()) {
                rendered = Collections.emptyList();
                activeTap = null;
                activeEntry = null;
                invalidateOverlay();
            }
        }

        @Override public boolean onPreDraw() {
            if (!FeatureFlags.directMediaLibrary) {
                resetState(true);
                return true;
            }
            if (!host.isShown() || !host.isAttachedToWindow()) {
                hideRendered();
                return true;
            }
            long nowMs = android.os.SystemClock.uptimeMillis();
            if (lastVisibleCount == 0 && rendered.isEmpty()
                    && currentForeground != null && nowMs - lastEmptyScanMs < EMPTY_SCAN_INTERVAL_MS) {
                return true;
            }
            boolean tracePerf = DirectTrace.enabled();
            long t0 = tracePerf ? System.nanoTime() : 0L;

            Activity activity = currentActivity != null ? currentActivity : DirectInlinePreview.activity(host.getContext());
            CurrentConversation.Snapshot foreground = activity == null ? null
                    : CurrentConversation.resolveCached(activity, currentForeground);
            if (foreground == null) {
                activity = DirectInlinePreview.activity(host.getContext());
                foreground = activity == null ? null : CurrentConversation.resolve(activity);
            }
            if (foreground == null) {
                // Transient unresolved frame (e.g. sheet/transition): hide overlay but keep expansion targets.
                currentForeground = null;
                hideRendered();
                return true;
            }
            if (foreground != currentForeground) {
                DirectScreen.note(activity, foreground.accountId, foreground.threadId);
            }
            if (foreground.openId != currentOpenId) {
                entries.clear();
                messageCache.clear();
                rendered = Collections.emptyList();
                activeTap = null;
                activeEntry = null;
                lastVisibleCount = 0;
                currentOpenId = foreground.openId;
                ComposeLazyRowExpander.enterOpen(currentOpenId);
                ComposeSwipeOffsets.forgetMoved();
            }
            currentActivity = activity;
            currentForeground = foreground;

            List<ComposeChatRows.Row> visible = ComposeChatRows.rows(host, DirectComposeLazyPreview::isEphemeralMessage);
            lastVisibleCount = visible.size();
            if (visible.isEmpty()) {
                lastEmptyScanMs = nowMs;
                hideRendered();
                recordPerf(tracePerf, t0, nowMs, 0);
                return true;
            }
            float dp = host.getResources().getDisplayMetrics().density;
            int hostWidth = host.getWidth();
            int hostHeight = host.getHeight();
            float compactCutoff = 100f * dp;
            float edgeSlop = Math.max(4f, 4f * dp);
            List<Rendered> nextRendered = new ArrayList<>(visible.size());
            boolean needsRemeasure = false;
            boolean expanderInstalled = ComposeLazyRowExpander.isInstalled();

            for (ComposeChatRows.Row row : visible) {
                Entry entry = resolveEntry(activity, foreground, row.message, row.bottom - row.top);
                if (entry == null) continue;
                expanderInstalled = ComposeLazyRowExpander.isInstalled();
                float top = row.top;
                float bottom = row.bottom;
                float rowHeight = bottom - top;
                entry.lastRowHeight = rowHeight;
                if (entry.displayed == null || entry.displayed.bitmap == null) continue;
                boolean clippedTop = top <= edgeSlop;
                boolean clippedBottom = hostHeight > 0 && bottom >= hostHeight - edgeSlop;
                ComposeLazyRowExpander.Expansion exp = expanderInstalled
                        ? ComposeLazyRowExpander.appliedFor(currentOpenId, entry.selection.messageKey, entry.clientContext)
                        : null;
                // Permanent ("Keep in chat") tall tiles are already rendered natively by Compose;
                // overlaying them causes a double image. Only render view-once, expanded, or compact pills.
                if (exp == null && !entry.displayed.viewOnce
                        && (rowHeight >= compactCutoff || clippedTop || clippedBottom)) {
                    continue;
                }
                if (!clippedTop && !clippedBottom && rowHeight > entry.fullRowHeight) {
                    entry.fullRowHeight = rowHeight;
                }
                int bw = entry.displayed.bitmap.getWidth();
                int bh = entry.displayed.bitmap.getHeight();
                if (exp != null) {
                    entry.remeasureAttempts = 0;
                    float[] bounds = resolveVerticalBounds(
                            top, bottom, hostHeight, edgeSlop, exp.appliedHeightPx, exp.reverseLayout);
                    top = bounds[0];
                    bottom = bounds[1];
                } else if (expanderInstalled && rowHeight < compactCutoff) {
                    int desiredH = desiredBubbleHeight(dp, bw, bh);
                    boolean registered = ComposeLazyRowExpander.registerTarget(
                            currentOpenId, entry.selection.messageKey, entry.clientContext, desiredH);
                    if (registered || (entry.remeasureAttempts < 4 && nowMs - entry.lastRemeasureMs >= 150L)) {
                        entry.remeasureAttempts++;
                        entry.lastRemeasureMs = nowMs;
                        needsRemeasure = true;
                    }
                    // Wait for expansion instead of drawing a small square over "(1)".
                    if (entry.remeasureAttempts <= 4) continue;
                } else if ((clippedTop || clippedBottom) && entry.fullRowHeight > rowHeight) {
                    float[] bounds = resolveVerticalBounds(
                            top, bottom, hostHeight, edgeSlop, Math.round(entry.fullRowHeight), true);
                    top = bounds[0];
                    bottom = bounds[1];
                }
                int[] rect = bubbleRect(hostWidth, row.left, top, row.right, bottom, dp, bw, bh, entry.selection.fromMe,
                        exp == null && bottom - top >= compactCutoff);
                if (rect != null) nextRendered.add(new Rendered(entry, rect));
            }
            if (needsRemeasure) {
                host.post(() -> requestRemeasure(host));
            }
            boolean moved = followNative();
            if (moved || !sameRendered(rendered, nextRendered)) {
                rendered = nextRendered;
                invalidateOverlay();
            }
            recordPerf(tracePerf, t0, nowMs, visible.size());
            return true;
        }

        /** Takes this frame's offset from Instagram, after it moved its own rows. True when it changed. */
        private boolean followNative() {
            if (!ComposeSwipeOffsets.knowsReveal()) return false;
            float now = ComposeSwipeOffsets.reveal();
            if (now == swipeAllDx) return false;
            swipeAllDx = now;
            return true;
        }

        private void onNativeReply() {
            float px = ComposeSwipeOffsets.reply();
            if (px == 0f) {
                if (swipeRowDx != 0f) host.postOnAnimation(springBack);
                return;
            }
            if (dragRowEntry == null) return;
            host.removeCallbacks(springBack);
            swipeRowEntry = dragRowEntry;
            swipeRowDx = px;
            invalidateOverlay();
        }

        private void recordPerf(boolean tracePerf, long t0, long nowMs, int visibleCount) {
            if (!tracePerf) return;
            long dt = System.nanoTime() - t0;
            perfTotalNs += dt;
            if (dt > perfMaxNs) perfMaxNs = dt;
            perfFrames++;
            if (perfWindowStartMs == 0L) perfWindowStartMs = nowMs;
            if (nowMs - perfWindowStartMs >= 2000L && perfFrames > 0) {
                long avgUs = (perfTotalNs / perfFrames) / 1000L;
                long maxUs = perfMaxNs / 1000L;
                DirectTrace.summary("inline_lazy_perf", "frames=" + perfFrames
                        + " avg_us=" + avgUs + " max_us=" + maxUs
                        + " vis=" + visibleCount + " exp=" + ComposeLazyRowExpander.isInstalled());
                perfWindowStartMs = nowMs;
                perfTotalNs = 0L;
                perfMaxNs = 0L;
                perfFrames = 0;
            }
        }

        private Entry resolveEntry(Activity activity, CurrentConversation.Snapshot foreground,
                                   Object message, float initialRowHeight) {
            Entry fast = messageCache.get(message);
            if (fast != null) return fast;
            try {
                Object kind = typeField.get(message);
                String kindName = kind instanceof Enum<?> e ? e.name() : String.valueOf(kind);
                if (!isEphemeralKind(kindName)) return null;
                ensureExpanderInstalled();
                String key = (String) serverIdMethod.invoke(message);
                String local = (String) clientContextMethod.invoke(message);
                String sender = (String) senderField.get(message);
                Object threadKey = modelThreadField.get(message);
                String modelThread = threadKey == null ? null : (String) threadKeyIdField.get(threadKey);
                if (ImportRequest.validKey(modelThread) && !modelThread.equals(foreground.threadId)) return null;
                if (!ImportRequest.validKey(key) || !isAllDigits(key) || key.equals(local)
                        || !ImportRequest.validKey(sender)) {
                    return null;
                }
                boolean fromMe = foreground.accountId.equals(sender);
                String slot = key + ":" + fromMe;
                Entry existing = entries.get(slot);
                if (existing != null) {
                    messageCache.put(message, existing);
                    return existing;
                }

                ImportRequest selection = ImportRequest.forMessage(DirectStoreScanner.HOST,
                        foreground.accountId, foreground.threadId, key, fromMe);
                int generation = ++nextGeneration;
                Entry entry = new Entry(selection, local, generation, originalMode(message));
                entry.lastRowHeight = initialRowHeight;
                entries.put(slot, entry);
                messageCache.put(message, entry);

                DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                        "inline_lazy", "result=lookup kind=" + kindName);
                InlineCopyCache.Preview cached = InlineCopyCache.cached(activity, selection, foreground.openId, false);
                if (cached != null && PreviewRoute.choose(true, true, cached.viewOnce, selection.fromMe) == PreviewRoute.COPY) {
                    entry.displayed = cached;
                }
                long openId = foreground.openId;
                DirectInlinePreview.lookup(activity, selection, foreground, generation,
                        () -> host.isAttachedToWindow() && currentOpenId == openId && entries.get(slot) == entry,
                        copy -> {
                            if (currentOpenId != openId || entries.get(slot) != entry) return;
                            boolean changed = (copy == null) != (entry.displayed == null)
                                    || (copy != null && !copy.matches(entry.displayed));
                            entry.displayed = copy;
                            if (changed) {
                                if (copy != null) {
                                    DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                                            "inline_lazy", "result=rendered from_me=" + selection.fromMe);
                                    float dp = host.getResources().getDisplayMetrics().density;
                                    if (copy.bitmap != null && ComposeLazyRowExpander.isInstalled()
                                            && entry.lastRowHeight > 0f && entry.lastRowHeight < 100f * dp) {
                                        int desiredH = desiredBubbleHeight(dp, copy.bitmap.getWidth(),
                                                copy.bitmap.getHeight());
                                        if (ComposeLazyRowExpander.registerTarget(openId, selection.messageKey,
                                                local, desiredH)) {
                                            entry.remeasureAttempts = 1;
                                            entry.lastRemeasureMs = android.os.SystemClock.uptimeMillis();
                                            requestRemeasure(host);
                                        }
                                    }
                                }
                                lastEmptyScanMs = 0L;
                                invalidateOverlay();
                            }
                            if (copy != null && copy.viewOnce && !entry.presentedReported) {
                                entry.presentedReported = true;
                                DirectInlinePreview.reportPresented(host, selection,
                                        () -> host.isAttachedToWindow() && currentOpenId == openId
                                                && entries.get(slot) == entry && copy.matches(entry.displayed)
                                                && FeatureFlags.directMediaLibrary
                                                && CurrentConversation.stillOpen(activity, foreground));
                            }
                        });
                return entry;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                DirectTrace.summary("inline_lazy", "result=" + failure.getClass().getSimpleName());
                return null;
            }
        }

        private static boolean sameRendered(List<Rendered> a, List<Rendered> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) {
                if (!a.get(i).sameAs(b.get(i))) return false;
            }
            return true;
        }

        private float dragStartX, dragStartY;
        private int dragAxis; // 0 = undecided, 1 = horizontal, -1 = vertical
        private Entry dragRowEntry;
        private float swipeAllDx, swipeRowDx;
        private Entry swipeRowEntry;
        private final Runnable springBack = new Runnable() {
            @Override public void run() {
                if (dragAxis == 1) return;
                boolean guessed = !ComposeSwipeOffsets.knowsReveal();
                if (guessed) swipeAllDx *= 0.68f;
                swipeRowDx *= 0.68f;
                if (guessed && Math.abs(swipeAllDx) < 0.5f) swipeAllDx = 0f;
                if (Math.abs(swipeRowDx) < 0.5f) {
                    swipeRowDx = 0f;
                    swipeRowEntry = null;
                }
                invalidateOverlay();
                if ((guessed && swipeAllDx != 0f) || swipeRowDx != 0f) {
                    host.postOnAnimation(this);
                }
            }
        };

        @Override public void draw(Canvas canvas) {
            if (rendered.isEmpty()) return;
            float dp = host.getResources().getDisplayMetrics().density;
            float radius = 16f * dp;
            canvas.save();
            canvas.clipRect(0, 0, host.getWidth(), host.getHeight());
            for (Rendered item : rendered) {
                DirectInlinePreview.RoundedPhoto photo = item.entry.photoDrawable(radius);
                if (photo == null) continue;
                int dx = Math.round(swipeAllDx + (item.entry == swipeRowEntry ? swipeRowDx : 0f));
                int l = item.left + dx, r = item.right + dx;
                photo.setBounds(l, item.top, r, item.bottom);
                photo.draw(canvas);
                strokeRect.set(l, item.top, r, item.bottom);
                canvas.drawRoundRect(strokeRect, radius, radius, border);
            }
            canvas.restore();
        }

        /** Returns a synthetic ACTION_CANCEL when a kept-copy tap was handled, or null otherwise. */
        MotionEvent onTouch(MotionEvent event) {
            if (!FeatureFlags.directMediaLibrary || rendered.isEmpty()) {
                activeTap = null;
                activeEntry = null;
                dragAxis = 0;
                dragRowEntry = null;
                return null;
            }
            int action = event.getActionMasked();
            float x = event.getX(), y = event.getY();
            float dp = host.getResources().getDisplayMetrics().density;
            switch (action) {
                case MotionEvent.ACTION_DOWN: {
                    activeTap = null;
                    activeEntry = null;
                    dragStartX = x;
                    dragStartY = y;
                    dragAxis = 0;
                    dragRowEntry = null;
                    ComposeSwipeOffsets.onReply(this::onNativeReply);
                    host.removeCallbacks(springBack);
                    float slop = 24f * dp;
                    for (int i = rendered.size() - 1; i >= 0; i--) {
                        Rendered item = rendered.get(i);
                        if (y >= item.top && y <= item.bottom) dragRowEntry = item.entry;
                        BubbleTap tap = new BubbleTap(item.left, item.top, item.right, item.bottom, slop);
                        if (tap.down(x, y)) {
                            activeTap = tap;
                            activeEntry = item.entry;
                            DirectTrace.event(item.entry.selection.accountKey, item.entry.selection.threadKey,
                                    item.entry.selection.messageKey, "inline_tap",
                                    "path=compose_lazy action=down inside=true");
                            break;
                        }
                    }
                    // Do not swallow ACTION_DOWN so the LazyColumn can scroll normally if the user drags.
                    return null;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (activeTap != null) {
                        activeTap.move(x, y);
                        if (!activeTap.tracking()) {
                            activeTap = null;
                            activeEntry = null;
                        }
                    }
                    float dx = x - dragStartX;
                    float dy = y - dragStartY;
                    if (dragAxis == 0) {
                        float touchSlop = 8f * dp;
                        if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) {
                            dragAxis = Math.abs(dx) > Math.abs(dy) * 1.15f ? 1 : -1;
                        }
                    }
                    if (dragAxis == 1) {
                        // Only where Instagram's own offsets couldn't be read are they estimated here.
                        if (dx < 0f && ComposeSwipeOffsets.knowsReveal()) {
                            // onPreDraw follows the real value.
                        } else if (dx < 0f) {
                            // Left swipe reveals timestamps across all rows.
                            swipeAllDx = Math.max(-72f * dp, dx * 0.72f);
                            swipeRowDx = 0f;
                            swipeRowEntry = null;
                        } else if (dragRowEntry != null && !ComposeSwipeOffsets.knowsReply()) {
                            // Right swipe pulls only the touched row for reply.
                            if (!ComposeSwipeOffsets.knowsReveal()) swipeAllDx = 0f;
                            swipeRowEntry = dragRowEntry;
                            swipeRowDx = Math.min(64f * dp, dx * 0.65f);
                        }
                        invalidateOverlay();
                    }
                    return null;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL: {
                    if (activeTap != null) activeTap.cancel();
                    activeTap = null;
                    activeEntry = null;
                    dragAxis = 0;
                    dragRowEntry = null;
                    if (swipeAllDx != 0f || swipeRowDx != 0f) host.postOnAnimation(springBack);
                    return null;
                }
                case MotionEvent.ACTION_UP: {
                    dragAxis = 0;
                    dragRowEntry = null;
                    if (swipeAllDx != 0f || swipeRowDx != 0f) host.postOnAnimation(springBack);
                    if (activeTap == null || activeEntry == null) return null;
                    boolean opens = activeTap.up(x, y);
                    Entry tapped = activeEntry;
                    activeTap = null;
                    activeEntry = null;
                    DirectTrace.event(tapped.selection.accountKey, tapped.selection.threadKey,
                            tapped.selection.messageKey, "inline_tap",
                            "path=compose_lazy action=up tap=" + opens);
                    if (!opens || currentActivity == null || currentForeground == null) return null;
                    Activity activity = currentActivity;
                    CurrentConversation.Snapshot foreground = currentForeground;
                    long openId = foreground.openId;
                    DirectGalleryLauncher.open(activity, tapped.selection,
                            DirectInlinePreview.tapGuard(activity, foreground, tapped.selection,
                                    () -> host.isAttachedToWindow() && currentOpenId == openId
                                            && tapped.displayed != null), true);
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    return cancel;
                }
                default:
                    return null;
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
