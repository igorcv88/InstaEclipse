package ps.reso.instaeclipse.library.android;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import ps.reso.instaeclipse.utils.core.IgNames;
import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.ghost.UnsentMarkerHook;
import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;

/** Local preview on the 454 conventional media row, without replacing the native media view. */
final class DirectInlinePreview {
    private static final ThreadPoolExecutor READS = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16), task -> new Thread(task, "ie-direct-inline"));
    private final Map<FrameLayout, WeakReference<Binding>> bindings = new WeakHashMap<>();
    private static final java.util.Set<String> BINDER_COMBOS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final class Binding {
        ImageView overlay;
        int generation;
        View.OnAttachStateChangeListener attachment;
        /** Visual (view-once/replay) bubble: native children hidden while the copy is shown. */
        View[] hidden;
        int[] hiddenVisibility;
        /** Resize the frame to a photo bubble (the "(1) Photo" pill). */
        boolean visual;
        /** An ephemeral row: hide the native glyphs while the copy is shown. */
        boolean ephemeral;
        /** The overlay shows the copy itself, not the placeholder. */
        InlineCopyCache.Preview displayed;
    }

    private DirectInlinePreview() {}

    static void install(ClassLoader loader) throws ReflectiveOperationException {
        DirectInlinePreview preview = new DirectInlinePreview();
        preview.hook(loader);
        try {
            preview.hookVisual(loader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            DirectTrace.summary("inline_visual_install", "result=" + mismatch.getClass().getSimpleName());
            ps.reso.instaeclipse.utils.log.ModuleLog.error("(InstaEclipse | MediaLibrary) visual inline unavailable: " + DirectTrace.reason(mismatch));
        }
    }

    /**
     * 454 ephemeral rows (view-once, replay, keep in chat, expired). Both bind a model that extends
     * X.0B79, whose delegate (X.0B79.A00) is the row props X.03QJ: identifier CpM(), thread A05,
     * direction A09, as on the conventional row.
     * <ul>
     *   <li>X.02vL pill ("(1) Photo"): holder X.0AHX, bubble frame A04, icon A05, label A06,
     *       progress A08; the pill becomes a photo bubble.</li>
     *   <li>X.0ThE thumbnail tile (blurred or expired noise): holder X.0Ths, frame A01, image A03,
     *       glyph A02; the copy covers the tile.</li>
     * </ul>
     * With a kept copy for exactly this message the copy is shown and opens from the library;
     * otherwise the row stays native.
     */
    private void hookVisual(ClassLoader loader) throws ReflectiveOperationException {
        hookEphemeralRow(loader, "X.02vL", "X.0AHX", "A04", new String[] {"A05", "A06", "A08"}, true);
        hookEphemeralRow(loader, "X.0ThE", "X.0Ths", "A01", new String[] {"A00", "A02", "A03", "A04"}, false);
        ps.reso.instaeclipse.utils.log.ModuleLog.line("(InstaEclipse | MediaLibrary) visual inline installed");
        try {
            hookCompose(loader);
            ps.reso.instaeclipse.utils.log.ModuleLog.line("(InstaEclipse | MediaLibrary) compose inline installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            DirectTrace.summary("inline_compose_install", "result=" + mismatch.getClass().getSimpleName());
            ps.reso.instaeclipse.utils.log.ModuleLog.error("(InstaEclipse | MediaLibrary) compose inline unavailable: " + DirectTrace.reason(mismatch));
        }
        try {
            traceBinders(loader, "X.0BID", "X.0Yza", IgNames.m("0Yza.BrX()"));
            traceBinders(loader, "X.0BO7", "X.0Zb2", IgNames.m("0Zb2.DLm()"));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            DirectTrace.summary("row_binder_install", "result=" + mismatch.getClass().getSimpleName());
        }
    }

    /**
     * 454 Compose message rows (the view-once pill "(1) Photo"): X.0BUa creates a MetaComposeView
     * row held by X.0D7T, bound with the message context X.01Fo. A ComposeView takes no child
     * views, so with a kept copy the row is drawn over through its ViewOverlay: the Compose content
     * is made invisible, the row takes the photo's height and a tap opens the copy. Everything is
     * restored on unbind and before every bind.
     */
    private void hookCompose(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> holder = DirectLibraryHook.hostClass(loader, IgNames.c("X.0D7T"));
        Class<?> wrapper = DirectLibraryHook.hostClass(loader, IgNames.c("X.01Fo"));
        Class<?> sessionType = DirectLibraryHook.hostClass(loader, "com.instagram.common.session.UserSession");
        Class<?> model = DirectLibraryHook.hostClass(loader, IgNames.c("X.01hK"));
        Class<?> base = DirectLibraryHook.hostClass(loader, IgNames.c("X.0DKm"));
        Field view = field(holder, IgNames.m("0D7T.A02"));
        Field session = field(wrapper, IgNames.m("01Fo.A0x"));
        Field message = field(wrapper, IgNames.m("01Fo.A0y"));
        Field type = field(base, IgNames.m("0DKm.A0V"));
        Field accountId = field(sessionType, "userId");
        // Same sender field as the verified 454 native media action.
        Field senderId = field(base, "A1D");
        if (senderId.getType() != String.class) throw new NoSuchFieldException("X.0DKm sender");
        Method serverIdOf = model.getMethod("A0o");
        Method clientContextOf = model.getMethod("A0n");
        if (serverIdOf.getReturnType() != String.class || clientContextOf.getReturnType() != String.class) {
            throw new NoSuchMethodException("X.01hK ids");
        }
        Field modelThread = field(base, IgNames.m("0DKm.A0T"));
        Field threadKeyId = field(modelThread.getType(), "A00");
        Field contextMetadata = field(wrapper, IgNames.m("01Fo.A0K"));
        Field metadataThread = field(contextMetadata.getType(), IgNames.m("019w.A0T"));
        Field wrappedThreadId = field(metadataThread.getType(), "A00");
        Method bind = null, unbind = null;
        for (Method candidate : holder.getDeclaredMethods()) {
            Class<?>[] types = candidate.getParameterTypes();
            // 454: bind(X.01Fo) and a bridge; 460: only the bridge, with the interface X.01Fo has.
            if (types.length == 1 && candidate.getReturnType() == void.class) {
                if (types[0] == wrapper) bind = candidate;
                else if (bind == null && types[0].isInterface() && types[0].isAssignableFrom(wrapper)) bind = candidate;
            }
            if (types.length == 0 && candidate.getName().equals(IgNames.m("0D7T.A0H()"))) unbind = candidate;
        }
        if (bind == null || unbind == null) throw new NoSuchMethodException("X.0D7T bind/unbind");
        try {
            // The other Compose row holder (X.0Bqa / X.0D8e) binds another model; trace which one shows up.
            Class<?> other = DirectLibraryHook.hostClass(loader, IgNames.c("X.0D8e"));
            for (Method candidate : other.getDeclaredMethods()) {
                if (!candidate.getName().equals(IgNames.m("0D8e.A0I()")) || candidate.getParameterTypes().length != 1) continue;
                XposedBridge.hookMethod(candidate, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam call) {
                        Object arg = call.args[0];
                        String combo = "X.0D8e.A0I arg=" + (arg == null ? "null" : arg.getClass().getName());
                        if (DirectTrace.enabled() && BINDER_COMBOS.size() < 256 && BINDER_COMBOS.add(combo)) {
                            DirectTrace.summary("row_binder", combo);
                        }
                    }
                });
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            DirectTrace.summary("row_binder_install", "compose_other=" + absent.getClass().getSimpleName());
        }

        XposedBridge.hookMethod(unbind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (mainThread() && view.get(call.thisObject) instanceof ViewGroup row) {
                    ps.reso.instaeclipse.mods.ghost.UnsentMarkerHook.unbindDirect(row);
                    clearCompose(row);
                }
            }
        });
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (mainThread() && view.get(call.thisObject) instanceof ViewGroup row) {
                    ps.reso.instaeclipse.mods.ghost.UnsentMarkerHook.unbindDirect(row);
                    clearCompose(row);
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (call.hasThrowable() || !mainThread()) return;
                try {
                    if (!(view.get(call.thisObject) instanceof ViewGroup row)) return;
                    Object context = call.args[0];
                    Object rowModel = context == null ? null : message.get(context);
                    if (!model.isInstance(rowModel)) return;
                    Object kind = type.get(rowModel);
                    String name = kind instanceof Enum<?> e ? e.name() : String.valueOf(kind);
                    DirectTrace.summary("inline_compose", "result=bind kind=" + name);
                    boolean mediaRow = "EXPIRING_MEDIA".equals(name) || "VISUAL_MEDIA".equals(name) || "MEDIA".equals(name);
                    if (!mediaRow && !FeatureFlags.keepUnsentInChat) return;
                    Object nativeSession = session.get(context);
                    if (nativeSession == null) {
                        DirectTrace.summary("inline_compose", "result=no_session");
                        return;
                    }
                    String account = (String) accountId.get(nativeSession);
                    ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.rememberSession(account, nativeSession);
                    String sender = (String) senderId.get(rowModel);
                    String key = (String) serverIdOf.invoke(rowModel);
                    String local = (String) clientContextOf.invoke(rowModel);
                    Object threadKey = modelThread.get(rowModel);
                    String thread = threadKey == null ? null : (String) threadKeyId.get(threadKey);
                    Object metadata = contextMetadata.get(context);
                    Object wrapped = metadata == null ? null : metadataThread.get(metadata);
                    String contextThread = wrapped == null ? null : (String) wrappedThreadId.get(wrapped);
                    if (ImportRequest.validKey(thread) && ImportRequest.validKey(contextThread)
                            && !thread.equals(contextThread)) return;
                    if (!ImportRequest.validKey(thread)) thread = contextThread;
                    if (!ImportRequest.validKey(key) || !key.matches("[0-9]+") || key.equals(local)
                            || !ImportRequest.validKey(account) || !ImportRequest.validKey(thread)
                            || !ImportRequest.validKey(sender)) {
                        DirectTrace.summary("inline_compose", "result=identity_rejected");
                        return;
                    }
                    boolean fromMe = account.equals(sender);
                    noteBound(row, account, thread);
                    if (!fromMe && FeatureFlags.keepUnsentInChat && FeatureFlags.keepUnsentMessages) {
                        ps.reso.instaeclipse.mods.ghost.UnsentMarkerHook.bindDirect(row, account, thread, key, sender);
                    }
                    if (!mediaRow || !FeatureFlags.directMediaLibrary) return;
                    Activity activity = activity(row.getContext());
                    if (activity == null) return;
                    CurrentConversation.Snapshot foreground = CurrentConversation.resolve(activity);
                    if (foreground != null) DirectScreen.note(activity, foreground.accountId, foreground.threadId);
                    if (foreground == null) {
                        DirectTrace.event(account, thread, key, "inline_compose", "result=scope_wait");
                        final String targetThread = thread;
                        final ImportRequest pending = ImportRequest.forMessage(DirectStoreScanner.HOST, account, targetThread, key, fromMe);
                        final boolean[] dispatched = {false};
                        for (int delay : new int[]{220, 600, 1200}) {
                            row.postDelayed(() -> {
                                if (dispatched[0] || !row.isAttachedToWindow() || !FeatureFlags.directMediaLibrary) return;
                                CurrentConversation.Snapshot later = CurrentConversation.resolve(activity);
                                if (later == null || !later.accountId.equals(account) || !later.threadId.equals(targetThread)) return;
                                dispatched[0] = true;
                                DirectScreen.note(activity, later.accountId, later.threadId);
                                requestCompose(row, activity, later, pending);
                            }, delay);
                        }
                        return;
                    }
                    if (!foreground.accountId.equals(account) || !foreground.threadId.equals(thread)) {
                        DirectTrace.event(account, thread, key, "inline_compose", "result=scope_unavailable");
                        return;
                    }
                    DirectTrace.event(account, thread, key, "inline_compose", "result=lookup kind=" + name);
                    requestCompose(row, activity, foreground,
                            ImportRequest.forMessage(DirectStoreScanner.HOST, account, thread, key, fromMe));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    DirectTrace.summary("inline_compose", "result=" + failure.getClass().getSimpleName());
                }
            }
        });
    }

    private static final class ComposeBinding {
        int generation;
        boolean applied;
        InlineCopyCache.Preview displayed;
        View content;
        int contentVisibility;
        int height, appliedHeight;
        android.graphics.drawable.Drawable photo;
        View.OnAttachStateChangeListener attachment;
        View.OnTouchListener touch;
        boolean handlingTouch;

        boolean showsCopy() {
            return applied && photo != null;
        }
    }

    private final Map<ViewGroup, ComposeBinding> composeBindings = new WeakHashMap<>();

    private final Set<Method> composeTouchDispatchers = new HashSet<>();

    private boolean installComposeTouchDispatcher(ViewGroup row) {
        try {
            Method dispatch = row.getClass().getMethod("dispatchTouchEvent", MotionEvent.class);
            if (composeTouchDispatchers.contains(dispatch)) return true;
            XposedBridge.hookMethod(dispatch, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!mainThread()) return;
                    ComposeBinding binding = composeBindings.get(param.thisObject);
                    if (binding == null || binding.touch == null
                            || !(param.args[0] instanceof MotionEvent event)) return;
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        binding.handlingTouch = binding.touch.onTouch((View) param.thisObject, event);
                        if (binding.handlingTouch) param.setResult(true);
                    } else if (binding.handlingTouch) {
                        binding.touch.onTouch((View) param.thisObject, event);
                        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                            binding.handlingTouch = false;
                        }
                        param.setResult(true);
                    }
                }
            });
            composeTouchDispatchers.add(dispatch);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            DirectTrace.summary("inline_compose", "result=touch_dispatch_unavailable");
            return false;
        }
    }

    private void requestCompose(ViewGroup row, Activity activity, CurrentConversation.Snapshot foreground,
                                ImportRequest selection) {
        ComposeBinding binding = new ComposeBinding();
        composeBindings.put(row, binding);
        binding.attachment = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View attached) {
                if (composeBindings.get(row) == binding) {
                    loadCompose(row, activity, foreground, selection, binding);
                }
            }

            @Override public void onViewDetachedFromWindow(View detached) {
                if (composeBindings.get(row) != binding) return;
                binding.generation++;
                restoreCompose(row, binding);
            }
        };
        row.addOnAttachStateChangeListener(binding.attachment);
        // In the bind itself: a cached copy is drawn in the row's very first frame.
        loadCompose(row, activity, foreground, selection, binding);
    }

    private void loadCompose(ViewGroup row, Activity activity, CurrentConversation.Snapshot foreground,
                             ImportRequest selection, ComposeBinding binding) {
        if (!FeatureFlags.directMediaLibrary || !CurrentConversation.stillOpen(activity, foreground)) return;
        int generation = ++binding.generation;
        InlineCopyCache.Preview cached = InlineCopyCache.cached(activity, selection, foreground.openId, true);
        if (cached != null && !cached.matches(binding.displayed) && PreviewRoute.choose(true, true, cached.viewOnce, selection.fromMe) == PreviewRoute.COPY) {
            applyCompose(row, activity, foreground, selection, binding, cached.bitmap);
            if (binding.showsCopy()) binding.displayed = cached;
        }
        lookup(activity, selection, foreground, generation,
                () -> row.isAttachedToWindow() && composeBindings.get(row) == binding && binding.generation == generation,
                copy -> {
                    if (copy == null || !copy.matches(binding.displayed)) {
                        restoreCompose(row, binding);
                        if (copy != null) {
                            applyCompose(row, activity, foreground, selection, binding, copy.bitmap);
                            if (binding.showsCopy()) binding.displayed = copy;
                        }
                    }
                    if (copy != null && copy.viewOnce && copy.matches(binding.displayed)) {
                        reportPresented(row, selection, () -> composeBindings.get(row) == binding
                                && binding.generation == generation && copy.matches(binding.displayed)
                                && FeatureFlags.directMediaLibrary && CurrentConversation.stillOpen(activity, foreground));
                    }
                });
    }

    private void applyCompose(ViewGroup row, Activity activity, CurrentConversation.Snapshot foreground,
                              ImportRequest selection, ComposeBinding binding, Bitmap thumbnail) {
        if (!FeatureFlags.directMediaLibrary || !CurrentConversation.stillOpen(activity, foreground)
                || !installComposeTouchDispatcher(row)) return;
        float dp = row.getResources().getDisplayMetrics().density;
        int width = Math.round(240 * dp);
        int height = Math.round(width * (float) thumbnail.getHeight() / Math.max(1, thumbnail.getWidth()));
        height = Math.max(Math.round(140 * dp), Math.min(Math.round(340 * dp), height));
        int gap = Math.round(4 * dp);
        int rowWidth = row.getWidth() > 0 ? row.getWidth() : row.getResources().getDisplayMetrics().widthPixels;
        // Same edges as the native bubbles: 48dp after the sender avatar, 8dp from the right edge.
        int left = selection.fromMe ? rowWidth - Math.round(8 * dp) - width : Math.round(48 * dp);
        RoundedPhoto photo = new RoundedPhoto(thumbnail, 18 * dp);
        photo.setBounds(left, gap, left + width, gap + height);

        binding.content = row.getChildCount() > 0 ? row.getChildAt(0) : null;
        if (binding.content != null) {
            binding.contentVisibility = binding.content.getVisibility();
            binding.content.setVisibility(View.INVISIBLE);
        }
        ViewGroup.LayoutParams params = row.getLayoutParams();
        binding.height = params == null ? ViewGroup.LayoutParams.WRAP_CONTENT : params.height;
        if (params != null) {
            binding.appliedHeight = height + 2 * gap;
            params.height = binding.appliedHeight;
            row.setLayoutParams(params);
        }
        row.getOverlay().add(photo);
        binding.photo = photo;
        binding.applied = true;
        android.graphics.Rect bounds = photo.getBounds();
        ps.reso.instaeclipse.library.core.BubbleTap tap = new ps.reso.instaeclipse.library.core.BubbleTap(
                bounds.left, bounds.top, bounds.right, bounds.bottom, 24 * dp);
        binding.touch = (touched, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    boolean taken = tap.down(event.getX(), event.getY());
                    DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                            "inline_tap", "path=compose action=down inside=" + taken
                                    + " bound=" + (composeBindings.get(row) == binding));
                    return taken;
                }
                case MotionEvent.ACTION_MOVE:
                    tap.move(event.getX(), event.getY());
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    tap.cancel();
                    DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                            "inline_tap", "path=compose action=cancel");
                    return true;
                case MotionEvent.ACTION_UP: {
                    boolean opens = tap.up(event.getX(), event.getY());
                    DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                            "inline_tap", "path=compose action=up tap=" + opens);
                    if (opens) {
                        DirectGalleryLauncher.open(activity, selection, tapGuard(activity, foreground, selection,
                                () -> composeBindings.get(row) == binding && binding.showsCopy()), true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                    tap.cancel();
                    return true;
                default:
                    return true;
            }
        };
        DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey, "inline_compose",
                "result=rendered from_me=" + selection.fromMe);
    }

    /**
     * The module confirmed this copy during the current conversation open and the row shows it:
     * once the frame holding it is committed (and the row is still showing that copy), the copy
     * counts as presented. A bitmap drawn from memory before that confirmation never counts.
     */
    private static void reportPresented(View row, ImportRequest selection, java.util.function.BooleanSupplier stillShown) {
        Runnable check = () -> {
            if (!stillShown.getAsBoolean() || !row.isAttachedToWindow() || !row.isShown()) {
                DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                        "inline_presented", "result=not_visible");
                return;
            }
            DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                    "inline_presented", "result=frame_committed from_me=" + selection.fromMe);
            ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.noteViewOnce(
                    selection.accountKey, selection.threadKey, selection.messageKey);
            ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.onCopyShown(
                    selection.accountKey, selection.threadKey, selection.messageKey, selection.fromMe);
        };
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            row.getViewTreeObserver().registerFrameCommitCallback(check);
            row.invalidate();
        } else {
            row.postOnAnimation(check);
        }
    }

    /**
     * What a tap on a kept copy requires, at the tap and again before launching: the row still shows
     * this message's copy, the feature is on, and the activity still shows the same conversation
     * open. A modal or the viewer over the thread does not end the open; another conversation,
     * account or a recreated screen does. Every refusal is traced with its reason.
     */
    static java.util.function.BooleanSupplier tapGuard(Activity activity, CurrentConversation.Snapshot foreground,
                                                       ImportRequest selection,
                                                       java.util.function.BooleanSupplier rowShowsCopy) {
        return () -> {
            String refused = !rowShowsCopy.getAsBoolean() ? "row_rebound"
                    : !FeatureFlags.directMediaLibrary ? "feature_off"
                    : CurrentConversation.whyNotStillOpen(activity, foreground);
            if (refused != null) {
                DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                        "inline_tap", "result=refused reason=" + refused);
            }
            return refused == null;
        };
    }

    private void clearCompose(ViewGroup row) {
        ComposeBinding binding = composeBindings.remove(row);
        if (binding == null) return;
        binding.generation++;
        row.removeOnAttachStateChangeListener(binding.attachment);
        restoreCompose(row, binding);
    }

    private static void restoreCompose(ViewGroup row, ComposeBinding binding) {
        if (!binding.applied) return;
        binding.applied = false;
        binding.touch = null;
        binding.handlingTouch = false;
        if (binding.photo != null) row.getOverlay().remove(binding.photo);
        binding.photo = null;
        binding.displayed = null;
        // Compare-and-restore: only what this binding changed, and only if still as it left it.
        if (binding.content != null && binding.content.getVisibility() == View.INVISIBLE) {
            binding.content.setVisibility(binding.contentVisibility);
        }
        binding.content = null;
        ViewGroup.LayoutParams params = row.getLayoutParams();
        if (params != null && params.height == binding.appliedHeight) {
            params.height = binding.height;
            row.setLayoutParams(params);
        }
    }

    /** A bitmap cropped to fill its bounds, with rounded corners. */
    private static final class RoundedPhoto extends android.graphics.drawable.Drawable {
        private final Bitmap bitmap;
        private final float radius;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG
                | android.graphics.Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.RectF area = new android.graphics.RectF();

        RoundedPhoto(Bitmap bitmap, float radius) {
            this.bitmap = bitmap;
            this.radius = radius;
        }

        @Override protected void onBoundsChange(android.graphics.Rect bounds) {
            android.graphics.BitmapShader shader = new android.graphics.BitmapShader(bitmap,
                    android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            float scale = Math.max(bounds.width() / (float) bitmap.getWidth(), bounds.height() / (float) bitmap.getHeight());
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setScale(scale, scale);
            matrix.postTranslate(bounds.left + (bounds.width() - bitmap.getWidth() * scale) / 2f,
                    bounds.top + (bounds.height() - bitmap.getHeight() * scale) / 2f);
            shader.setLocalMatrix(matrix);
            paint.setShader(shader);
            area.set(bounds);
        }

        @Override public void draw(android.graphics.Canvas canvas) {
            canvas.drawRoundRect(area, radius, radius, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /**
     * Bind shared rows to verified history and trace each (dispatcher, definition, model, kind) combination once, so a
     * row type that no hook above covers (the view-once pill) can be identified on the device.
     */
    private void traceBinders(ClassLoader loader, String dispatcherName, String wrapperName, String modelGetter)
            throws ReflectiveOperationException {
        Class<?> dispatcher = DirectLibraryHook.hostClass(loader, IgNames.c(dispatcherName));
        Class<?> wrapper = DirectLibraryHook.hostClass(loader, IgNames.c(wrapperName));
        Class<?> rowBase = DirectLibraryHook.hostClass(loader, IgNames.c("X.0B79"));
        Method model = wrapper.getMethod(modelGetter);
        Method kind = rowBase.getMethod(IgNames.m("0B79.BrO()"));
        Field definition = field(dispatcher, "A01");
        Field delegate = field(rowBase, "A00");
        Class<?> propsClass = DirectLibraryHook.hostClass(loader, IgNames.c("X.03QJ"));
        Field thread = field(propsClass, "A05");
        Field outgoing = field(propsClass, "A09");
        Method identifier = rowBase.getMethod(IgNames.m("0B79.CpM()"));
        Class<?> idType = DirectLibraryHook.hostClass(loader, "com.instagram.model.direct.messageid.MessageIdentifier");
        Field server = field(idType, "A01");
        Field client = field(idType, "A00");
        Method entry = null;
        for (Method candidate : dispatcher.getDeclaredMethods()) {
            if (candidate.getName().equals(IgNames.m("0BID.A0R()")) && candidate.getParameterTypes().length == 2) entry = candidate;
        }
        if (entry == null) throw new NoSuchMethodException(dispatcherName + ".A0R");
        XposedBridge.hookMethod(entry, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (call.hasThrowable() || !mainThread() || (!DirectTrace.enabled() && !FeatureFlags.keepUnsentInChat)) return;
                try {
                    Object item = call.args[1];
                    Object row = wrapper.isInstance(item) ? model.invoke(item) : null;
                    Object type = rowBase.isInstance(row) ? kind.invoke(row) : null;
                    String name = type instanceof Enum<?> value ? value.name() : String.valueOf(type);
                    if (FeatureFlags.keepUnsentInChat && FeatureFlags.keepUnsentMessages && rowBase.isInstance(row)
                            && (name.contains("SHARE") || name.contains("CLIP") || name.contains("REEL"))) {
                        View target = UnsentMarkerHook.holderRoot(call.args[0]);
                        Object props = delegate.get(row);
                        Object id = identifier.invoke(row);
                        if (target != null && propsClass.isInstance(props) && idType.isInstance(id)
                                && !outgoing.getBoolean(props)) {
                            String key = (String) server.get(id);
                            String chat = (String) thread.get(props);
                            if (ImportRequest.validKey(key) && !key.equals(client.get(id))) bindShare(target, chat, key, name, 0);
                            else DirectTrace.summary("unsent_share", "result=no_server_id");
                        } else DirectTrace.summary("unsent_share", "result=" + (target == null ? "no_target"
                                : !propsClass.isInstance(props) ? "no_props" : !idType.isInstance(id) ? "no_id" : "outgoing"));
                    }
                    if (!DirectTrace.enabled()) return;
                    Object owner = definition.get(call.thisObject);
                    String combo = dispatcherName + " def=" + (owner == null ? "null" : owner.getClass().getName())
                            + " item=" + (item == null ? "null" : item.getClass().getName())
                            + " model=" + (row == null ? "null" : row.getClass().getName())
                            + " kind=" + (type instanceof Enum<?> e ? e.name() : String.valueOf(type));
                    if (BINDER_COMBOS.size() < 256 && BINDER_COMBOS.add(combo)) {
                        DirectTrace.summary("row_binder", combo);
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    DirectTrace.summary("row_binder", "result=" + failure.getClass().getSimpleName());
                }
            }
        });
    }

    private void hookEphemeralRow(ClassLoader loader, String definitionName, String holderName, String frameName,
                                  String[] hiddenNames, boolean resize) throws ReflectiveOperationException {
        Class<?> definition = DirectLibraryHook.hostClass(loader, IgNames.c(definitionName));
        Class<?> holder = DirectLibraryHook.hostClass(loader, IgNames.c(holderName));
        Class<?> rowBase = DirectLibraryHook.hostClass(loader, IgNames.c("X.0B79"));
        Class<?> rowProps = DirectLibraryHook.hostClass(loader, IgNames.c("X.03QJ"));
        Class<?> sessionType = DirectLibraryHook.hostClass(loader, "com.instagram.common.session.UserSession");
        Class<?> identifierType = DirectLibraryHook.hostClass(loader, "com.instagram.model.direct.messageid.MessageIdentifier");
        Class<?> hostHolder = DirectLibraryHook.hostClass(loader, IgNames.c("X.0YmP"));
        Class<?> hostModel = DirectLibraryHook.hostClass(loader, IgNames.c("X.0mbl"));
        Method bind = definition.getDeclaredMethod(IgNames.m("row.AWs()"), hostHolder, hostModel);
        Method unbind = definition.getDeclaredMethod(IgNames.m("row.Hjg()"), hostHolder);
        Method parentId = rowBase.getMethod(IgNames.m("0B79.CpM()"));
        Method kind = rowBase.getMethod(IgNames.m("0B79.BrO()"));
        Field delegate = field(rowBase, "A00");
        Field frame = field(holder, frameName);
        Field[] hiddenFields = new Field[hiddenNames.length];
        for (int i = 0; i < hiddenNames.length; i++) hiddenFields[i] = field(holder, hiddenNames[i]);
        Field session = field(definition, "A01");
        Field accountId = field(sessionType, "userId");
        Field threadId = field(rowProps, "A05");
        Field direction = field(rowProps, "A09");
        Field serverId = field(identifierType, "A01");
        Field clientContext = field(identifierType, "A00");
        String stage = resize ? "inline_visual" : "inline_tile";

        XposedBridge.hookMethod(unbind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (mainThread() && holder.isInstance(call.args[0])
                        && frame.get(call.args[0]) instanceof FrameLayout container) clear(container);
            }
        });
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (mainThread() && holder.isInstance(call.args[0])
                        && frame.get(call.args[0]) instanceof FrameLayout container) clear(container);
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (call.hasThrowable() || !mainThread() || !FeatureFlags.directMediaLibrary
                        || !holder.isInstance(call.args[0]) || !rowBase.isInstance(call.args[1])) return;
                try {
                    Object row = call.args[1];
                    DirectTrace.summary(stage, "result=bind");
                    if (!(frame.get(call.args[0]) instanceof FrameLayout container)) {
                        DirectTrace.summary(stage, "result=no_frame");
                        return;
                    }
                    Object props = delegate.get(row);
                    if (!rowProps.isInstance(props)) {
                        DirectTrace.summary(stage, "result=no_row_props");
                        return;
                    }
                    Object identifier = parentId.invoke(row);
                    if (!identifierType.isInstance(identifier)) {
                        DirectTrace.summary(stage, "result=no_identifier");
                        return;
                    }
                    String key = (String) serverId.get(identifier);
                    String local = (String) clientContext.get(identifier);
                    if (!ImportRequest.validKey(key) || !key.matches("[0-9]+") || key.equals(local)) {
                        DirectTrace.summary(stage, "result=key_rejected numeric=" + (key != null && key.matches("[0-9]+"))
                                + " same_as_local=" + (key != null && key.equals(local)));
                        return;
                    }
                    Object nativeSession = session.get(call.thisObject);
                    if (nativeSession == null) {
                        DirectTrace.summary(stage, "result=no_session");
                        return;
                    }
                    String account = (String) accountId.get(nativeSession);
                    ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.rememberSession(account, nativeSession);
                    String thread = (String) threadId.get(props);
                    Activity activity = activity(container.getContext());
                    if (activity == null) {
                        DirectTrace.event(account, thread, key, stage, "result=no_activity");
                        return;
                    }
                    CurrentConversation.Snapshot foreground = CurrentConversation.resolve(activity);
                    if (foreground != null) DirectScreen.note(activity, foreground.accountId, foreground.threadId);
                    if (foreground == null) {
                        DirectTrace.event(account, thread, key, stage, "result=scope_wait");
                        final boolean isFromMe = direction.getBoolean(props);
                        final List<View> waitingNatives = new ArrayList<>();
                        for (Field hidden : hiddenFields) {
                            if (hidden.get(call.args[0]) instanceof View view) waitingNatives.add(view);
                        }
                        final boolean[] dispatched = {false};
                        for (int delay : new int[]{220, 600, 1200}) {
                            container.postDelayed(() -> {
                                if (dispatched[0] || !container.isAttachedToWindow() || !FeatureFlags.directMediaLibrary) return;
                                CurrentConversation.Snapshot later = CurrentConversation.resolve(activity);
                                if (later == null || !later.accountId.equals(account) || !later.threadId.equals(thread)) return;
                                dispatched[0] = true;
                                DirectScreen.note(activity, later.accountId, later.threadId);
                                ImportRequest sel = ImportRequest.forMessage(DirectStoreScanner.HOST, account, thread, key, isFromMe);
                                if (!sel.fromMe) UnsentMarkerHook.bindDirect(container, account, thread, key, null);
                                noteBound(container, account, thread);
                                Binding b = request(container, activity, later, sel);
                                b.visual = resize;
                                b.ephemeral = true;
                                b.hidden = waitingNatives.toArray(new View[0]);
                                b.hiddenVisibility = new int[b.hidden.length];
                                start(container, activity, later, sel, b);
                            }, delay);
                        }
                        return;
                    }
                    if (!foreground.accountId.equals(account) || !foreground.threadId.equals(thread)) {
                        DirectTrace.event(account, thread, key, stage, "result=scope_unavailable foreground=true"
                                + " account_match=" + foreground.accountId.equals(account)
                                + " thread_match=" + foreground.threadId.equals(thread));
                        return;
                    }
                    Object type = kind.invoke(row);
                    DirectTrace.event(account, thread, key, stage, "result=lookup kind="
                            + (type instanceof Enum<?> e ? e.name() : String.valueOf(type)));
                    ImportRequest selection = ImportRequest.forMessage(DirectStoreScanner.HOST,
                            account, thread, key, direction.getBoolean(props));
                    if (!selection.fromMe) UnsentMarkerHook.bindDirect(container, account, thread, key, null);
                    noteBound(container, account, thread);
                    Binding binding = request(container, activity, foreground, selection);
                    binding.visual = resize;
                    // This is the visual tile layout, not evidence of its viewing permission.
                    binding.ephemeral = true;
                    List<View> natives = new ArrayList<>();
                    for (Field hidden : hiddenFields) {
                        if (hidden.get(call.args[0]) instanceof View view) natives.add(view);
                    }
                    binding.hidden = natives.toArray(new View[0]);
                    binding.hiddenVisibility = new int[binding.hidden.length];
                    start(container, activity, foreground, selection, binding);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    DirectTrace.summary(stage, "result=" + failure.getClass().getSimpleName());
                }
            }
        });
    }

    private void hook(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> definition = DirectLibraryHook.hostClass(loader, IgNames.c("X.0ThI"));
        Class<?> holder = DirectLibraryHook.hostClass(loader, IgNames.c("X.0TiJ"));
        Class<?> model = DirectLibraryHook.hostClass(loader, IgNames.c("X.0BYS"));
        Class<?> sessionType = DirectLibraryHook.hostClass(loader, "com.instagram.common.session.UserSession");
        Class<?> identifierType = DirectLibraryHook.hostClass(loader, "com.instagram.model.direct.messageid.MessageIdentifier");
        Class<?> hostHolder = DirectLibraryHook.hostClass(loader, IgNames.c("X.0YmP"));
        Class<?> hostModel = DirectLibraryHook.hostClass(loader, IgNames.c("X.0mbl"));
        Method bind = definition.getDeclaredMethod(IgNames.m("row.AWs()"), hostHolder, hostModel);
        Method unbind = definition.getDeclaredMethod(IgNames.m("row.Hjg()"), hostHolder);
        Method parentId = model.getMethod(IgNames.m("0B79.CpM()"));
        Method partId = model.getMethod(IgNames.m("0B79.Brl()"));
        Method kind = model.getMethod(IgNames.m("0B79.BrO()"));
        Field frame = field(holder, IgNames.m("0TiJ.A08"));
        Field nativeImage = field(holder, "A03");
        Field session = field(definition, "A04");
        Field accountId = field(sessionType, "userId");
        Field props = field(model, "A07");
        Field threadId = field(props.getType(), "A05");
        Field direction = field(props.getType(), "A09");
        Field media = field(model, "A06");
        Field serverId = field(identifierType, "A01");
        Field clientContext = field(identifierType, "A00");

        XposedBridge.hookMethod(unbind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (mainThread() && holder.isInstance(call.args[0])
                        && frame.get(call.args[0]) instanceof FrameLayout container) clear(container);
            }
        });
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam call) throws IllegalAccessException {
                if (mainThread() && holder.isInstance(call.args[0])
                        && frame.get(call.args[0]) instanceof FrameLayout container) clear(container);
            }

            @Override protected void afterHookedMethod(MethodHookParam call) {
                if (call.hasThrowable() || !mainThread() || !FeatureFlags.directMediaLibrary
                        || !holder.isInstance(call.args[0]) || !model.isInstance(call.args[1])) return;
                try {
                    Object row = call.args[1];
                    Object type = kind.invoke(row);
                    String name = type instanceof Enum<?> e ? e.name() : null;
                    DirectTrace.summary("inline_bind", "result=bind kind=" + name);
                    if (!"MEDIA".equals(name) && !"VISUAL_MEDIA".equals(name) && !"EXPIRING_MEDIA".equals(name)) return;
                    if (!(frame.get(call.args[0]) instanceof FrameLayout container)
                            || !(nativeImage.get(call.args[0]) instanceof View image)
                            || !contains(container, image)) return;
                    Object visual = media.get(row);
                    // A privacy overlay (blur) is covered by the copy instead of skipping the row.
                    if (visual == null) return;
                    Object identifier = parentId.invoke(row);
                    if (!identifierType.isInstance(identifier)) return;
                    String key = (String) serverId.get(identifier);
                    String local = (String) clientContext.get(identifier);
                    Object slide = partId.invoke(row);
                    if (!ImportRequest.validKey(key) || !key.matches("[0-9]+") || key.equals(local)
                            || slide != null && (!identifierType.isInstance(slide)
                            || !key.equals(serverId.get(slide)))) return;
                    Object nativeSession = session.get(call.thisObject);
                    Object rowProps = props.get(row);
                    if (nativeSession == null || rowProps == null) return;
                    String account = (String) accountId.get(nativeSession);
                    ps.reso.instaeclipse.mods.ghost.ViewOnceSeenAfterKeep.rememberSession(account, nativeSession);
                    String thread = (String) threadId.get(rowProps);
                    Activity activity = activity(container.getContext());
                    if (activity == null) return;
                    CurrentConversation.Snapshot foreground = CurrentConversation.resolve(activity);
                    if (foreground != null) DirectScreen.note(activity, foreground.accountId, foreground.threadId);
                    if (foreground == null || !foreground.accountId.equals(account)
                            || !foreground.threadId.equals(thread)) {
                        DirectTrace.event(account, thread, key, "inline_bind", "result=scope_unavailable");
                        return;
                    }
                    ImportRequest selection = ImportRequest.forMessage(DirectStoreScanner.HOST,
                            account, thread, key, direction.getBoolean(rowProps));
                    if (!selection.fromMe) UnsentMarkerHook.bindDirect(container, account, thread, key, null);
                    noteBound(container, account, thread);
                    start(container, activity, foreground, selection, request(container, activity, foreground, selection));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                    DirectTrace.summary("inline_bind", "result=" + failure.getClass().getSimpleName());
                }
            }
        });
    }

    private Binding request(FrameLayout frame, Activity activity, CurrentConversation.Snapshot foreground,
                            ImportRequest selection) {
        Binding binding = new Binding();
        binding.attachment = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                // A copy may already have been applied during bind.
                if (current(frame) == binding) load(frame, activity, foreground, selection, binding);
            }

            @Override public void onViewDetachedFromWindow(View view) {
                if (current(frame) != binding) return;
                binding.generation++;
                removeOverlay(frame, binding);
            }
        };
        bindings.put(frame, new WeakReference<>(binding));
        return binding;
    }

    /** After the caller configured the binding (visual rows set it up first), inside the bind. */
    private void start(FrameLayout frame, Activity activity, CurrentConversation.Snapshot foreground,
                       ImportRequest selection, Binding binding) {
        if (current(frame) != binding) return;
        frame.addOnAttachStateChangeListener(binding.attachment);
        load(frame, activity, foreground, selection, binding);
    }

    private void load(FrameLayout frame, Activity activity, CurrentConversation.Snapshot foreground,
                      ImportRequest selection, Binding binding) {
        if (!FeatureFlags.directMediaLibrary || !CurrentConversation.stillOpen(activity, foreground)) return;
        // Permanent visual tiles can use a verified conventional preview.
        int generation = ++binding.generation;
        InlineCopyCache.Preview cached = InlineCopyCache.cached(activity, selection, foreground.openId,
                binding.ephemeral);
        if (cached != null && !cached.matches(binding.displayed) && PreviewRoute.choose(true, true, cached.viewOnce, selection.fromMe) == PreviewRoute.COPY) {
            apply(frame, activity, foreground, selection, binding, cached.bitmap);
            if (binding.overlay != null) binding.displayed = cached;
        }
        lookup(activity, selection, foreground, generation,
                () -> frame.isAttachedToWindow() && current(frame) == binding && binding.generation == generation,
                copy -> {
                    if (copy == null || !copy.matches(binding.displayed)) {
                        removeOverlay(frame, binding);
                        if (copy != null) {
                            apply(frame, activity, foreground, selection, binding, copy.bitmap);
                            if (binding.overlay != null) binding.displayed = copy;
                        }
                    }
                    if (copy != null && copy.viewOnce && copy.matches(binding.displayed)) {
                        reportPresented(frame, selection, () -> current(frame) == binding
                                && binding.generation == generation && copy.matches(binding.displayed)
                                && FeatureFlags.directMediaLibrary && CurrentConversation.stillOpen(activity, foreground));
                    }
                });
    }

    private static void lookup(Activity activity, ImportRequest selection, CurrentConversation.Snapshot foreground,
                               int generation, java.util.function.BooleanSupplier bound,
                               java.util.function.Consumer<InlineCopyCache.Preview> render) {
        lookup(activity, selection, foreground, generation, bound, render, 0);
    }

    private static void lookup(Activity activity, ImportRequest selection, CurrentConversation.Snapshot foreground,
                               int generation, java.util.function.BooleanSupplier bound,
                               java.util.function.Consumer<InlineCopyCache.Preview> render, int attempt) {
        if (!bound.getAsBoolean() || activity.isDestroyed() || activity.isFinishing()) return;
        InlineCopyCache.Query query = InlineCopyCache.begin(selection, foreground.openId);
        try {
            READS.execute(() -> {
                InlineCopyCache.Preview result = null;
                try {
                    result = InlineCopyCache.fetchPreview(activity, selection);
                } catch (RuntimeException failure) {
                    DirectTrace.summary("inline_lookup", "result=" + failure.getClass().getSimpleName());
                }
                InlineCopyCache.Preview copy = result;
                activity.runOnUiThread(() -> {
                    boolean active = !activity.isDestroyed() && !activity.isFinishing() && FeatureFlags.directMediaLibrary && CurrentConversation.stillOpen(activity, foreground);
                    boolean accepted = active && InlineCopyCache.complete(query, copy);
                    boolean attached = bound.getAsBoolean();
                    PreviewRoute route = PreviewRoute.choose(accepted && attached, copy != null, copy != null && copy.viewOnce, selection.fromMe);
                    DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey, "inline_result",
                            "open=" + foreground.openId + " binding=" + generation + " query=" + query.sequence
                                    + (accepted && copy != null && DirectTrace.enabled()
                                    ? " copy=" + DirectTrace.alias(copy.revision) : "")
                                    + " result=" + route.label + " from_me=" + selection.fromMe
                                    + " restricted=" + (copy != null && copy.viewOnce)
                                    + " attempt=" + attempt + " attached=" + attached
                                    + " hide_dm=" + FeatureFlags.isGhostSeen
                                    + " hide_visual=" + FeatureFlags.isGhostViewOnce
                                    + " native_receipt=" + FeatureFlags.viewOnceSeenAfterKeep);
                    // Imports can finish after the initial bind. Retry only the same live generation.
                    if (route == PreviewRoute.ABSENT && attempt < 2) {
                        new android.os.Handler(Looper.getMainLooper()).postDelayed(() -> {
                            if (bound.getAsBoolean() && FeatureFlags.directMediaLibrary
                                    && CurrentConversation.stillOpen(activity, foreground))
                                lookup(activity, selection, foreground, generation, bound, render, attempt + 1);
                        }, attempt == 0 ? 650L : 1800L);
                    }
                    if (route != PreviewRoute.STALE) render.accept(route == PreviewRoute.COPY ? copy : null);
                    else if (attached && !active) render.accept(null);
                });
            });
        } catch (RejectedExecutionException busy) {
            DirectTrace.summary("inline_lookup", "result=queue_full");
            InlineCopyCache.complete(query, null);
            if (bound.getAsBoolean()) render.accept(null);
        }
    }

    /** Puts the copy over the bubble. Main thread. */
    private void apply(FrameLayout frame, Activity activity, CurrentConversation.Snapshot foreground,
                       ImportRequest selection, Binding binding, Bitmap thumbnail) {
        if (!FeatureFlags.directMediaLibrary || !CurrentConversation.stillOpen(activity, foreground)) return;
        ImageView overlay = new ImageView(frame.getContext());
        overlay.setScaleType(ImageView.ScaleType.CENTER_CROP);
        overlay.setContentDescription(I18n.t(activity, R.string.media_library_title));
        overlay.setImageBitmap(thumbnail);
        // A tap anywhere on the bubble opens this message's own copy in the viewer.
        overlay.setOnClickListener(view -> {
            DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                    "inline_tap", "path=view action=click");
            DirectGalleryLauncher.open(activity, selection, tapGuard(activity, foreground, selection,
                    () -> current(frame) == binding && binding.overlay == view), true);
        });
        FrameLayout.LayoutParams params;
        if (binding.ephemeral) {
            // An ephemeral bubble (pill or tile) becomes a photo bubble: 240dp wide,
            // aspect kept between 140dp and 340dp tall. The native views are hidden,
            // so the wrap-content container takes the copy's size.
            float dp = frame.getResources().getDisplayMetrics().density;
            int width = Math.round(240 * dp);
            int height = Math.round(width * (float) thumbnail.getHeight() / Math.max(1, thumbnail.getWidth()));
            height = Math.max(Math.round(140 * dp), Math.min(Math.round(340 * dp), height));
            params = new FrameLayout.LayoutParams(width, height);
            overlay.setClipToOutline(true);
            overlay.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), 18 * dp);
                }
            });
        } else {
            params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        if (binding.ephemeral && binding.hidden != null) {
            for (int i = 0; i < binding.hidden.length; i++) {
                binding.hiddenVisibility[i] = binding.hidden[i].getVisibility();
                binding.hidden[i].setVisibility(View.GONE);
            }
        }
        overlay.setClickable(true);
        frame.addView(overlay, params);
        binding.overlay = overlay;

        DirectTrace.event(selection.accountKey, selection.threadKey, selection.messageKey,
                binding.visual ? "inline_visual" : binding.ephemeral ? "inline_tile" : "inline_bind",
                "result=rendered from_me=" + selection.fromMe);
    }

    private void clear(FrameLayout frame) {
        UnsentMarkerHook.unbindDirect(frame);
        Binding binding = current(frame);
        bindings.remove(frame);
        if (binding == null) return;
        frame.removeOnAttachStateChangeListener(binding.attachment);
        removeOverlay(frame, binding);
    }

    private static void removeOverlay(FrameLayout frame, Binding binding) {
        if (binding.overlay == null) return;
        // Compare-and-restore: only views this binding hid, and only if still hidden by it.
        if (binding.hidden != null) {
            for (int i = 0; i < binding.hidden.length; i++) {
                if (binding.hidden[i].getVisibility() == View.GONE) {
                    binding.hidden[i].setVisibility(binding.hiddenVisibility[i]);
                }
            }
        }
        frame.removeView(binding.overlay);
        binding.overlay.setImageDrawable(null);
        binding.overlay = null;
        binding.displayed = null;
    }

    private Binding current(FrameLayout frame) {
        WeakReference<Binding> entry = bindings.get(frame);
        return entry == null ? null : entry.get();
    }

    /**
     * The share binder runs while the row is still detached (the thread header may not be resolvable
     * yet): resolve the open conversation on the next frames, then bind the row to that message.
     */
    private static void noteBound(View row, String account, String thread) {
        DirectScreen.note(activity(row.getContext()), account, thread);
    }

    /** Share rows that bound before this screen's account/thread was known. Main thread. */
    private static final java.util.Map<View, String[]> PENDING_SHARES = new java.util.WeakHashMap<>();
    /** Frames first, then a few spaced retries while Instagram finishes the first layout. */
    private static final long[] SHARE_RETRY_MS = {0, 0, 0, 0, 120, 300, 500, 800, 1000, 1000, 1500, 2000, 3000, 3000, 3000};

    static {
        DirectScreen.onChanged = () -> {
            for (var waiting : new ArrayList<>(PENDING_SHARES.entrySet())) {
                View row = waiting.getKey();
                String[] share = waiting.getValue();
                if (row == null || share == null || !share[0].equals(DirectScreen.thread())) continue;
                PENDING_SHARES.remove(row);
                bindShare(row, share[0], share[1], share[2], SHARE_RETRY_MS.length);
            }
        };
    }

    private static void bindShare(View target, String chat, String key, String kind, int attempt) {
        Activity host = activity(target.getContext());
        // Share rows have no activity context: ask the Direct screen in front instead.
        Activity front = host != null ? host : CurrentConversation.foregroundActivity();
        var scope = front == null ? null : CurrentConversation.resolve(front);
        if (scope != null) DirectScreen.note(front, scope.accountId, scope.threadId);
        String account = scope != null && scope.threadId.equals(chat) ? scope.accountId : null;
        // The thread header is often not resolvable while share rows bind: other rows of this same
        // screen were bound from Instagram's own session (account) and row model (thread).
        String via = "scope";
        Activity bound = DirectScreen.activity();
        // A share row may be inflated with a non-activity context: then the thread alone decides,
        // and only while the activity that bound it is still in front.
        boolean sameScreen = host != null ? host == bound : bound != null && !bound.isFinishing() && !bound.isDestroyed();
        if (account == null && sameScreen && chat != null && chat.equals(DirectScreen.thread())) {
            account = DirectScreen.account();
            via = "rows";
        }
        if (account != null) {
            PENDING_SHARES.remove(target);
            UnsentMarkerHook.bindDirect(target, account, chat, key, null);
            DirectTrace.event(account, chat, key, "unsent_share", "result=bound via=" + via + " attempt=" + attempt + " kind=" + kind);
            return;
        }
        if (scope == null && chat != null) {
            // Wait for the screen: retried when a header or another row names this conversation.
            if (attempt == 0 || attempt == 4 || attempt == SHARE_RETRY_MS.length - 1)
                DirectTrace.summary("unsent_share", "result=pending attempt=" + attempt + " front="
                        + (front == null ? "none" : "activity") + " why=" + CurrentConversation.lastReason());
            PENDING_SHARES.put(target, new String[]{chat, key, kind});
            if (attempt < SHARE_RETRY_MS.length) {
                Runnable again = () -> { if (PENDING_SHARES.containsKey(target)) bindShare(target, chat, key, kind, attempt + 1); };
                if (SHARE_RETRY_MS[attempt] == 0) target.postOnAnimation(again);
                else target.postDelayed(again, SHARE_RETRY_MS[attempt]);
                return;
            }
        }
        String why = "result=" + (scope == null ? "waiting" : "other_thread")
                + " host=" + (host == null ? "none" : host == bound ? "same" : bound == null ? "unbound" : "other")
                + " thread=" + (chat == null ? "none" : chat.equals(DirectScreen.thread()) ? "same" : DirectScreen.thread() == null ? "unbound" : "other");
        if (ImportRequest.validKey(DirectScreen.account()) && ImportRequest.validKey(chat))
            DirectTrace.event(DirectScreen.account(), chat, key, "unsent_share", why + " kind=" + kind);
        else DirectTrace.summary("unsent_share", why);
    }

    private static boolean mainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private static boolean contains(ViewGroup root, View child) {
        for (ViewParent owner = child.getParent(); owner instanceof View; owner = owner.getParent()) {
            if (owner == root) return true;
        }
        return false;
    }

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper wrapper) {
            if (context instanceof Activity activity) return activity;
            Context next = wrapper.getBaseContext();
            if (next == context) break;
            context = next;
        }
        return null;
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}


