package ps.reso.instaeclipse.library.android;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/**
 * Expands the measured main-axis height of Compose {@code LazyColumn} ephemeral message rows
 * so a kept copy renders as a full-size photo bubble instead of a flattened 44dp "(1) Photo" pill,
 * without overlapping neighboring messages.
 *
 * <p>Instagram keeps {@code LazyListState} and {@code LazyListMeasureResult} class names while
 * obfuscating {@code LazyListMeasuredItem} and renaming members each build. The item class,
 * constructor, size fields, and {@code Remeasurement} hook are all resolved by runtime shape.</p>
 */
final class ComposeLazyRowExpander {
    private static final String ROW_KEY_MARKER = "DIRECT_THREAD_MESSAGE_ROW:";
    private static final String ITEM_CLASS = "androidx.compose.foundation.lazy.LazyListMeasuredItem";
    private static final String STATE_CLASS = "androidx.compose.foundation.lazy.LazyListState";
    private static final String PLACEABLE_CLASS = "androidx.compose.ui.layout.Placeable";
    private static final String REMEASUREMENT_CLASS = "androidx.compose.ui.layout.Remeasurement";

    static final class Expansion {
        final int targetHeightPx;
        volatile boolean applied;
        volatile int appliedHeightPx;
        volatile boolean reverseLayout;

        Expansion(int targetHeightPx) {
            this.targetHeightPx = targetHeightPx;
        }
    }

    private static volatile boolean installed;
    private static volatile long activeOpenId = -1L;
    private static final Map<String, Expansion> TARGETS = new ConcurrentHashMap<>();

    // Resolved dynamically on first Direct row LazyListMeasuredItem.<init>.
    private static volatile Field[] sizeFields;
    private static volatile Field placeableWidthField, placeableHeightField;
    private static volatile Method placeableHeightMethod;
    private static volatile Method forceRemeasureMethod;
    private static volatile Field stateRemeasurementField;
    private static volatile WeakReference<Object> activeLazyState = new WeakReference<>(null);
    private static volatile boolean fieldsFailed;
    private static volatile boolean loggedExpand, loggedFirstKey;

    private ComposeLazyRowExpander() {}

    static synchronized void install(ClassLoader loader) {
        if (installed) return;
        try {
            Class<?> itemClass = findItemClass(loader);
            if (itemClass == null) {
                DirectTrace.summary("inline_lazy_expand", "result=no_item_class");
                return;
            }
            Constructor<?> ctor = findItemConstructor(itemClass);
            if (ctor == null) {
                DirectTrace.summary("inline_lazy_expand", "result=no_item_ctor class=" + itemClass.getName());
                return;
            }
            resolvePlaceableAccessors(loader);
            hookLazyListStateRemeasurement(loader);
            XposedBridge.hookMethod(ctor, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    JitGuard.tick(param.method);
                    if (param.hasThrowable() || !FeatureFlags.directMediaLibrary || TARGETS.isEmpty()) return;
                    onItemMeasured(param.thisObject, param.args);
                }
            });
            installed = true;
            DirectTrace.summary("inline_lazy_expand", "result=installed class=" + itemClass.getName()
                    + " params=" + ctor.getParameterCount());
        } catch (Throwable failure) {
            DirectTrace.summary("inline_lazy_expand", "result=" + failure.getClass().getSimpleName());
        }
    }

    static boolean isInstalled() {
        return installed;
    }

    static void enterOpen(long openId) {
        if (activeOpenId != openId) {
            activeOpenId = openId;
            TARGETS.clear();
        }
    }

    static void clear() {
        activeOpenId = -1L;
        TARGETS.clear();
    }

    /** Triggers Compose LazyColumn re-measurement on the active LazyListState if captured. */
    static void forceLazyRemeasure() {
        Object state = activeLazyState.get();
        Field rf = stateRemeasurementField;
        Method fm = forceRemeasureMethod;
        if (state == null || rf == null || fm == null) return;
        try {
            Object remeasurement = rf.get(state);
            if (remeasurement != null) fm.invoke(remeasurement);
        } catch (Throwable ignored) {}
    }

    /**
     * Registers a desired expanded height for an ephemeral row under both its server id and client
     * context (whichever Instagram uses as the LazyColumn item key). Returns true if this is new.
     */
    static boolean registerTarget(long openId, String serverId, String clientContext, int targetHeightPx) {
        if (openId != activeOpenId || targetHeightPx <= 0) return false;
        Expansion existing = serverId != null ? TARGETS.get(serverId) : null;
        if (existing != null && existing.targetHeightPx == targetHeightPx) return false;
        Expansion expansion = new Expansion(targetHeightPx);
        if (serverId != null && !serverId.isEmpty()) TARGETS.put(serverId, expansion);
        if (clientContext != null && !clientContext.isEmpty()) TARGETS.put(clientContext, expansion);
        return true;
    }

    static Expansion appliedFor(long openId, String serverId, String clientContext) {
        if (openId != activeOpenId) return null;
        Expansion exp = serverId != null ? TARGETS.get(serverId) : null;
        if (exp == null && clientContext != null) exp = TARGETS.get(clientContext);
        return exp != null && exp.applied ? exp : null;
    }

    /** Extracts candidate message ids from a Compose LazyColumn row key. Pure for testing. */
    static List<String> extractRowIds(Object key) {
        if (key == null) return Collections.emptyList();
        String s = key.toString();
        if (s == null || s.isEmpty()) return Collections.emptyList();
        List<String> ids = new ArrayList<>(4);
        int idx = s.indexOf(ROW_KEY_MARKER);
        if (idx >= 0) {
            String tail = s.substring(idx + ROW_KEY_MARKER.length());
            if (!tail.isEmpty()) {
                ids.add(tail);
                for (String part : tail.split("[:|,/()=\\s]+")) {
                    if (!part.isEmpty() && !ids.contains(part)) ids.add(part);
                }
            }
        }
        // Also extract long numeric/message-id tokens in case the LazyColumn key wraps the id differently.
        for (String part : s.split("[^0-9A-Za-z_-]+")) {
            if (part.length() >= 10 && !ids.contains(part)) ids.add(part);
        }
        return ids;
    }

    /** Computes the expanded vertical bounds given the native row bounds and reverseLayout flag. */
    static float[] expandedVerticalBounds(float rowTop, float rowBottom, int expandedHeightPx, boolean reverseLayout) {
        float current = rowBottom - rowTop;
        if (expandedHeightPx <= current) return new float[] { rowTop, rowBottom };
        return reverseLayout
                ? new float[] { rowBottom - expandedHeightPx, rowBottom }
                : new float[] { rowTop, rowTop + expandedHeightPx };
    }

    private static void onItemMeasured(Object item, Object[] args) {
        if (item == null || args == null || fieldsFailed) return;
        Expansion target = null;
        List<?> placeables = null;
        boolean isVertical = true;
        boolean reverseLayout = false;
        int boolSeen = 0;
        String sampleKeyType = null;
        boolean sampleHasMarker = false;
        for (Object arg : args) {
            if (arg instanceof Boolean b) {
                if (boolSeen == 0) isVertical = b;
                else if (boolSeen == 1) reverseLayout = b;
                boolSeen++;
            } else if (arg instanceof List<?> list && placeables == null) {
                placeables = list;
            } else if (target == null && arg != null && !(arg instanceof Number) && !(arg instanceof Enum<?>)) {
                List<String> ids = extractRowIds(arg);
                if (!ids.isEmpty() && sampleKeyType == null) {
                    sampleKeyType = arg.getClass().getSimpleName();
                    sampleHasMarker = arg.toString().contains(ROW_KEY_MARKER);
                }
                for (String id : ids) {
                    Expansion found = TARGETS.get(id);
                    if (found != null) {
                        target = found;
                        break;
                    }
                }
            }
        }
        if (!loggedFirstKey && sampleKeyType != null) {
            loggedFirstKey = true;
            DirectTrace.summary("inline_lazy_expand", "result=key_seen type=" + sampleKeyType
                    + " marker=" + sampleHasMarker + " matched=" + (target != null));
        }
        if (target == null || !isVertical || placeables == null || placeables.isEmpty()) return;

        try {
            Field[] fields = sizeFields;
            if (fields == null) {
                fields = resolveSizeFields(item, args, placeables);
                if (fields == null) {
                    DirectTrace.summary("inline_lazy_expand", "result=no_size_fields");
                    return;
                }
                sizeFields = fields;
            }
            int currentSize = fields[0].getInt(item);
            if (currentSize <= 0 || currentSize >= target.targetHeightPx) return;
            int delta = target.targetHeightPx - currentSize;
            for (Field f : fields) {
                f.setInt(item, f.getInt(item) + delta);
            }
            target.appliedHeightPx = currentSize + delta;
            target.reverseLayout = reverseLayout;
            target.applied = true;
            if (!loggedExpand) {
                loggedExpand = true;
                DirectTrace.summary("inline_lazy_expand", "result=expanded orig=" + currentSize
                        + " target=" + target.appliedHeightPx + " reverse=" + reverseLayout
                        + " fields=" + fields.length);
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            fieldsFailed = true;
            DirectTrace.summary("inline_lazy_expand", "result=mutate_" + failure.getClass().getSimpleName());
        }
    }

    /**
     * Resolves {@code size} and {@code mainAxisSizeWithSpacings} on {@code LazyListMeasuredItem}
     * by matching {@code sum(placeable.height)} and {@code sum + spacing}.
     */
    private static Field[] resolveSizeFields(Object item, Object[] args, List<?> placeables)
            throws IllegalAccessException {
        int expectedSize = 0;
        int maxCross = 0;
        for (Object p : placeables) {
            int h = placeableHeight(p);
            int w = placeableWidth(p);
            if (h <= 0) return null;
            expectedSize += h;
            if (w > maxCross) maxCross = w;
        }
        if (expectedSize <= 0 || expectedSize == maxCross) return null;

        List<Integer> intArgs = new ArrayList<>();
        for (Object arg : args) {
            if (arg instanceof Integer v) intArgs.add(v);
        }
        Set<Integer> spacingCandidates = new HashSet<>();
        spacingCandidates.add(0);
        for (int i = 1; i < intArgs.size(); i++) {
            int v = intArgs.get(i);
            if (v >= 0 && v <= 96) spacingCandidates.add(v);
        }

        List<Field> exactMatches = new ArrayList<>();
        List<Field> spacedMatches = new ArrayList<>();
        for (Field f : item.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            f.setAccessible(true);
            int val = f.getInt(item);
            if (val == Integer.MIN_VALUE || val <= 0 || val == maxCross) continue;
            if (val == expectedSize) {
                exactMatches.add(f);
            } else {
                for (int sp : spacingCandidates) {
                    if (sp > 0 && val == expectedSize + sp) {
                        spacedMatches.add(f);
                        break;
                    }
                }
            }
        }
        if (exactMatches.size() == 2 && spacedMatches.isEmpty()) {
            return new Field[] { exactMatches.get(0), exactMatches.get(1) };
        }
        if (exactMatches.size() == 1 && spacedMatches.size() == 1) {
            return new Field[] { exactMatches.get(0), spacedMatches.get(0) };
        }
        if (exactMatches.size() == 1 && spacedMatches.isEmpty()) {
            return new Field[] { exactMatches.get(0) };
        }
        return null;
    }

    /**
     * Finds {@code LazyListMeasuredItem} even when obfuscated (e.g. {@code X.xxxx}): inspects
     * {@code LazyListState}'s {@code LazyListMeasureResult} fields and constructor parameters for
     * the class matching {@link #findItemConstructor}.
     */
    static Class<?> findItemClass(ClassLoader loader) {
        try {
            return Class.forName(ITEM_CLASS, false, loader);
        } catch (ClassNotFoundException ignored) {}
        try {
            Class<?> state = Class.forName(STATE_CLASS, false, loader);
            Class<?> result = null;
            for (Field f : state.getDeclaredFields()) {
                if (f.getType().getName().endsWith("LazyListMeasureResult")) {
                    result = f.getType();
                    break;
                }
            }
            if (result == null) return null;
            Set<Class<?>> candidates = new LinkedHashSet<>();
            for (Field f : result.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) candidates.add(f.getType());
            }
            for (Constructor<?> c : result.getDeclaredConstructors()) {
                Collections.addAll(candidates, c.getParameterTypes());
            }
            for (Class<?> candidate : candidates) {
                if (candidate == null || candidate.isPrimitive() || candidate.isInterface()
                        || candidate.isEnum() || candidate.isArray()) continue;
                String name = candidate.getName();
                if (name.startsWith("java.") || name.startsWith("android.") || name.startsWith("kotlin.")) continue;
                if (findItemConstructor(candidate) != null) return candidate;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static Constructor<?> findItemConstructor(Class<?> itemClass) {
        Constructor<?> best = null;
        for (Constructor<?> c : itemClass.getDeclaredConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length < 8) continue;
            boolean hasList = false, hasBool = false, hasObj = false;
            int ints = 0;
            for (Class<?> t : p) {
                if (t == List.class) hasList = true;
                else if (t == boolean.class) hasBool = true;
                else if (t == Object.class) hasObj = true;
                else if (t == int.class) ints++;
            }
            if (hasList && hasBool && hasObj && ints >= 2) {
                if (best == null || p.length > best.getParameterCount()) best = c;
            }
        }
        return best;
    }

    private static void hookLazyListStateRemeasurement(ClassLoader loader) {
        try {
            Class<?> state = Class.forName(STATE_CLASS, false, loader);
            Class<?> rem = Class.forName(REMEASUREMENT_CLASS, false, loader);
            Method force = null;
            for (Method m : rem.getDeclaredMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType() == void.class) {
                    force = m;
                    break;
                }
            }
            Field remField = null;
            for (Field f : state.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == rem) {
                    f.setAccessible(true);
                    remField = f;
                    break;
                }
            }
            if (force == null || remField == null) return;
            forceRemeasureMethod = force;
            stateRemeasurementField = remField;
            // Capture the active LazyListState whenever applyMeasureResult runs on a Direct chat.
            Class<?> resultType = null;
            for (Field f : state.getDeclaredFields()) {
                if (f.getType().getName().endsWith("LazyListMeasureResult")) {
                    resultType = f.getType();
                    break;
                }
            }
            if (resultType == null) return;
            for (Method m : state.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers())) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length >= 1 && p[0] == resultType) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            JitGuard.tick(param.method);
                            if (!TARGETS.isEmpty() && param.thisObject != null) {
                                activeLazyState = new WeakReference<>(param.thisObject);
                            }
                        }
                    });
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void resolvePlaceableAccessors(ClassLoader loader) {
        try {
            Class<?> placeable = Class.forName(PLACEABLE_CLASS, false, loader);
            try {
                Method m = placeable.getMethod("getHeight");
                if (m.getReturnType() == int.class) placeableHeightMethod = m;
            } catch (NoSuchMethodException ignored) {}
            List<Field> ints = new ArrayList<>();
            for (Field f : placeable.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == int.class) {
                    f.setAccessible(true);
                    ints.add(f);
                }
            }
            if (ints.size() >= 2) {
                placeableWidthField = ints.get(0);
                placeableHeightField = ints.get(1);
            }
        } catch (Throwable ignored) {}
    }

    private static int placeableHeight(Object placeable) {
        if (placeable == null) return -1;
        try {
            if (placeableHeightMethod != null) return (Integer) placeableHeightMethod.invoke(placeable);
            if (placeableHeightField != null) return placeableHeightField.getInt(placeable);
        } catch (Throwable ignored) {}
        return -1;
    }

    private static int placeableWidth(Object placeable) {
        if (placeable == null) return -1;
        try {
            if (placeableWidthField != null) return placeableWidthField.getInt(placeable);
        } catch (Throwable ignored) {}
        return -1;
    }
}
