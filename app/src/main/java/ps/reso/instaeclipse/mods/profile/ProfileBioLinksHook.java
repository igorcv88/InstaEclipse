package ps.reso.instaeclipse.mods.profile;

import android.content.Context;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.FieldMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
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
 * Hide bio links (FeatureFlags.hideProfileBioLinks, status "HideProfileBioLinks").
 *
 * <p>On IG 459/460 the name, bio and links under the bio are drawn by Compose inside
 * {@code profile_user_info_compose_view} (older layouts inflate {@code profile_links_view}), so
 * there is no view to hide. Both paths read the links from one field of the profile "user info"
 * state object, typed as a small sealed interface with two implementations:
 * <ul>
 *   <li>the links class (fields: link type enum, summary text, list of links, ...), and</li>
 *   <li>a singleton "no links" object (only a static INSTANCE field).</li>
 * </ul>
 * 460: interface X.0Oh2, links X.0BK0, none X.0OEb.A00, holder X.0BN1 (field A06).
 * 459: interface X.0QdD, links X.0Bgd, none X.0m0w.A00, holder X.0Bi9.
 *
 * <p>Anchor: the header binder method that logs "ProfileLinksViewBinder.bindLinksButton" calls a
 * static {@code boolean hasLinks(<interface>)} (X.0Ai7.A02 on 460, X.0Aqw.A03 on 459). Its
 * parameter type is the interface. The holder is the only class with a field of that type.
 *
 * <p>Hook: every constructor of the holder; when the option is on, a links object passed in is
 * swapped for the "no links" singleton, so Compose and the legacy binder both see no links.
 * Read at construction time, so toggling applies the next time a profile is opened/refreshed.
 */
public final class ProfileBioLinksHook {

    private static final String TAG = "(InstaEclipse | BioLinks) ";
    private static final String STATUS = "HideProfileBioLinks";
    private static final String CACHE_KEY = "ProfileBioLinks_v1";
    private static final String ANCHOR = "ProfileLinksViewBinder.bindLinksButton";

    private Class<?> linksClass;
    private Object noLinks;

    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        try {
            String[] names = resolve(bridge, cl);
            if (names == null) {
                ModuleLog.line(TAG + "❌ links state not found");
                FeatureStatusTracker.setMissing(STATUS, "the bio links state was not found in this Instagram version");
                return;
            }
            linksClass = Class.forName(names[1], false, cl);
            noLinks = singletonOf(Class.forName(names[2], false, cl));
            if (noLinks == null) {
                ModuleLog.line(TAG + "❌ no-links singleton missing in " + names[2]);
                FeatureStatusTracker.setMissing(STATUS, "the bio links state was not found in this Instagram version");
                return;
            }
            Class<?> iface = Class.forName(names[0], false, cl);
            int hooked = 0;
            for (int i = 3; i < names.length; i++) {
                Class<?> holder = Class.forName(names[i], false, cl);
                hooked += XposedBridge.hookAllConstructors(holder, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                        if (!FeatureFlags.hideProfileBioLinks || param.args == null) return;
                        for (int a = 0; a < param.args.length; a++) {
                            if (linksClass.isInstance(param.args[a])) param.args[a] = noLinks;
                        }
                    }
                }).size();
            }
            if (hooked == 0) {
                FeatureStatusTracker.setMissing(STATUS, "the bio links state was not found in this Instagram version");
                return;
            }
            FeatureStatusTracker.setHooked("HideProfileBioLinks");
            ModuleLog.line(TAG + "✅ iface=" + iface.getName() + " links=" + names[1] + " none=" + names[2]
                    + " holders=" + (names.length - 3) + " ctors=" + hooked);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
            FeatureStatusTracker.setBroken(STATUS, String.valueOf(t));
        }
    }

    /** {interface, links class, none class, holder...} or null. */
    private static String[] resolve(DexKitBridge bridge, ClassLoader cl) {
        try {
            if (DexKitCache.isCacheValid()) {
                String c = DexKitCache.loadString(CACHE_KEY);
                if (c != null && !c.isEmpty()) {
                    String[] p = c.split("\\|");
                    if (p.length >= 4) return p;
                }
            }
        } catch (Throwable ignored) { }

        for (MethodData binder : DexKitQueryCache.findMethod(bridge, FindMethod.create()
                .matcher(MethodMatcher.create().usingStrings(ANCHOR)))) {
            Set<String> seen = new LinkedHashSet<>();
            for (MethodData inv : binder.getInvokes()) {
                try {
                    if (!inv.isMethod() || !Modifier.isStatic(inv.getModifiers())) continue;
                    if (!"boolean".equals(inv.getReturnTypeName())) continue;
                    List<String> params = inv.getParamTypeNames();
                    if (params.size() != 1) continue;
                    String iface = params.get(0);
                    if (iface.startsWith("java.") || iface.startsWith("android.") || !seen.add(iface)) continue;
                    Class<?> ic = Class.forName(iface, false, cl);
                    if (!ic.isInterface()) continue;
                    String[] found = fromInterface(bridge, cl, iface);
                    if (found != null) {
                        DexKitCache.saveString(CACHE_KEY, String.join("|", found));
                        return found;
                    }
                } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    private static String[] fromInterface(DexKitBridge bridge, ClassLoader cl, String iface) throws Throwable {
        List<ClassData> impls = DexKitQueryCache.findClass(bridge, FindClass.create()
                .matcher(ClassMatcher.create().addInterface(iface)));
        if (impls.size() != 2) return null;
        String links = null, none = null;
        for (ClassData cd : impls) {
            Class<?> c = Class.forName(cd.getName(), false, cl);
            if (singletonField(c) != null && instanceFieldCount(c) == 0) none = cd.getName();
            else if (instanceFieldCount(c) >= 3 && hasStringField(c)) links = cd.getName();
        }
        if (links == null || none == null) return null;
        List<ClassData> holders = DexKitQueryCache.findClass(bridge, FindClass.create()
                .matcher(ClassMatcher.create().addField(FieldMatcher.create().type(iface))));
        if (holders.isEmpty() || holders.size() > 3) return null;
        List<String> out = new ArrayList<>();
        out.add(iface);
        out.add(links);
        out.add(none);
        for (ClassData h : holders) out.add(h.getName());
        return out.toArray(new String[0]);
    }

    private static Field singletonField(Class<?> c) {
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == c) return f;
        }
        return null;
    }

    private static int instanceFieldCount(Class<?> c) {
        int n = 0;
        for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers())) n++;
        return n;
    }

    private static boolean hasStringField(Class<?> c) {
        for (Field f : c.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && f.getType() == String.class) return true;
        }
        return false;
    }

    private static Object singletonOf(Class<?> c) {
        try {
            Field f = singletonField(c);
            if (f == null) return null;
            f.setAccessible(true);
            return f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
