package ps.reso.instaeclipse.mods.ghost;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassDataList;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Method;
import java.util.List;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.Xposed.Module;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;

public class GhostViewOnceHook {

    // v2 could cache the shared DM seen executor alongside the visual reporters.
    private static final String CACHE_KEY = "GhostViewOnce_v3";

    public void handleViewOnceBlock(DexKitBridge bridge) {
        if (DexKitCache.isCacheValid()) {
            List<Method> cached = DexKitCache.loadMethods(CACHE_KEY, Module.hostClassLoader);
            if (cached != null && !cached.isEmpty()) {
                for (Method m : cached) {
                    XposedBridge.hookMethod(m, buildViewOnceHook());
                    if (m.getParameterCount() == 3 && hooked3(m)) ViewOnceSeenAfterKeep.rememberReporter(m);
                }
                ModuleLog.line("(InstaEclipse | ViewOnce): ✅ Hooked (cached) " + cached.size());
                FeatureStatusTracker.setHooked("GhostViewOnce");
                return;
            }
        }

        List<Method> hooked = new java.util.ArrayList<>();
        // Primary anchor (IG 447+): view-once "item seen" reporter, inlined into the handler with
        // both the stable REST path and "raven_media". The voice sibling shares the path but uses
        // "voice_media", so ANDing "raven_media" picks the visual reporter only — never voice.
        // Covers disappearing media, then media shown as permanent (Unlock View-Once/Twice), then older builds.
        collect(bridge, FindMethod.create().matcher(MethodMatcher.create()
                .usingStrings("direct_v2/visual_threads/%s/item_seen/", "raven_media")), hooked);
        collect(bridge, FindMethod.create().matcher(MethodMatcher.create()
                .usingStrings("direct_v2/visual_threads/%s/visual_items/%s/seen/")), hooked);
        // Legacy fallback (IG 436 and older): reporter inlined the marker "visual_item_seen"
        // instead of the REST path. Same (3-param, void) shape.
        if (hooked.isEmpty()) {
            collect(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .usingStrings("visual_item_seen")), hooked);
        }

        // Do not hook the shared IGDirectItemSeenMutation/xig_direct_item_seen executor:
        // normal DM read receipts use it too. Blocking that shared executor makes
        // unrelated conversations unread again after a process restart.
        // Visual-only reporter anchors above are the safe interception points.

        if (hooked.isEmpty()) {
            ModuleLog.line("(InstaEclipse | ViewOnce): ❌ No view-once seen-reporter method found");
            FeatureStatusTracker.setMissing("GhostViewOnce");
            return;
        }
        DexKitCache.saveMethods(CACHE_KEY, hooked);
        FeatureStatusTracker.setHooked("GhostViewOnce");
    }

    /**
     * Hooks reporter methods found using view-once-specific anchors only.
     * Never match the shared normal-DM seen mutation by its generic request name.
     */
    private void collect(DexKitBridge bridge, FindMethod query, List<Method> hooked) {
        try {
            for (MethodData method : DexKitQueryCache.findMethod(bridge, query)) {
                if (method.getParamTypes().size() != 3) continue;
                if (!String.valueOf(method.getReturnType()).contains("void")) continue;
                try {
                    Method m = method.getMethodInstance(Module.hostClassLoader);
                    if (hooked.contains(m)) continue;
                    XposedBridge.hookMethod(m, buildViewOnceHook());
                    if (hooked.isEmpty()) ViewOnceSeenAfterKeep.rememberReporter(m); // raven_media anchor comes first
                    hooked.add(m);
                    ModuleLog.line("(InstaEclipse | ViewOnce): ✅ Hooked "
                            + method.getClassName() + "." + method.getName());
                } catch (Throwable ignored) {}
            }
        } catch (Throwable e) {
            ModuleLog.line("(InstaEclipse | ViewOnce): ❌ " + e.getMessage());
        }
    }

    /** The visual item_seen processor: (telemetry, callback, mutation), declared on a class with a session field. */
    private static boolean hooked3(Method m) {
        for (java.lang.reflect.Field f : m.getDeclaringClass().getDeclaredFields())
            if (f.getType().getName().equals("com.instagram.common.session.UserSession")) return true;
        return false;
    }

    private static XC_MethodHook buildViewOnceHook() {
        return new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                // Hooked method is the visual/view-once seen-reporter only (via "raven_media" on 447,
                // hardcoded "visual_item_seen" on 436). Skipping it suppresses just the view-once
                // "seen/opened" report; voice/other sends are different methods, untouched.
                if (param.args.length > 3) {
                    if (!FeatureFlags.isGhostSeen && !FeatureFlags.isGhostViewOnce) return;
                    for (Object a : param.args) {
                        if (a instanceof String s && ps.reso.instaeclipse.utils.ghost.ReadReceiptWhitelist.isAllowed(s)) return;
                    }
                    param.setResult(null);
                    return;
                }
                // The processor of a persisted mutation: skipping it must still complete Instagram's
                // callback, or the conversation's mutation queue ("secondary-<thread>", shared with
                // the normal thread seen and reactions) stays blocked behind it. onReporter does that.
                if (FeatureFlags.isGhostViewOnce && !GhostVisualReadBypass.isAnyActive() && param.method instanceof Method m
                        && ViewOnceSeenAfterKeep.onReporter(param.thisObject, m, param.args)) {
                    param.setResult(null);
                }
            }
        };
    }
}
