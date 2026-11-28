package ps.reso.instaeclipse.mods.ghost;

import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.xposedcompat.AndroidAppHelper;

/**
 * Instagram process. Sends a received view-once item's "seen" once its copy is in the library and
 * the bubble shows it. Instagram 454 queues that seen as a persisted mutation when its viewer opens
 * the item; {@link GhostViewOnceHook} holds the reporter call and this class lets it run for that
 * item only. Nothing is built by hand: the call is Instagram's own, with Instagram's own arguments.
 *
 * <p>Limit: an item never opened in Instagram has no queued mutation, so nothing is sent for it.</p>
 */
public final class ViewOnceSeenAfterKeep {
    private static final String PREFS = "ie_view_once_seen_after_keep";
    private static final SeenAfterKeepPolicy POLICY = new SeenAfterKeepPolicy();
    private static final Map<String, Object[]> HELD = new ConcurrentHashMap<>();
    private static final ExecutorService SENDER = Executors.newSingleThreadExecutor();
    private static volatile boolean restored;

    private ViewOnceSeenAfterKeep() {}

    private static boolean enabled() {
        return FeatureFlags.viewOnceSeenAfterKeep && FeatureFlags.isGhostViewOnce;
    }

    /** The module's copy of this message is view-once (from the inline preview answer). */
    public static void noteViewOnce(String account, String thread, String item) {
        POLICY.noteViewOnce(SeenAfterKeepPolicy.key(account, thread, item));
    }

    /** The bubble shows the kept copy with a real thumbnail. Main thread. */
    public static void onCopyShown(String account, String thread, String item, boolean fromMe) {
        restore();
        String key = SeenAfterKeepPolicy.key(account, thread, item);
        if (!POLICY.onCopyShown(key, fromMe, enabled())) return;
        persist();
        Object[] call = HELD.remove(key);
        if (call == null) {
            ModuleLog.line("(InstaEclipse | SeenAfterKeep): released " + item + ", waiting for Instagram's call");
            return;
        }
        SENDER.execute(() -> invoke(key, call));
    }

    /**
     * Before the visual seen reporter {@code H1k(telemetry, callback, mutation)}.
     * @return true when the call must be skipped (held for a later release).
     */
    static boolean holdReporter(Object processor, Method method, Object[] args) {
        restore();
        String[] ids = identify(processor, args);
        String key = ids == null ? null : SeenAfterKeepPolicy.key(ids[0], ids[1], ids[2]);
        if (POLICY.onReporter(key, enabled()) == SeenAfterKeepPolicy.Decision.SEND) {
            HELD.remove(key);
            POLICY.markSent(key, ids[1], System.currentTimeMillis());
            persist();
            ModuleLog.line("(InstaEclipse | SeenAfterKeep): sending seen for " + ids[2]);
            return false;
        }
        if (key != null && !POLICY.wasSent(key)) {
            if (HELD.size() > 256) HELD.clear();
            HELD.put(key, new Object[] {method, processor, args.clone()});
        }
        return true;
    }

    /** Network filter: one visual seen request per sent item may pass. */
    public static boolean releasesPath(String path) {
        return POLICY.consumeNetwork(path, System.currentTimeMillis());
    }

    private static void invoke(String key, Object[] call) {
        try {
            Method method = (Method) call[0];
            method.setAccessible(true);
            method.invoke(call[1], (Object[]) call[2]);
        } catch (Throwable failure) {
            ModuleLog.line("(InstaEclipse | SeenAfterKeep): ⚠️ send failed for " + key + ": " + failure);
        }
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

    private static SharedPreferences prefs() {
        Context app = AndroidAppHelper.currentApplication();
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void restore() {
        if (restored) return;
        SharedPreferences prefs = prefs();
        if (prefs == null) return;
        restored = true;
        POLICY.restore(split(prefs.getString("released", "")), split(prefs.getString("sent", "")));
    }

    private static void persist() {
        SharedPreferences prefs = prefs();
        if (prefs == null) return;
        prefs.edit().putString("released", String.join("\n", POLICY.releasedKeys()))
                .putString("sent", String.join("\n", POLICY.sentKeys())).apply();
    }

    private static java.util.Set<String> split(String value) {
        if (value == null || value.isEmpty()) return new HashSet<>();
        return new HashSet<>(Arrays.asList(value.split("\n")));
    }
}
