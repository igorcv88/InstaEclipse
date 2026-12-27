package ps.reso.instaeclipse.library.android;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.MethodData;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.concurrent.CopyOnWriteArrayList;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;

/**
 * How far Instagram has moved the rows of a Compose chat sideways, in pixels, read from the values
 * it moves them with. The row lookup reports places without this movement.
 *
 * <ul>
 *   <li>Swipe for timestamps: every row's {@code translationX} is one float of
 *       {@code DirectThreadTimestampRevealState}, during the drag and the way back.</li>
 *   <li>Swipe to reply: the gesture reports the touched row's offset to a function.</li>
 * </ul>
 */
final class ComposeSwipeOffsets {
    private static final String GESTURES = "com.instagram.direct.messagethread.compose.gesture.";
    private static final String REVEAL_STATE = GESTURES + "DirectThreadTimestampRevealState";
    private static final String REPLY_GESTURE = GESTURES
            + "DirectThreadSwipeActionModifierKt$directThreadSwipeRecognizer$3$1$1";
    private static final String FUNCTION1 = "kotlin.jvm.functions.Function1";

    private static final CopyOnWriteArrayList<WeakReference<Object>> REVEALS = new CopyOnWriteArrayList<>();
    private static Field revealField;
    private static Method revealValue;
    private static volatile Runnable replyListener;
    private static volatile float reply;
    private static volatile boolean replyReported;
    private static boolean installed;

    private ComposeSwipeOffsets() {}

    static synchronized void install(DexKitBridge bridge, ClassLoader loader) {
        if (installed) return;
        installed = true;
        String reveal, swipe;
        try {
            installReveal(bridge, loader);
            reveal = "ok";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            reveal = failure.getClass().getSimpleName();
        }
        try {
            swipe = installReply(bridge, loader) ? "ok" : "not_found";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            swipe = failure.getClass().getSimpleName();
        }
        DirectTrace.summary("inline_lazy_swipe", "reveal=" + reveal + " reply=" + swipe);
    }

    private static void installReveal(DexKitBridge bridge, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> state = Class.forName(REVEAL_STATE, false, loader);
        Constructor<?> make = state.getDeclaredConstructor();
        resolveReveal(state);
        XposedBridge.hookMethod(make, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!param.hasThrowable()) track(param.thisObject);
            }
        });
        // Four instructions long: compiled into its caller, the hook above would never run.
        for (ClassData found : DexKitQueryCache.findClass(bridge, FindClass.create()
                .matcher(ClassMatcher.create().className(REVEAL_STATE)))) {
            for (MethodData method : found.getMethods()) {
                if (method.isConstructor()) deoptimizeCallers(method, loader);
            }
        }
    }

    /** The one observable float of the state, and the method that reads it. */
    static void resolveReveal(Class<?> state) throws NoSuchMethodException {
        for (Field field : state.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
            Method value = floatGetter(field.getType());
            if (value == null) continue;
            field.setAccessible(true);
            revealField = field;
            revealValue = value;
            return;
        }
        throw new NoSuchMethodException("reveal value");
    }

    private static Method floatGetter(Class<?> type) {
        for (Method method : type.getMethods()) {
            if (method.getReturnType() == float.class && method.getParameterCount() == 0
                    && !Modifier.isStatic(method.getModifiers())) {
                method.setAccessible(true);
                return method;
            }
        }
        return null;
    }

    static void track(Object state) {
        REVEALS.removeIf(known -> known.get() == null);
        REVEALS.add(new WeakReference<>(state));
    }

    private static boolean installReply(DexKitBridge bridge, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> function1 = Class.forName(FUNCTION1, false, loader);
        for (ClassData gesture : DexKitQueryCache.findClass(bridge, FindClass.create()
                .matcher(ClassMatcher.create().className(REPLY_GESTURE)))) {
            for (MethodData step : gesture.getMethods()) {
                if (!"invokeSuspend".equals(step.getName())) continue;
                for (MethodData call : step.getInvokes()) {
                    // The drag handler: made with (swipe, onThreshold, onOffset, flag), fed with onDrag(float).
                    if (!call.isConstructor() || call.getParamTypeNames().size() != 4
                            || !call.getParamTypeNames().contains(FUNCTION1)
                            || !call.getParamTypeNames().contains("kotlin.jvm.functions.Function0")) continue;
                    Constructor<?> make = call.getConstructorInstance(loader);
                    if (!takesDrag(make.getDeclaringClass())) continue;
                    int at = java.util.Arrays.asList(make.getParameterTypes()).indexOf(function1);
                    XposedBridge.hookMethod(make, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            JitGuard.tick(param.method);
                            if (param.args[at] != null) param.args[at] = listening(function1, param.args[at]);
                        }
                    });
                    XposedBridge.deoptimizeMethod(step.getMethodInstance(loader));
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean takesDrag(Class<?> handler) {
        for (Method method : handler.getDeclaredMethods()) {
            if (!Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class
                    && method.getParameterCount() == 1 && method.getParameterTypes()[0] == float.class) return true;
        }
        return false;
    }

    /** Hands every offset on unchanged and keeps the last one. */
    static Object listening(Class<?> function1, Object target) {
        return Proxy.newProxyInstance(function1.getClassLoader(), new Class<?>[]{function1}, (proxy, method, args) -> {
            if ("invoke".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof Float px) {
                replyReported = true;
                reply = px;
                Runnable listener = replyListener;
                if (listener != null) listener.run();
            } else if ("equals".equals(method.getName()) && args != null && args.length == 1) {
                return proxy == args[0];
            }
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException thrown) {
                throw thrown.getCause();
            }
        });
    }

    private static void deoptimizeCallers(MethodData method, ClassLoader loader) {
        for (MethodData caller : method.getCallers()) {
            try {
                if (caller.isMethod()) XposedBridge.deoptimizeMethod(caller.getMethodInstance(loader));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        }
    }

    /** True when {@link #reveal} is Instagram's own value and nothing has to be guessed. */
    static boolean knowsReveal() {
        for (WeakReference<Object> known : REVEALS) if (known.get() != null) return true;
        return false;
    }

    /** Offset of every row while the timestamps are pulled in; 0 at rest. Main thread. */
    static float reveal() {
        for (WeakReference<Object> known : REVEALS) {
            float px = revealOf(known.get());
            if (px != 0f) return px;
        }
        return 0f;
    }

    /** Another chat opened: a chat closed in the middle of a swipe keeps its offset for good. */
    static void forgetMoved() {
        REVEALS.removeIf(known -> revealOf(known.get()) != 0f);
        reply = 0f;
    }

    private static float revealOf(Object state) {
        if (state == null) return 0f;
        try {
            Object value = revealField.get(state);
            return value != null && revealValue.invoke(value) instanceof Float px ? px : 0f;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return 0f;
        }
    }

    /** True once Instagram has reported a reply offset, so {@link #reply} can be used from then on. */
    static boolean knowsReply() { return replyReported; }

    static float reply() { return reply; }

    static void onReply(Runnable listener) { replyListener = listener; }
}
