package ps.reso.instaeclipse.mods.ui;

import android.view.View;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Keeps the story tray at the top of the feed. Instagram's "mid-feed stories tray" takes the tray
 * out of the feed and lays it over the posts when a scrolled feed comes back to the front, or when
 * Home is tapped; there it ends up under the glass top bar.
 *
 * <p>Two places are stopped: the task that runs when the feed comes back (it may also move the feed
 * to make room for the tray), and the method both paths use to put the tray over the posts.
 * Instagram handles a tray that was not shown by itself: a tap on Home then scrolls to the top.
 */
public final class MidFeedStoryTrayHook {
    private static final String TAG = "(InstaEclipse | MidFeedTray): ";
    private static final String SHOW = "missing_container_view";
    private static final String RETURN = "Midfeed StoriesTray is not enabled";

    private static volatile String status = "not installed";

    private MidFeedStoryTrayHook() {}

    /** For the report. */
    public static String status() { return status; }

    public static void install(DexKitBridge bridge, ClassLoader cl) {
        int show = block(bridge, cl, SHOW), back = block(bridge, cl, RETURN);
        status = "show " + show + ", return to feed " + back;
        ModuleLog.line(TAG + (show > 0 ? "✅ " : "❌ ") + status);
    }

    private static int block(DexKitBridge bridge, ClassLoader cl, String anchor) {
        int hooked = 0;
        for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(
                MethodMatcher.create().usingEqStrings(List.of(anchor))))) {
            try {
                Method m = md.getMethodInstance(cl);
                if (!(SHOW.equals(anchor) ? isShow(m) : isReturn(m))) continue;
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        JitGuard.tick(param.method);
                        param.setResult(null);
                    }
                });
                hooked++;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ModuleLog.error(TAG + anchor + ": " + e);
            }
        }
        return hooked;
    }

    /** void show(View page, View tray, String reason, int position) */
    static boolean isShow(Method m) {
        Class<?>[] p = m.getParameterTypes();
        return m.getReturnType() == void.class && !Modifier.isStatic(m.getModifiers()) && p.length == 4
                && p[0] == View.class && p[1] == View.class && p[2] == String.class && p[3] == int.class;
    }

    /** The task posted when the feed comes back. */
    static boolean isReturn(Method m) {
        return m.getName().equals("run") && m.getReturnType() == void.class && m.getParameterCount() == 0
                && Runnable.class.isAssignableFrom(m.getDeclaringClass());
    }
}
