package ps.reso.instaeclipse.mods.core;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.KnownInstagrams;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * A copy installed under its own name still has Instagram's code, and that code writes some
 * names out in full: the official package and a few provider authorities. The patcher renamed
 * those authorities in the copy's manifest (two apps can't share one), so here, only in a copy,
 * the old names are pointed back at the copy itself. Without this, sharing a photo out of the
 * copy, the camera and other file hand-offs ask the official app (or nobody) for the file.
 */
public final class CloneSelfHook {

    private static final String TAG = "(InstaEclipse | Copy): ";
    private static volatile boolean installed;
    private static volatile String self;
    private static volatile Map<String, String> authorities = Collections.emptyMap();

    private CloneSelfHook() {}

    /**
     * Old authority to the copy's authority, following the patcher's rules: an authority that
     * started with the copy's package started with the official package, and any other one got
     * "." + the copy's package added at the end.
     */
    public static Map<String, String> authorityMap(String pkg, List<String> renamed) {
        Map<String, String> out = new HashMap<>();
        if (pkg == null || renamed == null || pkg.equals(KnownInstagrams.OFFICIAL)) return out;
        String suffix = "." + pkg;
        for (String a : renamed) {
            if (a == null || a.isEmpty()) continue;
            if (a.startsWith(pkg + ".")) {
                out.put(KnownInstagrams.OFFICIAL + a.substring(pkg.length()), a);
            } else if (a.endsWith(suffix) && a.length() > suffix.length()) {
                out.put(a.substring(0, a.length() - suffix.length()), a);
            }
        }
        return out;
    }

    /** The name Instagram's code meant, seen from inside the copy {@code pkg}. */
    public static String mapPackage(String pkg, String name) {
        return KnownInstagrams.OFFICIAL.equals(name) && pkg != null ? pkg : name;
    }

    /** Only in an Instagram copy under the user's own name; does nothing in any other Instagram. */
    public static void install(Context ctx) {
        if (installed || ctx == null) return;
        String pkg = ctx.getPackageName();
        // Only copies made under the user's own name: the fixed list are other people's builds,
        // renamed their own way, and they worked before without this.
        if (pkg == null || KnownInstagrams.FIXED.contains(pkg)) return;
        installed = true;
        self = pkg;
        try {
            List<String> list = new ArrayList<>();
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, PackageManager.GET_PROVIDERS
                    | PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DIRECT_BOOT_AWARE
                    | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
            if (pi.providers != null) {
                for (ProviderInfo p : pi.providers) {
                    if (p.authority == null) continue;
                    Collections.addAll(list, p.authority.split(";"));
                }
            }
            authorities = authorityMap(pkg, list);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "providers: " + t);
        }
        hookAuthorities(ctx);
        hookPackageNames();
        ModuleLog.line(TAG + "running as " + pkg + ", " + authorities.size() + " provider names point at this copy"
                + (authorities.containsKey("com.instagram.fileprovider") ? " (file sharing included)" : " (no file provider)"));
    }

    private static void hookAuthorities(Context ctx) {
        if (authorities.isEmpty()) return;
        XC_MethodHook firstArg = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object a = param.args[0];
                if (a instanceof String) {
                    String to = authorities.get(a);
                    if (to != null) param.args[0] = to;
                }
            }
        };
        try {
            // FileProvider builds its content:// links with Uri.Builder.
            XposedBridge.hookMethod(Uri.Builder.class.getMethod("authority", String.class), firstArg);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "uri builder: " + t);
        }
        try {
            // FileProvider reads its folders from the provider it finds under the old name.
            for (Method m : ctx.getPackageManager().getClass().getDeclaredMethods()) {
                if (m.getName().equals("resolveContentProvider") && m.getParameterTypes().length == 2
                        && m.getParameterTypes()[0] == String.class) {
                    XposedBridge.hookMethod(m, firstArg);
                }
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "resolve provider: " + t);
        }
    }

    private static void hookPackageNames() {
        XC_MethodHook firstArg = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object a = param.args[0];
                if (KnownInstagrams.OFFICIAL.equals(a)) param.args[0] = self;
            }
        };
        try {
            // Notification taps and internal hand-offs that name the official package.
            // Not ComponentName: Android builds those for the real official app too (share
            // targets, resolve results), and the copy must still be able to open it.
            XposedBridge.hookMethod(Intent.class.getMethod("setPackage", String.class), firstArg);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "package names: " + t);
        }
    }
}
