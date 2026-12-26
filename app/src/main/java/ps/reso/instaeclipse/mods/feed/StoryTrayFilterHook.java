package ps.reso.instaeclipse.mods.feed;

import android.content.Context;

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
import ps.reso.instaeclipse.utils.core.IgModels;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Story tray filter: drops tray items by reel type (ads, suggested, live, ...) and by whether the
 * owner is verified. Your own story is always kept.
 *
 * <p>Two layers, both on the data, never on views:
 * <ol>
 *   <li>The tray response merge: ReelStore's static synchronized merge, the only method using
 *       {@code "ReelStore.maybeAddNewTrayReelResponseItemIntfs"} (459 X.04qd.A0M, 460 X.04sg.A0H;
 *       params (…, User me, …, ReelStore, String, List&lt;ReelResponseItemIntf&gt;,
 *       List&lt;StoryTraySignal&gt;, boolean, boolean)). The first List is replaced by a filtered
 *       copy, so dropped items never become reels.</li>
 *   <li>The tray reads: {@link ps.reso.instaeclipse.mods.ghost.StoryTrayOrderHook} hands every
 *       tray list ReelStore gives out to {@link #filterReels}. Each reel keeps its response item
 *       in a field (460 X.04so.A0U), so reels already in the store when the option is turned on
 *       (or added by another path) go too, and turning it off brings them back at once.</li>
 * </ol>
 * The item's reel type is the interface's no-arg enum getter whose values include "ads_reel"
 * (459 D2c -> X.01nU, 460 D7y -> X.01iY; toString() is the server value). Its owner is the no-arg
 * getter returning the merge's User type (459 Dnt, 460 Dtx).
 *
 * <p>Verified state: the User's generic accessor (459 X.02gl.Bu2, 460 X.02hA.Bym, the only public
 * {@code Object(int)}) switches on the JSON name's hashCode and, for "is_verified", returns its
 * backing dict's Boolean (459 X.02fg.A4e, 460 X.02fu.A4e); Instagram itself reads it the same way
 * ({@code Cn5(hash) == TRUE}). The tray's user dicts can come without that key, so the value is
 * null there; then the reel's own story items' users are tried, then the last value seen for that
 * user id. Unknown stays null so nobody is hidden by mistake.
 */
public final class StoryTrayFilterHook {

    private static final String TAG = "(InstaEclipse | StoryFilter) ";
    public static final String STATUS = "StoryTrayFilter";
    private static final String ANCHOR = "ReelStore.maybeAddNewTrayReelResponseItemIntfs";
    private static final String INTF = "com.instagram.model.reels.ReelResponseItemIntf";
    private static final String CACHE_KEY = "StoryTrayFilter_v1";

    private static volatile Class<?> intf;
    private static volatile Method reelTypeGetter;
    private static volatile Method userGetter;
    private static volatile Class<?> userType;
    private static volatile Method userBooleanByHash;
    private static volatile boolean userBooleanSearched;
    private static final Map<Class<?>, Field> ITEM_FIELDS = new ConcurrentHashMap<>();
    private static final Set<Class<?>> NO_ITEM_FIELD = ConcurrentHashMap.newKeySet();
    private static final int IS_VERIFIED = "is_verified".hashCode();

    private static volatile String parsedTypesCsv, parsedUsersCsv;
    private static volatile Set<String> parsedTypes = java.util.Collections.emptySet();
    private static volatile Set<String> parsedUsers = java.util.Collections.emptySet();
    private static volatile boolean loggedDrop;
    /** Last known verified state per user id (from any tray read), for users read without it. */
    private static final Map<String, Boolean> KNOWN_VERIFIED = new ConcurrentHashMap<>();
    private static final int KNOWN_MAX = 4000;
    private static final Map<Class<?>, Object> ITEMS_GETTERS = new ConcurrentHashMap<>();
    /** 0 = not logged, 1 = logged a batch with nothing known, 2 = logged a batch with values. */
    private static volatile int loggedVerified;

    /** Per-list tally of the verified reads, for the once-only log line. */
    private static final class Tally {
        int verified, unverified, unknown;
        String how;
        String userInfo;

        void add(Boolean v, String via) {
            if (v == null) { unknown++; return; }
            if (v) verified++; else unverified++;
            if (how == null) how = via;
            else if (!how.contains(via)) how = how + "+" + via;
        }
    }

    public void install(DexKitBridge bridge, ClassLoader cl, Context context) {
        try {
            if (!ensureIntf(cl)) {
                FeatureStatusTracker.setMissing(STATUS, "the story tray item model was not found in this Instagram version");
                return;
            }
            List<Method> found = DexKitCache.methods(CACHE_KEY, cl, () -> resolve(bridge, cl));
            if (found == null || found.isEmpty()) {
                ModuleLog.line(TAG + "❌ tray merge not found (tray reads may still filter)");
                FeatureStatusTracker.setMissing(STATUS, "the story tray merge was not found in this Instagram version");
                return;
            }
            Method merge = found.get(0);
            Class<?>[] p = merge.getParameterTypes();
            int listIdx = -1;
            for (int i = 0; i < p.length; i++) if (p[i] == List.class) { listIdx = i; break; }
            if (listIdx < 0 || p.length < 2) {
                ModuleLog.line(TAG + "❌ tray merge shape changed");
                return;
            }
            resolveGetters(p[1]);
            final int idx = listIdx;
            XposedBridge.hookMethod(merge, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    JitGuard.tick(param.method);
                    if (!active()) return;
                    if (!(param.args[idx] instanceof List<?> items) || items.isEmpty()) return;
                    String me = ownId(param.args[1]);
                    List<Object> kept = new ArrayList<>(items.size());
                    int dropped = 0;
                    Tally tally = new Tally();
                    for (Object item : items) {
                        if (hideItem(item, me, tally)) dropped++;
                        else kept.add(item);
                    }
                    logVerified("merge", tally);
                    if (dropped > 0) {
                        param.args[idx] = kept;
                        logDrop("merge", dropped);
                    }
                }
            });
            FeatureStatusTracker.setHooked("StoryTrayFilter");
            ModuleLog.line(TAG + "✅ merge " + merge.getDeclaringClass().getName() + "." + merge.getName()
                    + " type=" + (reelTypeGetter != null ? reelTypeGetter.getName() : "accessor")
                    + " user=" + (userGetter != null ? userGetter.getName() : "accessor"));
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    /** Called by StoryTrayOrderHook once its tray read hooks are in place. */
    public static void onTrayReadsHooked(ClassLoader cl) {
        if (ensureIntf(cl)) FeatureStatusTracker.setHooked("StoryTrayFilter");
    }

    private static List<Method> resolve(DexKitBridge bridge, ClassLoader cl) {
        List<Method> out = new ArrayList<>();
        Method target = null;
        int n = 0;
        for (MethodData md : DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(MethodMatcher.create()
                .returnType("void").usingStrings(ANCHOR)))) {
            if (!md.isMethod()) continue;
            Method m;
            try {
                m = md.getMethodInstance(cl);
            } catch (Throwable t) {
                continue;
            }
            if (!Modifier.isStatic(m.getModifiers())) continue;
            Class<?>[] p = m.getParameterTypes();
            boolean hasList = false;
            for (Class<?> c : p) if (c == List.class) hasList = true;
            if (!hasList || p.length < 2) continue;
            target = m;
            n++;
        }
        if (n != 1) {
            ModuleLog.line(TAG + "expected 1 tray merge, found " + n);
            return out;
        }
        out.add(target);
        return out;
    }

    private static boolean ensureIntf(ClassLoader cl) {
        if (intf != null) return true;
        try {
            intf = Class.forName(INTF, false, cl);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The interface's reel type (enum with "ads_reel") and owner (returns {@code user}) getters. */
    private static volatile boolean gettersTried;

    private static synchronized void resolveGetters(Class<?> user) {
        if (intf == null) return;
        if (gettersTried && (user == null || userType != null)) return;
        gettersTried = true;
        Method type = null, owner = null;
        int nt = 0, nu = 0;
        for (Method m : intf.getMethods()) {
            if (m.getParameterTypes().length != 0 || Modifier.isStatic(m.getModifiers())) continue;
            Class<?> r = m.getReturnType();
            if (r.isEnum() && hasConstant(r, "ads_reel")) { type = m; nt++; }
            else if (user != null && r == user) { owner = m; nu++; }
        }
        if (reelTypeGetter == null) reelTypeGetter = nt == 1 ? type : null;
        if (user != null) {
            userGetter = nu == 1 ? owner : null;
            userType = user;
        }
    }

    /** One of the enum's server values ({@code toString()}) or names is {@code value}. */
    static boolean hasConstant(Class<?> e, String value) {
        Object[] cs;
        try {
            cs = e.getEnumConstants();
        } catch (Throwable t) {
            return false;
        }
        if (cs == null) return false;
        for (Object c : cs) {
            try {
                if (value.equals(String.valueOf(c)) || value.equalsIgnoreCase(((Enum<?>) c).name())) return true;
            } catch (Throwable ignored) {
                // this constant's toString() failed; keep checking the others
            }
        }
        return false;
    }

    // ---- decisions ------------------------------------------------------------------------

    /** The option is on and something is selected. */
    public static boolean active() {
        if (!FeatureFlags.filterStoryTray) return false;
        parse();
        return !StoryTrayFilter.isNoop(parsedTypes, parsedUsers);
    }

    private static void parse() {
        String t = FeatureFlags.storyFilterTypes, u = FeatureFlags.storyFilterUsers;
        if (t != parsedTypesCsv) {
            parsedTypes = StoryTrayFilter.parseCsv(t);
            parsedTypesCsv = t;
        }
        if (u != parsedUsersCsv) {
            parsedUsers = StoryTrayFilter.parseCsv(u);
            parsedUsersCsv = u;
        }
    }

    /**
     * A copy of the tray without the filtered reels, or null when nothing is dropped. Reels for
     * which {@code isOwn} is true, unknown objects and reels without a response item stay.
     */
    public static List<Object> filterReels(List<?> reels, java.util.function.Predicate<Object> isOwn) {
        if (reels == null || reels.isEmpty() || !active() || intf == null) return null;
        if (!gettersTried) resolveGetters(null);
        ArrayList<Object> out = new ArrayList<>(reels.size());
        int dropped = 0;
        Tally tally = new Tally();
        for (Object reel : reels) {
            boolean hide = false;
            try {
                if (reel != null && !isOwn.test(reel)) {
                    Object item = itemOf(reel);
                    if (item != null) hide = hideItem(item, null, tally);
                }
            } catch (Throwable ignored) {
            }
            if (hide) dropped++;
            else out.add(reel);
        }
        logVerified("tray", tally);
        if (dropped == 0) return null;
        logDrop("tray", dropped);
        return out;
    }

    private static boolean hideItem(Object item, String me, Tally tally) {
        try {
            if (item == null || intf == null || !intf.isInstance(item)) return false;
            Object user = userOf(item);
            String id = userId(user);
            if (me != null && me.equals(id)) return false;
            String type = reelType(item);
            Boolean verified = parsedUsers.isEmpty() ? null : verified(item, user, id, tally);
            return StoryTrayFilter.hide(type, verified, parsedTypes, parsedUsers);
        } catch (Throwable t) {
            return false;
        }
    }

    /** The reel's ReelResponseItemIntf field (cached per reel class). */
    private static Object itemOf(Object reel) throws IllegalAccessException {
        Class<?> c = reel.getClass();
        Field f = ITEM_FIELDS.get(c);
        if (f == null) {
            if (NO_ITEM_FIELD.contains(c)) return null;
            for (Class<?> k = c; k != null && k != Object.class && f == null; k = k.getSuperclass()) {
                for (Field field : k.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    if (field.getType() == intf || (intf.isAssignableFrom(field.getType()) && field.getType().isInterface())) {
                        field.setAccessible(true);
                        f = field;
                        break;
                    }
                }
            }
            if (f == null) {
                NO_ITEM_FIELD.add(c);
                ModuleLog.line(TAG + "no response item field on " + c.getName());
                return null;
            }
            ITEM_FIELDS.put(c, f);
        }
        return f.get(reel);
    }

    private static String reelType(Object item) {
        try {
            Method g = reelTypeGetter;
            if (g != null) {
                Object v = g.invoke(item);
                if (v != null) return String.valueOf(v);
            }
        } catch (Throwable ignored) {
        }
        return IgModels.readString(item, "reel_type");
    }

    private static Object userOf(Object item) {
        try {
            Method g = userGetter;
            if (g != null) return g.invoke(item);
        } catch (Throwable ignored) {
        }
        Object u = IgModels.read(item, "user");
        if (u != null && userType == null) resolveGetters(u.getClass());
        return u;
    }

    /**
     * The tray owner's verified state, or null when nothing says. In order: the user's own
     * is_verified, the users of the reel's story items (full media users), the last value seen
     * for this user id.
     */
    private static Boolean verified(Object item, Object user, String id, Tally tally) {
        if (tally.userInfo == null && user != null) tally.userInfo = describeUser(user);
        Boolean v = userVerified(user);
        String via = "user";
        if (v == null) {
            v = storyItemsVerified(item, user);
            via = "story items";
        }
        if (v != null) {
            if (id != null) {
                if (KNOWN_VERIFIED.size() > KNOWN_MAX) KNOWN_VERIFIED.clear();
                KNOWN_VERIFIED.put(id, v);
            }
        } else if (id != null) {
            v = KNOWN_VERIFIED.get(id);
            via = "remembered";
        }
        tally.add(v, via);
        return v;
    }

    /** is_verified on one User model: the generic accessor, else the (int) -> Boolean twin. */
    private static Boolean userVerified(Object user) {
        if (user == null) return null;
        Boolean v = IgModels.readBoolean(user, "is_verified");
        if (v != null) return v;
        Method m = userBooleanAccessor(user.getClass());
        if (m == null) return null;
        try {
            Object r = m.invoke(user, IS_VERIFIED);
            return r instanceof Boolean b ? b : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** is_verified of the first story item users that carry it (tray items may embed media). */
    private static Boolean storyItemsVerified(Object item, Object owner) {
        List<?> media = IgModels.readList(item, "items");
        if (media == null) {
            Method g = itemsGetter(item.getClass());
            if (g != null) {
                try {
                    if (g.invoke(item) instanceof List<?> l) media = l;
                } catch (Throwable ignored) {
                    // getter failed; treat as no items
                }
            }
        }
        if (media == null || media.isEmpty()) return null;
        int n = Math.min(media.size(), 3);
        for (int i = 0; i < n; i++) {
            Object u = IgModels.read(media.get(i), "user");
            if (u == null || u == owner) continue;
            Boolean v = userVerified(u);
            if (v != null) return v;
        }
        return null;
    }

    /** The item's no-arg {@code List getItems()} (kept unobfuscated on 459/460), cached per class. */
    private static Method itemsGetter(Class<?> c) {
        Object v = ITEMS_GETTERS.get(c);
        if (v == null) {
            Method m = null;
            try {
                m = c.getMethod("getItems");
                if (!List.class.isAssignableFrom(m.getReturnType())) m = null;
            } catch (Throwable ignored) {
                // not on this build
            }
            v = m != null ? m : Boolean.FALSE;
            ITEMS_GETTERS.put(c, v);
        }
        return v instanceof Method m ? m : null;
    }

    private static String describeUser(Object user) {
        Method m = IgModels.accessor(user.getClass());
        return user.getClass().getName() + "." + (m != null ? m.getName() : "(no accessor)");
    }

    /**
     * Once-only proof of the verified reads: the first list read with the user filter on, and
     * once more the first time a list has known values if the first one had none.
     */
    private static void logVerified(String where, Tally t) {
        int m = t.verified + t.unverified + t.unknown;
        if (m == 0 || loggedVerified == 2) return;
        boolean known = t.verified + t.unverified > 0;
        if (loggedVerified == 1 && !known) return;
        loggedVerified = known ? 2 : 1;
        ModuleLog.line(TAG + "tray verified via " + (t.how != null ? t.how : "nothing") + ": "
                + t.verified + " verified of " + m + " (" + t.unverified + " not, " + t.unknown
                + " unknown) at " + where + " user=" + t.userInfo + " filter=" + parsedUsers);
    }

    /** The user's only public (int) -> Boolean method: the Pando boolean field read by hash. */
    private static Method userBooleanAccessor(Class<?> c) {
        if (userBooleanSearched) return userBooleanByHash;
        synchronized (StoryTrayFilterHook.class) {
            if (userBooleanSearched) return userBooleanByHash;
            Method pick = null;
            int n = 0;
            for (Method m : c.getMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != Boolean.class) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 1 && p[0] == int.class) { pick = m; n++; }
            }
            userBooleanByHash = n == 1 ? pick : null;
            userBooleanSearched = true;
            return userBooleanByHash;
        }
    }

    /** The logged-in account id: the merge's own-user argument, else the module's tracked id. */
    private static String ownId(Object me) {
        String id = userId(me);
        if (id != null) return id;
        try {
            return ps.reso.instaeclipse.mods.ui.ProfileSpoofHook.selfId();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String userId(Object user) {
        if (user == null) return null;
        String id = IgModels.readString(user, "pk");
        if (id == null) id = IgModels.readString(user, "id");
        if (id == null) id = IgModels.readString(user, "strong_id__");
        if (id == null) {
            try {
                id = ps.reso.instaeclipse.mods.ui.ProfileSpoofHook.idOf(user);
            } catch (Throwable ignored) {
            }
        }
        return id;
    }

    private static void logDrop(String where, int n) {
        if (loggedDrop) return;
        loggedDrop = true;
        ModuleLog.line(TAG + "dropped " + n + " tray item(s) at " + where
                + " types=" + parsedTypes + " users=" + parsedUsers);
    }
}
