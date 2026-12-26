package ps.reso.instaeclipse.mods.direct;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Reads Instagram's activity status of one person (online now, last seen when). Nothing is asked
 * from the server: these are the objects its inbox already shows.
 */
final class Presence {
    private static final String CACHE = "Presence_active_now_v1";
    /** Far enough in the future that only "online right now" still counts as active. */
    static final long FAR = Long.MAX_VALUE / 4;
    /** Instagram says "Active now" for this long after someone left. */
    static final long GRACE_MS = 390_000;
    private static final long YEAR_2015 = 1_420_070_400_000L, DAY_MS = 86_400_000L;

    /** boolean (state, now): Instagram's own "is this person active"; static up to 459, on the formatter since 460. */
    private static Method activeNow;
    /** The formatter Instagram made, for {@link #activeNow} when it isn't static. */
    private static volatile java.lang.ref.WeakReference<Object> owner = new java.lang.ref.WeakReference<>(null);
    private static volatile Field time;

    private Presence() {}

    static synchronized Method resolve(DexKitBridge bridge, ClassLoader cl) {
        if (activeNow != null) return activeNow;
        try {
            Method found = DexKitCache.isCacheValid() ? DexKitCache.loadMethod(CACHE, cl) : null;
            if (found == null) for (MethodData label : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                    MethodMatcher.create().usingStrings("lastActivityAtMs")))) {
                String state = label.getDeclaredClassName();
                for (MethodData data : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                        MethodMatcher.create().paramTypes(state, "long").returnType("boolean")))) {
                    Method m = data.getMethodInstance(cl);
                    if (labels(m.getDeclaringClass()) != null) found = m;
                }
                if (found != null) { DexKitCache.saveMethod(CACHE, found); break; }
            }
            if (found != null) {
                found.setAccessible(true);
                if (!Modifier.isStatic(found.getModifiers())) XposedBridge.hookAllConstructors(found.getDeclaringClass(), new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) { owner = new java.lang.ref.WeakReference<>(p.thisObject); }
                });
            }
            activeNow = found;
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Presence): " + t);
        }
        return activeNow;
    }

    /**
     * The label of one person ("Active 5m ago"): String (Resources, List of states) up to 459,
     * static String (Resources, formatter, last active ms) since 460.
     */
    static Method labels(Class<?> formatter) {
        for (Method m : formatter.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getReturnType() != String.class || p.length < 2 || p[0] != android.content.res.Resources.class) continue;
            if (p.length == 2 && p[1] == java.util.List.class) return m;
            if (p.length == 3 && p[1] == formatter && p[2] == long.class && Modifier.isStatic(m.getModifiers())) return m;
        }
        return null;
    }

    private static boolean active(Object state, long at) throws Exception {
        Object self = Modifier.isStatic(activeNow.getModifiers()) ? null : owner.get();
        if (self == null && !Modifier.isStatic(activeNow.getModifiers())) throw new IllegalStateException("no formatter yet");
        return Boolean.TRUE.equals(activeNow.invoke(self, state, at));
    }

    static boolean isState(Object o) {
        return o != null && activeNow != null && activeNow.getParameterTypes()[0].isInstance(o);
    }

    /** Online at this moment, without Instagram's extra minutes. */
    static boolean online(Object state) throws Exception {
        return active(state, FAR);
    }

    /** When the person was last active, in epoch milliseconds; 0 when it isn't known. */
    static long lastActive(Object state) throws Exception {
        Field known = time;
        if (known != null) return plausible(known.getLong(state));
        if (online(state)) return 0; // told apart by a person who is away
        for (Field f : state.getClass().getDeclaredFields()) {
            if (f.getType() != long.class || Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            long value = plausible(f.getLong(state));
            if (value == 0) continue;
            if (active(state, value) && !active(state, value + DAY_MS)) {
                time = f;
                return value;
            }
        }
        return 0;
    }

    private static long plausible(long value) {
        return value > YEAR_2015 && value < System.currentTimeMillis() + DAY_MS ? value : 0;
    }

    /** The person's id: the only text of the state that is a plain number. */
    static String userId(Object state) throws Exception {
        for (Field f : state.getClass().getDeclaredFields()) {
            if (f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            if (f.get(state) instanceof String s && s.matches("\\d{3,25}")) return s;
        }
        return null;
    }
}
