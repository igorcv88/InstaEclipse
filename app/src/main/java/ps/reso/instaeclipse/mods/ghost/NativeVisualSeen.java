package ps.reso.instaeclipse.mods.ghost;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ps.reso.instaeclipse.utils.core.IgNames;

/**
 * Instagram 454: the visual "seen" for a kept view-once/twice copy.
 *
 * <p>Instagram sends that receipt only from its own viewer: the processor {@code X.05hc.H1k} of
 * the persisted mutation {@code send_visual_item_seen_marker} ({@code X.0Ccr}, marker
 * {@code X.0AG9(thread, item, clientContext, state)}) posts
 * {@code direct_v2/visual_threads/<thread>/item_seen/} with {@code target_item_type=raven_media}.
 * A copy shown in place of the bubble never opens that viewer, so the call never came and the
 * sender never saw "Seen". This builds the same mutation with Instagram's own classes and hands it to
 * the same processor; the request, its path and its fields stay Instagram's.</p>
 */
final class NativeVisualSeen {
    private static volatile Method processor;
    private static final Map<String, WeakReference<Object>> SESSIONS = new ConcurrentHashMap<>();

    private NativeVisualSeen() {}

    /** The hooked raven_media reporter; set once when Ghost View Once installs. */
    static void reporter(Method method) {
        if (method != null && processor == null) processor = method;
    }

    /** Remembers the live UserSession of an account (rows bound in the conversation). */
    static void session(String account, Object session) {
        if (account != null && session != null) SESSIONS.put(account, new WeakReference<>(session));
    }

    /** {method, processor, telemetry, callbackInterface, mutation}, or null when not buildable. */
    static Object[] build(String account, String thread, String item) {
        Method method = processor;
        WeakReference<Object> ref = account == null ? null : SESSIONS.get(account);
        Object session = ref == null ? null : ref.get();
        if (method == null || session == null || thread == null || item == null) {
            lastFailure = method == null ? "no_reporter" : session == null ? "no_session" : "no_ids";
            return null;
        }
        try {
            ClassLoader loader = method.getDeclaringClass().getClassLoader();
            Class<?>[] params = method.getParameterTypes();
            if (params.length != 3) { lastFailure = "params"; return null; }
            Object owner = processorFor(method.getDeclaringClass(), session);
            if (owner == null) { lastFailure = "no_processor"; return null; }
            Object telemetry = params[0].getDeclaredConstructor().newInstance();
            Class<?> mutationType = Class.forName(IgNames.c("X.0Ccr"), false, loader);
            Class<?> markerType = Class.forName(IgNames.c("X.0AG9"), false, loader);
            if (!params[2].isAssignableFrom(mutationType)) { lastFailure = "mutation_type"; return null; }
            // 454 bytecode: X.0AG9 has only ()V (it calls Object.<init>); Instagram fills the X.0A8H
            // fields afterwards: A04 thread, A02 item, A03 client context, A01 state, A00 micros.
            Constructor<?> markerCtor = markerType.getDeclaredConstructor();
            markerCtor.setAccessible(true);
            Object marker = markerCtor.newInstance();
            Class<?> base = markerType.getSuperclass();
            if (base == null || !set(base, marker, "A04", thread) || !set(base, marker, "A02", item)) { lastFailure = "marker_fields"; return null; }
            set(base, marker, "A01", "");
            for (Field f : base.getDeclaredFields()) {
                if (f.getName().equals("A00") && f.getType() == long.class) {
                    f.setAccessible(true);
                    f.setLong(marker, System.currentTimeMillis() * 1000L);
                }
            }
            Constructor<?> mutationCtor = mutationType.getDeclaredConstructor();
            mutationCtor.setAccessible(true);
            Object mutation = mutationCtor.newInstance();
            // Matched by type, not by name lookup (Android Lint crashes resolving "X.0Ccr" literals).
            Field slot = null;
            for (Field f : mutationType.getDeclaredFields())
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == markerType) slot = f;
            if (slot == null) { lastFailure = "mutation_slot"; return null; }
            slot.setAccessible(true);
            slot.set(mutation, marker);
            return new Object[] {method, owner, telemetry, params[1], mutation};
        } catch (ReflectiveOperationException | RuntimeException | LinkageError mismatch) {
            lastFailure = mismatch.getClass().getSimpleName();
            return null;
        }
    }

    private static boolean set(Class<?> owner, Object target, String name, String value) throws IllegalAccessException {
        for (Field f : owner.getDeclaredFields()) {
            if (!f.getName().equals(name) || f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            f.set(target, value);
            return true;
        }
        return false;
    }

    /** Why the last build failed, for the trace (no ids). */
    static volatile String lastFailure = "none";

        /** Instagram's own per-session factory ({@code A01.BMg(UserSession)}), else a bare instance. */
    private static Object processorFor(Class<?> type, Object session) throws ReflectiveOperationException {
        for (Field f : type.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            Object factory = f.get(null);
            if (factory == null) continue;
            for (Method m : factory.getClass().getDeclaredMethods()) {
                if (m.getParameterCount() != 1 || !m.getParameterTypes()[0].isInstance(session)) continue;
                m.setAccessible(true);
                Object made = m.invoke(factory, session);
                if (type.isInstance(made)) return made;
            }
        }
        Object made = type.getDeclaredConstructor().newInstance();
        for (Field f : type.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && f.getType().isInstance(session)) {
                f.setAccessible(true);
                f.set(made, session);
                return made;
            }
        }
        return null;
    }
}
