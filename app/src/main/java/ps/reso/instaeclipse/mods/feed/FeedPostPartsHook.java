package ps.reso.instaeclipse.mods.feed;

import android.annotation.SuppressLint;
import android.content.Context;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.ClassDataList;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Hides parts of a feed post that Instagram 452+ draws with Litho: the Like button (with the like
 * count next to it), the "Liked by ... and N others" line, the caption and the friend-activity
 * bubbles row. Works in Home and in every other post list that uses the same post layout
 * (profile posts, Explore post pages, saved).
 *
 * <p>Like button, likes line and caption are each one small Litho component; its render method
 * ({@code (ComponentContext) -> Component}, the same types as the action bar render) returns no
 * component while the option is on, the same way the Repost button is hidden. Anchors, all checked
 * to resolve to exactly one method on 459.0.0.39.68 and 460.0.0.30.74:
 * <ul>
 *   <li><b>Like</b>: the render method using the {@code id/row_feed_button_like} id whose class holds
 *   the MediaUfiUiState model (459 X.05Jl.A0p, 460 X.01Nc.A0s). Another component uses the same id
 *   (459 X.0dys, 460 X.0XTJ) but has no model field and is left alone.</li>
 *   <li><b>Likes line</b>: the render method of the class using the string
 *   {@code "row_feed_textview_likes"} (459 X.05Kb.A0p, the string sits in its static helper A02;
 *   460 X.01Rg.A0s).</li>
 *   <li><b>Caption</b>: the render method using {@code id/media_caption_component}
 *   (459 X.05Gf.A0p, 460 X.01Lg.A0s).</li>
 *   <li><b>Activity bubbles</b>: the feed row builder asks
 *   {@code "SocialContextBubblesRowUseCase#getUiState"} (459 X.04vF.A00, 460 X.019c.A00) for the
 *   bubbles row state. That call is optional in the builder and the post component null-checks the
 *   result before adding the bubbles row, so returning null drops the row. Posts already built keep
 *   their row until the feed reloads.</li>
 * </ul>
 */
public final class FeedPostPartsHook {

    private static final String TAG = "(InstaEclipse | FeedParts) ";

    static final String KEY_LIKE = "HideFeedLikeButton";
    static final String KEY_CAPTIONS = "HideFeedCaptions";
    static final String KEY_BUBBLES = "HideFeedActivityBubbles";

    private static final String UFI_STATE_MARKER = "MediaUfiUiState(mediaForActionHandler=";
    private static final String LIKES_LINE_STRING = "row_feed_textview_likes";
    private static final String BUBBLES_USE_CASE = "SocialContextBubblesRowUseCase#getUiState";

    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private interface Flag {
        boolean on();
    }

    /**
     * @param barRender the action bar render method found by {@link FeedUfiButtonsHook}, used for
     *                  its parameter and return types (Litho ComponentContext / Component); may be null.
     */
    public void install(DexKitBridge bridge, ClassLoader cl, Context context, Method barRender) {
        Class<?> ctxType = null, outType = null;
        if (barRender != null && barRender.getParameterTypes().length == 1) {
            ctxType = barRender.getParameterTypes()[0];
            outType = barRender.getReturnType();
        }
        installLike(bridge, cl, context, ctxType, outType);
        installCaptions(bridge, cl, context, ctxType, outType);
        installBubbles(bridge, cl);
    }

    // ---- like button + likes line -------------------------------------------

    private void installLike(DexKitBridge bridge, ClassLoader cl, Context context, Class<?> ctxType, Class<?> outType) {
        Flag flag = () -> FeatureFlags.hideFeedLikeButton;
        int hooked = 0;

        // Like button (heart + the count next to it).
        int likeId = resId(context, "row_feed_button_like", "id");
        if (likeId != 0) {
            List<Method> cands = renderMethodsUsingNumber(bridge, cl, likeId, ctxType, outType);
            List<Method> picked = new ArrayList<>();
            // 460 draws the heart with the model-less component (X.0XTJ), 459 with the model one:
            // every render using the like button id is the heart, so all of them are hooked (at most 3).
            if (cands.size() <= 3) picked.addAll(cands);
            for (Method m : picked) {
                if (hookNoComponent(m, flag, "like button")) hooked++;
            }
        } else {
            ModuleLog.line(TAG + "⚠️ row_feed_button_like id not found");
        }

        // "Liked by ... and N others" line under the bar.
        Method likesLine = renderOfClassUsingString(bridge, cl, LIKES_LINE_STRING, ctxType, outType);
        if (likesLine != null && hookNoComponent(likesLine, flag, "likes line")) hooked++;

        if (hooked > 0) {
            FeatureStatusTracker.setHooked("HideFeedLikeButton");
            ModuleLog.line(TAG + "✅ like: " + hooked + " component(s)");
        } else {
            FeatureStatusTracker.setMissing(KEY_LIKE, "the Like button component was not found in this Instagram version");
        }
    }

    private static Class<?> findUfiState(DexKitBridge bridge, ClassLoader cl) {
        try {
            for (ClassData cd : DexKitQueryCache.findClass(bridge, FindClass.create().matcher(ClassMatcher.create()
                    .usingStrings(UFI_STATE_MARKER)))) {
                return cd.getInstance(cl);
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ ufi state: " + t);
        }
        return null;
    }

    // ---- Compose action row (460 feed) ------------------------------------------

    private static final String ROW_KEY = "FeedParts_composeRow";
    private static final String ROW_CALLERS_KEY = "FeedParts_composeRowCallers";

    /**
     * Like, repost and save on the Compose feed. Run first by {@link FeedUfiButtonsHook} so it is in
     * place before the feed's first posts draw; the lookup is cached (slow only on a new Instagram version).
     */
    public static boolean installComposeRow(DexKitBridge bridge, ClassLoader cl) {
        // Compose feed (460): the heart is a static composable (Composer, ?, MediaUfiUiState, ?, ?, int, int,
        // boolean) -> void, X.05Ey.A01 on 460; the only static void method with that shape. Not calling it
        // leaves the heart and its count out of the bar.
        Method row = DexKitCache.loadMethod(ROW_KEY, cl);
        List<Method> callers = row != null ? DexKitCache.loadMethods(ROW_CALLERS_KEY, cl) : null;
        Class<?> ufiState = row != null ? null : findUfiState(bridge, cl);
        if (row == null && ufiState != null) {
            try {
                List<MethodData> found = DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                        .modifiers(Modifier.STATIC).returnType("void")
                        .paramTypes(null, null, ufiState.getName(), null, null, "int", "int", "boolean")));
                if (found.size() == 1) {
                    // It builds one button model per action and hands them to the row composable
                    // (Composer, ?, like, comment, share, repost, save, int, int, boolean) -> void (X.05Fe.A03 on 460),
                    // whose four other buttons are optional (null = not drawn). The like is passed as null.
                    MethodData rowData = null;
                    for (MethodData inv : found.get(0).getInvokes()) {
                        if (!"void".equals(inv.getReturnTypeName()) || inv.getParamCount() != 10) continue;
                        List<String> pt = inv.getParamTypeNames();
                        if (!"int".equals(pt.get(7)) || !"int".equals(pt.get(8)) || !"boolean".equals(pt.get(9))) continue;
                        String b = pt.get(2);
                        if (b.equals(pt.get(3)) && b.equals(pt.get(4)) && b.equals(pt.get(5)) && b.equals(pt.get(6))) {
                            row = inv.getMethodInstance(cl);
                            rowData = inv;
                            break;
                        }
                    }
                    if (row != null) {
                        // Instagram's ahead-of-time code can have the row inlined into the bar and its
                        // restart lambdas: those run unoptimised so every call goes through the hook.
                        callers = new ArrayList<>();
                        callers.add(found.get(0).getMethodInstance(cl));
                        try {
                            for (MethodData caller : rowData.getCallers()) {
                                try { callers.add(caller.getMethodInstance(cl)); } catch (Throwable ignored) { }
                            }
                        } catch (Throwable t) {
                            ModuleLog.error(TAG + "compose row callers: " + t);
                        }
                        DexKitCache.saveMethod(ROW_KEY, row);
                        DexKitCache.saveMethods(ROW_CALLERS_KEY, callers);
                    } else {
                        ModuleLog.line(TAG + "⚠️ compose like button: action row not found");
                    }
                } else {
                    ModuleLog.line(TAG + "⚠️ compose like button: " + found.size() + " candidates");
                }
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ compose like button: " + t);
            }
        }

        if (row == null) return false;
        try {
            XposedBridge.hookMethod(row, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (FeatureFlags.hideFeedLikeButton) {
                        param.args[2] = null;
                        logOnce("like button (compose) hidden");
                    }
                    // Save is the last button; the old Hide save switch (or both catalog
                    // options) hides it here, where Home and other lists can't be told apart.
                    if (FeatureFlags.hideFeedSaveButton
                            || (ps.reso.instaeclipse.utils.feature.FeatureCatalog.on(FeedUfiButtonsHook.SAVE_HOME)
                            && ps.reso.instaeclipse.utils.feature.FeatureCatalog.on(FeedUfiButtonsHook.SAVE_OTHER))) {
                        param.args[6] = null;
                        logOnce("save button (compose) hidden");
                    }
                    // Repost (instagram_reshare_outline_24) sits after share; the old Hide repost
                    // switch or both catalog options drop it like the Litho bar does.
                    if (FeatureFlags.hideFeedRepostButton
                            || (ps.reso.instaeclipse.utils.feature.FeatureCatalog.on(FeedUfiButtonsHook.REPOST_HOME)
                            && ps.reso.instaeclipse.utils.feature.FeatureCatalog.on(FeedUfiButtonsHook.REPOST_OTHER))) {
                        param.args[5] = null;
                        logOnce("repost button (compose) hidden");
                    }
                }
            });
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ compose row hook: " + t);
            return false;
        }
        int deopt = 0;
        if (callers != null) for (Method c : callers) {
            try { if (XposedBridge.deoptimizeMethod(c)) deopt++; } catch (Throwable ignored) { }
        }
        ModuleLog.line(TAG + "like button (compose) row " + row.getDeclaringClass().getName() + "." + row.getName() + ", callers deoptimised: " + deopt);
        return true;
    }

    // ---- captions -----------------------------------------------------------

    private void installCaptions(DexKitBridge bridge, ClassLoader cl, Context context, Class<?> ctxType, Class<?> outType) {
        int id = resId(context, "media_caption_component", "id");
        int hooked = 0;
        if (id != 0) {
            List<Method> cands = renderMethodsUsingNumber(bridge, cl, id, ctxType, outType);
            if (cands.size() <= 2) {   // 459 and 460 have exactly one
                for (Method m : cands) {
                    if (hookNoComponent(m, () -> FeatureFlags.hideFeedCaptions, "caption")) hooked++;
                }
            } else {
                ModuleLog.line(TAG + "⚠️ caption: " + cands.size() + " candidates, none hooked");
            }
        }
        if (hooked > 0) {
            FeatureStatusTracker.setHooked("HideFeedCaptions");
            ModuleLog.line(TAG + "✅ caption: " + hooked + " component(s)");
        } else {
            FeatureStatusTracker.setMissing(KEY_CAPTIONS, "the caption component was not found in this Instagram version");
        }
    }

    // ---- activity bubbles ---------------------------------------------------

    private void installBubbles(DexKitBridge bridge, ClassLoader cl) {
        int media = installMediaBubbles(bridge, cl);
        int hooked = 0;
        try {
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .usingStrings(BUBBLES_USE_CASE)))) {
                if (!md.isMethod() || "void".equals(md.getReturnTypeName())) continue;
                Method m = md.getMethodInstance(cl);
                if (m.getReturnType().isPrimitive()) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                        if (!FeatureFlags.hideFeedActivityBubbles) return;
                        param.setResult(null);   // no bubbles row state: the post skips the row
                        logOnce("activity bubbles hidden");
                    }
                });
                hooked++;
                ModuleLog.line(TAG + "bubbles use case " + m.getDeclaringClass().getName() + "." + m.getName());
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ bubbles: " + t);
        }
        if (hooked == 1 || (hooked == 0 && media > 0)) {
            FeatureStatusTracker.setHooked("HideFeedActivityBubbles");
        } else if (hooked == 0) {
            FeatureStatusTracker.setMissing(KEY_BUBBLES, "the activity bubbles row was not found in this Instagram version");
        } else {
            FeatureStatusTracker.setHooked("HideFeedActivityBubbles");
            ModuleLog.line(TAG + "⚠️ bubbles: " + hooked + " use cases hooked");
        }
    }

    private static final String BUBBLE_STATE_MARKER_1 = "STAGGERED_HORIZONTAL_LAYOUT";
    private static final String BUBBLE_STATE_MARKER_2 = "SHORT_POST_SINGLE_BUBBLE";
    private static final String BUILDER_KEY = "FeedParts_bubbleBuilder";
    private static final String NULL_KEY = "FeedParts_bubbleMediaNull";
    private static final String STATE_KEY = "FeedParts_bubbleMediaState";

    /**
     * The friend bubbles drawn ON the post media (friends' round pictures with a small heart, bottom
     * left of a photo/video): Instagram's "friendly bubbles" ({@code com.instagram.friendlysystem}).
     * Every place builds its bubbles state (459 X.062d, 460 X.07KS; the class whose hashCode holds
     * the enum names STAGGERED_HORIZONTAL_LAYOUT / SHORT_POST_SINGLE_BUBBLE) with one builder
     * (459 X.04Il.A04, 460 X.00I4.A04: (?, ?, ?, ?, Function0, int, boolean, boolean, boolean)).
     * Its callers:
     * <ul>
     *   <li>video posts: the feed item binder, 1 arg (media) -> state (459 X.04Ka.A03, 460 X.00J7.A03),
     *   read by the video MediaComponent (460 X.00e7). Returning null is one of its own paths and
     *   the component null-checks it: no bubbles.</li>
     *   <li>photo / carousel posts: the static media-state factory (459 X.06m4.A01 -> X.06r3,
     *   460 X.06Cg.A01 -> X.06Ie) stores the state in its one field of that type (A0G); the photo
     *   component (460 X.07Dd) null-checks it everywhere, so clearing the field drops the bubbles.</li>
     *   <li>the other callers (Reels viewer, stories: they take a clips config and a String) are left
     *   alone, the option is for the feed.</li>
     * </ul>
     *
     * @return number of methods hooked
     */
    private static int installMediaBubbles(DexKitBridge bridge, ClassLoader cl) {
        Method builder = DexKitCache.loadMethod(BUILDER_KEY, cl);
        List<Method> nullers = builder != null ? DexKitCache.loadMethods(NULL_KEY, cl) : null;
        List<Method> states = builder != null ? DexKitCache.loadMethods(STATE_KEY, cl) : null;
        if (builder == null || nullers == null || states == null) {
            builder = null;
            nullers = new ArrayList<>();
            states = new ArrayList<>();
            try {
                ClassDataList stateCls = DexKitQueryCache.findClass(bridge, FindClass.create().matcher(ClassMatcher.create()
                        .usingStrings(BUBBLE_STATE_MARKER_1, BUBBLE_STATE_MARKER_2)));
                if (stateCls.size() != 1) {
                    ModuleLog.line(TAG + "⚠️ media bubbles: " + stateCls.size() + " state classes");
                    return 0;
                }
                String stateName = stateCls.get(0).getName();
                List<MethodData> found = DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                        .returnType(stateName)
                        .paramTypes(null, null, null, null, "kotlin.jvm.functions.Function0", "int", "boolean", "boolean", "boolean")));
                if (found.size() != 1) {
                    ModuleLog.line(TAG + "⚠️ media bubbles: " + found.size() + " builders");
                    return 0;
                }
                MethodData builderData = found.get(0);
                builder = builderData.getMethodInstance(cl);
                Class<?> stateType = builder.getReturnType();
                for (MethodData caller : DexKitQueryCache.callers(bridge, builderData)) {
                    try {
                        if (!caller.isMethod()) continue;
                        Method m = caller.getMethodInstance(cl);
                        boolean isStatic = Modifier.isStatic(m.getModifiers());
                        if (!isStatic && m.getReturnType() == stateType && m.getParameterTypes().length == 1) {
                            nullers.add(m);
                        } else if (isStatic && m.getReturnType() != stateType && stateField(m.getReturnType(), stateType) != null) {
                            states.add(m);
                        } else {
                            ModuleLog.line(TAG + "media bubbles: left alone " + m.getDeclaringClass().getName() + "." + m.getName());
                        }
                    } catch (Throwable t) {
                        ModuleLog.error(TAG + "⚠️ media bubbles caller: " + t);
                    }
                }
                // 459 and 460 have exactly one of each; more means the shape changed: hook nothing.
                if (nullers.size() > 1 || states.size() > 1) {
                    ModuleLog.line(TAG + "⚠️ media bubbles: " + nullers.size() + " binders, " + states.size() + " media states, none hooked");
                    return 0;
                }
                DexKitCache.saveMethod(BUILDER_KEY, builder);
                DexKitCache.saveMethods(NULL_KEY, nullers);
                DexKitCache.saveMethods(STATE_KEY, states);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ media bubbles: " + t);
                return 0;
            }
        }

        int hooked = 0;
        for (Method m : nullers) {
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                        if (!FeatureFlags.hideFeedActivityBubbles) return;
                        param.setResult(null);   // no bubbles state: the video post draws none
                        logOnce("friend bubbles on video post hidden");
                    }
                });
                hooked++;
                ModuleLog.line(TAG + "bubbles (video binder) " + m.getDeclaringClass().getName() + "." + m.getName());
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ bubbles video hook: " + t);
            }
        }
        Class<?> stateType = builder.getReturnType();
        for (Method m : states) {
            Field f = stateField(m.getReturnType(), stateType);
            if (f == null) continue;
            try {
                f.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                        if (!FeatureFlags.hideFeedActivityBubbles) return;
                        Object out = param.getResult();
                        if (out == null) return;
                        try {
                            if (f.get(out) == null) return;
                            f.set(out, null);   // photo post state without bubbles
                            logOnce("friend bubbles on photo post hidden");
                        } catch (Throwable t) {
                            logOnceError("⚠️ bubbles photo clear: " + t);
                        }
                    }
                });
                hooked++;
                ModuleLog.line(TAG + "bubbles (photo state) " + m.getDeclaringClass().getName() + "." + m.getName()
                        + " field " + f.getName());
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ bubbles photo hook: " + t);
            }
        }
        ModuleLog.line(TAG + "media bubbles: builder " + builder.getDeclaringClass().getName() + "." + builder.getName()
                + ", " + hooked + " hook(s)");
        return hooked;
    }

    /** The one instance field of {@code type} in {@code c}, or null when there is none or several. */
    private static Field stateField(Class<?> c, Class<?> type) {
        if (c == null || c.isPrimitive() || c == void.class) return null;
        Field out = null;
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != type) continue;
            if (out != null) return null;
            out = f;
        }
        return out;
    }

    // ---- shared -------------------------------------------------------------

    @SuppressLint("DiscouragedApi")
    private static int resId(Context context, String name, String type) {
        try {
            if (context != null) return context.getResources().getIdentifier(name, type, context.getPackageName());
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** Non-static 1-arg Litho render methods (same types as the bar render, when known) using {@code number}. */
    private static List<Method> renderMethodsUsingNumber(DexKitBridge bridge, ClassLoader cl, int number,
                                                         Class<?> ctxType, Class<?> outType) {
        List<Method> out = new ArrayList<>();
        try {
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .usingNumbers(number).paramCount(1)))) {
                try {
                    if (!md.isMethod()) continue;
                    Method m = md.getMethodInstance(cl);
                    if (isRender(m, ctxType, outType)) out.add(m);
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "⚠️ candidate: " + t);
                }
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ query " + number + ": " + t);
        }
        return out;
    }

    /** The render method of the one class that uses {@code string} anywhere (render or helper). */
    private static Method renderOfClassUsingString(DexKitBridge bridge, ClassLoader cl, String string,
                                                   Class<?> ctxType, Class<?> outType) {
        try {
            List<Method> found = new ArrayList<>();
            for (ClassData cd : DexKitQueryCache.findClass(bridge, FindClass.create().matcher(ClassMatcher.create()
                    .usingStrings(string)))) {
                Class<?> c = cd.getInstance(cl);
                for (Method m : c.getDeclaredMethods()) {
                    if (isRender(m, ctxType, outType)) found.add(m);
                }
            }
            if (found.size() == 1) return found.get(0);
            ModuleLog.line(TAG + "⚠️ '" + string + "': " + found.size() + " render candidates");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ '" + string + "': " + t);
        }
        return null;
    }

    private static boolean isRender(Method m, Class<?> ctxType, Class<?> outType) {
        if (Modifier.isStatic(m.getModifiers()) || m.getParameterTypes().length != 1) return false;
        Class<?> ret = m.getReturnType();
        if (ret == void.class || ret.isPrimitive()) return false;
        if (ctxType != null && m.getParameterTypes()[0] != ctxType) return false;
        return outType == null || ret == outType;
    }

    private static boolean hasFieldOfType(Class<?> c, Class<?> type) {
        for (Field f : c.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && f.getType() == type) return true;
        }
        return false;
    }

    private static boolean hookNoComponent(Method m, Flag flag, String what) {
        try {
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!flag.on()) return;
                    param.setResult(null);   // no component: nothing is drawn
                    logOnce(what + " hidden");
                }
            });
            ModuleLog.line(TAG + what + " component " + m.getDeclaringClass().getName() + "." + m.getName());
            return true;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ " + what + " hook: " + t);
            return false;
        }
    }

    /** Skips a void composable / method entirely while the flag is on. */
    private static boolean hookNoCall(Method m, Flag flag, String what) {
        try {
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!flag.on()) return;
                    param.setResult(null);
                    logOnce(what + " hidden");
                }
            });
            ModuleLog.line(TAG + what + " " + m.getDeclaringClass().getName() + "." + m.getName());
            return true;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ " + what + " hook: " + t);
            return false;
        }
    }

    private static void logOnce(String msg) {
        if (LOGGED.add(msg)) ModuleLog.line(TAG + msg);
    }

    /** A caught failure, once: written also in the release build. */
    private static void logOnceError(String msg) {
        if (LOGGED.add(msg)) ModuleLog.error(TAG + msg);
    }
}
