package ps.reso.instaeclipse.mods.extras;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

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
import java.lang.reflect.Proxy;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.ui.seekbar.TypingArt;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * The bubble we see while the other person types, in the Characters design. Purely local: it only
 * changes what this phone draws, nothing is sent and the other person sees no change.
 *
 * On Instagram 460 the DM typing row is Compose; its three bouncing dots are one small composable
 * (Composer, Modifier, int, int) in the class holding the "typing_indicator_avatar" tag. While a
 * design is on we skip it and put our own view in its place through Compose's AndroidView (found
 * as the class with the static (LayoutNode) -> ViewFactoryHolder method), so Compose keeps sizing,
 * placing, scrolling and clipping it with the bubble. In battery saver or with animations off the
 * dots stay Instagram's. Custom typing indicators (stickers) are drawn elsewhere and left alone.
 */
public final class TypingDotsHook {

    private static final String TAG = "(InstaEclipse | TypingDots): ";
    private static final String CACHE_DOTS = "TypingDots_dots_v1", CACHE_VIEW = "TypingDots_view_v1";
    private static final String LAYOUT_NODE = "androidx.compose.ui.node.LayoutNode";
    private static final String HOLDER_STRING = "Expected AndroidViewHolder to be attached when observing reads.";

    private static Method androidView;
    private static Object companion;
    private static Object factory;
    private static PowerManager pm;
    private static volatile boolean broken, loggedOn;

    public void install(DexKitBridge bridge, ClassLoader cl) {
        try {
            Method dots = DexKitCache.isCacheValid() ? DexKitCache.loadMethod(CACHE_DOTS, cl) : null;
            Method view = DexKitCache.isCacheValid() ? DexKitCache.loadMethod(CACHE_VIEW, cl) : null;
            if (dots == null && bridge != null) {
                dots = findDots(bridge, cl);
                if (dots != null) DexKitCache.saveMethod(CACHE_DOTS, dots);
            }
            if (dots == null) {
                ModuleLog.line(TAG + "❌ typing dots not found");
                return;
            }
            Class<?>[] dp = dots.getParameterTypes();
            if (view == null && bridge != null) {
                view = findAndroidView(bridge, cl, dp[0], dp[1]);
                if (view != null) DexKitCache.saveMethod(CACHE_VIEW, view);
            }
            if (view == null) {
                ModuleLog.line(TAG + "❌ AndroidView not found");
                return;
            }
            view.setAccessible(true);
            androidView = view;
            companion = companionOf(dp[1]);
            Class<?> fn1 = cl.loadClass("kotlin.jvm.functions.Function1");
            factory = Proxy.newProxyInstance(cl, new Class<?>[]{fn1}, (proxy, m, a) -> {
                switch (m.getName()) {
                    case "invoke": return new DotsView((Context) a[0]);
                    case "equals": return proxy == a[0];
                    case "hashCode": return System.identityHashCode(proxy);
                    case "toString": return "InstaEclipseTypingDots";
                    default: return null;
                }
            });
            XposedBridge.hookMethod(dots, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (broken) return;
                    int style = FeatureFlags.seekBarDesign(FeatureFlags.seekBarTyping);
                    if (style <= 0 || FeatureFlags.typingLook == ps.reso.instaeclipse.ui.seekbar.StoryBarArt.LOOK_PLAIN || !lively(null)) return;
                    JitGuard.tick(p.method);
                    Object modifier = ((int) p.args[3] & 1) != 0 || p.args[1] == null ? companion : p.args[1];
                    if (modifier == null) return;
                    try {
                        androidView.invoke(null, p.args[0], modifier, factory, null, 0, 4);
                        p.setResult(null);
                        if (!loggedOn) {
                            loggedOn = true;
                            ModuleLog.line(TAG + "drawing design " + style);
                        }
                    } catch (Throwable t) {
                        broken = true;
                        ModuleLog.error(TAG + "⚠️ AndroidView failed, Instagram's dots from now on: " + t);
                    }
                }
            });
            ModuleLog.line(TAG + "✅ " + dots.getDeclaringClass().getName() + "." + dots.getName()
                    + " via " + view.getDeclaringClass().getName() + "." + view.getName());
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    /** The (Composer, Modifier, int, int) dots composable next to the typing row's avatar. */
    private static Method findDots(DexKitBridge bridge, ClassLoader cl) {
        for (ClassData cd : DexKitQueryCache.findClass(bridge, FindClass.create().matcher(
                ClassMatcher.create().usingStrings("typing_indicator_avatar")))) {
            try {
                Class<?> c = cl.loadClass(cd.getName());
                Method found = null;
                int n = 0;
                for (Method m : c.getDeclaredMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class || p.length != 4) continue;
                    if (p[2] != int.class || p[3] != int.class || !p[1].isInterface() || p[0].isPrimitive()) continue;
                    found = m;
                    n++;
                }
                if (n == 1) return found;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** AndroidView(composer, modifier, factory, update, changed, default) in AndroidView's own class. */
    private static Method findAndroidView(DexKitBridge bridge, ClassLoader cl, Class<?> composer, Class<?> modifier) {
        for (ClassData holder : DexKitQueryCache.findClass(bridge, FindClass.create().matcher(
                ClassMatcher.create().usingStrings(HOLDER_STRING)))) {
            for (ClassData sub : DexKitQueryCache.findClass(bridge, FindClass.create().matcher(
                    ClassMatcher.create().superClass(holder.getName())))) {
                for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                        MethodMatcher.create().paramTypes(LAYOUT_NODE).returnType(sub.getName())))) {
                    try {
                        Class<?> c = cl.loadClass(md.getClassName());
                        for (Method m : c.getDeclaredMethods()) {
                            Class<?>[] p = m.getParameterTypes();
                            if (!Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class || p.length != 6) continue;
                            if (p[0] != composer || p[1] != modifier || p[4] != int.class || p[5] != int.class) continue;
                            if (!"kotlin.jvm.functions.Function1".equals(p[2].getName()) || p[3] != p[2]) continue;
                            return m;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    /** Modifier.Companion: the Modifier interface's own static instance. */
    private static Object companionOf(Class<?> modifier) {
        for (Field f : modifier.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object v = f.get(null);
                if (modifier.isInstance(v)) return v;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** Animations on and no battery saver. */
    private static boolean lively(Context ctx) {
        if (!ValueAnimator.areAnimatorsEnabled()) return false;
        try {
            if (pm == null) {
                if (ctx == null) ctx = ps.reso.instaeclipse.compat.AndroidAppHelper.currentApplication();
                if (ctx != null) pm = (PowerManager) ctx.getApplicationContext().getSystemService(Context.POWER_SERVICE);
            }
            return pm == null || !pm.isPowerSaveMode();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Our dots: sized by the art, about 30 frames a second only while it is on screen. */
    static final class DotsView extends View {
        private TypingArt art;
        private final float dp;
        private final ps.reso.instaeclipse.utils.pacing.FrameTrace trace = new ps.reso.instaeclipse.utils.pacing.FrameTrace("typing dots");

        DotsView(Context ctx) {
            super(ctx);
            dp = ctx.getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(resolveSize((int) (TypingArt.WIDTH_DP * dp), w), resolveSize((int) (TypingArt.HEIGHT_DP * dp), h));
        }

        @Override
        protected void onDraw(Canvas c) {
            int style = FeatureFlags.seekBarDesign(FeatureFlags.seekBarTyping);
            if (style <= 0) return;
            if (art == null || art.style() != style) art = new TypingArt(style);
            art.look(FeatureFlags.typingLook);
            boolean live = lively(getContext());
            float w = getWidth(), h = getHeight();
            long now = live ? SystemClock.uptimeMillis() : 0L;
            TypingArt a = art;
            // Our colours are the design's own: keep the custom theme's colour remap off them.
            ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine.withBypass(() -> a.draw(c, w, h, dp, now));
            if (live) trace.frame();
            if (live && isShown() && getWindowVisibility() == VISIBLE) postInvalidateDelayed(33);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) invalidate();
        }
    }
}
