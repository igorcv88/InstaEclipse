package ps.reso.instaeclipse.mods.ghost;

import android.annotation.SuppressLint;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

import ps.reso.instaeclipse.utils.core.DexKitCache;
import ps.reso.instaeclipse.utils.core.SafeReflect;
import ps.reso.instaeclipse.utils.core.StringTables;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * The messages on screen in a chat that Instagram draws with Compose.
 *
 * <p>Instagram has it since 451, next to the RecyclerView ({@code id/message_list}), and a server setting
 * decides which of the two a chat gets. The Compose one sits in
 * {@code id/direct_thread_lazy_column_host}, and the RecyclerView is then 0 pixels in size.
 *
 * <p>The host view carries Instagram's own row lookup as a tag ({@code id/direct_thread_row_anchor_lookup},
 * X.04WB on 459, X.0Fsk on 455). Its {@code (Function1<message, Boolean>) -> List} method gives the
 * place on screen of every visible message the function accepts, so nothing of Compose itself is touched.
 * Found by the row key prefix it uses and that shape. 451 and 452 have a lookup without this method.
 */
public final class ComposeChatRows {

    private static final String TAG = "(InstaEclipse | ComposeChat) ";
    private static final String ROW_KEY = "DIRECT_THREAD_MESSAGE_LIST:DIRECT_THREAD_MESSAGE_ROW:";
    private static final String CACHE_KEY = "ComposeChat_visibleRows";
    private static final String FUNCTION1 = "kotlin.jvm.functions.Function1";

    /** A visible message, in pixels of the host view. */
    public static final class Row {
        public final Object message;
        public final float left, top, right, bottom;
        private final List<String> ids;

        Row(Object message, float top, float bottom) {
            this(message, 0f, top, 0f, bottom, Collections.emptyList());
        }

        Row(Object message, float top, float bottom, List<String> ids) {
            this(message, 0f, top, 0f, bottom, ids);
        }

        Row(Object message, float left, float top, float right, float bottom, List<String> ids) {
            this.message = message;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.ids = ids;
        }

        /** True when {@code other} is this row's message, also as another object with the same id. */
        public boolean shows(Object other) {
            try { return message == other || hasId(other, ids); } catch (IllegalAccessException e) { return false; }
        }
    }

    private static Method visibleRows;
    private static Class<?> function1;
    private static boolean searched;
    private static int anchorLookupId;
    private static final int[] SCREEN_ORIGIN = new int[2];

    // Main-thread reusable Function1 proxy + reflection caches to avoid per-frame allocations.
    private static Class<?> cachedFilterClass;
    private static Object cachedFilter;
    private static Predicate<Object> activePredicate;
    private static List<Object> activeAsked;
    private static final java.util.Map<Class<?>, PlaceFields> PLACE_FIELDS = new java.util.HashMap<>();
    private static final java.util.Map<Class<?>, Field[]> MESSAGE_STRING_FIELDS = new java.util.HashMap<>();

    private static final class PlaceFields {
        final Field rectField;
        final Field[] stringFields;

        PlaceFields(Field rectField, Field[] stringFields) {
            this.rectField = rectField;
            this.stringFields = stringFields;
        }
    }

    private ComposeChatRows() {}

    /** False when this Instagram version has no such lookup: then only the RecyclerView is supported. */
    public static synchronized boolean install(DexKitBridge bridge, ClassLoader loader) {
        if (searched) return visibleRows != null;
        searched = true;
        try {
            function1 = loader.loadClass(FUNCTION1);
            List<Method> found = DexKitCache.isCacheValid() ? DexKitCache.loadMethods(CACHE_KEY, loader) : null;
            if (found == null || found.size() != 1) {
                found = new ArrayList<>();
                for (MethodData md : StringTables.findMethodUsingStrings(bridge,
                        m -> m.returnType("java.util.List").paramTypes(FUNCTION1), ROW_KEY)) {
                    Method m = md.getMethodInstance(loader);
                    if (!Modifier.isStatic(m.getModifiers())) found.add(m);
                }
                if (found.size() != 1) {
                    ModuleLog.line(TAG + "row lookup: " + found.size() + " matches");
                    return false;
                }
                DexKitCache.saveMethods(CACHE_KEY, found);
            }
            found.get(0).setAccessible(true);
            visibleRows = found.get(0);
            ModuleLog.line(TAG + "✅ row lookup → " + visibleRows.getDeclaringClass().getName() + "." + visibleRows.getName());
            return true;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ row lookup: " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** The Compose chat on screen in {@code screen}, or null when the chat uses the RecyclerView. */
    @SuppressLint("DiscouragedApi")
    public static View hostIn(View screen) {
        if (visibleRows == null) return null;
        int id = screen.getResources().getIdentifier("direct_thread_lazy_column_host", "id", screen.getContext().getPackageName());
        if (id == 0) return null;
        // Chats below the open one keep their own host.
        ArrayDeque<View> views = new ArrayDeque<>();
        views.add(screen);
        while (!views.isEmpty()) {
            View v = views.poll();
            if (v.getVisibility() != View.VISIBLE) continue;
            if (v.getId() == id) {
                if (v.isShown() && v.getWidth() > 0 && v.getHeight() > 0 && lookupOf(v) != null) return v;
            } else if (v instanceof ViewGroup g) {
                for (int i = 0; i < g.getChildCount(); i++) views.add(g.getChildAt(i));
            }
        }
        return null;
    }

    @SuppressLint("DiscouragedApi")
    private static Object lookupOf(View host) {
        int id = anchorLookupId;
        if (id == 0) {
            id = host.getResources().getIdentifier("direct_thread_row_anchor_lookup", "id", host.getContext().getPackageName());
            anchorLookupId = id;
        }
        Object tag = id != 0 ? host.getTag(id) : null;
        return visibleRows.getDeclaringClass().isInstance(tag) ? tag : null;
    }

    /** The visible messages {@code wanted} accepts, top and bottom cut off at the edges of the chat. Main thread. */
    public static List<Row> rows(View host, Predicate<Object> wanted) {
        try {
            Object lookup = lookupOf(host);
            if (lookup == null) return Collections.emptyList();
            host.getLocationOnScreen(SCREEN_ORIGIN);
            return rows(lookup, visibleRows, function1, wanted, SCREEN_ORIGIN[0], SCREEN_ORIGIN[1]);
        } catch (Throwable ignored) { return Collections.emptyList(); }
    }

    private static Object filterProxy(Class<?> function1Class) {
        if (cachedFilter != null && cachedFilterClass == function1Class) return cachedFilter;
        Object proxy = Proxy.newProxyInstance(function1Class.getClassLoader(), new Class<?>[]{function1Class},
                (p, method, args) -> {
                    switch (method.getName()) {
                        case "invoke":
                            Predicate<Object> pred = activePredicate;
                            boolean yes = pred != null && pred.test(args[0]);
                            if (yes && activeAsked != null) activeAsked.add(args[0]);
                            return yes;
                        case "equals": return p == args[0];
                        case "hashCode": return System.identityHashCode(p);
                        default: return "IEVisibleRows";
                    }
                });
        cachedFilterClass = function1Class;
        cachedFilter = proxy;
        return proxy;
    }

    static List<Row> rows(Object lookup, Method visibleRows, Class<?> function1, Predicate<Object> wanted, float originY)
            throws ReflectiveOperationException {
        return rows(lookup, visibleRows, function1, wanted, 0f, originY);
    }

    static List<Row> rows(Object lookup, Method visibleRows, Class<?> function1, Predicate<Object> wanted,
                          float originX, float originY) throws ReflectiveOperationException {
        List<Object> asked = new ArrayList<>(4);
        Predicate<Object> prevPred = activePredicate;
        List<Object> prevAsked = activeAsked;
        activePredicate = wanted;
        activeAsked = asked;
        List<?> places;
        try {
            places = (List<?>) visibleRows.invoke(lookup, filterProxy(function1));
        } finally {
            activePredicate = prevPred;
            activeAsked = prevAsked;
        }
        if (places == null || places.isEmpty()) return Collections.emptyList();
        List<Row> rows = new ArrayList<>(places.size());
        int next = 0;
        for (int pIdx = 0; pIdx < places.size(); pIdx++) {
            Object place = places.get(pIdx);
            if (place == null) continue;
            PlaceFields pf = placeFields(place.getClass());
            if (pf.rectField == null) continue;
            RectF bounds = (RectF) pf.rectField.get(place);
            if (bounds == null) continue;
            List<String> ids = new ArrayList<>(pf.stringFields.length);
            for (Field f : pf.stringFields) {
                Object v = f.get(place);
                if (v instanceof String s && !s.isEmpty()) ids.add(s);
            }
            // Same order as asked; a message whose row is cut off completely has no place.
            for (int i = next; i < asked.size(); i++) {
                if (!hasId(asked.get(i), ids)) continue;
                rows.add(new Row(asked.get(i), bounds.left - originX, bounds.top - originY,
                        bounds.right - originX, bounds.bottom - originY, ids));
                next = i + 1;
                break;
            }
        }
        return rows;
    }

    private static PlaceFields placeFields(Class<?> placeClass) {
        PlaceFields cached = PLACE_FIELDS.get(placeClass);
        if (cached != null) return cached;
        Field rect = null;
        List<Field> strings = new ArrayList<>(4);
        for (Field f : SafeReflect.fields(placeClass)) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            if (f.getType() == RectF.class && rect == null) {
                f.setAccessible(true);
                rect = f;
            } else if (f.getType() == String.class) {
                f.setAccessible(true);
                strings.add(f);
            }
        }
        PlaceFields pf = new PlaceFields(rect, strings.toArray(new Field[0]));
        PLACE_FIELDS.put(placeClass, pf);
        return pf;
    }

    /** True when both lists hold the same messages at the same places. */
    public static boolean samePlaces(List<Row> a, List<Row> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            Row x = a.get(i), y = b.get(i);
            if (x.message != y.message || x.left != y.left || x.top != y.top
                    || x.right != y.right || x.bottom != y.bottom) return false;
        }
        return true;
    }

    /** True when {@code message} carries one of {@code ids} (its id or the client's id for it). */
    private static boolean hasId(Object message, List<String> ids) throws IllegalAccessException {
        if (message == null || ids.isEmpty()) return false;
        Field[] fields = messageStringFields(message.getClass());
        for (Field f : fields) {
            Object v = f.get(message);
            if (v != null && ids.contains(v)) return true;
        }
        return false;
    }

    private static Field[] messageStringFields(Class<?> messageClass) {
        Field[] cached = MESSAGE_STRING_FIELDS.get(messageClass);
        if (cached != null) return cached;
        List<Field> strings = new ArrayList<>(16);
        for (Class<?> c = messageClass; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : SafeReflect.fields(c)) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
                f.setAccessible(true);
                strings.add(f);
            }
        }
        Field[] arr = strings.toArray(new Field[0]);
        MESSAGE_STRING_FIELDS.put(messageClass, arr);
        return arr;
    }
}
