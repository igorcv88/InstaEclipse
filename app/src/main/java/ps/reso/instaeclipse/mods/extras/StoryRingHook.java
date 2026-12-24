package ps.reso.instaeclipse.mods.extras;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.mods.ui.StoryTrayHook;
import ps.reso.instaeclipse.ui.seekbar.RingArt;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Moving story rings: unseen story rings (GradientSpinner in its still, unseen state) are drawn as
 * the Characters design's glossy tube with a pearl riding around it. Many rings show at once, so
 * battery comes first: one shared ticker moves them all at about 20 frames a second, only rings
 * that are on screen right now are moved, and they stand still with phone animations off or
 * battery saver on. Seen rings, the loading spin and Close Friends' green ring stay Instagram's.
 */
public final class StoryRingHook {

    private static final String TAG = "(InstaEclipse | StoryRing): ";
    private static final String SPINNER = "com.instagram.ui.widget.gradientspinner.GradientSpinner";
    private static final long FRAME_MS = 50;
    /** How often rings that can't move right now are checked again (no focus yet, battery saver). */
    private static final long WAIT_MS = 400;

    private static Field stateField, modeField, rectField, gradientField;
    private static Field[] colorFields;
    private static Method strokeWidth;
    private static final Map<View, RingArt> ARTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<View> LIVE = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Rect TMP = new Rect();
    private static final RectF RING = new RectF();
    private static boolean ticking;
    private static PowerManager pm;
    private static volatile boolean loggedDraw, loggedFailure;

    /**
     * The design that draws the rings. A downloaded ring (Cosmetics) also needs our ring hooks when no
     * character is on: then the first design carries it (its look only shows if the download is broken).
     */
    static int ringStyle() {
        int style = FeatureFlags.seekBarDesign(FeatureFlags.seekBarRing);
        if (style <= 0 && ps.reso.instaeclipse.ui.cosmetics.Cosmetics.active(ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_RING)) return 1;
        return style;
    }

    public void install(ClassLoader cl) {
        try {
            Class<?> spinner = cl.loadClass(SPINNER);
            ArrayList<Field> ints = new ArrayList<>();
            for (Field f : spinner.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (t == RectF.class) rectField = f;
                else if (t == int[].class) ints.add(f);
                else if (t == android.graphics.LinearGradient.class) gradientField = f;
                else if (t.isEnum()) {
                    for (Object k : t.getEnumConstants()) {
                        String n = ((Enum<?>) k).name();
                        if (n.equals("INACTIVE")) stateField = f;
                        else if (n.equals("SPINNING")) modeField = f;
                    }
                }
            }
            colorFields = ints.toArray(new Field[0]);
            strokeWidth = spinner.getDeclaredMethod("getActiveStrokeWidth");
            if (stateField == null || modeField == null || rectField == null) {
                ModuleLog.line(TAG + "❌ fields not found: state=" + stateField + " mode=" + modeField + " rect=" + rectField);
                return;
            }
            for (Field f : new Field[]{stateField, modeField, rectField, gradientField}) if (f != null) f.setAccessible(true);
            for (Field f : colorFields) f.setAccessible(true);
            strokeWidth.setAccessible(true);
            RingArt.SPEED = FeatureFlags::ringSpeed;
            Method onDraw = spinner.getDeclaredMethod("onDraw", Canvas.class);
            XposedBridge.hookMethod(onDraw, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    int style = ringStyle();
                    if (style <= 0 || !(param.args[0] instanceof Canvas c)) return;
                    JitGuard.tick(param.method);
                    View v = (View) param.thisObject;
                    try {
                        if (draw(v, c, style)) param.setResult(null);
                    } catch (Throwable t) {
                        if (!loggedFailure) {
                            loggedFailure = true;
                            ModuleLog.error(TAG + "draw failed, using Instagram's ring: " + t);
                        }
                    }
                }
            });
            ModuleLog.line(TAG + "✅ " + SPINNER + ".onDraw");
            redrawEarlyRings(spinner);
            ps.reso.instaeclipse.ui.seekbar.SceneGpu.prewarm(FeatureFlags.seekBarDesign(FeatureFlags.seekBarRing),
                    FeatureFlags.seekBarDesign(FeatureFlags.seekBarChat));
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
        }
        installCompose(cl);
    }

    /**
     * Hooks go in on a background thread while Instagram starts, so the story tray may already be
     * drawn by then. A still ring never draws again by itself: it kept Instagram's ring after a cold
     * start until a scroll. Asks the rings on screen now (and a moment later) to draw again.
     */
    private static void redrawEarlyRings(Class<?> spinner) {
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable sweep = () -> {
            if (ringStyle() <= 0) return;
            int n = 0;
            java.util.ArrayDeque<View> stack = new java.util.ArrayDeque<>();
            for (View root : ps.reso.instaeclipse.mods.ui.MenuIcons.rootViews()) if (root != null) stack.push(root);
            while (!stack.isEmpty()) {
                View v = stack.pop();
                if (spinner.isInstance(v)) {
                    v.invalidate();
                    n++;
                } else if (v instanceof ViewGroup g) {
                    for (int i = 0; i < g.getChildCount(); i++) stack.push(g.getChildAt(i));
                }
            }
            if (n > 0) ModuleLog.line(TAG + "drew " + n + " early ring(s) again");
        };
        main.post(sweep);
        main.postDelayed(sweep, 1500);
    }

    // ---- Compose rings (the DM chats list and other Compose screens) ----

    private static final String NODE = "com.instagram.compose.ui.gradientspinner.GradientSpinnerNode";
    private static Field nodeSpec, specName, nodeStrokeDp;
    private static Field[] specLists;
    private static Method drawContent;
    /** The scope's no-argument packed-long getters: size and centre; the larger one is the size. */
    private static Method[] sizeMethods;
    private static final Map<Object, RingArt> NODE_ARTS = Collections.synchronizedMap(new WeakHashMap<>());
    /** Scope class -> field path to the android Canvas it draws on (found once, Compose names are obfuscated). */
    private static final Map<Class<?>, Field[]> CANVAS_PATHS = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean loggedCompose, loggedComposeFailure;

    /**
     * Compose screens (the chats list in DMs, among others) draw their rings with
     * GradientSpinnerNode instead of the GradientSpinner view. Its draw method gets the same
     * design: the ring fills the node, Instagram's stroke, the avatar drawn by drawContent.
     */
    private static void installCompose(ClassLoader cl) {
        try {
            Class<?> node = cl.loadClass(NODE);
            Method draw = null;
            int draws = 0;
            for (Method m : node.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.isSynthetic()) continue;
                if (m.getReturnType() != void.class || m.getParameterTypes().length != 1) continue;
                draw = m;
                draws++;
            }
            for (Field f : node.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (f.getType() == float.class) nodeStrokeDp = f;
                else if (!f.getType().isPrimitive() && nodeSpec == null) {
                    for (Field g : f.getType().getDeclaredFields()) {
                        if (!Modifier.isStatic(g.getModifiers()) && g.getType() == String.class) {
                            nodeSpec = f;
                            specName = g;
                        }
                    }
                }
            }
            if (draws != 1 || nodeSpec == null || nodeStrokeDp == null) {
                ModuleLog.line(TAG + "❌ compose ring: draw=" + draws + " spec=" + nodeSpec + " stroke=" + nodeStrokeDp);
                return;
            }
            ArrayList<Field> lists = new ArrayList<>();
            for (Field g : nodeSpec.getType().getDeclaredFields()) {
                if (Modifier.isStatic(g.getModifiers()) || g.getType().isPrimitive() || g.getType() == String.class) continue;
                g.setAccessible(true);
                lists.add(g);
            }
            specLists = lists.toArray(new Field[0]);
            if (!scopeReady(draw.getParameterTypes()[0])) return;
            nodeSpec.setAccessible(true);
            specName.setAccessible(true);
            nodeStrokeDp.setAccessible(true);
            XposedBridge.hookMethod(draw, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    int style = ringStyle();
                    if (style <= 0 || param.args[0] == null) return;
                    JitGuard.tick(param.method);
                    try {
                        if (drawNode(param.thisObject, param.args[0], style)) param.setResult(null);
                    } catch (Throwable t) {
                        if (!loggedComposeFailure) {
                            loggedComposeFailure = true;
                            ModuleLog.error(TAG + "compose ring failed, using Instagram's ring: " + t);
                        }
                    }
                }
            });
            ModuleLog.line(TAG + "✅ " + NODE + "." + draw.getName());
        } catch (ClassNotFoundException e) {
            ModuleLog.error(TAG + "compose ring node not in this Instagram");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ compose ring: " + t);
        }
    }

    // ---- Border rings (the chats list in DMs: Modifier.border with the story gradient) ----

    /** Border draw cache node -> its border node, filled as border nodes are made. */
    private static final Map<Object, Object> BORDERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static Field borderWidthDp, borderCache;
    private static Field[] borderRefs;
    /** Brush class -> its colour-list field (or none): brushes are few, so this stays tiny. */
    private static final Map<Class<?>, Field> BRUSH_COLORS = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean loggedBorder;

    /**
     * The DM chats list draws its story rings as a Compose border (a 2 dp gradient border round an
     * empty box behind the photo), not with GradientSpinner. The border element is found by its
     * toString text; its node keeps the width, the brush and a draw-cache node whose draw is hooked.
     * Only round borders with a story gradient (two or more colours, not Close Friends green) change.
     */
    /**
     * Newer Instagram builds keep only the bridge create method, declared to return the base node
     * type, so the border node class comes from the constructor that method calls.
     */
    private static Class<?> borderNodeFromInvokes(org.luckypray.dexkit.DexKitBridge bridge, ClassLoader cl, Class<?> element) {
        try {
            org.luckypray.dexkit.result.ClassData cd = bridge.getClassData(element.getName());
            if (cd == null) return null;
            for (org.luckypray.dexkit.result.MethodData md : cd.getMethods()) {
                if (!md.isMethod() || md.getParamCount() != 0 || Modifier.isStatic(md.getModifiers())) continue;
                for (org.luckypray.dexkit.result.MethodData inv : md.getInvokes()) {
                    if (!inv.isConstructor() || inv.getClassName().equals(element.getName())) continue;
                    Class<?> t;
                    try { t = cl.loadClass(inv.getClassName()); } catch (Throwable e) { continue; }
                    for (Field f : t.getDeclaredFields()) {
                        if (!Modifier.isStatic(f.getModifiers()) && f.getType() == float.class) return t;
                    }
                }
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "border rings: invoke lookup failed: " + t);
        }
        return null;
    }

    /**
     * The draw-cache field can be typed as an interface; the class that draws is the one the node's
     * constructor makes, found through the constructor's calls.
     */
    private static Method drawFromConstructor(org.luckypray.dexkit.DexKitBridge bridge, ClassLoader cl, Class<?> node,
                                              Class<?> type, Class<?> scope) {
        try {
            org.luckypray.dexkit.result.ClassData cd = bridge.getClassData(node.getName());
            if (cd == null) return null;
            for (org.luckypray.dexkit.result.MethodData md : cd.getMethods()) {
                if (!md.isConstructor()) continue;
                for (org.luckypray.dexkit.result.MethodData inv : md.getInvokes()) {
                    if (!inv.isConstructor()) continue;
                    Class<?> k;
                    try { k = cl.loadClass(inv.getClassName()); } catch (Throwable e) { continue; }
                    if (!type.isAssignableFrom(k)) continue;
                    for (Method m : k.getDeclaredMethods()) {
                        if (!Modifier.isStatic(m.getModifiers()) && !Modifier.isAbstract(m.getModifiers())
                                && m.getReturnType() == void.class && m.getParameterTypes().length == 1
                                && m.getParameterTypes()[0] == scope) return m;
                    }
                }
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "border rings: draw lookup failed: " + t);
        }
        return null;
    }

    public static void installBorder(org.luckypray.dexkit.DexKitBridge bridge, ClassLoader cl) {
        if (bridge == null) return;
        try {
            Class<?> element = null;
            for (org.luckypray.dexkit.result.MethodData md : ps.reso.instaeclipse.utils.core.DexKitQueryCache.findMethod(bridge,
                    org.luckypray.dexkit.query.FindMethod.create().matcher(org.luckypray.dexkit.query.matchers.MethodMatcher.create()
                            .usingStrings("BorderModifierNodeElement(width=")))) {
                Class<?> k = md.getMethodInstance(cl).getDeclaringClass();
                if (element != null && element != k) { element = null; break; }
                element = k;
            }
            if (element == null) {
                ModuleLog.line(TAG + "border rings: element not found");
                return;
            }
            // The node: what the element's no-argument create method returns, holding a float width.
            Class<?> node = null;
            for (Method m : element.getDeclaredMethods()) {
                Class<?> t = m.getReturnType();
                if (m.getParameterTypes().length != 0 || Modifier.isStatic(m.getModifiers()) || t.isPrimitive()
                        || t == String.class || t == Object.class || t == element) continue;
                for (Field f : t.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) && f.getType() == float.class) { node = t; break; }
                }
            }
            if (node == null) node = borderNodeFromInvokes(bridge, cl, element);
            if (node == null) {
                ModuleLog.line(TAG + "border rings: node not found on " + element.getName());
                return;
            }
            Class<?> spinner = cl.loadClass(NODE);
            Class<?> scope = null;
            for (Method m : spinner.getDeclaredMethods()) {
                if (!Modifier.isStatic(m.getModifiers()) && !m.isSynthetic() && m.getReturnType() == void.class
                        && m.getParameterTypes().length == 1) scope = m.getParameterTypes()[0];
            }
            if (scope == null || !scopeReady(scope)) return;
            Method draw = null;
            ArrayList<Field> refs = new ArrayList<>();
            for (Field f : node.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> t = f.getType();
                if (t == float.class) borderWidthDp = f;
                else if (!t.isPrimitive()) {
                    Method d = null;
                    try {
                        for (Method m : t.getDeclaredMethods()) {
                            if (!Modifier.isStatic(m.getModifiers()) && m.getReturnType() == void.class
                                    && m.getParameterTypes().length == 1 && m.getParameterTypes()[0] == scope) d = m;
                        }
                    } catch (Throwable ignored) { }
                    if (d == null && Modifier.isFinal(f.getModifiers()) && (t.isInterface() || Modifier.isAbstract(t.getModifiers())))
                        d = drawFromConstructor(bridge, cl, node, t, scope);
                    if (d != null && Modifier.isFinal(f.getModifiers())) { draw = d; borderCache = f; }
                    else refs.add(f);
                }
            }
            if (draw == null || borderWidthDp == null) {
                ModuleLog.line(TAG + "border rings: draw " + draw + " width " + borderWidthDp + " on " + node.getName());
                return;
            }
            for (Field f : refs) f.setAccessible(true);
            borderRefs = refs.toArray(new Field[0]);
            borderWidthDp.setAccessible(true);
            borderCache.setAccessible(true);
            XposedBridge.hookAllConstructors(node, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object cache = borderCache.get(param.thisObject);
                        if (cache != null) BORDERS.put(cache, param.thisObject);
                    } catch (Throwable ignored) { }
                }
            });
            XposedBridge.hookMethod(draw, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    int style = ringStyle();
                    if (style <= 0 || param.args[0] == null) return;
                    Object border = BORDERS.get(param.thisObject);
                    if (border == null) return;
                    JitGuard.tick(param.method);
                    try {
                        if (drawBorder(border, param.args[0], style)) param.setResult(null);
                    } catch (Throwable t) {
                        if (!loggedComposeFailure) {
                            loggedComposeFailure = true;
                            ModuleLog.error(TAG + "border ring failed, using Instagram's ring: " + t);
                        }
                    }
                }
            });
            ModuleLog.line(TAG + "✅ border rings " + node.getName() + " draw " + draw.getDeclaringClass().getName() + "." + draw.getName());
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ border rings: " + t);
        }
    }

    /** Our ring instead of one round story-gradient border; false leaves every other border alone. */
    private static boolean drawBorder(Object border, Object scope, int style) throws Exception {
        float dp = borderWidthDp.getFloat(border);
        if (dp <= 0f || dp > 4f) return false;
        int[] cols = null;
        for (Field f : borderRefs) {
            Object brush = f.get(border);
            if (brush == null) continue;
            cols = brushColors(brush);
            if (cols != null) break;
        }
        if (cols == null || cols.length < 2 || StoryTrayHook.isCloseFriends(cols)) return false;
        long box = nodeSize(scope);
        float width = Float.intBitsToFloat((int) (box >> 32)), height = Float.intBitsToFloat((int) box);
        float density = android.content.res.Resources.getSystem().getDisplayMetrics().density;
        float w = dp * density;
        // Round and avatar sized only: a story ring, not a gradient button or card.
        if (Math.abs(width - height) > 1.5f || width <= 2f * w || width > 160f * density) return false;
        Canvas c = canvasOf(scope);
        if (c == null) return skip("no canvas on " + scope.getClass().getName());
        // The photo is a sibling drawn after this box, so the ring goes first.
        drawRing(border, c, scope, style, width, height, w, false);
        if (!loggedBorder) {
            loggedBorder = true;
            ModuleLog.line(TAG + "first border ring: design " + style + ", size " + width + ", stroke " + w + ", colours " + cols.length);
        }
        return true;
    }

    /** The ARGB colours of a gradient brush (its list of colours), or null for other brushes. */
    @Nullable
    private static int[] brushColors(Object brush) throws IllegalAccessException {
        Class<?> k = brush.getClass();
        Field f = BRUSH_COLORS.get(k);
        if (f == null) {
            f = NONE;
            for (Class<?> c = k; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field g : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(g.getModifiers()) && java.util.List.class.isAssignableFrom(g.getType())) {
                        g.setAccessible(true);
                        Object v = g.get(brush);
                        if (v instanceof java.util.List<?> l && !l.isEmpty() && StoryTrayHook.toArgbColors(l) != null) {
                            f = g;
                            break;
                        }
                    }
                }
                if (f != NONE) break;
            }
            BRUSH_COLORS.put(k, f);
        }
        if (f == NONE) return null;
        Object v = f.get(brush);
        return v instanceof java.util.List<?> l && !l.isEmpty() ? StoryTrayHook.toArgbColors(l) : null;
    }

    private static final Field NONE;
    static {
        Field none = null;
        try {
            none = StoryRingHook.class.getDeclaredField("loggedBorder");
        } catch (NoSuchFieldException ignored) { }
        NONE = none;
    }

    /** Finds drawContent and the size getters on Compose's content draw scope; false when they aren't there. */
    private static synchronized boolean scopeReady(Class<?> scope) {
        if (drawContent != null && drawContent.getDeclaringClass() == scope) return true;
        Method content = null;
        int contents = 0;
        for (Method m : scope.getDeclaredMethods()) {
            if (m.getParameterTypes().length == 0 && m.getReturnType() == void.class) {
                content = m;
                contents++;
            }
        }
        ArrayList<Method> sizes = new ArrayList<>();
        for (Method m : scope.getMethods()) {
            if (m.getParameterTypes().length == 0 && m.getReturnType() == long.class) sizes.add(m);
        }
        if (contents != 1 || sizes.isEmpty()) {
            ModuleLog.line(TAG + "❌ compose ring: drawContent " + contents + ", size getters " + sizes.size()
                    + " on " + scope.getName());
            return false;
        }
        content.setAccessible(true);
        sizeMethods = sizes.toArray(new Method[0]);
        drawContent = content;
        return true;
    }

    /** The node's width and height from the scope's packed-long getters (size and centre; the larger is the size). */
    private static long nodeSize(Object scope) throws Exception {
        float width = 0f, height = 0f;
        for (Method m : sizeMethods) {
            long packed = (Long) m.invoke(scope);
            float x = Float.intBitsToFloat((int) (packed >> 32)), y = Float.intBitsToFloat((int) packed);
            if (Float.isFinite(x) && Float.isFinite(y) && x > width && y > 0f) { width = x; height = y; }
        }
        return ((long) Float.floatToRawIntBits(width) << 32) | (Float.floatToRawIntBits(height) & 0xffffffffL);
    }

    /**
     * Draws the design in a ring that fills a {@code width x height} box with Instagram's stroke,
     * then the content. With {@code contentFirst} the content goes first, so a character can lean
     * over the photo when the photo is that content.
     */
    private static void drawRing(Object key, Canvas c, Object scope, int style, float width, float height, float w,
                                 boolean contentFirst) throws Exception {
        float size = Math.min(width, height);
        float cx = width / 2f, cy = height / 2f;
        RectF ring = new RectF(cx - size / 2f + w / 2f, cy - size / 2f + w / 2f, cx + size / 2f - w / 2f, cy + size / 2f - w / 2f);
        RingArt art = NODE_ARTS.get(key);
        if (art == null || art.style() != style) {
            art = new RingArt(style, System.identityHashCode(key));
            NODE_ARTS.put(key, art);
        }
        if (art.scene()) {
            if (contentFirst) drawContent.invoke(scope);
            float r = ring.width() / 2f;
            boolean dark = (android.content.res.Resources.getSystem().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            if (!art.drawScene(c, cx, cy, r, w, r + w / 2f - w * 2.25f, 0L, dark)) art.draw(c, ring, w, 0L, false);
            if (!contentFirst) drawContent.invoke(scope);
        } else {
            art.draw(c, ring, w, 0L, false);
            drawContent.invoke(scope);
        }
    }

    /** Draws our ring for one Compose ring; false leaves it to Instagram (seen, error, Close Friends, unknown). */
    private static boolean drawNode(Object node, Object scope, int style) throws Exception {
        Object spec = nodeSpec.get(node);
        if (spec == null) return skip("no spec");
        Object name = specName.get(spec);
        if ("inactive".equals(name) || "error".equals(name)) return skip("spec " + name);
        for (Field f : specLists) {
            if (f.get(spec) instanceof java.util.List<?> list && !list.isEmpty()) {
                int[] cols = StoryTrayHook.toArgbColors(list);
                if (cols == null) continue;
                if (cols.length < 2 || StoryTrayHook.isCloseFriends(cols)) return skip("colours " + cols.length);   // one colour = seen grey
            }
        }
        Canvas c = canvasOf(scope);
        if (c == null) return skip("no canvas on " + scope.getClass().getName());
        // The canvas is at the node's top-left; the scope knows the node's size.
        long box = nodeSize(scope);
        float width = Float.intBitsToFloat((int) (box >> 32)), height = Float.intBitsToFloat((int) box);
        float density = android.content.res.Resources.getSystem().getDisplayMetrics().density;
        float w = nodeStrokeDp.getFloat(node) * density;
        float size = Math.min(width, height);
        if (w <= 0f || size <= 2f * w) return skip("size " + width + "x" + height + " stroke " + w);
        // The avatar is this node's content: the character goes over it.
        drawRing(node, c, scope, style, width, height, w, true);
        if (!loggedCompose) {
            loggedCompose = true;
            ModuleLog.line(TAG + "first compose ring: design " + style + ", spec " + name + ", size " + size + ", stroke " + w);
        }
        return true;
    }

    private static final Set<String> SKIPS = Collections.synchronizedSet(new java.util.HashSet<>());

    /** Logs once why a Compose ring is left to Instagram, so a device check shows the reason. */
    private static boolean skip(String why) {
        if (SKIPS.size() < 12 && SKIPS.add(why)) ModuleLog.line(TAG + "compose ring left to Instagram: " + why);
        return false;
    }

    /** The android Canvas behind a Compose draw scope: a short field walk, remembered per scope class. */
    @Nullable
    private static Canvas canvasOf(Object scope) throws IllegalAccessException {
        Field[] path = CANVAS_PATHS.get(scope.getClass());
        if (path == null) {
            path = findCanvasPath(scope);
            if (path == null) return null;
            CANVAS_PATHS.put(scope.getClass(), path);
            StringBuilder b = new StringBuilder();
            for (Field f : path) b.append(' ').append(f.getDeclaringClass().getName()).append('.').append(f.getName());
            ModuleLog.line(TAG + "compose canvas path" + b);
        }
        Object o = scope;
        for (Field f : path) {
            if (o == null) return null;
            o = f.get(o);
        }
        return o instanceof Canvas canvas ? canvas : null;
    }

    /** Breadth-first through instance fields, up to four steps, to the first android Canvas. */
    @Nullable
    private static Field[] findCanvasPath(Object scope) {
        java.util.ArrayDeque<Object[]> queue = new java.util.ArrayDeque<>();
        java.util.Set<Object> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        queue.add(new Object[]{scope, new Field[0]});
        seen.add(scope);
        while (!queue.isEmpty()) {
            Object[] item = queue.poll();
            Object o = item[0];
            Field[] path = (Field[]) item[1];
            if (path.length >= 4) continue;
            for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                if (k.getName().startsWith("android.") || k.getName().startsWith("java.")) break;
                for (Field f : k.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> t = f.getType();
                    if (t.isPrimitive() || t.isArray() || t == String.class) continue;
                    Object v;
                    try {
                        f.setAccessible(true);
                        v = f.get(o);
                    } catch (Throwable e) {
                        continue;
                    }
                    if (v == null || !seen.add(v)) continue;
                    Field[] next = java.util.Arrays.copyOf(path, path.length + 1);
                    next[path.length] = f;
                    if (v instanceof Canvas) return next;
                    if (v instanceof View || v instanceof Context) continue;
                    queue.add(new Object[]{v, next});
                }
            }
        }
        return null;
    }

    private static boolean draw(View v, Canvas c, int style) throws Exception {
        boolean ok = ownRing(v);
        RingOverlay over = OVERLAYS.get(v);
        if (!ok) {
            synchronized (LIVE) {
                LIVE.remove(v);
            }
            if (over != null && over.active) {
                over.active = false;
                over.invalidateSelf();
            }
            return false;
        }
        RectF r = (RectF) rectField.get(v);
        float w = (Float) strokeWidth.invoke(v);
        if (r == null || r.width() <= 0f || w <= 0f) return false;
        RING.set(r);
        RingArt art = ARTS.get(v);
        if (art == null || art.style() != style) {
            art = new RingArt(style, System.identityHashCode(v));
            ARTS.put(v, art);
        }
        boolean moving = moving(v.getContext()) && RingArt.speed(style) > 0f;
        // The character's own ring is drawn over the avatar by the parent's overlay, so it can use
        // the gap round the photo; this view then draws nothing.
        if (art.scene() && v.getParent() instanceof ViewGroup parent) {
            if (over == null || over.host != parent) {
                if (over != null && over.host != null) over.host.getOverlay().remove(over);
                over = new RingOverlay(v, parent);
                parent.getOverlay().add(over);
                OVERLAYS.put(v, over);
            }
            over.set(art, r, w);
            if (!loggedDraw) {
                loggedDraw = true;
                ModuleLog.line(TAG + "first ring: own scene " + style + ", size " + v.getWidth() + ", stroke " + w
                        + ", host " + parent.getClass().getSimpleName() + " " + parent.getWidth() + "x" + parent.getHeight());
            }
            join(v);   // also when still: it starts once speed or battery saver allow
            return true;
        }
        if (over != null && over.active) {
            over.active = false;
            over.invalidateSelf();
        }
        art.draw(c, RING, w, moving ? SystemClock.uptimeMillis() : 0L, moving);
        if (!loggedDraw) {
            loggedDraw = true;
            ModuleLog.line(TAG + "first ring: design " + style + ", size " + v.getWidth() + ", stroke " + w + ", moving " + moving);
        }
        join(v);   // also when still: it starts once speed or battery saver allow
        return true;
    }

    /** Only the still, unseen ring: seen (grey), error, the loading spin and Close Friends stay Instagram's. */
    private static boolean ownRing(View v) throws Exception {
        Object state = stateField.get(v), mode = modeField.get(v);
        if (state == null || mode == null) return false;
        if (!"ACTIVE".equals(((Enum<?>) state).name()) || !"SOLID".equals(((Enum<?>) mode).name())) return false;
        if (gradientField != null && gradientField.get(v) == null) return false;
        for (Field f : colorFields) {
            int[] cols = (int[]) f.get(v);
            if (cols != null && cols.length > 0 && StoryTrayHook.isCloseFriends(cols)) return false;
        }
        return true;
    }

    private static final Map<View, RingOverlay> OVERLAYS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Draws one ring's character scene in its parent's overlay, on top of the avatar, at the ring's
     * place. It follows the ring's moves and press animation, and hides as soon as the ring is seen,
     * hidden, recycled away or the design is turned off.
     */
    private static final class RingOverlay extends Drawable {
        final WeakReference<View> ring;
        final ViewGroup host;
        RingArt art;
        final RectF box = new RectF();
        private final RectF fallback = new RectF();
        float stroke;
        boolean active;

        RingOverlay(View ring, ViewGroup host) {
            this.ring = new WeakReference<>(ring);
            this.host = host;
        }

        void set(RingArt a, RectF r, float w) {
            boolean changed = !active || art != a || !box.equals(r) || stroke != w;
            art = a;
            box.set(r);
            stroke = w;
            active = true;
            setBounds(0, 0, Math.max(1, host.getWidth()), Math.max(1, host.getHeight()));
            if (changed) invalidateSelf();
        }

        @Override
        public void draw(@NonNull Canvas c) {
            View v = ring.get();
            if (!active || art == null || v == null || v.getParent() != host || !v.isShown() || v.getAlpha() <= 0f) return;
            if (ringStyle() != art.style()) return;
            setBounds(0, 0, Math.max(1, host.getWidth()), Math.max(1, host.getHeight()));
            boolean moving = moving(v.getContext()) && RingArt.speed(art.style()) > 0f;
            boolean dark = (v.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            int n = c.save();
            c.translate(v.getLeft(), v.getTop());
            if (!v.getMatrix().isIdentity()) c.concat(v.getMatrix());
            float cx = box.centerX(), cy = box.centerY();
            float r = Math.min(box.width(), box.height()) / 2f;
            float outer = r + stroke / 2f;
            float avatar = outer - stroke * 2.25f;
            long now = moving ? SystemClock.uptimeMillis() : 0L;
            if (!art.drawScene(c, cx, cy, r, stroke, avatar, now, dark)) {
                // a downloaded ring still compiling (or a shader that failed): the plain ring meanwhile
                fallback.set(cx - r, cy - r, cx + r, cy + r);
                art.draw(c, fallback, stroke, now, moving);
            }
            c.restoreToCount(n);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(@Nullable ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static boolean moving(Context ctx) {
        if (!ValueAnimator.areAnimatorsEnabled()) return false;
        if (pm == null) pm = (PowerManager) ctx.getApplicationContext().getSystemService(Context.POWER_SERVICE);
        return pm == null || !pm.isPowerSaveMode();
    }

    /** Whether this ring's design is set to move (its speed can change while Instagram runs). */
    private static boolean speedOn(View v) {
        RingArt a = ARTS.get(v);
        return a != null && RingArt.speed(a.style()) > 0f;
    }

    /** Ring views seen drawing a character: they rejoin the tick when they come back on screen. */
    private static final Set<View> KNOWN = Collections.newSetFromMap(new WeakHashMap<>());
    /** Window trees that already tell us when Instagram comes back to the front. */
    private static final Set<android.view.ViewTreeObserver> FOCUS_WATCHED = Collections.newSetFromMap(new WeakHashMap<>());

    /** A ring that drew a character: on the tick from now on, and woken again after a scroll or a trip to the background. */
    private static void join(View v) {
        if (LIVE.add(v)) startTicker();
        if (KNOWN.add(v)) {
            v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(@NonNull View view) {
                    watchFocus(view);
                    wake(view);
                }
                @Override public void onViewDetachedFromWindow(@NonNull View view) {}
            });
        }
        watchFocus(v);
    }

    /**
     * Instagram's display lists are replayed without calling onDraw again, so a ring that left the
     * tick (scrolled away, app in the background) would stay frozen: a ring coming back is put on
     * the tick and redrawn here instead of waiting for Instagram to draw it again.
     */
    private static void wake(View v) {
        RingOverlay o = OVERLAYS.get(v);
        if (o != null && o.active) o.invalidateSelf();
        else v.invalidate();
        if (LIVE.add(v)) startTicker();
    }

    private static void watchFocus(View v) {
        if (!v.isAttachedToWindow()) return;
        android.view.ViewTreeObserver vto = v.getViewTreeObserver();
        if (!vto.isAlive() || !FOCUS_WATCHED.add(vto)) return;
        vto.addOnWindowFocusChangeListener(has -> {
            if (!has) return;
            View[] all;
            synchronized (KNOWN) {
                all = KNOWN.toArray(new View[0]);
            }
            for (View k : all) if (k != null && k.isAttachedToWindow()) wake(k);
        });
    }

    private static void startTicker() {
        if (ticking) return;
        ticking = true;
        android.view.Choreographer.getInstance().postFrameCallback(TICK);
    }

    private static long lastFrame;
    private static final ps.reso.instaeclipse.utils.pacing.FrameTrace RING_TRACE = new ps.reso.instaeclipse.utils.pacing.FrameTrace("rings");

    /**
     * One frame for every ring that is on screen, from the display's own frame clock (a frame
     * callback runs before Instagram's layout, so a busy scroll can't starve it like a posted
     * message). A ring that scrolled away or went to the background drops out and is woken again
     * by its attach / window focus listener. A ring that is there but can't move yet (speed still,
     * battery saver, animations off) is checked again a little later.
     */
    private static final android.view.Choreographer.FrameCallback TICK = new android.view.Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameNanos) {
            long ms = frameNanos / 1_000_000L;
            if (ms - lastFrame < FRAME_MS - 4) {                 // early: sleep until the next ring frame, not every vsync
                android.view.Choreographer.getInstance().postFrameCallbackDelayed(this, Math.max(1, FRAME_MS - 8 - (ms - lastFrame)));
                return;
            }
            lastFrame = ms;
            View[] rings;
            synchronized (LIVE) {
                if (FeatureFlags.seekBarDesign(FeatureFlags.seekBarRing) <= 0) LIVE.clear();   // design turned off
                rings = LIVE.toArray(new View[0]);
            }
            boolean any = false, waiting = false;
            boolean moving = rings.length > 0 && moving(rings[0].getContext());
            for (View v : rings) {
                if (v == null) continue;
                if (!v.isAttachedToWindow()) {
                    synchronized (LIVE) {
                        LIVE.remove(v);
                    }
                } else if (v.getWindowVisibility() != View.VISIBLE) {
                    waiting = true;                                // in the background: look again in a moment
                } else if (moving && speedOn(v) && v.hasWindowFocus() && v.isShown() && v.getGlobalVisibleRect(TMP)) {   // a menu or sheet window over the feed: wait, focus coming back wakes it
                    RingOverlay o = OVERLAYS.get(v);
                    if (o != null && o.active) o.invalidateSelf();
                    else v.invalidate();
                    any = true;
                } else {
                    waiting = true;
                }
            }
            if (any) RING_TRACE.frame();
            if (any) android.view.Choreographer.getInstance().postFrameCallback(this);
            else if (waiting) android.view.Choreographer.getInstance().postFrameCallbackDelayed(this, WAIT_MS);
            else ticking = false;
        }
    };
}
