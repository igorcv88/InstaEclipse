package ps.reso.instaeclipse.mods.ghost;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.compat.AndroidAppHelper;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.IgModels;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.core.SafeReflect;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.ghost.LocalReadState;
import ps.reso.instaeclipse.utils.ghost.ReadReceiptWhitelist;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Keeps a chat read on this phone after "Hide DM seen" held its receipt back.
 *
 * <p>Reporting the held receipt as done to Instagram's queue marks the chat read only until the
 * inbox is loaded again: Instagram then takes the read marks from the server, which was never told.
 * Two of its answers are corrected here, for what {@link LocalReadState} knows the user has read:
 *
 * <ul>
 *   <li>"has this user seen this message" ({@code boolean (user, item, sender)} of a thread summary,
 *       X.04tB.Eb5 on 460): the inbox rows, the unread counters and the filters all ask it;</li>
 *   <li>"is this an unopened disappearing photo" ({@code boolean (User)} of a message, X.02Kl.A28 on
 *       460), only while a thread entry works out its unopened photo. The play mark of the inbox row
 *       comes from there and does not look at the read marks at all. Instagram's viewer asks the same
 *       question to decide whether a photo can still be opened, so everywhere else the answer stays.</li>
 * </ul>
 *
 * <p>Nothing here sends anything. "Mark as unread" is a separate flag in Instagram and keeps working.
 * Classes and methods are found by shape from {@link UnsentMessageResolver}'s verified ones; what can't
 * be found is left alone.
 */
public final class LocalReadKeeper {
    private static final String TAG = "(InstaEclipse | LocalRead) ";
    private static final String PREFS = "ie_local_read", THREADS_KEY = "threads", VIEWED_KEY = "viewed";
    private static final String CACHE_UNOPENED = "LocalRead_unopenedPhoto";
    private static final String SESSION = "com.instagram.common.session.UserSession";
    private static final String KEY = "com.instagram.model.direct.DirectThreadKey";

    static final LocalReadState STATE = new LocalReadState();

    private static final Map<Object, String> OWNERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, String> THREADS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<String, WeakReference<Object>> SESSIONS = new ConcurrentHashMap<>();
    /** "account|thread|item" of an unopened photo Instagram counts -> the thread entry that counted it. */
    private static final Map<String, WeakReference<Object>> UNOPENED = new ConcurrentHashMap<>();
    /** Entry methods running on this thread, innermost last: {method, entry}. */
    private static final ThreadLocal<ArrayDeque<Object[]>> COUNTING = ThreadLocal.withInitial(ArrayDeque::new);
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean saveQueued = new AtomicBoolean(), changeQueued = new AtomicBoolean();
    private static volatile Method recount;
    private static volatile boolean restored;
    private static boolean installed;

    private static final class Ui { static final Handler main = new Handler(Looper.getMainLooper()); }

    private LocalReadKeeper() {}

    /** Reads stay local only while the receipts are held back and the user wants the chat read here. */
    static boolean active() { return FeatureFlags.isGhostSeen && FeatureFlags.markSeenReadLocally; }

    // ── What the user read and what the server was told ──

    /** Instagram's own call to mark {@code thread} seen up to {@code item}. */
    static void onSeen(Object session, String thread, String item, String sender) {
        String account = accountOf(session);
        if (account == null) return;
        SESSIONS.put(account, new WeakReference<>(session));
        if (!FeatureFlags.isGhostSeen) return;
        restore();
        if (!STATE.read(account, thread, item, sender)) return;
        ModuleLog.line(TAG + "read here, thread " + ps.reso.instaeclipse.utils.log.LogRedact.id(thread));
        save();
        changed();
    }

    static void onSending(String account, String thread, String item) {
        restore();
        STATE.sending(account, thread, item, now());
        changed();
        // Still no answer after that: the mark falls back to "held".
        Ui.main.postDelayed(LocalReadKeeper::changed, 61_000L);
    }

    static void onAnswer(String account, String thread, String item, boolean accepted) {
        restore();
        if (STATE.answered(account, thread, item, accepted)) save();
        changed();
    }

    /** Receipt state of the chat whose newest read message is {@code item}. */
    static LocalReadState.Receipt receiptOf(String item) {
        restore();
        return STATE.receiptOf(item, now());
    }

    /** The held receipts of {@code thread} together with a live session to send them from. */
    static List<Object[]> unsentWithSession(String thread) {
        restore();
        List<Object[]> out = new ArrayList<>();
        for (LocalReadState.Read read : STATE.unsent(thread)) {
            WeakReference<Object> ref = SESSIONS.get(read.account());
            Object session = ref == null ? null : ref.get();
            if (session != null) out.add(new Object[]{session, read});
        }
        return out;
    }

    static void addListener(Runnable onChange) { LISTENERS.add(onChange); }

    private static void changed() {
        if (LISTENERS.isEmpty() || !changeQueued.compareAndSet(false, true)) return;
        Ui.main.post(() -> {
            changeQueued.set(false);
            for (Runnable listener : LISTENERS) {
                try { listener.run(); } catch (RuntimeException ignored) {}
            }
        });
    }

    private static long now() { return android.os.SystemClock.elapsedRealtime(); }

    // ── Disappearing photos and videos ──

    /** The user saw this photo or its kept copy: the inbox stops counting it as unopened. Called for every drawn frame. */
    static void viewed(String account, String thread, String item) {
        if (!active()) return;
        restore();
        if (!STATE.view(account, thread, item)) return;
        save();
        String key = account + "|" + thread + "|" + item;
        WeakReference<Object> ref = UNOPENED.remove(key);
        Object entry = ref == null ? null : ref.get();
        Method again = recount;
        ModuleLog.line(TAG + "photo opened here, inbox row " + (entry != null && again != null ? "refreshed" : "follows on next load"));
        Ui.main.post(() -> {
            try {
                if (entry != null && again != null) again.invoke(entry);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                ModuleLog.error(TAG + "⚠️ recount: " + failure.getClass().getSimpleName());
            }
            HiddenInboxFilter.refreshAccount(account);
        });
    }

    /**
     * Instagram's own viewer shows a photo. Its item model has several ids; the message's is the one
     * the thread entry counted, or failing that the only one as long as a message id.
     */
    static void viewerShowed(Object controller, Object item) {
        if (!active() || controller == null || item == null) return;
        try {
            String account = CurrentConversation.accountIdOf(controller);
            String thread = HiddenInboxFilter.threadIdOfRow(controller);
            if (account == null || thread == null) return;
            String only = null;
            int longIds = 0;
            for (Class<?> c = item.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : SafeReflect.fields(c)) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
                    f.setAccessible(true);
                    if (!(f.get(item) instanceof String id)) continue;
                    if (UNOPENED.containsKey(account + "|" + thread + "|" + id)) {
                        viewed(account, thread, id);
                        return;
                    }
                    if (id.matches("[0-9]{28,64}") && !id.equals(only)) { only = id; longIds++; }
                }
            }
            if (longIds == 1) viewed(account, thread, only);
        } catch (IllegalAccessException | RuntimeException unavailable) {
            ModuleLog.error(TAG + "⚠️ viewer item: " + unavailable.getClass().getSimpleName());
        }
    }

    // ── Hooks ──

    public static synchronized void install(DexKitBridge bridge, ClassLoader loader) {
        if (installed) return;
        installed = true;
        UnsentMessageResolver resolver = UnsentMessageResolver.resolve(bridge, loader);
        if (resolver == null) {
            ModuleLog.line(TAG + "❌ thread models not found; chats read here turn unread on refresh");
            return;
        }
        Class<?> entryType = resolver.entryType();
        Field summary = null;
        Method seen = null;
        for (Field field : SafeReflect.fields(entryType)) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
            Method candidate = seenQuestion(field.getType());
            if (candidate == null) continue;
            if (summary != null && summary.getType() != field.getType()) { summary = null; break; } // ambiguous
            summary = field;
            seen = candidate;
        }
        if (summary == null) {
            ModuleLog.line(TAG + "❌ thread summary not found; chats read here turn unread on refresh");
            return;
        }
        summary.setAccessible(true);
        hookOwner(summary.getType());
        hookSeenQuestion(seen);
        ModuleLog.line(TAG + "✅ read question → " + seen.getDeclaringClass().getName() + "." + seen.getName());
        List<Method> unopened = unopenedQuestions(bridge, loader, resolver.messageType());
        if (unopened.isEmpty()) {
            ModuleLog.line(TAG + "❌ unopened photo question not found");
            return;
        }
        int counting = hookCounting(entryType);
        if (counting == 0) {
            ModuleLog.line(TAG + "❌ photo count of the thread entry not found");
            return;
        }
        for (Method method : unopened) hookUnopened(method, resolver, summary);
        ModuleLog.line(TAG + "✅ unopened photo question → " + unopened.get(0).getDeclaringClass().getName() + "."
                + unopened.get(0).getName() + " inside " + counting + " entry methods");
    }

    /** The class's only {@code boolean (String user, String item, String sender)}, when it can also name its thread. */
    static Method seenQuestion(Class<?> type) {
        Method found = null;
        boolean named = false;
        Method[] methods;
        try { methods = type.getDeclaredMethods(); } catch (LinkageError broken) { return null; }
        for (Method method : methods) {
            if (Modifier.isStatic(method.getModifiers())) continue;
            if (method.getParameterCount() == 0 && method.getReturnType().getName().equals(KEY)) named = true;
            if (method.getReturnType() != boolean.class || method.isBridge() || method.isSynthetic()
                    || !Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class, String.class, String.class})) continue;
            if (found != null) return null;
            found = method;
        }
        return named ? found : null;
    }

    /** Two accounts on this phone can be in the same chat: each summary answers only for the account it belongs to. */
    private static void hookOwner(Class<?> summary) {
        for (Constructor<?> constructor : summary.getDeclaredConstructors()) {
            int index = -1;
            Class<?>[] types = constructor.getParameterTypes();
            for (int i = 0; i < types.length; i++) if (types[i].getName().equals(SESSION)) index = i;
            if (index < 0) continue;
            final int at = index;
            XposedBridge.hookMethod(constructor, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    String account = accountOf(param.args[at]);
                    if (account == null) return;
                    OWNERS.put(param.thisObject, account);
                    WeakReference<Object> known = SESSIONS.get(account);
                    if (known == null || known.get() != param.args[at])
                        SESSIONS.put(account, new WeakReference<>(param.args[at]));
                }
            });
        }
    }

    private static void hookSeenQuestion(Method method) {
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!Boolean.FALSE.equals(param.getResult()) || param.hasThrowable() || !active()) return;
                if (!(param.args[0] instanceof String user) || !(param.args[1] instanceof String item)) return;
                restore();
                if (!STATE.knows(user)) return;
                String owner = OWNERS.get(param.thisObject);
                if (owner != null && !owner.equals(user)) return;
                String thread = threadOf(param.thisObject);
                if (thread != null && STATE.hasRead(user, thread, item) && !ReadReceiptWhitelist.isAllowed(thread))
                    param.setResult(true);
            }
        });
    }

    /** {@code boolean (User)} of a message: "is it mine" and "is it an unopened photo". Only the second calls other code. */
    private static List<Method> unopenedQuestions(DexKitBridge bridge, ClassLoader loader, Class<?> message) {
        if (DexKitCache.isCacheValid()) {
            Method cached = DexKitCache.loadMethod(CACHE_UNOPENED, loader);
            if (cached != null && isUserQuestion(cached) && cached.getDeclaringClass() == message) return List.of(cached);
        }
        List<Method> all = new ArrayList<>(), calling = new ArrayList<>();
        for (Method method : message.getDeclaredMethods()) if (isUserQuestion(method)) all.add(method);
        try {
            for (MethodData data : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .declaredClass(message.getName()).returnType("boolean").paramCount(1)))) {
                Method method = data.getMethodInstance(loader);
                if (isUserQuestion(method) && !data.getInvokes().isEmpty()) calling.add(method);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            calling.clear();
        }
        if (calling.size() == 1) {
            DexKitCache.saveMethod(CACHE_UNOPENED, calling.get(0));
            return calling;
        }
        // Can't tell them apart: "mine" is false for every message this ever changes, so both may be hooked.
        return all.size() <= 3 ? all : Collections.emptyList();
    }

    private static boolean isUserQuestion(Method method) {
        return !Modifier.isStatic(method.getModifiers()) && method.getReturnType() == boolean.class
                && method.getParameterCount() == 1 && IgModels.isUserClass(method.getParameterTypes()[0].getName());
    }

    /** Entry methods that work out the unopened photo or count unseen messages. */
    static boolean counts(Method method) {
        if (Modifier.isStatic(method.getModifiers()) || Modifier.isAbstract(method.getModifiers())) return false;
        Class<?>[] p = method.getParameterTypes();
        return method.getReturnType() == void.class && p.length == 0
                || method.getReturnType() == int.class && p.length == 2 && !p[0].isPrimitive() && p[1] == int.class;
    }

    private static int hookCounting(Class<?> entryType) {
        int hooked = 0;
        for (Method method : entryType.getDeclaredMethods()) {
            if (!counts(method)) continue;
            method.setAccessible(true);
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    JitGuard.tick(param.method);
                    COUNTING.get().addLast(new Object[]{param.method, param.thisObject});
                }
                @Override protected void afterHookedMethod(MethodHookParam param) { COUNTING.get().pollLast(); }
            });
            hooked++;
        }
        return hooked;
    }

    private static void hookUnopened(Method method, UnsentMessageResolver resolver, Field summary) {
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!Boolean.TRUE.equals(param.getResult()) || param.hasThrowable() || !active()) return;
                Object[] scope = COUNTING.get().peekLast();
                if (scope == null) return;
                try {
                    String item = resolver.identityOf(param.thisObject);
                    String account = resolver.accountOf(scope[1]);
                    // "Is it mine" is true here only for the user's own messages.
                    if (item == null || account == null || account.equals(resolver.senderOf(param.thisObject))) return;
                    String thread = threadOf(summary.get(scope[1]));
                    if (thread == null || ReadReceiptWhitelist.isAllowed(thread)) return;
                    if (scope[0] instanceof Method m && m.getParameterCount() == 0) recount = m;
                    restore();
                    if (STATE.hasViewed(account, thread, item)) {
                        param.setResult(false);
                        return;
                    }
                    if (UNOPENED.size() > 2000) UNOPENED.clear();
                    UNOPENED.put(account + "|" + thread + "|" + item, new WeakReference<>(scope[1]));
                } catch (IllegalAccessException | RuntimeException unavailable) {
                    // Instagram's own answer stands.
                }
            }
        });
    }

    private static String threadOf(Object summary) {
        if (summary == null) return null;
        String known = THREADS.get(summary);
        if (known != null) return known;
        String thread = HiddenInboxFilter.threadIdOfRow(summary);
        if (thread != null) THREADS.put(summary, thread);
        return thread;
    }

    static String accountOf(Object session) {
        if (session == null || !session.getClass().getName().equals(SESSION)) return null;
        try { return (String) session.getClass().getField("userId").get(session); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return CurrentConversation.accountIdOf(session); }
    }

    // ── Storage (Instagram's process, survives a restart) ──

    private static SharedPreferences prefs() {
        Context app = AndroidAppHelper.currentApplication();
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void restore() {
        if (restored) return;
        synchronized (STATE) {
            if (restored) return;
            SharedPreferences prefs = prefs();
            if (prefs == null) return;
            STATE.restore(lines(prefs.getString(THREADS_KEY, "")), lines(prefs.getString(VIEWED_KEY, "")));
            restored = true;
        }
    }

    /** A burst of reads (several chats at once) is written once. */
    private static void save() {
        if (!saveQueued.compareAndSet(false, true)) return;
        Ui.main.postDelayed(() -> {
            saveQueued.set(false);
            SharedPreferences prefs = prefs();
            if (prefs != null) prefs.edit().putString(THREADS_KEY, String.join("\n", STATE.saveThreads()))
                    .putString(VIEWED_KEY, String.join("\n", STATE.saveViewed())).apply();
        }, 250);
    }

    private static List<String> lines(String value) {
        return value == null || value.isEmpty() ? Collections.emptyList() : Arrays.asList(value.split("\n"));
    }
}
