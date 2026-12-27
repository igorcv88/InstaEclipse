package ps.reso.instaeclipse.mods.ui;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Even spacing at the top of the Compose DM inbox: header, search bar, notes and "Messages".
 *
 * <p>Instagram leaves about 23dp between the header buttons and the search bar, 26dp between the
 * bar and the notes, and 30dp between the notes and the list. The page's own paddings are raised so
 * all three are {@value #GAP}dp: the whole page moves down through Instagram's layout, so touch,
 * scrolling and pull to refresh stay right. Nothing is translated or drawn elsewhere.</p>
 */
public final class InboxSpacingHook {
    private static final String TAG = "(InstaEclipse | InboxSpacing): ";
    private static final String LIST_NAME = "DirectInbox";
    private static final String LIST_TAG = "inbox_thread_list";
    private static final String TRAY_NAME = "DirectInboxNotesTray";

    static final int GAP = 32;
    static final int NATIVE_HEADER_TO_SEARCH = 23, NATIVE_SEARCH_TO_NOTES = 26, NATIVE_NOTES_TO_LIST = 30;
    /** Extra space above the page, above the notes and below them, in dp. */
    static final float PAGE_TOP = GAP - NATIVE_HEADER_TO_SEARCH;
    static final float TRAY_TOP = GAP - NATIVE_SEARCH_TO_NOTES;
    static final float TRAY_BOTTOM = GAP - NATIVE_NOTES_TO_LIST;

    private static boolean installed;

    public void install(DexKitBridge bridge) {
        if (installed) return;
        installed = true;
        try {
            ClassLoader cl = ps.reso.instaeclipse.Xposed.Module.hostClassLoader;
            Class<?> impl = Class.forName("androidx.compose.foundation.layout.PaddingValuesImpl", false, cl);
            Class<?> state = Class.forName("androidx.compose.foundation.lazy.LazyListState", false, cl);
            boolean list = hookList(bridge, cl, impl, state);
            boolean tray = hookTray(bridge, cl, impl);
            ModuleLog.line(TAG + (list ? "✅" : "❌") + " list, " + (tray ? "✅" : "❌") + " notes tray");
        } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
            ModuleLog.line(TAG + "Compose inbox not available: " + unavailable);
        }
    }

    /** The inbox list passes its content padding to one shared LazyColumn function, with its name. */
    private static boolean hookList(DexKitBridge bridge, ClassLoader cl, Class<?> impl, Class<?> state) {
        Method column = null;
        for (MethodData page : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                MethodMatcher.create().usingEqStrings(java.util.List.of(LIST_NAME, LIST_TAG))))) {
            for (MethodData call : page.getInvokes()) {
                if (!call.isMethod() || !call.getParamTypeNames().contains(state.getName())
                        || !call.getParamTypeNames().contains("java.lang.String")) continue;
                try {
                    column = widest(call.getMethodInstance(cl).getDeclaringClass(), impl, state);
                } catch (ReflectiveOperationException | LinkageError ignored) {}
                if (column != null) break;
            }
            if (column != null) break;
        }
        if (column == null) return false;
        int padding = paddingIndex(column.getParameterTypes(), impl);
        int name = indexOf(column.getParameterTypes(), String.class);
        Shifter shifter = new Shifter(impl, PAGE_TOP, 0f);
        XposedBridge.hookMethod(column, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (LIST_NAME.equals(param.args[name]) && GlassTopBarHook.homeOn())
                    param.args[padding] = shifter.shift(param.args[padding]);
            }
        });
        return true;
    }

    /** The tray's row is as tall as its bubbles plus its own padding, which its lambda captures. */
    private static boolean hookTray(DexKitBridge bridge, ClassLoader cl, Class<?> impl) {
        for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                MethodMatcher.create().usingEqStrings(java.util.List.of(TRAY_NAME)).name("invoke")))) {
            try {
                Class<?> lambda = md.getMethodInstance(cl).getDeclaringClass();
                if (HideNotesTrayHook.sharedLambda(lambda)) continue;
                for (Constructor<?> c : lambda.getDeclaredConstructors()) {
                    int padding = paddingIndex(c.getParameterTypes(), impl);
                    if (padding < 0) continue;
                    Shifter shifter = new Shifter(impl, TRAY_TOP, TRAY_BOTTOM);
                    XposedBridge.hookMethod(c, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            JitGuard.tick(param.method);
                            if (GlassTopBarHook.homeOn()) param.args[padding] = shifter.shift(param.args[padding]);
                        }
                    });
                    return true;
                }
            } catch (ReflectiveOperationException | LinkageError ignored) {}
        }
        return false;
    }

    /** The overload every other one ends in; the short ones may be inlined, where a hook never runs. */
    static Method widest(Class<?> owner, Class<?> impl, Class<?> state) {
        Method best = null;
        for (Method m : owner.getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (!Modifier.isStatic(m.getModifiers()) || paddingIndex(p, impl) < 0
                    || indexOf(p, state) < 0 || indexOf(p, String.class) < 0) continue;
            if (best == null || p.length > best.getParameterCount()) best = m;
        }
        return best;
    }

    static int paddingIndex(Class<?>[] types, Class<?> impl) {
        for (Class<?> padding : impl.getInterfaces()) {
            int i = indexOf(types, padding);
            if (i >= 0) return i;
        }
        return -1;
    }

    private static int indexOf(Class<?>[] types, Class<?> wanted) {
        for (int i = 0; i < types.length; i++) if (types[i] == wanted) return i;
        return -1;
    }

    /**
     * Replaces a padding with a taller one. Compose calls a function again with the arguments of the
     * previous call, so a padding made here is passed through instead of growing a second time.
     */
    static final class Shifter {
        private final Constructor<?> make;
        private final Field[] sides = new Field[4];
        private final float top, bottom;
        private Object lastIn, lastOut;

        Shifter(Class<?> impl, float top, float bottom) {
            this.top = top;
            this.bottom = bottom;
            try {
                make = impl.getDeclaredConstructor(float.class, float.class, float.class, float.class);
                make.setAccessible(true);
                // Which field holds which side changes with the build: ask an object with known sides.
                Object probe = make.newInstance(1f, 2f, 3f, 4f);
                for (Field f : impl.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType() != float.class) continue;
                    f.setAccessible(true);
                    int side = (int) f.getFloat(probe) - 1;
                    if (side >= 0 && side < 4) sides[side] = f;
                }
            } catch (ReflectiveOperationException changed) {
                throw new IllegalStateException("padding shape changed", changed);
            }
            for (Field f : sides) if (f == null) throw new IllegalStateException("padding shape changed");
        }

        synchronized Object shift(Object padding) {
            if (padding == null || padding == lastOut || padding.getClass() != make.getDeclaringClass()) return padding;
            if (padding == lastIn || padding.equals(lastIn)) return lastOut;
            try {
                Object out = make.newInstance(sides[0].getFloat(padding), sides[1].getFloat(padding) + top,
                        sides[2].getFloat(padding), sides[3].getFloat(padding) + bottom);
                lastIn = padding;
                lastOut = out;
                return out;
            } catch (ReflectiveOperationException failed) {
                return padding;
            }
        }
    }
}
