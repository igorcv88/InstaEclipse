package ps.reso.instaeclipse.mods.ui;

import android.content.Context;
import android.view.View;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Hides the Follow button in the story viewer header (stories of people you don't follow).
 *
 * <p>Every piece of the story overlay is a "view component". Their common base has a bind method
 * (the only one using {@code "StoryLegacyViewComponent."}) and a name getter; the follow button
 * component's name is {@code "StoryFollowButtonViewComponent"}.
 * <ul>
 *   <li>459: base X.0LYR, bind A08(Object); the name getter A0A() is overridden by the follow
 *       component X.04WX, whose instance A00(View, state) binds the FollowButton.</li>
 *   <li>460: base X.0LFJ, bind A0A(Object); the name getter A08() is one instanceof switch on the
 *       base itself; the follow component X.028G binds from its state in A0C(state).</li>
 * </ul>
 * The follow component keeps the button in two view-stub holders (fields of an interface with
 * {@code setVisibility(int)} and {@code getView()}). After each bind those holders are set GONE,
 * and the component's own instance methods (the state binders, which set the holders visible
 * again) are hooked to do the same afterwards.
 */
public final class StoryFollowButtonHook {

    private static final String TAG = "(InstaEclipse | StoryFollow) ";
    private static final String STATUS = "HideStoryFollowButton";
    private static final String COMPONENT = "StoryFollowButtonViewComponent";
    private static final String BIND_ANCHOR = "StoryLegacyViewComponent.";
    private static final String CACHE_KEY = "StoryFollowButton_v1";

    private static volatile Method nameGetter;
    private static final Map<Class<?>, Boolean> IS_FOLLOW = new ConcurrentHashMap<>();
    private static final Set<Class<?>> CLASS_HOOKED = ConcurrentHashMap.newKeySet();

    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        List<Method> found = DexKitCache.methods(CACHE_KEY, cl, () -> resolve(bridge, cl));
        if (found == null || found.size() != 2) {
            ModuleLog.line(TAG + "❌ story view component base not found");
            FeatureStatusTracker.setMissing(STATUS, "the story Follow button component was not found in this Instagram version");
            return;
        }
        Method bind = found.get(0);
        Method name = found.get(1);
        name.setAccessible(true);
        nameGetter = name;
        XposedBridge.hookMethod(bind, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!FeatureFlags.hideStoryFollowButton) return;
                Object comp = param.thisObject;
                if (comp == null || !isFollowComponent(comp)) return;
                hookComponentClass(comp.getClass());
                hide(comp, param.args);
            }
        });
        FeatureStatusTracker.setHooked("HideStoryFollowButton");
        ModuleLog.line(TAG + "✅ bind " + bind.getDeclaringClass().getName() + "." + bind.getName()
                + " name " + name.getDeclaringClass().getName() + "." + name.getName());
    }

    /** [base bind, base name getter], or empty when this Instagram has no such component. */
    private static List<Method> resolve(DexKitBridge bridge, ClassLoader cl) {
        List<Method> out = new ArrayList<>();
        try {
            Method bind = null;
            int nb = 0;
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .returnType("void").paramCount(1).usingStrings(BIND_ANCHOR)))) {
                if (!md.isMethod()) continue;
                Method m = md.getMethodInstance(cl);
                if (Modifier.isStatic(m.getModifiers()) || m.getParameterTypes()[0] != Object.class) continue;
                bind = m;
                nb++;
            }
            Method name = null;
            int nn = 0;
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .returnType("java.lang.String").paramCount(0).usingStrings(COMPONENT)))) {
                if (!md.isMethod()) continue;
                Method m = md.getMethodInstance(cl);
                if (Modifier.isStatic(m.getModifiers())) continue;
                name = m;
                nn++;
            }
            Method base = nb == 1 && nn == 1 ? baseNameGetter(bind.getDeclaringClass(), name) : null;
            if (base == null) {
                ModuleLog.line(TAG + "resolve: bind=" + nb + " name=" + nn
                        + (bind != null ? " bindIn=" + bind.getDeclaringClass().getName() : "")
                        + (name != null ? " nameIn=" + name.getDeclaringClass().getName() : ""));
                return out;
            }
            out.add(bind);
            out.add(base);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ resolve: " + t);
            return null;
        }
        return out;
    }

    /**
     * The base's virtual name getter: the found method itself when the base declares it (460's
     * switch), else the base declaration it overrides (459), so invoke dispatches per component.
     */
    static Method baseNameGetter(Class<?> base, Method name) {
        if (base == null || name == null || !base.isAssignableFrom(name.getDeclaringClass())) return null;
        if (name.getDeclaringClass() == base) return name;
        for (Class<?> c = name.getDeclaringClass().getSuperclass(); c != null && base.isAssignableFrom(c); c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name.getName());
                if (m.getReturnType() == String.class && !Modifier.isStatic(m.getModifiers())) {
                    if (c == base) return m;
                }
            } catch (NoSuchMethodException ignored) {
                // keep walking up to the base
            }
        }
        return null;
    }

    private static boolean isFollowComponent(Object comp) {
        Class<?> c = comp.getClass();
        Boolean cached = IS_FOLLOW.get(c);
        if (cached != null) return cached;
        boolean yes;
        try {
            yes = COMPONENT.equals(nameGetter.invoke(comp));
        } catch (Throwable t) {
            yes = false;
        }
        IS_FOLLOW.put(c, yes);
        if (yes) ModuleLog.line(TAG + "follow component " + c.getName());
        return yes;
    }

    /** The component's own instance methods re-show the holders from state; hide after them too. */
    private static void hookComponentClass(Class<?> comp) {
        if (!CLASS_HOOKED.add(comp)) return;
        int n = 0;
        for (Method m : comp.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || Modifier.isAbstract(m.getModifiers())) continue;
            if (m.getReturnType() != void.class || m.getParameterTypes().length == 0) continue;
            if (m.isSynthetic() || m.isBridge()) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        JitGuard.tick(param.method);
                        if (!FeatureFlags.hideStoryFollowButton || param.thisObject == null) return;
                        hide(param.thisObject, param.args);
                    }
                });
                n++;
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ hook " + m.getName() + ": " + t);
            }
        }
        ModuleLog.line(TAG + "component binders hooked=" + n);
    }

    private static void hide(Object comp, Object[] args) {
        hideHolders(comp);
        // A bound FollowButton passed in directly (459's A00(View, state)).
        if (args != null) {
            for (Object a : args) {
                if (a instanceof View v && isFollowButton(v)) v.setVisibility(View.GONE);
            }
        }
    }

    private static final Map<Class<?>, Field[]> HOLDER_FIELDS = new ConcurrentHashMap<>();

    private static void hideHolders(Object comp) {
        Field[] fields = HOLDER_FIELDS.computeIfAbsent(comp.getClass(), StoryFollowButtonHook::findHolderFields);
        for (Field f : fields) {
            try {
                Object holder = f.get(comp);
                if (holder == null) continue;
                Method setVis = method(holder.getClass(), "setVisibility", int.class);
                if (setVis != null) setVis.invoke(holder, View.GONE);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Interface-typed fields whose type has setVisibility(int) and getView() (view-stub holders). */
    private static Field[] findHolderFields(Class<?> comp) {
        List<Field> out = new ArrayList<>();
        Method base = nameGetter;
        Class<?> stop = base != null ? base.getDeclaringClass() : Object.class;
        for (Class<?> c = comp; c != null && c != stop && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !f.getType().isInterface()) continue;
                if (method(f.getType(), "setVisibility", int.class) == null || method(f.getType(), "getView") == null) continue;
                try {
                    f.setAccessible(true);
                    out.add(f);
                } catch (Throwable ignored) {
                }
            }
        }
        ModuleLog.line(TAG + "holders in " + comp.getName() + "=" + out.size());
        return out.toArray(new Field[0]);
    }

    private static boolean isFollowButton(View v) {
        for (Class<?> c = v.getClass(); c != null && c != View.class; c = c.getSuperclass()) {
            if (c.getName().startsWith("com.instagram.user.follow.FollowButton")) return true;
        }
        return false;
    }

    private static Method method(Class<?> c, String name, Class<?>... params) {
        try {
            Method m = c.getMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (Throwable t) {
            return null;
        }
    }
}
