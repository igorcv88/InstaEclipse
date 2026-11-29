package ps.reso.instaeclipse.mods.ghost;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Instagram's Direct mutation callback ({@code X.0ZbD} on 454: {@code 02qt CDj()},
 * {@code 02qt DVE()}, {@code void Fso(0JG5 error, String)}). The dispatcher ({@code X.0955}) marks a
 * mutation "executing" before calling its processor and leaves it there until {@code Fso} is
 * called; the queue key of the visual seen ({@code "secondary-" + thread}) is shared with the normal
 * thread seen and with reactions, so a processor that returns without calling back blocks every later
 * mutation of that conversation. {@code Fso(null, …)} means success (the request's response arrived).
 */
public final class MutationCallbacks {
    public interface Outcome { void done(boolean success); }

    private MutationCallbacks() {}

    /** The {@code void (Object error, String)} completion method of a callback interface, or null. */
    public static Method completion(Class<?> iface) {
        if (iface == null || !iface.isInterface()) return null;
        Method found = null;
        for (Method m : iface.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 2 && p[1] == String.class && !p[0].isPrimitive() && p[0] != String.class) {
                if (found != null) return null; // ambiguous: refuse to guess
                found = m;
            }
        }
        return found;
    }

    /** The callback interface implemented by {@code callback}, or null. */
    public static Class<?> interfaceOf(Object callback, Class<?> declared) {
        if (declared != null && completion(declared) != null) return declared;
        if (callback == null) return null;
        for (Class<?> c = callback.getClass(); c != null; c = c.getSuperclass()) {
            for (Class<?> i : c.getInterfaces()) if (completion(i) != null) return i;
        }
        return null;
    }

    /** Reports success to Instagram's queue without sending anything. False when not possible. */
    public static boolean acknowledge(Object callback, Class<?> declared) {
        Class<?> iface = interfaceOf(callback, declared);
        Method done = completion(iface);
        if (done == null || callback == null) return false;
        try {
            done.setAccessible(true);
            done.invoke(callback, null, null);
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }

    /**
     * A callback that forwards everything to {@code original} (when not null) and reports the
     * completion once. Without an original, other methods return {@code fallback} when its type
     * fits (the telemetry object of the held call), else null.
     */
    public static Object observing(Class<?> iface, Object original, Object fallback, Outcome outcome) {
        Method done = completion(iface);
        if (done == null) return null;
        AtomicBoolean reported = new AtomicBoolean();
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    case "toString": return "IE-observed-callback";
                    default: return null;
                }
            }
            Object result = null;
            Throwable failure = null;
            if (original != null) {
                try {
                    method.setAccessible(true);
                    result = method.invoke(original, args);
                } catch (InvocationTargetException thrown) {
                    failure = thrown.getCause();
                }
            } else if (method.getReturnType() != void.class && fallback != null
                    && method.getReturnType().isInstance(fallback)) {
                result = fallback;
            }
            if (method.equals(done) && reported.compareAndSet(false, true)) {
                outcome.done(args != null && args[0] == null);
            }
            if (failure != null) throw failure;
            return result;
        };
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, handler);
    }
}
