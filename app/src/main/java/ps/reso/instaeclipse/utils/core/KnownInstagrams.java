package ps.reso.instaeclipse.utils.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The one place that knows which packages can be Instagram.
 *
 * <p>{@link #FIXED}: the names the module always supported. The legacy Xposed scope
 * (res/values/arrays.xml target_app), the static scope (META-INF/xposed/scope.list) and the
 * companion's manifest {@code <queries>} repeat them; KnownInstagramsSourceTest keeps them equal.
 *
 * <p>Copies made on this phone under a name of the user's choice ("clones") are remembered in the
 * companion's private prefs. That list only says which packages to look at: being on it never
 * makes a package trusted (see {@code CloneTrust}, which wants this phone's own patch key or the
 * user's approval).
 *
 * <p>Inside Instagram (any package) use {@link #isInstagramHost}.
 */
public final class KnownInstagrams {
    private KnownInstagrams() { }

    /** The official Instagram: the name Instagram's own code writes out in full. */
    public static final String OFFICIAL = "com.instagram.android";

    /** All Instagram packages this module always hooked into, in the order they were added. */
    public static final List<String> FIXED = Collections.unmodifiableList(Arrays.asList(
            OFFICIAL,
            "com.instagold.android",
            "com.instaflux.app",
            "com.myinsta.android",
            "cc.honista.app",
            "com.instaprime.android",
            "com.instafel.android",   // Instafel clone build (unclone uses com.instagram.android)
            "com.instaalpha.android", // InstaAlpha clone build (unclone uses com.instagram.android)
            "com.instadm.android",
            "com.dfistagram.android",
            "com.Instander.android",
            "com.aero.instagram",
            "com.instapro.android",
            "com.instaflow.android",
            "com.instagram1.android",
            "com.instagram2.android",
            "com.instagramclone.android",
            "com.instaclone.android"
    ));

    /** Instagram's application class; a copy under another name keeps it (its code is unchanged). */
    public static final String INSTAGRAM_APP_CLASS = "com.instagram.app.InstagramAppShell";

    private static final String COMPANION = "ps.reso.instaeclipse";
    static final String PREFS = "instaeclipse_clones";
    static final String KEY_PKGS = "pkgs";
    static final String KEY_LABEL = "label.";
    /** What Android accepts as a package name: two or more dot-separated Java-like segments. */
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");

    // ---- inside an Instagram process ----

    /**
     * True when this process belongs to an Instagram: a {@link #FIXED} name, or any name whose
     * application class is Instagram's. FIXED names stay true whatever their class, as before
     * (some clones may wrap the application class); a name that isn't FIXED needs Instagram's
     * class. The companion itself is never a host. {@code ai} may be null (then only FIXED counts);
     * when its package name is known it has to be {@code pkg}.
     */
    public static boolean isInstagramHost(String pkg, ApplicationInfo ai) {
        if (ai != null && ai.packageName != null && !ai.packageName.equals(pkg)) return false;
        return isInstagramHost(pkg, ai == null ? null : ai.className);
    }

    /** Pure form of {@link #isInstagramHost(String, ApplicationInfo)}. */
    public static boolean isInstagramHost(String pkg, String className) {
        if (pkg == null || COMPANION.equals(pkg)) return false;
        if (FIXED.contains(pkg)) return true;
        return INSTAGRAM_APP_CLASS.equals(className) && PACKAGE.matcher(pkg).matches();
    }

    // ---- one start per process ----

    /** JVM-wide (System properties are shared by every class loader in the process). */
    static final String CLAIM_PROPERTY = "ps.reso.instaeclipse.loaded";

    /**
     * Claims this process for one copy of the module. LSPosed/Vector can load the installed module
     * and a clone's built-in LSPatch copy into the same process, each from its own class loader, so
     * a static flag can't see the other one. The first caller gets true; every later caller false,
     * with a log line naming who has it. Call it once per start, where the start is decided.
     */
    public static boolean claimProcess(String who) {
        String me = (who == null ? "?" : who) + " (loader " + Integer.toHexString(
                System.identityHashCode(KnownInstagrams.class.getClassLoader())) + ")";
        Object had = System.getProperties().putIfAbsent(CLAIM_PROPERTY, me);
        if (had == null) return true;
        try {
            if (ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) android.util.Log.w("InstaEclipse", "InstaEclipse already started in this process by "
                    + had + "; " + me + " stays off");
        } catch (Throwable ignored) { } // plain JVM tests
        return false;
    }

    /** Who claimed this process, or null. */
    public static String claimedBy() {
        return System.getProperty(CLAIM_PROPERTY);
    }

    /** Tests only. */
    static void releaseClaimForTest() {
        System.getProperties().remove(CLAIM_PROPERTY);
    }

    // ---- companion side ----

    /** Copies made on this phone under their own names, sorted. Empty outside the companion. */
    public static List<String> clones(Context context) {
        SharedPreferences p = prefs(context);
        if (p == null) return Collections.emptyList();
        return clonesFrom(p.getStringSet(KEY_PKGS, null));
    }

    /** Remembers a copy made here (a FIXED name is not added, only its label kept). */
    public static void remember(Context context, String pkg, String label) {
        SharedPreferences p = prefs(context);
        if (p == null || !validName(pkg)) return;
        synchronized (KnownInstagrams.class) {
            SharedPreferences.Editor e = p.edit();
            if (!FIXED.contains(pkg)) {
                Set<String> set = new HashSet<>(p.getStringSet(KEY_PKGS, Collections.emptySet()));
                set.add(pkg);
                e.putStringSet(KEY_PKGS, set);
            }
            if (label != null && !label.trim().isEmpty()) e.putString(KEY_LABEL + pkg, label.trim());
            e.apply();
        }
    }

    /** Forgets a copy (uninstalled, or removed by the user). */
    public static void forget(Context context, String pkg) {
        SharedPreferences p = prefs(context);
        if (p == null || pkg == null) return;
        synchronized (KnownInstagrams.class) {
            Set<String> set = new HashSet<>(p.getStringSet(KEY_PKGS, Collections.emptySet()));
            set.remove(pkg);
            p.edit().putStringSet(KEY_PKGS, set).remove(KEY_LABEL + pkg).apply();
        }
    }

    /** The name the user gave a copy, else {@link CommonUtils#getVariantLabel}. */
    public static String label(Context context, String pkg) {
        SharedPreferences p = prefs(context);
        String l = p == null || pkg == null ? null : p.getString(KEY_LABEL + pkg, null);
        return l != null ? l : CommonUtils.getVariantLabel(pkg);
    }

    /** {@link #FIXED} then the copies made here, no duplicates. */
    public static List<String> all(Context context) {
        return merge(FIXED, clones(context));
    }

    /** On {@link #all}. Says nothing about trust. */
    public static boolean isKnown(Context context, String pkg) {
        return pkg != null && (FIXED.contains(pkg) || clones(context).contains(pkg));
    }

    /**
     * Known here, or a copy under another name that reached us and is trusted (made with this
     * phone's key or approved by the user). For bookkeeping of what an Instagram sent; the caller
     * still checks trust where it matters.
     */
    public static boolean isKnownOrTrusted(Context context, String pkg) {
        return isKnown(context, pkg) || ps.reso.instaeclipse.utils.ipc.CompanionBridge.isTrustedHost(context, pkg);
    }

    // ---- pure helpers (unit tested) ----

    /** A well-formed package name that isn't the companion's. Says nothing about what the app is. */
    public static boolean validName(String pkg) {
        return pkg != null && pkg.length() <= 255 && !COMPANION.equals(pkg) && PACKAGE.matcher(pkg).matches();
    }

    static List<String> clonesFrom(Set<String> stored) {
        if (stored == null || stored.isEmpty()) return Collections.emptyList();
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String s : stored) if (validName(s) && !FIXED.contains(s)) out.add(s);
        return Collections.unmodifiableList(new ArrayList<>(out));
    }

    static List<String> merge(List<String> fixed, List<String> clones) {
        LinkedHashSet<String> out = new LinkedHashSet<>(fixed);
        out.addAll(clones);
        return Collections.unmodifiableList(new ArrayList<>(out));
    }

    private static SharedPreferences prefs(Context context) {
        if (context == null || !COMPANION.equals(context.getPackageName())) return null;
        try {
            return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The start class LSPatch puts in a patched app's manifest. */
    public static final String PATCH_START_CLASS = "org.lsposed.lspatch.metaloader.LSPAppComponentFactoryStub";

    /** True for an app patched with the module built in (its manifest names the patch loader). */
    public static boolean patchedHost(android.content.pm.ApplicationInfo ai) {
        return ai != null && PATCH_START_CLASS.equals(ai.appComponentFactory);
    }

    /** True when this copy of the module was loaded by the patch loader (from the app's own cache), not by LSPosed/Vector. */
    public static boolean builtIn(String moduleSourceDir) {
        return moduleSourceDir != null && moduleSourceDir.contains("/cache/lspatch/");
    }
}
