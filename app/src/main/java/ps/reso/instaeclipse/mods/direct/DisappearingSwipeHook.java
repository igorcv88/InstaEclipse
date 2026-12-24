package ps.reso.instaeclipse.mods.direct;

import android.content.Context;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.UsingFieldData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * A swipe up at the bottom of a chat can no longer turn vanish (disappearing) mode ON. A chat that
 * is already in vanish mode keeps the swipe, so it can still be turned off that way.
 *
 * <p>The chat's swipe controller is the class that uses the string {@code "disappearing_messages"}
 * and has a {@code ()V} setup that calls {@code RefreshableNestedScrollingParent.setRefreshingDistance}
 * (X.04Tt.A01 on 459.0.0.39.68, X.04WY.A01 on 460.0.0.30.74). The setup asks two static checks of
 * one class: "is vanish mode on" {@code (UserSession, thread)Z} (03AX.A05 / 04Am.A05) and "may this
 * chat use the gesture" {@code (UserSession, thread, boolean)Z} (03AX.A07 / 04Am.A07). On 459 the
 * second is called by the setup itself, on 460 through a {@code ()Z} helper of the controller
 * (04WY.A04). When it says no, Instagram tears the gesture down. Inside the setup we answer no while
 * vanish mode is off.
 *
 * <p>The toggle the swipe runs ({@code ()V}, the method using {@code "disappearing_messages"}, A02)
 * is also skipped while vanish mode is off, for a chat opened in vanish mode and then swiped out of
 * it (the gesture is still attached then). Vanish state there is the boolean of the pull renderer
 * that both setup and toggle write (04Tr.A04 / 04WM.A0G).
 */
public final class DisappearingSwipeHook {

    private static final String TAG = "(InstaEclipse | DisappearingSwipe): ";
    private static final String STATUS = "DisappearingSwipe";
    private static final String CACHE = "DisappearingSwipe_v1";
    private static final String CACHE_TOGGLE = "DisappearingSwipe_toggle_v1";
    private static final String CACHE_STATE = "DisappearingSwipe_state_v1";
    private static final String SESSION = "com.instagram.common.session.UserSession";
    private static final String REFRESH_PARENT = "com.instagram.ui.widget.refresh.RefreshableNestedScrollingParent";

    private static final ThreadLocal<int[]> IN_SETUP = ThreadLocal.withInitial(() -> new int[1]);

    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        try {
            Method setup = null, gate = null, active = null, toggle = null;
            Field state = null;
            List<Method> cached = DexKitCache.isCacheValid() ? DexKitCache.loadMethods(CACHE, cl) : null;
            if (cached != null && cached.size() == 3) {
                setup = cached.get(0);
                gate = cached.get(1);
                active = cached.get(2);
                toggle = DexKitCache.loadMethod(CACHE_TOGGLE, cl);
                String s = DexKitCache.loadString(CACHE_STATE);
                if (s != null && !s.isEmpty()) state = DexKitCache.decodeField(s, cl);
            } else if (cached != null && cached.isEmpty()) {
                FeatureStatusTracker.setMissing(STATUS, "swipe controller not in this Instagram");
                return;
            } else {
                Found f = find(bridge, cl);
                if (f == null) {
                    DexKitCache.saveMethods(CACHE, new ArrayList<>());
                    FeatureStatusTracker.setMissing(STATUS, "swipe controller not in this Instagram");
                    return;
                }
                setup = f.setup;
                gate = f.gate;
                active = f.active;
                toggle = f.toggle;
                state = f.state;
                DexKitCache.saveMethods(CACHE, Arrays.asList(setup, gate, active));
                if (toggle != null) DexKitCache.saveMethod(CACHE_TOGGLE, toggle);
                DexKitCache.saveString(CACHE_STATE, state != null ? DexKitCache.encodeField(state) : "");
            }
            hook(setup, gate, active, toggle, state);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
            FeatureStatusTracker.setMissing(STATUS, String.valueOf(t));
        }
    }

    private static final class Found {
        Method setup, gate, active, toggle;
        Field state;
    }

    private static Found find(DexKitBridge bridge, ClassLoader cl) throws Exception {
        List<MethodData> setups = DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                .declaredClass(ClassMatcher.create().usingStrings("disappearing_messages"))
                .returnType("void").paramCount(0)
                .addInvoke(MethodMatcher.create().declaredClass(REFRESH_PARENT).name("setRefreshingDistance"))));
        if (setups.size() != 1) {
            ModuleLog.line(TAG + "❌ expected 1 swipe setup, found " + setups.size());
            return null;
        }
        MethodData setupData = setups.get(0);
        String owner = setupData.getDeclaredClassName();

        // The two vanish checks: called by the setup or by a ()Z helper of the controller it calls.
        List<MethodData> scanned = new ArrayList<>();
        scanned.add(setupData);
        for (MethodData inv : setupData.getInvokes()) {
            if (inv.isMethod() && owner.equals(inv.getDeclaredClassName())
                    && "boolean".equals(inv.getReturnTypeName()) && inv.getParamTypeNames().isEmpty()) scanned.add(inv);
        }
        Set<Method> actives = new LinkedHashSet<>(), gates = new LinkedHashSet<>();
        for (MethodData md : scanned) {
            for (MethodData inv : md.getInvokes()) {
                if (!inv.isMethod() || !"boolean".equals(inv.getReturnTypeName())) continue;
                List<String> p = inv.getParamTypeNames();
                if (p.isEmpty() || !SESSION.equals(p.get(0))) continue;
                Method m;
                try { m = inv.getMethodInstance(cl); } catch (Throwable t) { continue; }
                if (!Modifier.isStatic(m.getModifiers())) continue;
                if (p.size() == 2) actives.add(m);
                else if (p.size() == 3 && "boolean".equals(p.get(2))) gates.add(m);
            }
        }
        Method active = null, gate = null;
        int pairs = 0;
        for (Method a : actives) for (Method g : gates) {
            if (a.getDeclaringClass() == g.getDeclaringClass() && a.getParameterTypes()[1] == g.getParameterTypes()[1]) {
                active = a;
                gate = g;
                pairs++;
            }
        }
        if (pairs != 1) {
            ModuleLog.line(TAG + "❌ vanish checks not found (active=" + actives.size() + ", gate=" + gates.size()
                    + ", pairs=" + pairs + ")");
            return null;
        }
        Found f = new Found();
        f.setup = setupData.getMethodInstance(cl);
        f.gate = gate;
        f.active = active;

        // Optional: the toggle and the renderer's "vanish on" boolean.
        try {
            List<MethodData> toggles = DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .declaredClass(owner).returnType("void").paramCount(0).usingStrings("disappearing_messages")));
            if (toggles.size() == 1) {
                MethodData t = toggles.get(0);
                f.toggle = t.getMethodInstance(cl);
                Set<String> setupWrites = new LinkedHashSet<>();
                for (UsingFieldData uf : setupData.getUsingFields()) {
                    if (uf.getUsingType().isWrite() && "boolean".equals(uf.getField().getTypeName())
                            && !uf.getField().getDeclaredClassName().equals(REFRESH_PARENT))
                        setupWrites.add(uf.getField().getDeclaredClassName() + "#" + uf.getField().getName());
                }
                Field state = null;
                int states = 0;
                Set<String> seen = new LinkedHashSet<>();
                for (UsingFieldData uf : t.getUsingFields()) {
                    if (!uf.getUsingType().isWrite() || !"boolean".equals(uf.getField().getTypeName())) continue;
                    String key = uf.getField().getDeclaredClassName() + "#" + uf.getField().getName();
                    if (!setupWrites.contains(key) || !seen.add(key)) continue;
                    state = uf.getField().getFieldInstance(cl);
                    states++;
                }
                if (states == 1 && holder(f.setup.getDeclaringClass(), state.getDeclaringClass()) != null) {
                    f.state = state;
                } else {
                    ModuleLog.line(TAG + "⚠️ vanish state field not found (" + states + "), swipe out of vanish stays");
                }
            } else {
                ModuleLog.line(TAG + "⚠️ toggle not found (" + toggles.size() + ")");
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ toggle: " + t);
        }
        return f;
    }

    /** The controller's field holding the renderer that owns the vanish boolean. */
    private static Field holder(Class<?> controller, Class<?> renderer) {
        for (Field fd : controller.getDeclaredFields()) {
            if (!Modifier.isStatic(fd.getModifiers()) && fd.getType() == renderer) {
                fd.setAccessible(true);
                return fd;
            }
        }
        return null;
    }

    private static void hook(Method setup, Method gate, Method active, Method toggle, Field state) {
        active.setAccessible(true);
        XposedBridge.hookMethod(setup, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                IN_SETUP.get()[0]++;
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                IN_SETUP.get()[0]--;
            }
        });
        XposedBridge.hookMethod(gate, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                JitGuard.tick(param.method);
                if (!FeatureFlags.disableDisappearingSwipe || IN_SETUP.get()[0] <= 0) return;
                if (!Boolean.TRUE.equals(param.getResult())) return;
                try {
                    if (Boolean.TRUE.equals(active.invoke(null, param.args[0], param.args[1]))) return;
                } catch (Throwable t) {
                    return; // unknown state: keep Instagram's answer
                }
                param.setResult(false);
            }
        });
        // The checks are small static methods; keep them from being inlined past the hook.
        XposedBridge.deoptimizeMethod(setup);
        for (Method m : setup.getDeclaringClass().getDeclaredMethods()) {
            if (m.getReturnType() == boolean.class && m.getParameterTypes().length == 0
                    && !Modifier.isStatic(m.getModifiers())) XposedBridge.deoptimizeMethod(m);
        }

        String extra = "";
        Field rendererField = state != null ? holder(setup.getDeclaringClass(), state.getDeclaringClass()) : null;
        if (toggle != null && rendererField != null) {
            state.setAccessible(true);
            XposedBridge.hookMethod(toggle, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    JitGuard.tick(param.method);
                    if (!FeatureFlags.disableDisappearingSwipe) return;
                    try {
                        Object renderer = rendererField.get(param.thisObject);
                        if (renderer != null && !state.getBoolean(renderer)) param.setResult(null);
                    } catch (Throwable ignored) {
                        // unknown state: let Instagram toggle
                    }
                }
            });
            extra = ", toggle " + toggle.getName() + " state " + state.getDeclaringClass().getName() + "." + state.getName();
        }
        ModuleLog.line(TAG + "✅ setup " + setup.getDeclaringClass().getName() + "." + setup.getName()
                + ", gate " + gate.getDeclaringClass().getName() + "." + gate.getName() + extra);
        FeatureStatusTracker.setHooked("DisappearingSwipe");
    }
}
