package ps.reso.instaeclipse.library.android;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import ps.reso.instaeclipse.utils.core.IgNames;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.library.core.ImportRequest;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Local-first older pages inside Instagram's own conversation (experimental, off by default).
 *
 * <p>Evidence, Instagram 454.0.0.0.55 (bytecode and JADX):</p>
 * <ul>
 *   <li>{@code X.04rC} is the snapshot request manager. {@code A0A(reason, seq, thread, oldest cursor,
 *       previous cursor, first page)} makes or finds the request of a page; it is {@code X.08IJ}
 *       (GraphQL) or {@code X.0AYL} (REST) and is put in the manager's pending list.</li>
 *   <li>Its {@code A0F()} (subclass {@code X.00RC}) sends pending requests only while the realtime
 *       client is connected. Without a connection the request is never sent, so it never fails:
 *       the conversation shows its spinner for as long as it is offline.</li>
 *   <li>{@code A06(...)} (static) merges a response {@code X.0Ir8(.., X.0R7T page, ..)} into the
 *       thread; both kinds of request end there, and then tell their listeners with {@code F2y}.</li>
 *   <li>{@code X.0R7T(message, info, .., start_cursor, end_cursor, prev_cursor, List messages,
 *       has_previous_page, has_next_page)}.</li>
 * </ul>
 *
 * <p>Three things keep that request from ever being made without a connection, all handled here:</p>
 * <ul>
 *   <li>{@code X.04ys.A0B} starts waiting requests only while {@code X.0A5u.A01()} says the sync is
 *       running. It is told so while the phone is offline: the requests are then made and wait in the
 *       manager, which still sends nothing until it is connected.</li>
 *   <li>Opening a conversation asks for its first page, and {@code X.02EH.A0T} refuses older pages
 *       until that one ended. Its listeners are told it ended; the request itself stays in the list
 *       and is sent when the connection is back.</li>
 *   <li>The fourth argument is the id of the oldest message, the fifth the server's own opaque
 *       cursor: only the first can be looked up. The second is left as it was ({@link #KEEP}).</li>
 * </ul>
 *
 * <p>So an older-page request made without a connection is answered here, only from messages stored
 * for that exact account and thread and only older than the boundary Instagram holds. Nothing is
 * written to Instagram's database by this class and no request is sent. While it is being
 * answered the manager may not send ({@link Hold}); it goes on as usual right after. When the mirror
 * has nothing the request is left alone. Everything but the names of the
 * manager and message classes is found by its shape.</p>
 */
public final class DirectNativeHistory {
    private static final int PAGE = 20;
    private static final ThreadLocal<Boolean> ANSWERING = new ThreadLocal<>();
    private static final ThreadPoolExecutor LOOKUPS = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> new Thread(task, "ie-native-history"));

    private static volatile Context context;
    private static Field managerSession, sessionUser;
    private static Method apply, currentToken, nextToken;
    /** Requests being looked up, so a second scroll does not start another lookup. */
    private static final Map<Object, Boolean> BUSY = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile String state = "not installed", last = "";
    private static volatile int asked, answered, opened;
    private static volatile boolean gate;
    /** First pages: they stay in Instagram's list, so the conversation is refreshed once connected. */
    private static final Map<Object, Boolean> FIRST = Collections.synchronizedMap(new WeakHashMap<>());
    /** Instagram's own smallest cursor: a page that carries it leaves the stored cursor alone. */
    private static final String KEEP = "MINCURSOR";
    /** {@code X.05jn.A01(UserSession, String)}: the session-aware reader the message parser casts to. */
    private static Method sessionParser;
    /** Holds the object {@link #sessionParser} belongs to; null when it is static. */
    private static Field readerOwner;
    /**
     * {@code X.01hK.A04(X.05jn)}: Instagram's own parse + {@code A0Q(session)} post-processing, which
     * fills the typed content (voice, media, share...) the row renderers cast. The bare
     * {@code parseFromJsonParser} leaves it null: a rebuilt voice message crashed {@code X.0BXf}.
     */
    private static Method finishedMessage;
    private static Constructor<?> pageCtor, responseCtor;

    private DirectNativeHistory() {}

    /** True while this class hands Instagram a local page (the page observer must not re-offer it). */
    static boolean answering() { return Boolean.TRUE.equals(ANSWERING.get()); }

    /** One line for the health report: whether it is installed and what the last request came to. */
    public static String status() {
        return state + (gate ? "" : ", waiting requests NOT started offline")
                + (scheduler != null ? "" : ", sending NOT held") + ", " + opened + " conversations opened offline, "
                + asked + " offline requests, " + answered + " answered" + (last.isEmpty() ? "" : " (last: " + last + ")");
    }

    static void install(Context app, ClassLoader loader) {
        context = app;
        try {
            Class<?> message = Class.forName(IgNames.c("X.01hK"), false, loader);
            installReader(loader, message);
            Class<?> manager = Class.forName(IgNames.c("X.04rC"), false, loader);
            Method request = requestMethod(manager);
            apply = applyMethod(manager, request);
            if (apply == null) throw new NoSuchMethodException("request/merge method");
            for (Constructor<?> c : apply.getParameterTypes()[4].getConstructors()) {
                Class<?>[] t = c.getParameterTypes();
                if (t.length != 16) continue;
                for (Constructor<?> p : t[2].getConstructors()) {
                    Class<?>[] u = p.getParameterTypes();
                    if (u.length == 9 && u[0] == message && u[3] == String.class && u[4] == String.class
                            && u[5] == String.class && u[6] == List.class && u[7] == boolean.class && u[8] == boolean.class) {
                        pageCtor = p;
                        responseCtor = c;
                    }
                }
            }
            if (pageCtor == null) throw new NoSuchMethodException("page/response constructor");
            Class<?> session = Class.forName("com.instagram.common.session.UserSession", false, loader);
            managerSession = fieldOf(manager, session);
            if (managerSession == null) throw new NoSuchFieldException("session");
            sessionUser = field(session, "userId", String.class);
            XposedBridge.hookMethod(request, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!on()) return;
                    try {
                        // Instagram may send from inside this call: hold it before the call starts
                        if (offline()) call.setObjectExtra(HELD, new Hold(call.thisObject));
                    } catch (RuntimeException unknown) {
                        note("error " + unknown.getClass().getSimpleName());
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam call) {
                    JitGuard.tick(call.method);
                    if (!(call.getObjectExtra(HELD) instanceof Hold hold)) return;
                    if (call.hasThrowable() || call.getResult() == null) { hold.end(); return; }
                    boolean kept = false;
                    try {
                        boolean first = Boolean.TRUE.equals(call.args[5]);
                        DirectTrace.summary("native_history", "request first=" + first + " reason=" + call.args[0]
                                + " oldest=" + (call.args[3] != null) + " cursor=" + (call.args[4] != null));
                        kept = first ? open(call.thisObject, call.getResult(), call.args, hold)
                                : offer(call.thisObject, call.getResult(), call.args, hold);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
                        note("error " + mismatch.getClass().getSimpleName());
                    } finally {
                        if (!kept) hold.end();
                    }
                }
            });
            state = "installed";
            startWaitingRequests(loader);
            holdSending(manager);
            ModuleLog.line("(InstaEclipse | Mirror) native history: older-page requests watched");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            state = "unavailable: " + DirectTrace.reason(mismatch);
            ModuleLog.error("(InstaEclipse | Mirror) native history unavailable: " + DirectTrace.reason(mismatch));
        }
    }

    /** Lets Instagram make the requests it keeps waiting while there is no connection. */
    private static void startWaitingRequests(ClassLoader loader) {
        try {
            Method running = Class.forName(IgNames.c("X.0A5u"), false, loader).getDeclaredMethod(IgNames.m("0A5u.A01()"));
            if (running.getReturnType() != boolean.class) throw new NoSuchMethodException("sync state");
            XposedBridge.hookMethod(running, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam call) {
                    JitGuard.tick(call.method);
                    if (!on()) return;
                    if (call.hasThrowable() || !Boolean.FALSE.equals(call.getResult())) return;
                    try {
                        if (offline()) call.setResult(true);
                    } catch (RuntimeException unknown) {
                        note("error " + unknown.getClass().getSimpleName());
                    }
                }
            });
            gate = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            ModuleLog.error("(InstaEclipse | Mirror) native history, waiting requests: " + DirectTrace.reason(mismatch));
        }
    }

    private static boolean on() {
        return FeatureFlags.directMirrorNativeHistory && FeatureFlags.directMessageMirror;
    }

    /**
     * {@code X.04rC.A0E()} ("Schedule snapshot") marks every waiting request as sent and posts it.
     * {@code A0A} reaches it before it returns when the realtime client still counts as connected,
     * which it does for a while after the network went away: seen on a phone, where the mirror had
     * the page and the request was already gone. It waits while a {@link Hold} is open.
     */
    private static void holdSending(Class<?> manager) {
        try {
            Method send = manager.getDeclaredMethod(IgNames.m("04rC.A0E()"));
            if (send.getReturnType() != void.class) throw new NoSuchMethodException("send method");
            send.setAccessible(true);
            XposedBridge.hookMethod(send, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    JitGuard.tick(call.method);
                    if (HOLDS.skip(call.thisObject)) call.setResult(null);
                }
            });
            scheduler = send;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            ModuleLog.error("(InstaEclipse | Mirror) native history, holding requests: " + DirectTrace.reason(mismatch));
        }
    }

    /** Which managers must not send now, and which of them tried to. */
    static final class Holds {
        private final Map<Object, Integer> open = new java.util.IdentityHashMap<>();
        private final Map<Object, Boolean> skipped = new java.util.IdentityHashMap<>();

        synchronized void add(Object manager) { open.merge(manager, 1, Integer::sum); }

        /** True when {@code manager} must not send now; remembers that it wanted to. */
        synchronized boolean skip(Object manager) {
            if (!open.containsKey(manager)) return false;
            skipped.put(manager, Boolean.TRUE);
            return true;
        }

        /** Ends one hold; true when it was the last one and sending was skipped meanwhile. */
        synchronized boolean remove(Object manager) {
            Integer n = open.get(manager);
            if (n == null) return false;
            if (n > 1) { open.put(manager, n - 1); return false; }
            open.remove(manager);
            return skipped.remove(manager) != null;
        }
    }

    private static final Holds HOLDS = new Holds();
    private static final String HELD = "ie_hold";
    private static volatile Method scheduler;
    /** A hold never lasts longer than this, whatever happens to the lookup. */
    private static final long HOLD_MS = 6000;

    /** Keeps a manager from sending while one request is being answered here; then it sends as usual. */
    private static final class Hold {
        private final Object manager;
        private final java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();

        Hold(Object manager) {
            this.manager = manager;
            HOLDS.add(manager);
        }

        void end() {
            if (!ended.compareAndSet(false, true) || !HOLDS.remove(manager)) return;
            Method send = scheduler;
            if (send == null) return;
            try {
                send.invoke(manager);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                note("error resuming " + DirectTrace.reason(failure));
            }
        }
    }

    /** The caller adds its listener right after the request is made; answer later than that. */
    private static final long SETTLE_MS = 150;

    /** {@code A0A(reason, seq, thread, oldest, previous, first page)} of the request manager. */
    static Method requestMethod(Class<?> manager) {
        for (Method m : manager.getDeclaredMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (!Modifier.isStatic(m.getModifiers()) && t.length == 6 && t[0].isEnum() && t[1] == Long.class
                    && t[2] == String.class && t[3] == String.class && t[4] == String.class && t[5] == boolean.class
                    && m.getReturnType().isInterface()) return m;
        }
        return null;
    }

    /**
     * 454: {@code A06(marker, reason, manager, request, response, oldest, thread, request id, recipients, done, first page)}.
     * 460: {@code A07(marker, reason, manager, request, response, thread, recipients, done, first page, older page)}.
     */
    static Method applyMethod(Class<?> manager, Method request) {
        if (request == null) return null;
        for (Method m : manager.getDeclaredMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers()) && (t.length == 11 || t.length == 10)
                    && t[1] == request.getParameterTypes()[0] && t[2] == manager && t[3] == request.getReturnType()
                    && t[5] == String.class && doneType(t) != null && t[t.length - 1] == boolean.class) {
                m.setAccessible(true);
                return m;
            }
        }
        return null;
    }

    /** The only callback type (Function0) among the arguments of the merge method. */
    static Class<?> doneType(Class<?>[] t) {
        for (int i = 5; i < t.length; i++) if (t[i].isInterface() && t[i] != List.class) return t[i];
        return null;
    }

    /** The arguments of the merge method, in the order of either build (see {@link #applyMethod}). */
    static Object[] applyArgs(Class<?>[] t, Object marker, Object reason, Object manager, Object op, Object response,
                              Object oldest, Object thread, Object id, Object done, Object firstPage) {
        return t.length == 11
                ? new Object[] {marker, reason, manager, op, response, oldest, thread, id, null, done, firstPage}
                : new Object[] {marker, reason, manager, op, response, thread, null, done, firstPage, oldest != null};
    }

    private static void note(String outcome) {
        last = outcome;
        DirectTrace.summary("native_history", outcome);
    }

    @android.annotation.SuppressLint("MissingPermission") // runs inside Instagram, which holds ACCESS_NETWORK_STATE
    private static boolean offline() {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        if (cm == null) return false;
        Network active = cm.getActiveNetwork();
        NetworkCapabilities can = active == null ? null : cm.getNetworkCapabilities(active);
        return can == null || !can.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    /** A conversation Instagram has stored was opened: end its wait for the first page, not the request. */
    private static boolean open(Object manager, Object op, Object[] args, Hold hold) throws IllegalAccessException {
        FIRST.put(op, Boolean.TRUE);
        if (args[3] == null) { note("opening: conversation not stored by Instagram"); return false; }
        if (!(valueOf(op, Handler.class) instanceof Handler back)) { note("skipped: no handler"); return false; }
        return back.postDelayed(() -> {
            try {
                Snapshot q = Snapshot.of(op);
                if (q == null) { note("opening: unknown request type"); return; }
                if (!offline()) { note("opening: connection is back"); return; }
                q.finish.invoke(op, q.ok.invoke(null), true, false);
                opened++;
                note("opened without a connection");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                note("error " + failure.getClass().getSimpleName());
            } finally {
                hold.end();
            }
        }, SETTLE_MS);
    }

    /** The id of the oldest message the conversation holds; null when only the server's cursor is known. */
    static String boundary(Object oldest, Object cursor) {
        for (Object o : new Object[] {oldest, cursor})
            if (o instanceof String s && !s.isEmpty() && s.length() <= 64 && s.chars().allMatch(c -> c >= '0' && c <= '9')) return s;
        return null;
    }

    private static boolean offer(Object manager, Object op, Object[] args, Hold hold) throws ReflectiveOperationException {
        String thread = (String) args[2], cursor = boundary(args[3], args[4]);
        Object session = managerSession.get(manager);
        String account = session == null ? null : (String) sessionUser.get(session);
        if (!ImportRequest.validKey(account) || !ImportRequest.validKey(thread) || !ImportRequest.validKey(cursor)) {
            note("skipped: no account, thread or cursor");
            return false;
        }
        Object kept = valueOf(op, Handler.class);
        if (!(kept instanceof Handler back)) {
            note("skipped: no handler");
            return false;
        }
        if (BUSY.put(op, Boolean.TRUE) != null) return false;
        asked++;
        Object[] call = args.clone();
        try {
            LOOKUPS.execute(() -> {
                Bundle reply = lookup(account, thread, cursor);
                back.postDelayed(() -> {
                    try {
                        deliver(manager, op, call, session, account, thread, reply);
                    } finally {
                        BUSY.remove(op);
                        hold.end();
                    }
                }, SETTLE_MS);
            });
            back.postDelayed(hold::end, HOLD_MS);
            return true;
        } catch (RejectedExecutionException busy) {
            BUSY.remove(op);
            note("skipped: busy");
            return false;
        }
    }

    private static Bundle lookup(String account, String thread, String boundary) {
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, account);
        extras.putString(ConversationGalleryProvider.THREAD, thread);
        extras.putString(MirrorContract.ITEM, boundary);
        extras.putInt(MirrorContract.LIMIT, PAGE);
        try {
            return context.getContentResolver().call(ConversationGalleryProvider.URI,
                    MirrorContract.PAGE_METHOD, null, extras);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static void deliver(Object manager, Object op, Object[] args, Object session, String account, String thread, Bundle reply) {
        ArrayList<String> items = reply == null ? null : reply.getStringArrayList(MirrorContract.ITEMS);
        if (reply == null) { note("left waiting: module unavailable"); return; }
        if (!reply.getBoolean(MirrorContract.BOUNDARY_KNOWN)) { note("left waiting: oldest shown message not stored"); return; }
        if (items == null || items.isEmpty()) { note("left waiting: nothing older stored"); return; }
        try {
            Snapshot q = Snapshot.of(op);
            if (q == null) { note("left waiting: unknown request type"); return; }
            List<?> pending = pendingWith(manager, op);
            if (!offline()) { note("left waiting: connection is back"); return; }
            // Without a connection a sent request can only fail, and one that failed left nothing: the
            // stored page is merged all the same. A second end of the request is ignored by its listeners.
            boolean sent = (boolean) q.sent.invoke(op);
            List<Object> messages = new ArrayList<>(items.size());
            for (String json : items) {
                Object m = message(session, json);
                if (m != null) messages.add(m);
            }
            if (messages.isEmpty()) { note("left waiting: stored messages unreadable"); return; }
            // Has it build its request, as before sending (this also starts its log marker); it is not sent.
            if (!sent) q.setSent.invoke(op, q.build.invoke(op));
            Object core = holderOf(op, apply.getParameterTypes()[0]);
            Object marker = core == null ? null : valueOf(core, apply.getParameterTypes()[0]);
            Object id = core == null ? null : valueOf(core, String.class);
            String oldest = oldestId(items);
            // has_previous_page stays true: the next request is answered from the mirror
            // again (offline), or by the server once the connection is back.
            Object page = pageCtor.newInstance(null, null, null, oldest, null, KEEP, messages, true, false);
            Object response = responseCtor.newInstance(null, null, page, null, null, null, null, null,
                    null, null, null, null, null, null, null, null);
            Class<?> done = doneType(apply.getParameterTypes());
            Object finish = Proxy.newProxyInstance(done.getClassLoader(), new Class<?>[]{done}, (self, m, a) -> {
                switch (m.getName()) {
                    case "hashCode": return System.identityHashCode(self);
                    case "equals": return self == a[0];
                    case "toString": return "ie-native-history";
                    default: q.finish.invoke(op, q.ok.invoke(null), true, false); return null;
                }
            });
            q.setSent.invoke(op, (Object) null);
            if (pending != null && !FIRST.containsKey(op)) pending.remove(op);
            ANSWERING.set(Boolean.TRUE);
            try {
                apply.invoke(null, applyArgs(apply.getParameterTypes(), marker, args[0], manager, op, response,
                        args[3], thread, id, finish, args[5]));
            } finally {
                ANSWERING.remove();
            }
            answered++;
            last = "answered with " + messages.size() + " of " + items.size() + " messages"
                    + (pending == null ? " (request had ended)" : sent ? " (request was sent)" : "");
            DirectTrace.event(account, thread, oldest, "native_history", last);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
            note("error " + cause.getClass().getSimpleName());
            ModuleLog.error("(InstaEclipse | Mirror) native history answer failed: " + DirectTrace.reason(failure));
        }
    }

    /** The methods every pending request has ({@code X.0Jgo}), found by their shape. */
    record Snapshot(Method build, Method setSent, Method sent, Method finish, Method ok) {
        static Snapshot of(Object op) {
            for (Class<?> c = op.getClass(); c != null; c = c.getSuperclass()) {
                for (Class<?> i : c.getInterfaces()) {
                    Method build = null, set = null, sent = null, finish = null, ok = null;
                    for (Method m : i.getMethods()) {
                        Class<?>[] t = m.getParameterTypes();
                        if (t.length == 0 && m.getReturnType() == boolean.class) sent = m;
                        else if (t.length == 3 && t[1] == boolean.class && t[2] == boolean.class && m.getReturnType() == void.class) finish = m;
                    }
                    for (Method m : i.getMethods()) {
                        Class<?>[] t = m.getParameterTypes();
                        if (t.length != 1 || m.getReturnType() != void.class) continue;
                        for (Method b : i.getMethods()) {
                            if (b.getParameterCount() == 0 && b.getReturnType() == t[0]) { build = b; set = m; }
                        }
                    }
                    if (build == null || sent == null || finish == null) continue;
                    Class<?> outcome = finish.getParameterTypes()[0];
                    for (Method m : outcome.getDeclaredMethods()) {
                        if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0
                                && outcome.isAssignableFrom(m.getReturnType())) ok = m;
                    }
                    if (ok == null) continue;
                    ok.setAccessible(true);
                    return new Snapshot(build, set, sent, finish, ok);
                }
            }
            return null;
        }
    }

    /** The manager's list that holds {@code op}, by identity; null when it is no longer waiting. */
    private static List<?> pendingWith(Object manager, Object op) throws IllegalAccessException {
        for (Class<?> c = manager.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != List.class) continue;
                f.setAccessible(true);
                if (f.get(manager) instanceof List<?> l) {
                    for (Object o : l.toArray()) if (o == op) return l;
                }
            }
        }
        return null;
    }

    /** The object inside {@code owner} (or itself) that has a field of {@code type}. */
    private static Object holderOf(Object owner, Class<?> type) throws IllegalAccessException {
        for (Class<?> c = owner.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (declared(c, type) != null) return owner;
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || declared(f.getType(), type) == null) continue;
                f.setAccessible(true);
                Object inner = f.get(owner);
                if (inner != null) return inner;
            }
        }
        return null;
    }

    private static Object valueOf(Object owner, Class<?> type) throws IllegalAccessException {
        Field f = fieldOf(owner.getClass(), type);
        return f == null ? null : f.get(owner);
    }

    private static Field fieldOf(Class<?> owner, Class<?> type) {
        for (Class<?> c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
            Field f = declared(c, type);
            if (f != null) return f;
        }
        return null;
    }

    private static Field declared(Class<?> c, Class<?> type) {
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != type) continue;
            f.setAccessible(true);
            return f;
        }
        return null;
    }

    /**
     * The method that opens a reader on a JSON text. 454: static on the reader; 460: on the factory
     * object the reader keeps in a static field.
     */
    private static Method readerFactory(Class<?> aware, Class<?> session) throws ReflectiveOperationException {
        for (Method m : aware.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) && opensReader(m, aware, session)) { m.setAccessible(true); return m; }
        }
        for (Field f : aware.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            for (Method m : f.getType().getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || !opensReader(m, aware, session)) continue;
                f.setAccessible(true);
                m.setAccessible(true);
                readerOwner = f;
                return m;
            }
        }
        throw new NoSuchMethodException("message reader factory");
    }

    private static boolean opensReader(Method m, Class<?> aware, Class<?> session) {
        Class<?>[] in = m.getParameterTypes();
        return m.getReturnType() == aware && in.length == 2 && in[0] == session && in[1] == String.class;
    }

    /** Finds Instagram's own reader of a stored message (also used by the unsent restore). */
    private static void installReader(ClassLoader loader, Class<?> message) {
        try {
            Class<?> session = Class.forName("com.instagram.common.session.UserSession", false, loader);
            Class<?> aware = Class.forName(IgNames.c("X.05jn"), false, loader);
            Method made = readerFactory(aware, session);
            Method token = aware.getMethod(IgNames.m("05jn.A1b()")), next = aware.getMethod(IgNames.m("05jn.A1L()"));
            // Matched by shape, not a name lookup (Android Lint crashes on obfuscated literals).
            for (Method finished : message.getDeclaredMethods()) {
                Class<?>[] in = finished.getParameterTypes();
                if (!finished.getName().equals("A04") || !Modifier.isStatic(finished.getModifiers())
                        || finished.getReturnType() != message || in.length != 1 || in[0] != aware) continue;
                finished.setAccessible(true);
                finishedMessage = finished;
            }
            currentToken = token;
            nextToken = next;
            sessionParser = made;
        } catch (ReflectiveOperationException | LinkageError absent) {
            ModuleLog.error("(InstaEclipse | Mirror) session-aware reader unavailable: " + DirectTrace.reason(absent));
        }
    }

    /**
     * Instagram's message model for a JSON its own serializer wrote, or null when the reader is
     * unavailable or rejects it. Callers must still verify identity and sender on the result.
     */
    public static Object parseMessage(Object session, String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            return message(session, json);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError rejected) {
            Throwable cause = rejected.getCause() != null ? rejected.getCause() : rejected;
            DirectTrace.summary("unsent_restore", "result=parse_" + cause.getClass().getSimpleName());
            return null;
        }
    }

    /** Newest mirror JSON per item (positional, "" when absent); null when the mirror cannot answer. Worker thread. */
    public static List<String> latestJson(String account, String thread, List<String> items) {
        Context app = context;
        if (app == null || items == null || items.isEmpty() || items.size() > MirrorContract.LATEST_MAX) return null;
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, account);
        extras.putString(ConversationGalleryProvider.THREAD, thread);
        extras.putStringArrayList(MirrorContract.ITEMS, new ArrayList<>(items));
        try {
            Bundle reply = app.getContentResolver().call(ConversationGalleryProvider.URI,
                    MirrorContract.LATEST_METHOD, null, extras);
            ArrayList<String> out = reply == null ? null : reply.getStringArrayList(MirrorContract.ITEMS);
            return out != null && out.size() == items.size() ? out : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Positional: which received items have a kept copy; null when the module cannot answer. */
    public static boolean[] keptCopies(String account, String thread, List<String> items) {
        Context app = context;
        if (app == null || items == null || items.isEmpty() || items.size() > MirrorContract.LATEST_MAX) return null;
        Bundle extras = new Bundle();
        extras.putString(ConversationGalleryProvider.ACCOUNT, account);
        extras.putString(ConversationGalleryProvider.THREAD, thread);
        extras.putStringArrayList(MirrorContract.ITEMS, new ArrayList<>(items));
        try {
            Bundle reply = app.getContentResolver().call(ConversationGalleryProvider.URI,
                    ConversationGalleryProvider.HAS_COPY_METHOD, null, extras);
            boolean[] out = reply == null ? null : reply.getBooleanArray(MirrorContract.ITEMS);
            return out != null && out.length == items.size() ? out : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Disappearing media (view once / replay) in Instagram's stored JSON. */
    public static boolean disappearing(String json) {
        if (json == null) return false;
        try {
            String type = new org.json.JSONObject(json).optString("item_type", "");
            return "raven_media".equals(type) || "visual_media".equals(type);
        } catch (org.json.JSONException damaged) {
            return false;
        }
    }

    /** The stored JSON back into Instagram's message model, with Instagram's own reader. */
    private static Object message(Object session, String json) throws ReflectiveOperationException {
        // X.01hN.unsafeParseFromJson casts its reader to the session-aware X.05jn: the plain reader
        // from X.02dt failed every time (ClassCastException inside the invocation).
        // Without the session reader and Instagram's post-processing a message is never rebuilt:
        // an unfinished model renders without its content and crashes the row binders.
        if (sessionParser == null || finishedMessage == null || session == null) return null;
        Object p = sessionParser.invoke(readerOwner == null ? null : readerOwner.get(null), session, json);
        if (currentToken.invoke(p) == null) nextToken.invoke(p);
        return finishedMessage.invoke(null, p);
    }

    private static String oldestId(List<String> newestFirst) {
        String last = newestFirst.get(newestFirst.size() - 1);
        try {
            return new org.json.JSONObject(last).optString("item_id", null);
        } catch (org.json.JSONException damaged) {
            return null;
        }
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        if (f.getType() != type || Modifier.isStatic(f.getModifiers())) throw new NoSuchFieldException(name);
        f.setAccessible(true);
        return f;
    }
}
