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
 * obfuscating {@code LazyListMeasuredItem} and {@code Placeable} and renaming members each build.
 * The item class, constructor, size fields, and {@code Remeasurement} hook are all resolved by
 * runtime shape.</p>
 */
final class ComposeLazyRowExpander {
    private static final String ROW_KEY_MARKER = "DIRECT_THREAD_MESSAGE_ROW:";
    private static final String ITEM_CLASS = "androidx.compose.foundation.lazy.LazyListMeasuredItem";
    private static final String STATE_CLASS = "androidx.compose.foundation.lazy.LazyListState";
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
    private static volatile Method forceRemeasureMethod;
    private static volatile Field stateRemeasurementField;
    private static volatile Method stateFirstIndexMethod, stateFirstOffsetMethod, stateRequestScrollMethod;
    private static volatile WeakReference<Object> activeLazyState = new WeakReference<>(null);
    private static volatile boolean fieldsFailed;
    private static volatile boolean loggedExpand, loggedFirstKey, loggedNoSizeFields, loggedRemeasure;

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
                    + " params=" + ctor.getParameterCount()
                    + " remeasure=" + (stateRequestScrollMethod != null ? "scroll" : forceRemeasureMethod != null ? "rem" : "none"));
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

    /** Triggers Compose LazyColumn re-measurement on the active LazyListState with zero scroll jump. */
    static boolean forceLazyRemeasure() {
        Object state = activeLazyState.get();
        if (state == null) return false;
        try {
            Field rf = stateRemeasurementField;
            Method fm = forceRemeasureMethod;
            if (rf != null && fm != null) {
                Object remeasurement = rf.get(state);
                if (remeasurement != null) {
                    fm.invoke(remeasurement);
                    if (!loggedRemeasure) {
                        loggedRemeasure = true;
                        DirectTrace.summary("inline_lazy_expand", "result=remeasure_via_rem");
                    }
                    return true;
                }
            }
            Method req = stateRequestScrollMethod;
            Method fi = stateFirstIndexMethod;
            Method fo = stateFirstOffsetMethod;
            if (req != null && fi != null && fo != null) {
                int index = (Integer) fi.invoke(state);
                int offset = (Integer) fo.invoke(state);
                if (index >= 0) {
                    req.invoke(state, index, Math.max(0, offset));
                    if (!loggedRemeasure) {
                        loggedRemeasure = true;
                        DirectTrace.summary("inline_lazy_expand", "result=remeasure_via_scroll idx=" + index + " off=" + offset);
                    }
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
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
                    if (!loggedNoSizeFields) {
                        loggedNoSizeFields = true;
                        DirectTrace.summary("inline_lazy_expand", "result=no_size_fields " + describeInts(item, placeables));
                    }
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
     * without assuming un-obfuscated {@code Placeable} class or field names. Package-private for tests.
     */
    static Field[] resolveSizeFields(Object item, Object[] args, List<?> placeables)
            throws IllegalAccessException {
        // 1) Collect constructor int arguments (index, beforePadding, afterPadding, spacing).
        List<Integer> intArgs = new ArrayList<>();
        for (Object arg : args) {
            if (arg instanceof Integer v) intArgs.add(v);
        }
        int itemIndex = intArgs.isEmpty() ? -1 : intArgs.get(0);
        Set<Integer> spacingCandidates = new HashSet<>();
        spacingCandidates.add(0);
        for (int i = 1; i < intArgs.size(); i++) {
            int v = intArgs.get(i);
            if (v >= 0 && v <= 96) spacingCandidates.add(v);
        }

        // 2) Inspect the actual Placeable instance's superclass hierarchy for pixel dimensions (>= 48px).
        Set<Integer> placeableDims = collectPlaceableInts(placeables);

        // 3) Collect item int fields with real pixel-scale values (>= 48px).
        List<Field> itemInts = new ArrayList<>();
        int maxVal = 0;
        for (Field f : item.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            f.setAccessible(true);
            int val = f.getInt(item);
            if (val < 48 || val == Integer.MIN_VALUE) continue;
            itemInts.add(f);
            if (val > maxVal) maxVal = val;
        }
        // In a vertical LazyColumn row, crossAxisSize is the full width (largest int on the item, e.g. 1440px).
        // Pick a placeable dimension (>= 48px, != maxVal, != itemIndex) that appears as a pair
        // (size, size + spacing) on item.
        int expectedSize = -1;
        for (Field f : itemInts) {
            int val = f.getInt(item);
            if (maxVal >= 600 && val == maxVal) continue;
            if (val == itemIndex) continue;
            if (!placeableDims.contains(val)) continue;
            if (countSizePair(itemInts, item, val, maxVal, spacingCandidates) >= 2) {
                expectedSize = val;
                break;
            }
        }
        // Fallback when placeables.size() > 1 or Placeable packs size differently: find a pixel-scale
        // int field on item (not a constructor arg copy) that appears as (val) and (val + spacing).
        if (expectedSize < 0) {
            Set<Integer> argValues = new HashSet<>(intArgs);
            for (Field f : itemInts) {
                int val = f.getInt(item);
                if (maxVal >= 600 && val == maxVal) continue;
                if (argValues.contains(val)) continue;
                if (countSizePair(itemInts, item, val, maxVal, spacingCandidates) >= 2) {
                    expectedSize = val;
                    break;
                }
            }
        }
        if (expectedSize < 48) return null;

        List<Field> exactMatches = new ArrayList<>();
        List<Field> spacedMatches = new ArrayList<>();
        for (Field f : itemInts) {
            int val = f.getInt(item);
            if (maxVal >= 600 && val == maxVal) continue;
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
        // Always require BOTH size and mainAxisSizeWithSpacings (never mutate a single unrelated field).
        if (exactMatches.size() == 2 && spacedMatches.isEmpty()) {
            return new Field[] { exactMatches.get(0), exactMatches.get(1) };
        }
        if (exactMatches.size() == 1 && spacedMatches.size() == 1) {
            return new Field[] { exactMatches.get(0), spacedMatches.get(0) };
        }
        return null;
    }

    private static int countSizePair(List<Field> itemInts, Object item, int val, int maxVal,
                                     Set<Integer> spacingCandidates) throws IllegalAccessException {
        int matches = 0;
        for (Field other : itemInts) {
            int ov = other.getInt(item);
            if (maxVal >= 600 && ov == maxVal) continue;
            if (ov == val) matches++;
            else {
                for (int sp : spacingCandidates) {
                    if (sp > 0 && ov == val + sp) { matches++; break; }
                }
            }
        }
        return matches;
    }

    private static Set<Integer> collectPlaceableInts(List<?> placeables) {
        Set<Integer> dims = new HashSet<>();
        if (placeables == null || placeables.isEmpty()) return dims;
        Object first = placeables.get(0);
        if (first == null) return dims;
        int count = placeables.size();
        for (Class<?> c = first.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    if (f.getType() == int.class) {
                        int sum = 0;
                        boolean ok = true;
                        for (int i = 0; i < count; i++) {
                            Object p = placeables.get(i);
                            if (p == null || !c.isInstance(p)) { ok = false; break; }
                            int v = f.getInt(p);
                            if (v < 48 || v > 10_000) { ok = false; break; }
                            sum += v;
                        }
                        if (ok && sum >= 48) dims.add(sum);
                    } else if (f.getType() == long.class) {
                        // Compose packs IntSize as (width << 32) | (height & 0xFFFFFFFFL).
                        int sumHi = 0, sumLo = 0;
                        boolean hiOk = true, loOk = true;
                        for (int i = 0; i < count; i++) {
                            Object p = placeables.get(i);
                            if (p == null || !c.isInstance(p)) { hiOk = loOk = false; break; }
                            long v = f.getLong(p);
                            int hi = (int) (v >> 32);
                            int lo = (int) (v & 0xFFFFFFFFL);
                            if (hi < 48 || hi > 10_000) hiOk = false; else sumHi += hi;
                            if (lo < 48 || lo > 10_000) loOk = false; else sumLo += lo;
                        }
                        if (hiOk && sumHi >= 48) dims.add(sumHi);
                        if (loOk && sumLo >= 48) dims.add(sumLo);
                    }
                } catch (Throwable ignored) {}
            }
        }
        return dims;
    }

    private static String describeInts(Object item, List<?> placeables) {
        StringBuilder sb = new StringBuilder("item_ints=");
        try {
            for (Field f : item.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
                f.setAccessible(true);
                int v = f.getInt(item);
                if (v != 0 && v != Integer.MIN_VALUE) sb.append(f.getName()).append(':').append(v).append(',');
            }
            sb.append(" p_dims=").append(collectPlaceableInts(placeables));
        } catch (Throwable ignored) {}
        return sb.toString();
    }

    /**
     * Finds {@code LazyListMeasuredItem} even when obfuscated (e.g. {@code X.06HD}): inspects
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
            // 1) Resolve Remeasurement.forceRemeasure() if un-obfuscated.
            try {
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
                if (force != null && remField != null) {
                    forceRemeasureMethod = force;
                    stateRemeasurementField = remField;
                }
            } catch (Throwable ignored) {}

            // 2) Resolve requestScrollToItem(int, int) + firstVisible/firstOffset by shape (same as LazyListShape).
            List<Method> zeroInts = new ArrayList<>();
            List<Method> requests = new ArrayList<>();
            for (Method m : state.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.isSynthetic()) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length == 0 && m.getReturnType() == int.class) zeroInts.add(m);
                else if (p.length == 2 && p[0] == int.class && p[1] == int.class
                        && m.getReturnType() == void.class && Modifier.isPublic(m.getModifiers())) {
                    requests.add(m);
                }
            }
            zeroInts.sort(java.util.Comparator.comparing((Method m) -> m.getName().length()).thenComparing(Method::getName));
            if (zeroInts.size() == 2 && requests.size() == 1) {
                zeroInts.get(0).setAccessible(true);
                zeroInts.get(1).setAccessible(true);
                requests.get(0).setAccessible(true);
                stateFirstIndexMethod = zeroInts.get(0);
                stateFirstOffsetMethod = zeroInts.get(1);
                stateRequestScrollMethod = requests.get(0);
            }

            // 3) Capture the active LazyListState whenever applyMeasureResult runs.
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
                            if (FeatureFlags.directMediaLibrary && param.thisObject != null) {
                                activeLazyState = new WeakReference<>(param.thisObject);
                            }
                        }
                    });
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }
}
