package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.compat.XposedHelpers;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Profile Declutter (#profile): hides story-highlights trays and promo/banner rows from profile
 * headers by their Instagram resource ids, with one toggle per element.
 *
 * The profile header is built from classic Android views that keep their resource ids (the same
 * ones {@link ProfileFollowsYouHook} relies on), so we hide by id in the view tree rather than
 * patching bytecode. A layout listener on each activity's window re-hides them whenever Instagram
 * rebuilds the header, and every hide is behind its own flag so nothing is touched when off.
 *
 * Elements and their IG 451 anchors (resource names resolved at runtime, so they survive id-number
 * churn between builds):
 *  - highlights tray  → highlights_tray (fallback highlights_reel_tray_recycler_view)
 *  - profile song     → profile_header_music
 *  - bio links row    → profile_links_view, profile_links_inset_banner
 *  - interests/chips  → interests_row, afi_view_container, profile_header_business_category
 *  - cross-app banner → the parent row of profile_header_banner_item_icon (Threads / Facebook /
 *                       WhatsApp badge under the bio)
 *
 * On IG 459/460 the highlights tray is removed at the header binder instead (see
 * {@link #installHighlightsRow}); the id hide above is only its fallback.
 *
 * This hides on every profile (yours and other people's); highlights still exist (Add to highlight
 * from a story is unaffected) and links/song still exist in the data, they are only not drawn.
 */
public class ProfileDeclutterHook {
    private static final String TAG = "(InstaEclipse | ProfileDeclutter) ";
    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<>());

    // Resource ids, resolved once from the first profile/activity we see (0 = not found in this build).
    private static boolean resolved;
    private static int idHighlightsTray, idHighlightsRecycler;
    private static int idMusic;
    private static int idInterestsRow, idAfiContainer, idBusinessCategory;
    private static int idBannerItemIcon, idBannerRow, idProfileHeaderFixedList, idProfileHeaderContainer;

    /** Row type id of ITEM_TYPE_REEL_TRAY in the header binder group (-1 = not resolved). */
    private static volatile int reelTrayType = -1;
    /** True once the highlights row is removed at the binder level; the id-based hide is then skipped. */
    private static volatile boolean rowHooked;

    private static final String CACHE_HL = "ProfileHighlightsRow_v1";

    /**
     * Full install (IG 459/460+): the id-based scan for song/interests/banners plus the highlights
     * row removal at the header binder level. Highlights status "HideProfileHighlights" follows
     * the binder hook; the id-based hide is only a fallback when that hook is not found.
     */
    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        installScan(false);
        boolean ok = false;
        try {
            ok = installHighlightsRow(bridge, cl);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ highlights row: " + t);
        }
        if (ok) {
            FeatureStatusTracker.setHooked("HideProfileHighlights");
        } else {
            FeatureStatusTracker.setMissing("HideProfileHighlights",
                    "the profile header highlights row was not found in this Instagram version");
        }
    }

    public void install(ClassLoader cl) {
        installScan(true);
    }

    private void installScan(boolean highlightsStatus) {
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!anyOn()) return;
                    View decor = ((Activity) param.thisObject).getWindow().getDecorView();
                    if (!watched.add(decor)) return;
                    decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> scan(decor));
                    scan(decor);
                }
            });
            if (highlightsStatus) FeatureStatusTracker.setHooked("HideProfileHighlights");
            FeatureStatusTracker.setHooked("HideProfileSong");
            FeatureStatusTracker.setHooked("HideProfileInterests");
            FeatureStatusTracker.setHooked("HideProfileBanners");
            ModuleLog.line(TAG + "✅ installed");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    private static boolean highlightsOn() {
        return FeatureFlags.hideProfileHighlights || FeatureFlags.disableHighlights;
    }

    private static boolean anyOn() {
        return (highlightsOn() && !rowHooked) || FeatureFlags.hideProfileSong
                || FeatureFlags.hideProfileInterests
                || FeatureFlags.hideProfileBanners;
    }

    @SuppressLint("DiscouragedApi")
    private static void resolve(View decor) {
        if (resolved) return;
        try {
            String pkg = decor.getContext().getPackageName();
            android.content.res.Resources r = decor.getResources();
            idHighlightsTray = r.getIdentifier("highlights_tray", "id", pkg);
            idHighlightsRecycler = r.getIdentifier("highlights_reel_tray_recycler_view", "id", pkg);
            idMusic = r.getIdentifier("profile_header_music", "id", pkg);
            idInterestsRow = r.getIdentifier("interests_row", "id", pkg);
            idAfiContainer = r.getIdentifier("afi_view_container", "id", pkg);
            idBusinessCategory = r.getIdentifier("profile_header_business_category", "id", pkg);
            idBannerItemIcon = r.getIdentifier("profile_header_banner_item_icon", "id", pkg);
            idBannerRow = r.getIdentifier("banner_row", "id", pkg);
            idProfileHeaderFixedList = r.getIdentifier("profile_header_fixed_list", "id", pkg);
            idProfileHeaderContainer = r.getIdentifier("profile_header_container", "id", pkg);
            resolved = true;
        } catch (Throwable ignored) {}
    }

    private static void scan(View decor) {
        try {
            if (!anyOn()) return;
            resolve(decor);
            if (highlightsOn() && !rowHooked) {
                hideById(decor, idHighlightsTray);
                hideById(decor, idHighlightsRecycler);
            }
            if (FeatureFlags.hideProfileSong) {
                hideById(decor, idMusic);
            }
            if (FeatureFlags.hideProfileInterests) {
                hideById(decor, idInterestsRow);
                hideById(decor, idAfiContainer);
                hideById(decor, idBusinessCategory);
            }
            if (FeatureFlags.hideProfileBanners) {
                hideBanners(decor);
            }
        } catch (Throwable ignored) {}
    }

    private static void hideById(View root, int id) {
        if (id == 0) return;
        View v = root.findViewById(id);
        if (v != null && v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
    }

    /**
     * Hides every cross-app banner (Threads / Facebook / WhatsApp badge) in the header by collapsing
     * the parent row of each profile_header_banner_item_icon. Traversal is scoped to the profile
     * header subtree so it stays cheap, and each banner's own item container is hidden so a row with
     * several banners is cleared completely.
     */
    private static void hideBanners(View decor) {
        // Preferred: the whole cross-app banner row is a real view (banner_row) in modern builds.
        hideById(decor, idBannerRow);
        if (idBannerItemIcon == 0) return;
        View root = idProfileHeaderFixedList != 0 ? decor.findViewById(idProfileHeaderFixedList) : null;
        if (root == null && idProfileHeaderContainer != 0) root = decor.findViewById(idProfileHeaderContainer);
        if (root == null) root = decor;
        collectAndHide(root);
    }

    private static void collectAndHide(View v) {
        if (v.getId() == idBannerItemIcon) {
            View parent = (View) v.getParent();
            if (parent != null && parent.getVisibility() != View.GONE) parent.setVisibility(View.GONE);
            return;
        }
        if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) collectAndHide(g.getChildAt(i));
        }
    }

    // ---- Highlights row (IG 459/460) ------------------------------------------------------

    /**
     * The profile header is a binder group ("ProfileHeaderBinderGroup.bindView"; X.0AgA on 460,
     * X.0Aoq on 459). Its {@code buildRowViewTypes(collector, model, state)} adds one row type per
     * header part through an interface collector (X.0Gbk.ACb(int) on 460, X.0Ngq on 459). The row
     * ids come from the enum "ProfileHeaderBinderGroupItemType" (X.0AiA on 460, X.0Aqy on 459),
     * whose constant ITEM_TYPE_REEL_TRAY is the highlights tray (bound via highlights_tray).
     *
     * <p>When the option is on, the collector is wrapped in a proxy that drops that one row type,
     * so the tray is never created; Instagram already copes with a profile without the tray row
     * (it skips it itself for some profiles, and its tray controller null-checks highlights_tray).
     * Read on every header rebuild, so toggling applies the next time a profile is opened.
     */
    private static boolean installHighlightsRow(DexKitBridge bridge, ClassLoader cl) throws Throwable {
        String binderName = null, enumName = null;
        if (DexKitCache.isCacheValid()) {
            String c = DexKitCache.loadString(CACHE_HL);
            if (c != null && c.contains("|")) {
                String[] p = c.split("\\|");
                binderName = p[0];
                enumName = p[1];
            }
        }
        if (binderName == null) {
            for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                    .name("bindView").usingStrings("ProfileHeaderBinderGroup.bindView")))) {
                binderName = md.getClassName();
                break;
            }
            for (ClassData cd : DexKitQueryCache.findClass(bridge, FindClass.create().matcher(ClassMatcher.create()
                    .usingStrings("ITEM_TYPE_REEL_TRAY", "ITEM_TYPE_ACTION_BUTTONS")))) {
                enumName = cd.getName();
                break;
            }
            if (binderName == null || enumName == null) {
                ModuleLog.line(TAG + "❌ highlights row: binder=" + binderName + " enum=" + enumName);
                return false;
            }
            DexKitCache.saveString(CACHE_HL, binderName + "|" + enumName);
        }
        Class<?> binder = Class.forName(binderName, false, cl);
        Class<?> itemEnum = Class.forName(enumName, false, cl);
        reelTrayType = trayTypeOf(itemEnum);
        if (reelTrayType < 0) {
            ModuleLog.line(TAG + "❌ highlights row: ITEM_TYPE_REEL_TRAY id not readable in " + enumName);
            return false;
        }
        int n = 0;
        for (Method m : binder.getDeclaredMethods()) {
            if (!"buildRowViewTypes".equals(m.getName()) || Modifier.isStatic(m.getModifiers())) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 3 || !p[0].isInterface()) continue;
            final Class<?> collectorType = p[0];
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!highlightsOn()) return;
                    Object real = param.args[0];
                    if (real == null || Proxy.isProxyClass(real.getClass())) return;
                    param.args[0] = withoutTray(collectorType, real);
                }
            });
            n++;
        }
        if (n == 0) {
            ModuleLog.line(TAG + "❌ highlights row: buildRowViewTypes not found on " + binderName);
            return false;
        }
        rowHooked = true;
        ModuleLog.line(TAG + "✅ highlights row: " + binderName + ".buildRowViewTypes x" + n
                + ", tray type " + reelTrayType + " (" + enumName + ")");
        return true;
    }

    private static int trayTypeOf(Class<?> itemEnum) {
        Object[] constants = itemEnum.getEnumConstants();
        if (constants == null) return -1;
        for (Object c : constants) {
            if (!"ITEM_TYPE_REEL_TRAY".equals(((Enum<?>) c).name())) continue;
            for (Field f : itemEnum.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                try {
                    f.setAccessible(true);
                    return f.getInt(c);
                } catch (Throwable ignored) { }
            }
        }
        return -1;
    }

    /** A collector that forwards everything except adding the highlights tray row type. */
    private static Object withoutTray(Class<?> collectorType, Object real) {
        final int tray = reelTrayType;
        return Proxy.newProxyInstance(collectorType.getClassLoader(), new Class<?>[]{collectorType}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "equals": return proxy == args[0];
                    case "hashCode": return System.identityHashCode(proxy);
                    case "toString": return String.valueOf(real);
                    default: break;
                }
            }
            if (method.getReturnType() == void.class && args != null && args.length >= 1
                    && args[0] instanceof Integer i && i == tray) {
                return null;
            }
            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause() != null ? e.getCause() : e;
            }
        });
    }
}
