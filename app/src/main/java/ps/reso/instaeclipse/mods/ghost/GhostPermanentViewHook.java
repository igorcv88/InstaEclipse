package ps.reso.instaeclipse.mods.ghost;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import ps.reso.instaeclipse.xposedcompat.XC_MethodHook;
import ps.reso.instaeclipse.xposedcompat.XposedBridge;
import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;

/**
 * Makes view-once and view-twice (replayable) media behave like permanent media.
 *
 * IG parses the server's JSON "view_mode" field in unsafeParseFromJson (class X/1Ui in build 423)
 * and stores it as a plain String on the media model. Values:
 *   "once"       — view once (disappears after one open)
 *   "replayable" — view twice (one extra replay allowed)
 *   "permanent"  — normal media, always accessible
 * Hook the parser after it runs and replace any non-permanent view_mode with "permanent".
 *
 * DexKit fingerprint: method using both "archived_media_timestamp" AND "view_mode" with exactly 1
 * parameter (the JSON reader); the companion serializer in the same class has 2 parameters.
 */
public class GhostPermanentViewHook {

    // Rewrite view_mode to "permanent" for both once and twice so IG shows the media as re-viewable.
    // IG's re-viewable/no-consume path needs the value to be EXACTLY "permanent" — any other marker
    // makes view-twice consume again — so the original once-vs-twice type can't ride in view_mode. It
    // is carried to the render side via ORIGINAL_BY_KEY, keyed by an id/timestamp long on the media
    // model that the DM render props (0E4S) also expose; ViewOnceBadgeHook reads it there to redraw
    // IG's native once-vs-twice corner badge.
    public static final String PERMANENT = "permanent";
    public static final java.util.Map<Long, String> ORIGINAL_BY_KEY =
            new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Original mode per rewritten model object (454: the visual-media model {@code X.02jG}, which
     * is {@code X.01hK.A0J}). The media library reads it so a rewritten "permanent" never hides a
     * view-once item. Weak keys: an entry lives only as long as Instagram's own model.
     */
    public static final java.util.Map<Object, String> ORIGINAL_BY_OBJECT =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * The rewrite is what keeps the media URLs on once/twice models, so the library can save them.
     * It depends only on its own toggle: receipt settings (Hide View Once Seen, Seen After Keep)
     * decide when the sender is told, never whether the copy exists.
     */
    public static boolean rewriteActive() { return FeatureFlags.permanentViewMode; }

    /** The original mode of a model this hook rewrote, or null. */
    public static String originalMode(Object model) {
        return model == null ? null : ORIGINAL_BY_OBJECT.get(model);
    }

    private static final String NATIVE_MEDIA = "com.instagram.feed.media.Media";
    private static final int ORIGINAL_MEDIA_LIMIT = 4096;
    private static final java.util.Map<String, String> ORIGINAL_BY_MEDIA_ID =
            new java.util.LinkedHashMap<>(256, 0.75f, true);

    private static String mediaId(Object media) throws ReflectiveOperationException {
        if (media == null || !NATIVE_MEDIA.equals(media.getClass().getName())) return null;
        Object value = media.getClass().getMethod("getId").invoke(media);
        return value instanceof String id && !id.isEmpty() && id.length() <= 256 ? id : null;
    }

    private static void rememberMediaMode(Object visual, String mode) {
        // Instagram 454 embeds the same feed Media in X.02jG.A05 and in a projected
        // X.01hK media row. Use the exact media ID, not the render badge's numeric hints.
        if (!"X.02jG".equals(visual.getClass().getName())) return;
        try {
            String id = mediaId(visual.getClass().getField("A05").get(visual));
            if (id == null) return;
            synchronized (ORIGINAL_BY_MEDIA_ID) {
                ORIGINAL_BY_MEDIA_ID.put(id, mode);
                if (ORIGINAL_BY_MEDIA_ID.size() > ORIGINAL_MEDIA_LIMIT) {
                    ORIGINAL_BY_MEDIA_ID.remove(ORIGINAL_BY_MEDIA_ID.keySet().iterator().next());
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // The original mode remains available through the visual object's own identity.
        }
    }

    /** Classification for a Media projection whose visual wrapper is absent. */
    public static String originalModeForMedia(Object media) {
        try {
            String id = mediaId(media);
            if (id == null) return null;
            synchronized (ORIGINAL_BY_MEDIA_ID) {
                return ORIGINAL_BY_MEDIA_ID.get(id);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    public void install(DexKitBridge bridge, ClassLoader classLoader) {
        if (DexKitCache.isCacheValid()) {
            Method cached = DexKitCache.loadMethod("ViewOnceMedia", classLoader);
            if (cached != null) {
                XposedBridge.hookMethod(cached, buildHook());
                FeatureStatusTracker.setHooked("PermanentViewMode");
                return;
            }
        }

        try {
            List<MethodData> methods = DexKitQueryCache.findMethod(bridge, FindMethod.create()
                    .matcher(MethodMatcher.create()
                            .usingStrings("archived_media_timestamp", "view_mode")
                            .paramCount(1)));

            if (methods.isEmpty()) {
                ModuleLog.line("(IE|ViewOnceMedia) ❌ unsafeParseFromJson not found");
                return;
            }

            // Pick the method whose return type is not void (the parser returns the model object;
            // the serializer returns void). Fall back to the first candidate if none match.
            Method target = null;
            for (MethodData md : methods) {
                try {
                    Method m = md.getMethodInstance(classLoader);
                    if (m.getReturnType() != void.class) {
                        target = m;
                        break;
                    }
                } catch (Throwable ignored) {}
            }
            if (target == null) {
                // fallback: first found
                try {
                    target = methods.get(0).getMethodInstance(classLoader);
                } catch (Throwable t) {
                    ModuleLog.line("(IE|ViewOnceMedia) ❌ Could not resolve method: " + t);
                    return;
                }
            }

            ModuleLog.line("(IE|ViewOnceMedia) ✅ hooking "
                    + target.getDeclaringClass().getName() + "." + target.getName());

            DexKitCache.saveMethod("ViewOnceMedia", target);
            XposedBridge.hookMethod(target, buildHook());

            FeatureStatusTracker.setHooked("PermanentViewMode");
            ModuleLog.line("(IE|ViewOnceMedia) ✅ hooked");

        } catch (Throwable t) {
            ModuleLog.line("(IE|ViewOnceMedia) ❌ " + t);
        }
    }

    private static XC_MethodHook buildHook() {
        return new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) { ps.reso.instaeclipse.utils.core.JitGuard.tick(param.method);
                if (!rewriteActive()) return;
                Object result = param.getResult();
                if (result == null) return;
                // No media link (your own sent view-once: the server never returns it to the sender;
                // or an expired one): a "permanent" item without media renders an empty black bubble
                // whose tap opens the viewer on nothing. Keep Instagram's own once/twice rendering.
                int[] walked = {0};
                boolean url = carriesMediaUrl(result, 0, java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()), walked);
                // Fail open: a graph too large to walk keeps the previous behavior (rewrite).
                if (!url && walked[0] <= URL_WALK_LIMIT) {
                    ModuleLog.line("(IE|ViewOnceMedia) kept native mode: no media url");
                    return;
                }

                // Pass 1: read seen_count (small int field) to avoid un-consuming media whose CDN
                // URL is already gone; collect id/timestamp keys from the object graph (parsed model
                // X/02b7 holds a nested Media whose id also appears on the render side as
                // ExtendedImageUrl.A07 — that shared id is the once/twice join key).
                int seenCount = 0;
                java.util.List<Long> keys = new java.util.ArrayList<>();
                Class<?> cls = result.getClass();
                while (cls != null && cls != Object.class) {
                    for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(cls)) {
                        if (f.getType() != int.class) continue;
                        f.setAccessible(true);
                        try { seenCount = f.getInt(result); } catch (Throwable ignored) {}
                    }
                    cls = cls.getSuperclass();
                }
                collectIdKeys(result, keys, 0,
                        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));

                // Pass 2: rewrite the view_mode to "permanent" (both types) so IG shows it as
                // re-viewable media; stash the original once/twice type by each key for the render side.
                cls = result.getClass();
                while (cls != null && cls != Object.class) {
                    for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(cls)) {
                        if (f.getType() != String.class) continue;
                        f.setAccessible(true);
                        try {
                            String val = (String) f.get(result);
                            String original = null;
                            if ("once".equals(val)) {
                                if (seenCount >= 1) return; // already viewed — URL gone
                                original = "once";
                            } else if ("replayable".equals(val) || "allow_replay".equals(val)) {
                                if (seenCount >= 2) return; // replayable allows 2 views
                                original = "replayable";
                            }
                            if (original != null) {
                                for (Long k : keys) ORIGINAL_BY_KEY.put(k, original);
                                ORIGINAL_BY_OBJECT.put(result, original);
                                rememberMediaMode(result, original);
                                ModuleLog.line("(IE|ViewOnceMedia) mode=" + original + " keys=" + keys);
                                f.set(result, PERMANENT);
                            }
                        } catch (Throwable ignored) {}
                    }
                    cls = cls.getSuperclass();
                }
            }
        };
    }

    /** True when the parsed graph holds a media URL (image or video version). Bounded walk. */
    static final int URL_WALK_LIMIT = 4000;

    static boolean carriesMediaUrl(Object obj, int depth, java.util.Set<Object> seen, int[] visited) {
        if (obj == null || depth > 10 || ++visited[0] > URL_WALK_LIMIT) return false;
        if (obj instanceof String text) return text.startsWith("https://") || text.startsWith("http://");
        if (obj instanceof Number || obj instanceof Boolean || obj instanceof Enum<?> || !seen.add(obj)) return false;
        if (obj instanceof Object[] array) {
            for (Object e : array) if (carriesMediaUrl(e, depth + 1, seen, visited)) return true;
            return false;
        }
        if (obj instanceof Iterable<?> items) {
            int n = 0;
            for (Object e : items) {
                if (++n > 40) break;
                if (carriesMediaUrl(e, depth + 1, seen, visited)) return true;
            }
            return false;
        }
        if (obj instanceof java.util.Map<?, ?> map) return carriesMediaUrl(map.values(), depth + 1, seen, visited);
        String cn = obj.getClass().getName();
        // Instagram's and Meta's own models (Media may be backed by a com.facebook tree), never platform objects.
        if (cn.startsWith("java.") || cn.startsWith("javax.") || cn.startsWith("android.") || cn.startsWith("kotlin.")
                || cn.startsWith("dalvik.") || cn.startsWith("sun.") || cn.startsWith("libcore.")
                // People (sender, owner) carry profile picture URLs, not the item's media.
                || cn.startsWith("com.instagram.user.model.")) return false;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    if (carriesMediaUrl(f.get(obj), depth + 1, seen, visited)) return true;
                } catch (Throwable ignored) {}
            }
        }
        return false;
    }

    /**
     * Walks the parsed model's object graph (depth-limited), collecting id/timestamp longs and
     * numeric-string ids (e.g. the nested Media / ExtendedImageUrl media id) — the same keys the
     * render side (ViewOnceBadgeHook) derives, to join the original view-once type.
     */
    private static void collectIdKeys(Object obj, java.util.List<Long> out, int depth, java.util.Set<Object> seen) {
        if (obj == null || depth > 4 || out.size() > 60 || !seen.add(obj)) return;
        if (obj instanceof Object[]) {
            for (Object e : (Object[]) obj) collectIdKeys(e, out, depth + 1, seen);
            return;
        }
        String cn = obj.getClass().getName();
        if (!cn.startsWith("X.") && !cn.startsWith("com.instagram.")) return;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : ps.reso.instaeclipse.utils.core.SafeReflect.fields(c)) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                Class<?> t = f.getType();
                try {
                    if (t == long.class) {
                        long v = f.getLong(obj);
                        if (v != 0 && v != Long.MAX_VALUE && !out.contains(v)) out.add(v);
                    } else if (t == String.class) {
                        String s = (String) f.get(obj);
                        if (s != null && s.length() >= 8 && s.length() <= 22 && s.chars().allMatch(Character::isDigit)) {
                            try { long v = Long.parseLong(s); if (!out.contains(v)) out.add(v); } catch (NumberFormatException ignored) {}
                        }
                    } else if (!t.isPrimitive()) {
                        collectIdKeys(f.get(obj), out, depth + 1, seen);
                    }
                } catch (Throwable ignored) {}
            }
        }
    }
}

