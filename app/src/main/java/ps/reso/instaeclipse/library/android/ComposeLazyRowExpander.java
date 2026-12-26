package ps.reso.instaeclipse.library.android;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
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
 * ({@code DIRECT_THREAD_MESSAGE_ROW:<id>}) so a kept copy renders as a full-size photo bubble
 * instead of a flattened 44dp "(1) Photo" pill, without overlapping neighboring messages.
 *
 * <p>Instagram keeps Compose class names ({@code LazyListMeasuredItem}, {@code Placeable}) and
 * renames their fields each build. All fields are resolved by runtime invariants rather than
 * hardcoded obfuscated names.</p>
 */
final class ComposeLazyRowExpander {
    private static final String ROW_KEY_MARKER = "DIRECT_THREAD_MESSAGE_ROW:";
    private static final String ITEM_CLASS = "androidx.compose.foundation.lazy.LazyListMeasuredItem";
    private static final String STATE_CLASS = "androidx.compose.foundation.lazy.LazyListState";
    private static final String PLACEABLE_CLASS = "androidx.compose.ui.layout.Placeable";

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
    private static volatile boolean fieldsFailed;
    private static volatile boolean loggedExpand;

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
                DirectTrace.summary("inline_lazy_expand", "result=no_item_ctor");
                return;
            }
            resolvePlaceableAccessors(loader);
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
        if (!(key instanceof CharSequence seq)) return Collections.emptyList();
        String s = seq.toString();
        int idx = s.indexOf(ROW_KEY_MARKER);
        if (idx < 0) return Collections.emptyList();
        String tail = s.substring(idx + ROW_KEY_MARKER.length());
        if (tail.isEmpty()) return Collections.emptyList();
        List<String> ids = new ArrayList<>(2);
        ids.add(tail);
        for (String part : tail.split("[:|,/\\s]+")) {
            if (!part.isEmpty() && !ids.contains(part)) ids.add(part);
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
        for (Object arg : args) {
            if (arg instanceof Boolean b) {
                if (boolSeen == 0) isVertical = b;
                else if (boolSeen == 1) reverseLayout = b;
                boolSeen++;
            } else if (arg instanceof List<?> list && placeables == null) {
                placeables = list;
            } else if (target == null && arg instanceof CharSequence) {
                for (String id : extractRowIds(arg)) {
                    Expansion found = TARGETS.get(id);
                    if (found != null) {
                        target = found;
                        break;
                    }
                }
            }
        }
        if (target == null || !isVertical || placeables == null || placeables.isEmpty()) return;

        try {
            Field[] fields = sizeFields;
            if (fields == null) {
                fields = resolveSizeFields(item, args, placeables);
                if (fields == null) return;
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

        // Collect constructor int arguments (index, beforePadding, afterPadding, spacing) so we
        // never confuse a constructor parameter field with size / mainAxisSizeWithSpacings.
        List<Integer> intArgs = new ArrayList<>();
        for (Object arg : args) {
            if (arg instanceof Integer v) intArgs.add(v);
        }
        // In LazyListMeasuredItem.<init>, spacing is the last small non-negative int arg before visualOffset.
        Set<Integer> spacingCandidates = new java.util.HashSet<>();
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
        // Filter out fields that are just copies of index/padding when expectedSize happens to collide.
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

    private static Class<?> findItemClass(ClassLoader loader) {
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
            if (result != null) {
                for (Field f : result.getDeclaredFields()) {
                    if (f.getType().getName().endsWith("LazyListMeasuredItem")) return f.getType();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Constructor<?> findItemConstructor(Class<?> itemClass) {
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
            // In AOSP Placeable, width and height are the first two int fields (measuredWidth, measuredHeight).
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
