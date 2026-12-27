package ps.reso.instaeclipse.mods.ghost;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.mods.ui.UIHookManager;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.ghost.CurrentThreadTracker;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;

/**
 * Marks rows the other side unsent but "Keep received unsent messages in chat" kept (#222): a small
 * "Unsent" pill at the row's end and the row content faded.
 *
 * <p>Rows come from RecyclerView's final bindViewHolder (holds the "RV onBindViewHolder type=0x%X"
 * trace string, X.04Sl.A0R on 452.0.0.33.64). Only holders owned by the DM thread list
 * ({@code id/message_list}) are considered. The bound message is the first DM message in the
 * holder's graph (same mapping Bulk Unsend uses), matched by id against the retained set. The
 * decoration is cleared before every bind so a recycled row never keeps it; visible rows refresh
 * when a message is retained or settings change.
 *
 * <p>A chat drawn with Compose has no such rows: there the pill is drawn over the chat's view, at the place
 * {@link ComposeChatRows} gives for each kept message, and nothing is faded.
 *
 * <p>Fail safe: if the bind method or holder fields can't be resolved, nothing is hooked. Every
 * callback swallows its errors.
 */
public final class UnsentMarkerHook {

    private static final String TAG = "(InstaEclipse | UnsentMarker) ";
    private static final String BIND_ANCHOR = "RV onBindViewHolder type=0x%X";
    private static final String CACHE_KEY = "UnsentMarker_bind";
    private static final String SESSION = "com.instagram.common.session.UserSession";
    private static final float FADE = 0.55f;

    interface Matcher {
        /** True when there is at least one retained message (cheap). */
        boolean any();
        /** True when {@code message} is a retained (unsent but kept) message. */
        boolean retained(View row, Object message);
    }

    private static Class<?> messageClass, holderBase, adapterBase, recyclerView;
    private static Field itemViewField, ownerField;
    private static Matcher matcher;
    private static int listId = -1;
    private static boolean installed, compose;

    /** Decorated rows; touched on the main thread only. */
    private static final Map<View, Mark> MARKS = new WeakHashMap<>();
    private record Bound(String account, String thread, String item, String sender) {}
    private static final Map<View, Bound> DIRECT = new WeakHashMap<>();

    public static void unbindDirect(View row) {
        checked.remove(row);
        if (DIRECT.remove(row) != null) clear(row);
    }

    public static void bindDirect(View row, String account, String thread, String item, String sender) {
        if (!enabled() || account.equals(sender)) return;
        checked.remove(row);
        Bound bound = new Bound(account, thread, item, sender);
        DIRECT.put(row, bound);
        row.post(() -> {
            if (DIRECT.get(row) == bound) applyDirect(row, bound);
        });
    }

    private static final java.util.Set<Bound> recovering = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Map<View, Long> checked = new WeakHashMap<>();
    private static final class Ui { static final Handler main = new Handler(Looper.getMainLooper()); }

    static void recover(String account, String thread, String item, String sender) {
        Bound key = new Bound(account, thread, item, sender);
        if (!recovering.add(key)) return;
        ps.reso.instaeclipse.utils.ghost.UnsentLog.READS.execute(() -> {
            try {
                if (sender.equals(ps.reso.instaeclipse.utils.ghost.UnsentLog.verifiedSender(account, thread, item)))
                    KeepUnsentMessagesHook.recoverVisible(account, thread, item, sender);
            } catch (RuntimeException ignored) {}
            finally { recovering.remove(key); }
        });
    }

    private static boolean current(View row, Bound bound) {
        if (DIRECT.get(row) != bound || !enabled() || !row.isAttachedToWindow() || !row.isShown()) return false;
        Activity activity = rowActivity(row);
        var scope = activity == null ? null : ps.reso.instaeclipse.utils.ghost.CurrentConversation.resolve(activity);
        if (scope != null) return scope.accountId.equals(bound.account) && scope.threadId.equals(bound.thread);
        // Share rows (posts, Reels) carry no activity context and bind before the header resolves:
        // accept the account/thread Instagram's own session and row models gave this screen.
        return ps.reso.instaeclipse.library.android.DirectScreen.shows(activity, bound.account, bound.thread);
    }

    /** Rows waiting to be attached or shown before their tag can be decided. Main thread. */
    private static final Map<View, View.OnAttachStateChangeListener> WAITING = new WeakHashMap<>();

    /**
     * Compose and RecyclerView bind rows before attaching them. Deciding the tag then and never
     * again left some unsent rows untagged at random; re-decide once the row is on screen.
     */
    private static void retryWhenVisible(View row, Bound bound) {
        if (DIRECT.get(row) != bound || !enabled()) return;
        if (row.isAttachedToWindow()) {
            // Attached but not laid out/shown yet: one more look on the next frame.
            row.postOnAnimation(() -> {
                if (DIRECT.get(row) == bound && row.isAttachedToWindow() && row.isShown()) applyDirect(row, bound);
            });
            return;
        }
        if (WAITING.containsKey(row)) return;
        View.OnAttachStateChangeListener listener = new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View attached) {
                attached.removeOnAttachStateChangeListener(this);
                WAITING.remove(attached);
                attached.post(() -> {
                    Bound now = DIRECT.get(attached);
                    if (now != null) applyDirect(attached, now);
                });
            }
            @Override public void onViewDetachedFromWindow(View detached) {}
        };
        WAITING.put(row, listener);
        row.addOnAttachStateChangeListener(listener);
    }

    private static void applyDirect(View row, Bound bound) {
        try {
            if (!current(row, bound)) {
                clear(row);
                checked.remove(row);
                if (DIRECT.get(row) == bound && (!row.isAttachedToWindow() || !row.isShown())) retryWhenVisible(row, bound);
                return;
            }
            long version = ps.reso.instaeclipse.utils.ghost.UnsentLog.revision();
            if (bound.sender == null) {
                if (Long.valueOf(version).equals(checked.get(row))) return;
                checked.put(row, version);
                ps.reso.instaeclipse.utils.ghost.UnsentLog.READS.execute(() -> {
                    String sender;
                    try { sender = ps.reso.instaeclipse.utils.ghost.UnsentLog.verifiedSender(
                            bound.account, bound.thread, bound.item); }
                    catch (RuntimeException failure) { Ui.main.post(() -> checked.remove(row)); return; }
                    Ui.main.post(() -> {
                        if (DIRECT.get(row) != bound) return;
                        try {
                            if (!current(row, bound) || version != ps.reso.instaeclipse.utils.ghost.UnsentLog.revision()) {
                                checked.remove(row);
                                return;
                            }
                            if (sender == null) { clear(row); return; }
                            bindDirect(row, bound.account, bound.thread, bound.item, sender);
                        } catch (RuntimeException invalid) { clear(row); }
                    });
                });
                return;
            }
            if (ps.reso.instaeclipse.utils.ghost.UnsentLog.containsVerified(
                    bound.account, bound.thread, bound.item, bound.sender)) {
                if (!MARKS.containsKey(row)) recover(bound.account, bound.thread, bound.item, bound.sender);
                mark(row);
            } else clear(row);
        } catch (RuntimeException invalid) { clear(row); }
    }

    public static View holderRoot(Object holder) {
        try {
            if (holderBase != null && holderBase.isInstance(holder)) return itemView(holder);
            if (holder instanceof View v) return v;
            // Any RecyclerView.ViewHolder: its public itemView is the row (share binders hand the
            // holder through Instagram's own dispatcher, not the adapter bind hooked above).
            for (Class<?> c = holder.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                if (!c.getName().equals("androidx.recyclerview.widget.RecyclerView$ViewHolder")) continue;
                Field item = c.getField("itemView");
                if (item.get(holder) instanceof View row) return row;
            }
            View root = null;
            for (Class<?> c = holder.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                    if (Modifier.isStatic(f.getModifiers()) || !View.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    if (!(f.get(holder) instanceof View candidate)) continue;
                    if (root == null || ancestor(candidate, root)) root = candidate;
                    else if (!ancestor(root, candidate)) return null;
                }
            }
            return root;
        } catch (RuntimeException | ReflectiveOperationException ignored) { return null; }
    }

    private static boolean ancestor(View parent, View child) {
        for (View v = child; v != null; v = v.getParent() instanceof View owner ? owner : null)
            if (v == parent) return true;
        return false;
    }

    private UnsentMarkerHook() {}

    static void install(DexKitBridge bridge, ClassLoader loader, Class<?> message, Matcher match) {
        if (installed || message == null || match == null) return;
        if (!compose && ComposeChatRows.install(bridge, loader)) {
            compose = true;
            matcher = match;
            CurrentThreadTracker.addScreenListener(screen -> {
                if (enabled() && matcher.any()) markComposeChat(screen, 0);
            });
        }
        try {
            recyclerView = loader.loadClass("androidx.recyclerview.widget.RecyclerView");
            Method bind = findBind(bridge, loader);
            if (bind == null) { ModuleLog.line(TAG + "❌ bind method not found"); return; }
            holderBase = bind.getParameterTypes()[0];
            adapterBase = bind.getDeclaringClass();
            for (Class<?> c = holderBase; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (f.getType() == View.class && Modifier.isFinal(f.getModifiers()) && itemViewField == null) itemViewField = f;
                    if (f.getType() == recyclerView && ownerField == null) ownerField = f;
                }
            }
            if (itemViewField == null) { ModuleLog.line(TAG + "❌ holder view field not found"); return; }
            itemViewField.setAccessible(true);
            if (ownerField != null) ownerField.setAccessible(true);
            messageClass = message;
            matcher = match;
            XposedBridge.hookMethod(bind, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                    if (param.args.length == 0 || (MARKS.isEmpty() && DIRECT.isEmpty())) return;
                    try {
                        View recycled = itemView(param.args[0]);
                        unbindDirect(recycled);
                        clear(recycled);
                    } catch (Throwable ignored) {}
                }

                @Override protected void afterHookedMethod(MethodHookParam param) {
                    ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                    if (param.hasThrowable() || param.args.length == 0) return;
                    try {
                        ROW_MESSAGES.remove(itemView(param.args[0]));
                    } catch (Throwable ignored) {}
                    if (!enabled()) return;
                    try {
                        Object holder = param.args[0];
                        View row = itemView(holder);
                        if (row == null) return;
                        apply(param.thisObject, holder);
                        if (!row.isAttachedToWindow()) row.post(() -> {
                            try {
                                if (enabled() && row.isAttachedToWindow() && holderOf(row) == holder
                                        && itemView(holder) == row) apply(null, holder);
                            } catch (ReflectiveOperationException | RuntimeException ignored) {}
                        });
                    } catch (Throwable ignored) {}
                }
            });
            installed = true;
            ModuleLog.line(TAG + "✅ bind hooked → " + adapterBase.getName() + "." + bind.getName()
                    + " owner=" + (ownerField != null));
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ install: " + t.getClass().getSimpleName());
        }
    }

    /** RecyclerView.Adapter.bindViewHolder(ViewHolder, int): final, void, holds the trace string. */
    private static Method findBind(DexKitBridge bridge, ClassLoader loader) {
        if (DexKitCache.isCacheValid()) {
            List<Method> cached = DexKitCache.loadMethods(CACHE_KEY, loader);
            if (cached != null && cached.size() == 1) return cached.get(0);
        }
        Method found = null;
        for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create()
                .matcher(MethodMatcher.create().usingStrings(BIND_ANCHOR)))) {
            try {
                Method m = md.getMethodInstance(loader);
                Class<?>[] p = m.getParameterTypes();
                if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class
                        || p.length != 2 || p[1] != int.class || p[0].isPrimitive()) continue;
                if (found != null) return null; // ambiguous: do nothing
                found = m;
            } catch (Throwable ignored) {}
        }
        if (found != null) {
            found.setAccessible(true);
            List<Method> save = new ArrayList<>();
            save.add(found);
            DexKitCache.saveMethods(CACHE_KEY, save);
        }
        return found;
    }

    static boolean enabled() {
        return (installed || compose) && FeatureFlags.keepUnsentMessages && FeatureFlags.keepUnsentInChat
                && !FeatureFlags.hideUnsentLabel;
    }

    private static View itemView(Object holder) throws IllegalAccessException {
        return holder != null && holderBase.isInstance(holder) ? (View) itemViewField.get(holder) : null;
    }

    /** Row of a RecyclerView chat -> the message found in it (or NO_MESSAGE); dropped when the row is bound again. */
    private static final Map<View, Object> ROW_MESSAGES = new WeakHashMap<>();
    private static final Object NO_MESSAGE = new Object();

    /** The message a row of the RecyclerView chat shows, or null. Main thread. */
    static Object messageOfRow(View row) {
        if (!installed || row == null) return null;
        Object known = ROW_MESSAGES.get(row);
        if (known == null) {
            try {
                Object holder = holderOf(row);
                if (holder == null || itemView(holder) != row) return null;
                known = messageOf(holder);
            } catch (IllegalAccessException | RuntimeException unavailable) { return null; }
            ROW_MESSAGES.put(row, known == null ? NO_MESSAGE : new java.lang.ref.WeakReference<>(known));
            return known;
        }
        return known instanceof java.lang.ref.WeakReference<?> ref ? ref.get() : null;
    }

    /** Decorates the holder's row when it shows a retained message. Main thread. */
    private static void apply(Object adapter, Object holder) throws IllegalAccessException {
        if (Looper.myLooper() != Looper.getMainLooper() || matcher == null || !matcher.any()) return;
        View row = itemView(holder);
        if (row == null || !inThreadList(holder, row)) return;
        Bound direct = DIRECT.get(row);
        if (direct != null) { applyDirect(row, direct); return; }
        // Mixed adapters can bind an entire page of non-message holders first.
        Object message = messageOf(holder);
        if (message != null && matcher.retained(row, message)) mark(row);
    }

    static Activity rowActivity(View row) {
        Context context = row.getContext();
        while (context instanceof android.content.ContextWrapper wrapper) {
            if (context instanceof Activity activity) return activity;
            Context base = wrapper.getBaseContext();
            if (context == base) break;
            context = base;
        }
        return null;
    }

    @SuppressLint("DiscouragedApi")
    static boolean inCurrentList(Activity activity, View row) {
        if (!row.isAttachedToWindow()) return false;
        if (listId == -1) {
            listId = activity.getResources().getIdentifier("message_list", "id", activity.getPackageName());
        }
        View list = listId == 0 ? null : activity.findViewById(listId);
        if (list == null || !list.isShown()) return false;
        for (View v = row; v != null; v = v.getParent() instanceof View parent ? parent : null)
            if (v == list) return true;
        return false;
    }

    private static boolean inThreadList(Object holder, View row) {
        Object owner = null;
        try { if (ownerField != null) owner = ownerField.get(holder); } catch (Throwable ignored) {}
        if (!(owner instanceof View) && row.getParent() instanceof View p) owner = p;
        if (!(owner instanceof View list)) return true; // unknown owner: the adapter filter decides
        if (listId == -1) {
            try {
                listId = list.getResources().getIdentifier("message_list", "id", list.getContext().getPackageName());
            } catch (Throwable t) { listId = 0; }
        }
        return listId == 0 || list.getId() == listId;
    }

    /** The first DM message in the holder's object graph (breadth first, bounded). */
    private static Object messageOf(Object holder) {
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{holder, 0});
        while (!queue.isEmpty() && seen.size() < 300) {
            Object[] e = queue.poll();
            Object o = e[0];
            int depth = (int) e[1];
            if (o == null || !seen.add(o) || depth >= 4) continue;
            if (o != holder && (holderBase.isInstance(o) || adapterBase.isInstance(o))) continue;
            Class<?> k = o.getClass();
            String n = k.getName();
            if (n.startsWith("java.") || n.startsWith("android.") || SESSION.equals(n)) continue;
            if (!n.startsWith("X.") && !n.startsWith("com.instagram.") && !n.startsWith("androidx.recyclerview.")) continue;
            for (Class<?> x = k; x != null && x != Object.class; x = x.getSuperclass()) {
                if (x.getName().startsWith("android.")) break;
                for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(x)) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType() == String.class) continue;
                    try {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        if (v == null || v instanceof View) continue;
                        if (messageClass.isInstance(v)) return v;
                        queue.add(new Object[]{v, depth + 1});
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    // ── Decoration ──────────────────────────────────────────────────────────────

    private static final class Mark {
        final Badge badge;
        final View.OnLayoutChangeListener layout;
        final List<View> faded = new ArrayList<>();
        final List<Float> alphas = new ArrayList<>();

        Mark(Badge badge, View.OnLayoutChangeListener layout) {
            this.badge = badge;
            this.layout = layout;
        }
    }

    private static void mark(View row) {
        if (MARKS.containsKey(row)) {
            // A Compose redraw can clear the host overlay without recycling this view.
            Badge current = MARKS.get(row).badge;
            row.getOverlay().remove(current);
            row.getOverlay().add(current);
            return;
        }
        Badge badge = new Badge(row, false);
        Mark[] holder = new Mark[1];
        View.OnLayoutChangeListener layout = (v, l, t, r, b, ol, ot, or, ob) -> {
            badge.setBounds(0, 0, r - l, b - t);
            if (holder[0] != null && v instanceof ViewGroup vg) fadeChildren(vg, holder[0]);
        };
        Mark m = new Mark(badge, layout);
        holder[0] = m;
        badge.setBounds(0, 0, row.getWidth(), row.getHeight());
        row.getOverlay().add(badge);
        row.addOnLayoutChangeListener(layout);
        if (row instanceof ViewGroup g) fadeChildren(g, m);
        MARKS.put(row, m);
        Bound identity = DIRECT.get(row);
        ps.reso.instaeclipse.library.android.DirectTrace.event(identity == null ? null : identity.account,
                identity == null ? null : identity.thread, identity == null ? null : identity.item, "unsent_marker",
                DIRECT.containsKey(row) ? "result=direct" : "result=holder");
        row.invalidate();
    }

    private static void fadeChildren(ViewGroup g, Mark m) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (m.faded.contains(c)) continue;
            m.faded.add(c);
            m.alphas.add(c.getAlpha());
            c.setAlpha(c.getAlpha() * FADE);
        }
    }

    private static void clear(View row) {
        if (row == null) return;
        Mark m = MARKS.remove(row);
        if (m == null) return;
        try { row.getOverlay().remove(m.badge); } catch (Throwable ignored) {}
        row.removeOnLayoutChangeListener(m.layout);
        for (int i = 0; i < m.faded.size(); i++) {
            View c = m.faded.get(i);
            float original = m.alphas.get(i);
            // Leave alone a child whose alpha Instagram changed since.
            if (Math.abs(c.getAlpha() - original * FADE) < 0.001f) c.setAlpha(original);
        }
        row.invalidate();
    }

    /** Hosts of Compose chats that draw their marks. */
    private static final Set<View> HOSTS = Collections.newSetFromMap(new WeakHashMap<>());

    private static Handler search;

    /** Lets the Compose chat in {@code screen} draw marks; its list appears shortly after the chat opened. Main thread. */
    private static void markComposeChat(View screen, int tries) {
        View host = ComposeChatRows.hostIn(screen);
        if (host == null) {
            if (search == null) search = new Handler(Looper.getMainLooper());
            search.removeCallbacksAndMessages(null); // the newest screen is the one to search
            if (tries < 10) search.postDelayed(() -> markComposeChat(screen, tries + 1), 300);
            return;
        }
        if (HOSTS.add(host)) new ComposeMarks(host);
        host.invalidate();
    }

    /** Draws the pill on every kept message of one Compose chat and follows its scrolling. */
    private static final class ComposeMarks extends Drawable
            implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private final View host;
        private final Badge badge;
        private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private List<ComposeChatRows.Row> rows = Collections.emptyList();

        ComposeMarks(View host) {
            this.host = host;
            badge = new Badge(host, true);
            boolean dark = (host.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            dim.setColor(dark ? 0x60000000 : 0x55FFFFFF);
            host.getOverlay().add(this);
            host.addOnAttachStateChangeListener(this);
            if (host.isAttachedToWindow()) onViewAttachedToWindow(host);
        }

        @Override public void onViewAttachedToWindow(View v) { host.getViewTreeObserver().addOnPreDrawListener(this); }
        @Override public void onViewDetachedFromWindow(View v) { host.getViewTreeObserver().removeOnPreDrawListener(this); }

        @Override
        public boolean onPreDraw() {
            List<ComposeChatRows.Row> now = enabled() && matcher.any() && host.isShown()
                    ? ComposeChatRows.rows(host, message -> matcher.retained(host, message)) : Collections.emptyList();
            if (!ComposeChatRows.samePlaces(rows, now)) {
                if (rows.isEmpty()) ModuleLog.line(TAG + "marked " + now.size() + " kept message(s) in a Compose chat");
                rows = now;
                int w = host.getWidth(), h = host.getHeight();
                if (w > 0 && h > 0) setBounds(0, 0, w, h);
                invalidateSelf();
            }
            return true;
        }

        @Override
        public void draw(Canvas canvas) {
            for (ComposeChatRows.Row row : rows) {
                // Dim the unsent row like a disabled bubble, then draw the Unsent pill over it.
                canvas.drawRect(0f, row.top, host.getWidth(), row.bottom, dim);
                // not on a row that is nearly scrolled out
                if (row.bottom - row.top >= badge.height()) badge.draw(canvas, host.getWidth(), row.top, row.bottom);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Re-evaluates the rows on screen: after a message is kept, or the settings change. */
    private static final java.util.concurrent.atomic.AtomicBoolean refreshQueued = new java.util.concurrent.atomic.AtomicBoolean();
    static void refreshVisible() {
        if ((!installed && !compose) || !refreshQueued.compareAndSet(false, true)) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            refreshQueued.set(false);
            try {
                for (View direct : new ArrayList<>(DIRECT.keySet())) {
                    Bound binding = DIRECT.get(direct);
                    if (binding != null) applyDirect(direct, binding);
                }
                Activity a = CurrentConversation.foreground();
                if (a == null) a = UIHookManager.getCurrentActivity();
                if (a == null || a.getWindow() == null) return;
                if (compose) markComposeChat(a.getWindow().getDecorView(), 10);
                if (!installed) return;
                @SuppressLint("DiscouragedApi")
                int id = a.getResources().getIdentifier("message_list", "id", a.getPackageName());
                View list = id != 0 ? a.getWindow().getDecorView().findViewById(id) : null;
                if (!recyclerView.isInstance(list)) {
                    // No thread on screen: drop every decoration still around.
                    for (View row : new ArrayList<>(MARKS.keySet())) if (!DIRECT.containsKey(row)) clear(row);
                    return;
                }
                ViewGroup rv = (ViewGroup) list;
                for (int i = 0; i < rv.getChildCount(); i++) {
                    View row = rv.getChildAt(i);
                    if (DIRECT.containsKey(row)) continue;
                    clear(row);
                    if (!enabled()) continue;
                    Object holder = holderOf(row);
                    if (holder != null && itemView(holder) == row) apply(null, holder);
                }
            } catch (Throwable ignored) {}
        });
    }

    /** RecyclerView.LayoutParams keeps the row's view holder. */
    private static Object holderOf(View row) {
        ViewGroup.LayoutParams lp = row.getLayoutParams();
        if (lp == null) return null;
        for (Class<?> c = lp.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getName().startsWith("android.")) break;
            for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                if (Modifier.isStatic(f.getModifiers()) || !holderBase.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(lp);
                    if (v != null) return v;
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    /** "⊘ Unsent" pill drawn at the end of the row, vertically centred. */
    private static final class Badge extends Drawable {
        private static final float RADIUS = 4.5f;
        private final View row;
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String label;
        private final float d;
        private final RectF pill = new RectF();

        /** Compose bubbles are wider, so there the pill has no icon and sits closer to the edge. */
        private final boolean narrow;

        Badge(View row, boolean narrow) {
            this.row = row;
            this.narrow = narrow;
            Context c = row.getContext();
            d = c.getResources().getDisplayMetrics().density;
            String l;
            try { l = I18n.t(c, R.string.ie_unsent_label); } catch (Throwable t) { l = "Unsent"; }
            label = l;
            boolean dark = (c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            int fg = dark ? 0xFFD8D8D8 : 0xFF5A5A5A;
            text.setColor(fg);
            text.setTextSize((narrow ? 10 : 11) * c.getResources().getDisplayMetrics().scaledDensity);
            text.setTypeface(Typeface.DEFAULT_BOLD);
            fill.setColor(dark ? 0xE0303033 : 0xE0EFEFF2);
            icon.setColor(fg);
            icon.setStyle(Paint.Style.STROKE);
            icon.setStrokeWidth(1.4f * d);
            icon.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            draw(canvas, row.getWidth(), 0, row.getHeight());
        }

        float height() {
            Paint.FontMetrics fm = text.getFontMetrics();
            return Math.max(fm.descent - fm.ascent, 2 * RADIUS * d) + 6 * d;
        }

        /** The pill at the end of a row {@code w} wide. */
        void draw(Canvas canvas, int w, float rowTop, float rowBottom) {
            float h = rowBottom - rowTop;
            if (w <= 0 || h <= 0) return;
            float r = RADIUS * d, padH = (narrow ? 5 : 7) * d, gap = 4 * d, margin = (narrow ? 4 : 10) * d;
            float iconW = narrow ? 0 : 2 * r + gap;
            float tw = text.measureText(label);
            Paint.FontMetrics fm = text.getFontMetrics();
            float ph = height();
            float pw = padH + iconW + tw + padH;
            boolean rtl = row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float left = rtl ? margin : w - margin - pw;
            float top = rowTop + (h - ph) / 2f;
            pill.set(left, top, left + pw, top + ph);
            canvas.drawRoundRect(pill, ph / 2f, ph / 2f, fill);
            float cx = left + padH + r, cy = top + ph / 2f;
            if (!narrow) {
                canvas.drawCircle(cx, cy, r, icon);
                float k = r * 0.7071f;
                canvas.drawLine(cx - k, cy - k, cx + k, cy + k, icon);
            }
            canvas.drawText(label, left + padH + iconW, cy - (fm.ascent + fm.descent) / 2f, text);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}


