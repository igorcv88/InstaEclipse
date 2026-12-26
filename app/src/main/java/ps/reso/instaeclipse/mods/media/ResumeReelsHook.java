package ps.reso.instaeclipse.mods.media;

import android.os.Handler;
import android.os.Looper;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Resume Reels: leave the Reels tab (Home, DMs, ...) and come back, and the same reel goes on
 * from the same second. Also: a reel you watched part of starts where you left it when it is
 * played again (same media id) in this app session.
 *
 * <p>Player, ClipsVideoPlayer (459 X.0S71, 460 X.0T8P):
 * <ul>
 *   <li>prepare: the boolean method logging "ClipsVideoPlayer.prepareVideo autoPlayEnabled="
 *       (459 GjS, 460 GtQ), shape (?, Item, ?, ?, ?, float volume, int adapterPosition,
 *       int startMs, boolean x4). Arg 6 is the pager position (it is what the "pos=" debug line
 *       prints); arg 7 is the start time the controller (09FS / 09NU .A0L "preparePlayer") works
 *       out. The first version of this hook wrote the time into arg 6, so nothing ever seeked.</li>
 *   <li>pause: the only instance int(String) method (459 Gfg, 460 GpT), returns the position.</li>
 *   <li>release: the only instance void(String) method (459 Gqc, 460 H0l, "ClipsVideoPlayer.release").
 *       Leaving the Reels tab goes ClipsViewerFragment.onNavigatedAwayFromTab -> controller
 *       release-all (09NU.A1y) -> release on every player, usually WITHOUT a pause first, so the
 *       position has to be read here (Integer() getter, 459 Gh3, 460 Gqs).</li>
 * </ul>
 *
 * <p>Tab: ClipsViewerFragment (459 X.08YU, 460 X.095y) gets onNavigatedToTab /
 * onNavigatedAwayFromTab(Integer) forwarded from ClipsTabFragment (same method names, found from
 * the "ClipsTabFragment.onNavigatedToTab/AwayFromTab" trace strings). Its pager interface
 * (459 X.0Zlm, 460 X.0Pae) has Item current() (BYY / Bd3), Item at(int) (Ayu / B2i) and
 * post-scroll(Runnable, int, boolean) (HBk / HMK). On leave we remember the shown reel; on
 * return, if the pager shows another reel and ours is still in the list, we scroll back to it,
 * and the prepare hook puts it at the saved time. Tapping the tab while on it (reselect) and
 * pull-to-refresh do not go through these callbacks, so they stay stock.
 *
 * <p>Install: {@code new ResumeReelsHook().install(bridge, classLoader)}; status "ResumeReels".
 */
public class ResumeReelsHook {
    private static volatile boolean loggedSave, loggedStart, loggedLeft, loggedSame, loggedRestore, loggedLost, loggedSeek;

    private static final String TAG = "(InstaEclipse | ResumeReels) ";
    private static final String STATUS = "ResumeReels";
    private static final String PREPARE_LOG = "ClipsVideoPlayer.prepareVideo autoPlayEnabled=";
    private static final String SAVE_STATE_KEY = "ClipsViewerFragment.SAVED_VIEW_PAGER_OFFSET_STATE";
    private static final String NAV_TO_LOG = "ClipsTabFragment.onNavigatedToTab";
    private static final String NAV_AWAY_LOG = "ClipsTabFragment.onNavigatedAwayFromTab";
    private static final String CACHE_KEY = "ResumeReels_prepare";
    private static final String CACHE_SAVE = "ResumeReels_viewerSave";
    private static final String CACHE_TO = "ResumeReels_navTo";
    private static final String CACHE_AWAY = "ResumeReels_navAway";
    /** How many pager rows to search for the reel we left. */
    private static final int MAX_SCAN = 300;
    /** Retries after coming back: the list can still be filling in when the tab shows. */
    private static final long[] RETRY_MS = {0, 400, 1200};

    static final ReelResumeStore STORE = new ReelResumeStore(200);

    /** Reel shown when the Reels tab was left; cleared once handled on the way back. */
    private static volatile String leftReelId;

    private Method getId;
    private Class<?> itemType;
    // pager interface pieces, resolved on first use from the viewer fragment
    private volatile Field pagerField;
    private volatile Method pagerCurrent, pagerAt, pagerPostScroll;
    private volatile boolean pagerResolved;

    public void install(DexKitBridge bridge, ClassLoader cl) {
        try {
            Method prepare = method(bridge, cl, CACHE_KEY, MethodMatcher.create()
                    .returnType("boolean").usingStrings(PREPARE_LOG), null);
            if (prepare == null) {
                FeatureStatusTracker.setMissing(STATUS, "Reels player prepare not found");
                ModuleLog.line(TAG + "❌ prepareVideo not found (or not unique)");
                return;
            }
            Class<?>[] pp = prepare.getParameterTypes();
            if (pp.length < 8 || pp[5] != float.class || pp[6] != int.class || pp[7] != int.class) {
                FeatureStatusTracker.setMissing(STATUS, "Reels player prepare has a new shape");
                ModuleLog.line(TAG + "❌ prepareVideo shape changed: " + prepare);
                return;
            }
            Class<?> player = prepare.getDeclaringClass();
            itemType = pp[1];
            getId = itemType.getMethod("getId");
            if (getId.getReturnType() != String.class) {
                FeatureStatusTracker.setMissing(STATUS, "reel item has no String getId()");
                return;
            }
            getId.setAccessible(true);

            Method pause = null, release = null, position = null;
            int np = 0, nr = 0, npos = 0;
            for (Method m : player.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.isSynthetic()) continue;
                Class<?>[] p = m.getParameterTypes();
                Class<?> r = m.getReturnType();
                if (p.length == 1 && p[0] == String.class && r == int.class) { pause = m; np++; }
                else if (p.length == 1 && p[0] == String.class && r == void.class) { release = m; nr++; }
                else if (p.length == 0 && r == Integer.class) { position = m; npos++; }
            }
            Field item = null;
            int nf = 0;
            for (Field f : player.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == itemType) { item = f; nf++; }
            }
            if (np != 1 || nr != 1 || npos != 1 || nf != 1) {
                String why = "pause=" + np + ", release=" + nr + ", position=" + npos + ", item=" + nf;
                FeatureStatusTracker.setMissing(STATUS, "Reels player pieces not unique (" + why + ")");
                ModuleLog.line(TAG + "❌ player pieces not unique (" + why + ")");
                return;
            }
            item.setAccessible(true);
            pause.setAccessible(true);
            release.setAccessible(true);
            position.setAccessible(true);
            prepare.setAccessible(true);
            final Field itemField = item;
            final Method positionGetter = position;

            // Pause: the return value is where it stopped.
            XposedBridge.hookMethod(pause, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!FeatureFlags.resumeReels) return;
                    if (param.getResult() instanceof Integer pos) save(itemField, param.thisObject, pos, "pause");
                }
            });
            // Release: leaving the tab releases every player without a pause, read the time first.
            XposedBridge.hookMethod(release, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!FeatureFlags.resumeReels) return;
                    try {
                        if (positionGetter.invoke(param.thisObject) instanceof Integer pos) {
                            save(itemField, param.thisObject, pos, "release " + param.args[0]);
                        }
                    } catch (Throwable ignored) { }
                }
            });
            // Prepare: arg 7 is the start time. Only fill it when Instagram starts from 0.
            XposedBridge.hookMethod(prepare, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!FeatureFlags.resumeReels || !(param.args[7] instanceof Integer start) || start != 0) return;
                    Object reel = param.args[1];
                    if (reel == null) return;
                    try {
                        int pos = STORE.get((String) getId.invoke(reel));
                        if (pos > 0) {
                            param.args[7] = pos;
                            if (!loggedStart) {
                                loggedStart = true;
                                FeatureStatusTracker.setRuntimeObserved(STATUS);
                                ModuleLog.line(TAG + "reel resumed at " + pos + " ms");
                            }
                        }
                    } catch (Throwable ignored) { }
                }
            });
            // The player drops the start time on IG 459/460 (it plays from 0 even when Instagram
            // itself passes where you were), so after a prepare with a start time, seek there the
            // way Instagram's own controller does (player.<video>.seek(ms, false, true)).
            final Field videoField = seekHolder(player);
            final Method seek = videoField == null ? null : seekMethod(videoField.getType());
            if (seek != null) {
                XposedBridge.hookMethod(prepare, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                        if (!FeatureFlags.resumeReels || !(param.args[7] instanceof Integer start)
                                || start < ReelResumeStore.MIN_POSITION_MS) return;
                        final Object p = param.thisObject;
                        final Object reel = param.args[1];
                        Handler h = new Handler(Looper.getMainLooper());
                        for (long d : SEEK_CHECK_MS) h.postDelayed(() -> seekIfBehind(p, reel, start, itemField, videoField, seek, positionGetter), d);
                    }
                });
            } else {
                ModuleLog.line(TAG + "⚠️ no seek on the Reels player, only the start time is handed in");
            }
            ModuleLog.line(TAG + "✅ hooked " + player.getName() + " prepare=" + prepare.getName()
                    + " pause=" + pause.getName() + " release=" + release.getName() + " position=" + position.getName() + " seek=" + (seek == null ? "none" : videoField.getName() + "." + seek.getName()));

            installTabHooks(bridge, cl);
            if (ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG && "1".equals(sysProp("debug.ie.reeltrace"))) {
                trace(player);
                // where the player really is shortly after a prepare (does the start time stick?)
                XposedBridge.hookMethod(prepare, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object p = param.thisObject;
                        Handler h = new Handler(Looper.getMainLooper());
                        for (int d : new int[]{700, 2000}) h.postDelayed(() -> {
                            try { ModuleLog.line(TAG + "trace +" + d + "ms position " + positionGetter.invoke(p)); } catch (Throwable ignored) { }
                        }, d);
                    }
                });
            }
            FeatureStatusTracker.setHooked("ResumeReels");
        } catch (Throwable t) {
            FeatureStatusTracker.setBroken(STATUS, String.valueOf(t));
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    /** Checks after a prepare: the player needs a moment before it takes a seek. */
    private static final long[] SEEK_CHECK_MS = {500, 1200};

    private static void seekIfBehind(Object player, Object reel, int target, Field itemField, Field videoField,
                                     Method seek, Method positionGetter) {
        try {
            if (itemField.get(player) != reel) return;            // the player moved on to another reel
            Object video = videoField.get(player);
            if (video == null) return;
            Object pos = positionGetter.invoke(player);
            if (!(pos instanceof Integer cur) || cur < 0 || cur >= target - 1000) return;   // already there
            seek.invoke(video, target, false, true);
            if (!loggedSeek) { loggedSeek = true; ModuleLog.line(TAG + "seeked reel from " + cur + " to " + target + " ms"); }
        } catch (Throwable ignored) { }
    }

    /** The player's video field: the one whose type has exactly one void (int, boolean, boolean) method. */
    private static Field seekHolder(Class<?> player) {
        Field found = null;
        for (Field f : player.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || f.getType().getName().startsWith("java.")) continue;
            if (seekMethod(f.getType()) == null) continue;
            if (found != null) return null;
            found = f;
        }
        if (found != null) found.setAccessible(true);
        return found;
    }

    private static Method seekMethod(Class<?> type) {
        Method found = null;
        try {
            for (Method m : type.getMethods()) {
                Class<?>[] p = m.getParameterTypes();
                if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class || p.length != 3
                        || p[0] != int.class || p[1] != boolean.class || p[2] != boolean.class) continue;
                if (found != null) return null;
                found = m;
            }
        } catch (Throwable t) {
            return null;
        }
        if (found != null) found.setAccessible(true);
        return found;
    }

    private static String sysProp(String key) {
        return ps.reso.instaeclipse.Xposed.Module.debugProp(key); // test builds only
    }

    /** Test builds: "setprop debug.ie.reeltrace 1" logs every Reels player call with its simple args. */
    private static void trace(Class<?> player) {
        for (Method m : player.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || Modifier.isAbstract(m.getModifiers())) continue;
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        StringBuilder b = new StringBuilder(TAG + "trace " + m.getName() + "(");
                        for (Object a : param.args) {
                            if (a == null || a instanceof Number || a instanceof Boolean || a instanceof String) b.append(a);
                            else b.append(a.getClass().getSimpleName());
                            b.append(',');
                        }
                        b.append(") -> ").append(param.getResult() instanceof Number || param.getResult() instanceof Boolean
                                ? param.getResult() : "");
                        ModuleLog.line(b.toString());
                    }
                });
            } catch (Throwable ignored) { }
        }
    }

    private void save(Field itemField, Object player, int pos, String why) {
        // Under a second is a reel that barely started (or a player that was not seeked yet):
        // keep what we had rather than forget it.
        if (pos < ReelResumeStore.MIN_POSITION_MS) return;
        try {
            Object reel = itemField.get(player);
            if (reel == null) return;
            STORE.save((String) getId.invoke(reel), pos);
            if (!loggedSave) { loggedSave = true; ModuleLog.line(TAG + "saved reel " + pos + " ms (" + why + ")"); }
        } catch (Throwable ignored) { }
    }

    // ── Reels tab: come back to the reel you left ────────────────────────────

    private void installTabHooks(DexKitBridge bridge, ClassLoader cl) {
        try {
            Method onSave = method(bridge, cl, CACHE_SAVE, MethodMatcher.create()
                    .name("onSaveInstanceState").usingStrings(SAVE_STATE_KEY), null);
            if (onSave == null) {
                ModuleLog.line(TAG + "❌ Reels viewer fragment not found, tab return keeps stock order (time resume still works)");
                return;
            }
            Class<?> viewer = onSave.getDeclaringClass();
            Method navTo = method(bridge, cl, CACHE_TO, MethodMatcher.create().usingStrings(NAV_TO_LOG), viewer);
            Method navAway = method(bridge, cl, CACHE_AWAY, MethodMatcher.create().usingStrings(NAV_AWAY_LOG), viewer);
            if (navTo == null || navAway == null) {
                ModuleLog.line(TAG + "❌ Reels tab enter/leave callbacks not found on " + viewer.getName()
                        + " (to=" + navTo + ", away=" + navAway + ")");
                return;
            }
            XposedBridge.hookMethod(navAway, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    if (!FeatureFlags.resumeReels) { leftReelId = null; return; }
                    String id = currentId(param.thisObject);
                    leftReelId = id;
                    if (id != null && !loggedLeft) { loggedLeft = true; ModuleLog.line(TAG + "left the Reels tab on a reel, will come back to it"); }
                }
            });
            XposedBridge.hookMethod(navTo, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) { JitGuard.tick(param.method);
                    String target = leftReelId;
                    if (!FeatureFlags.resumeReels || target == null) return;
                    restore(param.thisObject, target, 0);
                }
            });
            ModuleLog.line(TAG + "✅ tab hooks " + viewer.getName() + "." + navAway.getName() + " / " + navTo.getName());
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ tab hooks: " + t);
        }
    }

    private void restore(Object fragment, String target, int attempt) {
        try {
            if (target != leftReelId) return; // left again / handled meanwhile
            Object pager = pager(fragment);
            if (pager == null) { leftReelId = null; return; }
            Object cur = pagerCurrent.invoke(pager);
            if (cur != null && target.equals(getId.invoke(cur))) {
                leftReelId = null;
                if (!loggedSame) { loggedSame = true; ModuleLog.line(TAG + "same reel still shown on return, no scroll needed"); }
                return;
            }
            int found = -1;
            for (int i = 0; i < MAX_SCAN; i++) {
                Object it;
                try { it = pagerAt.invoke(pager, i); } catch (Throwable end) { break; }
                if (it == null) break;
                if (target.equals(getId.invoke(it))) { found = i; break; }
            }
            if (found >= 0) {
                leftReelId = null;
                pagerPostScroll.invoke(pager, null, found, false);
                if (!loggedRestore) { loggedRestore = true; ModuleLog.line(TAG + "restored adapter position " + found); }
                return;
            }
            if (attempt + 1 < RETRY_MS.length) {
                final int next = attempt + 1;
                new Handler(Looper.getMainLooper()).postDelayed(() -> restore(fragment, target, next),
                        RETRY_MS[next] - RETRY_MS[attempt]);
                return;
            }
            leftReelId = null;
            if (!loggedLost) { loggedLost = true; ModuleLog.line(TAG + "reel you left is no longer in the Reels list (Instagram loaded a new one)"); }
        } catch (Throwable t) {
            leftReelId = null;
            ModuleLog.error(TAG + "restore failed: " + t);
        }
    }

    private String currentId(Object fragment) {
        try {
            Object pager = pager(fragment);
            if (pager == null) return null;
            Object cur = pagerCurrent.invoke(pager);
            return cur == null ? null : (String) getId.invoke(cur);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The viewer's pager: the field whose interface type has exactly one Item(), one Item(int)
     * and one void(Runnable, int, boolean).
     */
    private Object pager(Object fragment) throws IllegalAccessException {
        if (!pagerResolved) {
            synchronized (this) {
                if (!pagerResolved) {
                    resolvePager(fragment.getClass());
                    pagerResolved = true;
                    if (pagerField == null) ModuleLog.line(TAG + "❌ Reels pager not found on " + fragment.getClass().getName());
                }
            }
        }
        Field f = pagerField;
        return f == null ? null : f.get(fragment);
    }

    private void resolvePager(Class<?> c) {
        for (; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                Class<?> t = f.getType();
                if (Modifier.isStatic(f.getModifiers()) || !t.isInterface()) continue;
                Method cur = null, at = null, post = null;
                int nc = 0, na = 0, np = 0;
                for (Method m : t.getDeclaredMethods()) {
                    if (Modifier.isStatic(m.getModifiers())) continue;
                    Class<?>[] p = m.getParameterTypes();
                    Class<?> r = m.getReturnType();
                    if (r == itemType && p.length == 0) { cur = m; nc++; }
                    else if (r == itemType && p.length == 1 && p[0] == int.class) { at = m; na++; }
                    else if (r == void.class && p.length == 3 && p[0] == Runnable.class
                            && p[1] == int.class && p[2] == boolean.class) { post = m; np++; }
                }
                if (nc == 1 && na == 1 && np == 1) {
                    f.setAccessible(true);
                    cur.setAccessible(true);
                    at.setAccessible(true);
                    post.setAccessible(true);
                    pagerCurrent = cur;
                    pagerAt = at;
                    pagerPostScroll = post;
                    pagerField = f;
                    ModuleLog.line(TAG + "pager " + t.getName() + " current=" + cur.getName()
                            + " at=" + at.getName() + " scroll=" + post.getName());
                    return;
                }
            }
        }
    }

    /**
     * One method from the cache or DexKit. With {@code onClass} set, the DexKit hit (on another
     * class) only gives the name: the method returned is the same-name, same-params one declared
     * on {@code onClass}.
     */
    private static Method method(DexKitBridge bridge, ClassLoader cl, String key, MethodMatcher matcher, Class<?> onClass) {
        Method m = DexKitCache.isCacheValid() ? DexKitCache.loadMethod(key, cl) : null;
        if (m != null && (onClass == null || m.getDeclaringClass() == onClass)) return m;
        if (bridge == null) return null;
        List<MethodData> found = DexKitQueryCache.findMethod(bridge, FindMethod.create().matcher(matcher));
        if (found == null || found.size() != 1) {
            ModuleLog.line(TAG + key + ": expected 1 match, found " + (found == null ? "none (search failed)" : found.size()));
            return null;
        }
        try {
            m = found.get(0).getMethodInstance(cl);
            if (onClass != null) m = onClass.getDeclaredMethod(m.getName(), m.getParameterTypes());
        } catch (Throwable t) {
            ModuleLog.error(TAG + key + ": " + t);
            return null;
        }
        DexKitCache.saveMethod(key, m);
        return m;
    }
}
