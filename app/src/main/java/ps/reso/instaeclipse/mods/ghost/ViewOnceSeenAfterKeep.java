package ps.reso.instaeclipse.mods.ghost;

import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.ghost.ReadReceiptWhitelist;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.compat.AndroidAppHelper;

/**
 * Instagram process. Ghost view-once and "send Seen after keeping" at Instagram 454's visual seen
 * processor {@code X.05hc.H1k(telemetry, callback, mutation)}.
 *
 * <p>Holding: the processor is skipped and Instagram's callback is told "done", exactly as the
 * normal-seen executor hook does. Without that the dispatcher keeps the mutation "executing" at the
 * head of the queue {@code secondary-<thread>}, which also carries the normal thread seen and
 * reactions: every later read of that conversation then never reaches the server.</p>
 *
 * <p>Sending (option on, copy kept and shown): Instagram's own call runs, with its callback wrapped;
 * the item is recorded as sent only when that callback reports success. A call that was held before
 * the release is replayed with the module's own callback. Nothing is built by hand.</p>
 */
public final class ViewOnceSeenAfterKeep {
    private static final String PREFS = "ie_view_once_seen_after_keep";
    private static final SeenAfterKeepPolicy POLICY = new SeenAfterKeepPolicy();
    /** Held processor calls by key: {method, processor, telemetry, callbackInterface, mutation}. */
    private static final Map<String, Object[]> HELD = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService SENDER = Executors.newSingleThreadScheduledExecutor(
            task -> new Thread(task, "ie-seen-after-keep"));
    /**
     * Copies shown while "Hide DM seen" waits for a reply or a reaction: their "opened" waits too.
     * Drawing a copy in the chat is not the user telling the sender anything.
     */
    private static final java.util.Set<String> DEFERRED = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());
    private static final int MAX_DEFERRED = 500;
    private static volatile boolean restored;

    private ViewOnceSeenAfterKeep() {}

    static boolean enabled() {
        return FeatureFlags.viewOnceSeenAfterKeep && FeatureFlags.isGhostViewOnce;
    }

    /** Send visual seen when inline preview replaces the bubble: either after-keep is on, or ghost view-once is off. */
    static boolean shouldSendOnCopyShown() {
        return enabled() || !FeatureFlags.isGhostViewOnce;
    }

    /** The live UserSession of an account, for building Instagram's own seen mutation. */
    public static void rememberSession(String account, Object session) { NativeVisualSeen.session(account, session); }

    /** Ghost View Once hooked this raven_media reporter. */
    static void rememberReporter(Method method) { NativeVisualSeen.reporter(method); }

    /** The module's copy of this message is view-once (from the inline preview answer). */
    public static void noteViewOnce(String account, String thread, String item) {
        POLICY.noteViewOnce(SeenAfterKeepPolicy.key(account, thread, item));
    }

    /**
     * The bubble shows the module-confirmed copy and the frame holding it was committed. Main thread.
     */
    public static void onCopyShown(String account, String thread, String item, boolean fromMe) {
        restore();
        if (!fromMe) LocalReadKeeper.viewed(account, thread, item);
        String key = SeenAfterKeepPolicy.key(account, thread, item);
        if (key != null && !POLICY.isReleased(key) && waitsForReply(thread)) {
            if (fromMe || POLICY.wasConfirmed(key) || !DEFERRED.add(key)) return;
            synchronized (DEFERRED) {
                java.util.Iterator<String> oldest = DEFERRED.iterator();
                while (DEFERRED.size() > MAX_DEFERRED) { oldest.next(); oldest.remove(); }
            }
            persist();
            log("deferred " + alias(key) + " until=reply_or_reaction");
            return;
        }
        release(account, thread, item, key, fromMe);
    }

    private static boolean waitsForReply(String thread) {
        return SeenAfterKeepPolicy.waitsForReply(FeatureFlags.isGhostSeen,
                FeatureFlags.markReadAfterReply || FeatureFlags.seenAfterReacting,
                enabled(), FeatureFlags.isGhostViewOnce, ReadReceiptWhitelist.isAllowed(thread));
    }

    /** The user replied, reacted or marked the chat read: the "opened" of its shown copies may go now. */
    static void sendDeferred(String thread) {
        restore();
        if (thread == null || DEFERRED.isEmpty()) return;
        java.util.List<String> due = new java.util.ArrayList<>();
        synchronized (DEFERRED) {
            for (String key : DEFERRED) if (thread.equals(SeenAfterKeepPolicy.threadOf(key))) due.add(key);
        }
        for (String key : due) {
            // Hide View Once Opened was turned on since: it stays hidden, and waits.
            if (!shouldSendOnCopyShown()) continue;
            String[] ids = key.split("\\|", 3);
            POLICY.noteViewOnce(key);
            if (release(ids[0], ids[1], ids[2], key, false)) DEFERRED.remove(key);
        }
        persist();
    }

    /** @return false when there is no way to send it now. */
    private static boolean release(String account, String thread, String item, String key, boolean fromMe) {
        if (!POLICY.onCopyShown(key, fromMe, shouldSendOnCopyShown())) return true;
        persist();
        // Every committed frame reports the copy again: one request at a time per item.
        if (POLICY.inFlight(key, System.currentTimeMillis())) return true;
        Object[] held = HELD.remove(key);
        // A copy shown in place of the bubble never opens Instagram's viewer, so Instagram never
        // makes this call itself: build the same mutation and hand it to the same processor.
        Object[] call = held != null ? held : NativeVisualSeen.build(account, thread, item);
        if (call == null) {
            log("released " + alias(key) + " no_native_route reason=" + NativeVisualSeen.lastFailure);
            return false;
        }
        log("released " + alias(key) + " source=" + (held != null ? "held" : "native_mutation"));
        SENDER.execute(() -> replay(key, call));
        return true;
    }

    /**
     * Before the visual seen processor. Returns true when the call must be skipped; then Instagram's
     * callback was already completed (or nothing could be done about it and that is logged).
     */
    static boolean onReporter(Object processor, Method method, Object[] args) {
        restore();
        NativeVisualSeen.reporter(method);
        String[] ids = identify(processor, args);
        String key = ids == null ? null : SeenAfterKeepPolicy.key(ids[0], ids[1], ids[2]);
        boolean whitelisted = ids != null && ReadReceiptWhitelist.isAllowed(ids[1]);
        SeenAfterKeepPolicy.Decision decision = POLICY.onReporter(key, enabled(), whitelisted, System.currentTimeMillis());
        Class<?> iface = method.getParameterTypes().length == 3 ? method.getParameterTypes()[1] : null;
        if (decision == SeenAfterKeepPolicy.Decision.PASS_THROUGH) {
            log("pass_through whitelist " + alias(key));
            return false;
        }
        if (decision == SeenAfterKeepPolicy.Decision.SEND) {
            Object wrapped = MutationCallbacks.observing(MutationCallbacks.interfaceOf(args[1], iface), args[1], null,
                    success -> delivered(key, success, null));
            if (wrapped != null) args[1] = wrapped;
            HELD.remove(key);
            log("dispatch " + alias(key) + " observed=" + (wrapped != null) + " source=instagram");
            return false;
        }
        boolean acknowledged = MutationCallbacks.acknowledge(args[1], iface);
        if (key != null && enabled() && !POLICY.wasConfirmed(key)) {
            if (HELD.size() > 256) { java.util.Iterator<String> it = HELD.keySet().iterator(); it.next(); it.remove(); }
            HELD.put(key, new Object[] {method, processor, args[0], iface, args[2]});
        }
        log("held " + alias(key) + " queue_acknowledged=" + acknowledged
                + (acknowledged ? "" : " queue_stall_risk"));
        return true;
    }

    /** Network filter: a visual seen of a thread passes only while one of its released items is in flight. */
    public static boolean releasesPath(String path) {
        boolean allowed = POLICY.networkAllows(path, enabled(), System.currentTimeMillis());
        if (SeenAfterKeepPolicy.seenThread(path) != null) log("network visual_seen allowed=" + allowed);
        return allowed;
    }

    private static void replay(String key, Object[] call) {
        if (!shouldSendOnCopyShown()) return;
        if (POLICY.onReporter(key, true, false, System.currentTimeMillis()) != SeenAfterKeepPolicy.Decision.SEND) return;
        try {
            Method method = (Method) call[0];
            Class<?> iface = (Class<?>) call[3];
            Object callback = MutationCallbacks.observing(iface, null, call[2], success -> delivered(key, success, call));
            if (callback == null) {
                POLICY.onDelivered(key, false, System.currentTimeMillis());
                log("replay " + alias(key) + " result=no_callback_shape");
                return;
            }
            method.setAccessible(true);
            log("dispatch " + alias(key) + " source=replay");
            method.invoke(call[1], call[2], callback, call[4]);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            log("replay " + alias(key) + " result=" + failure.getClass().getSimpleName());
            delivered(key, false, call);
        }
    }

    private static void delivered(String key, boolean success, Object[] call) {
        boolean retry = POLICY.onDelivered(key, success, System.currentTimeMillis());
        persist();
        log("delivery " + alias(key) + " result=" + (success ? "confirmed" : "failed") + " retry=" + retry);
        // Instagram's own call (no held call) is retried by Instagram's queue itself.
        if (retry && call != null) SENDER.schedule(() -> replay(key, call), 30, TimeUnit.SECONDS);
    }

    /** account (processor's UserSession), thread and item ids (mutation's seen marker), or null. */
    private static String[] identify(Object processor, Object[] args) {
        try {
            if (args.length != 3 || args[2] == null) return null;
            Object session = field(processor.getClass(), "A00").get(processor);
            String account = session == null ? null
                    : (String) session.getClass().getField("userId").get(session);
            Object marker = field(args[2].getClass(), "A00").get(args[2]);
            if (marker == null) return null;
            Class<?> base = marker.getClass().getSuperclass();
            String thread = (String) field(base, "A04").get(marker);
            String item = (String) field(base, "A02").get(marker);
            return new String[] {account, thread, item};
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            return null;
        }
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void log(String message) {
        if (android.util.Log.isLoggable("IEDirectTrace", android.util.Log.DEBUG)) {
            String[] tokens = message.split(" ", 3);
            String detail = tokens.length == 3 ? tokens[2] : "";
            if (detail.startsWith("no_native_route")) detail = "result=no_native_route " + detail;
            String item = tokens.length >= 2 && tokens[1].matches("[a-f0-9]{1,8}") ? " item=" + tokens[1] : "";
            android.util.Log.d("IEDirectTrace", "stage=seen event=" + tokens[0] + item + " " + detail);
        }
        ModuleLog.line("(InstaEclipse | SeenAfterKeep): " + message);
    }

    /** Short stable alias of a key: logs never carry account, thread or item ids. */
    private static String alias(String key) {
        if (key == null) return "unidentified";
        return Integer.toHexString(key.hashCode() * 0x9E3779B1);
    }

    private static SharedPreferences prefs() {
        Context app = AndroidAppHelper.currentApplication();
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void restore() {
        if (restored) return;
        SharedPreferences prefs = prefs();
        if (prefs == null) return;
        restored = true;
        // "sent" of builds up to 6ed3cf34 was written before delivery: not trusted as confirmed.
        java.util.Set<String> released = split(prefs.getString("released", ""));
        released.addAll(split(prefs.getString("sent", "")));
        POLICY.restore(released, split(prefs.getString("confirmed", "")));
        DEFERRED.addAll(split(prefs.getString("deferred", "")));
    }

    private static void persist() {
        SharedPreferences prefs = prefs();
        if (prefs == null) return;
        String deferred;
        synchronized (DEFERRED) { deferred = String.join("\n", DEFERRED); }
        prefs.edit().putString("released", String.join("\n", POLICY.releasedKeys()))
                .putString("deferred", deferred)
                .putString("confirmed", String.join("\n", POLICY.confirmedKeys()))
                .remove("sent").apply();
    }

    private static java.util.Set<String> split(String value) {
        if (value == null || value.isEmpty()) return new HashSet<>();
        return new HashSet<>(Arrays.asList(value.split("\n")));
    }
}
