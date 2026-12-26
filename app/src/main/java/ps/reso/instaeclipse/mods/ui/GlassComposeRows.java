package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.os.Looper;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass messages that are Compose rows inside the View based chat list. Instagram draws a message
 * of that list either with Views ({@link GlassClassicBubbles}) or with Compose, row by row; there
 * the bubble is no View background but a rounded fill on the row's canvas.
 *
 * <p>{@link GlassBubbleHook.Fills} meets that fill and hands it over. The same glass as for a View
 * bubble is drawn in its place. What is behind it must follow the bubble while the list scrolls, so
 * its place in the window has to be known: Compose draws parts of a row into RenderNodes of their
 * own, so which canvas belongs to which node, and where a node is drawn in its parent, is noted
 * while the row is recorded and added up before every frame.
 */
@SuppressLint("NewApi") // runs only while GlassBubbleHook.on() is true (Android 12+)
final class GlassComposeRows {
    private static final String TAG = "(InstaEclipse | GlassBubbles) ";

    private GlassComposeRows() {}

    /** Stands for the row's own canvas among its nodes. */
    private static final Object ROOT = new Object();

    /** One glass bubble and where it is in the node it was drawn into. */
    private static final class Fill extends GlassClassicBubbles.Glass {
        float x, y;
        final RectF box = new RectF();
    }

    /** Where a node is drawn: in which node, and the offset of the canvas there. */
    static final class Edge {
        final WeakReference<Object> parent;
        final float dx, dy;

        Edge(Object parent, float dx, float dy) {
            this.parent = new WeakReference<>(parent);
            this.dx = dx;
            this.dy = dy;
        }
    }

    private static final class Row {
        final Map<Object, List<Fill>> fills = new WeakHashMap<>();
        /** Glass of the last recording of a node, used again by the next one. */
        final Map<Object, List<Fill>> spare = new WeakHashMap<>();
        final Map<Object, Edge> edges = new WeakHashMap<>();
    }

    private static final Map<View, Row> rows = new WeakHashMap<>();
    private static final Map<Canvas, Object> canvases = new IdentityHashMap<>();
    private static final List<XC_MethodHook.Unhook> hooks = new ArrayList<>();
    private static Row row;
    private static WeakReference<View> rowView = new WeakReference<>(null);
    private static boolean broken, logged;
    private static int found, drawn, left;
    private static String lastReason = "";

    // ------------------------------------------------------------------ the list

    static void start() {
        if (!hooks.isEmpty() || broken) return;
        try {
            XC_MethodHook begin = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (row == null || GlassBubbleHook.Fills.own() || !(p.getResult() instanceof Canvas c)
                            || Looper.myLooper() != Looper.getMainLooper()) return;
                    JitGuard.tick(p.method);
                    recording(c, p.thisObject);
                }
            };
            hooks.add(XposedBridge.hookMethod(RenderNode.class.getMethod("beginRecording"), begin));
            hooks.add(XposedBridge.hookMethod(RenderNode.class.getMethod("beginRecording", int.class, int.class), begin));
            hooks.add(XposedBridge.hookMethod(RecordingCanvas.class.getMethod("drawRenderNode", RenderNode.class), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (row == null || GlassBubbleHook.Fills.own() || Looper.myLooper() != Looper.getMainLooper()) return;
                    JitGuard.tick(p.method);
                    placed((Canvas) p.thisObject, p.args[0]);
                }
            }));
        } catch (Throwable t) {
            broken = true;
            lastReason = "hooks: " + t.getClass().getSimpleName();
            ModuleLog.error(TAG + "Compose rows: " + t);
            unhook();
        }
    }

    private static void unhook() {
        for (XC_MethodHook.Unhook u : hooks) {
            try { u.unhook(); } catch (Throwable ignored) {}
        }
        hooks.clear();
    }

    /** Gives every row back to Instagram. */
    static void stop() {
        unhook();
        row = null;
        canvases.clear();
        List<View> views = new ArrayList<>(rows.keySet());
        rows.clear();
        for (View v : views) if (v != null) GlassBubbleHook.redrawRows(v);
    }

    static void redraw() {
        for (View v : new ArrayList<>(rows.keySet())) if (v != null) GlassBubbleHook.redrawRows(v);
    }

    static void beginScan() { found = 0; }

    static int scanned() { return found; }

    /** True when {@code v} draws with Compose. One seen for the first time may have been drawn without glass. */
    static boolean found(View v) {
        if (GlassBubbleHook.composeView == null || !GlassBubbleHook.composeView.isInstance(v)) return false;
        found++;
        if (!rows.containsKey(v)) {
            rows.put(v, new Row());
            GlassBubbleHook.redrawRows(v);
        }
        return true;
    }

    // ------------------------------------------------------------------ recording a row

    static void enter(View v, Object canvas) {
        Row r = rows.get(v);
        if (r == null) rows.put(v, r = new Row());
        row = r;
        rowView = new WeakReference<>(v);
        canvases.clear();
        if (canvas instanceof Canvas c) recording(c, ROOT);
    }

    static void exit() {
        Row r = row;
        View v = rowView.get();
        row = null;
        canvases.clear();
        if (r != null && v != null) align(v, r);
    }

    private static void recording(Canvas c, Object node) {
        canvases.put(c, node);
        List<Fill> old = row.fills.remove(node);
        if (old != null) row.spare.put(node, old);
    }

    private static final Matrix matrix = new Matrix();
    private static final float[] mv = new float[9];

    private static void placed(Canvas c, Object child) {
        Object node = canvases.get(c);
        if (node == null || node == child) return;
        c.getMatrix(matrix);
        matrix.getValues(mv);
        row.edges.put(child, new Edge(node, mv[Matrix.MTRANS_X], mv[Matrix.MTRANS_Y]));
    }

    private static GlassClassicBubbles.Glass stay(String why) {
        left++;
        lastReason = why;
        return null;
    }

    /**
     * Draws glass in place of one bubble fill: a rounded rect, or a path that is one with different
     * corners. Null leaves the fill to Instagram.
     */
    static GlassClassicBubbles.Glass draw(Canvas canvas, Paint paint, RectF box, Path path, float radius) {
        if (broken || row == null || !(canvas instanceof RecordingCanvas c)) return null;
        if (Looper.myLooper() != Looper.getMainLooper()) return null;
        try {
            float[] radii;
            if (path == null) {
                float r = Math.min(radius, Math.min(box.width(), box.height()) / 2f);
                radii = new float[]{r, r, r, r};
            } else {
                radii = radii(path.approximate(0.25f), box.left, box.top, box.right, box.bottom);
                if (radii == null) return stay("path is not a rounded rect");
            }
            Object node = canvases.get(c);
            if (node == null) node = ROOT;
            List<Fill> here = row.fills.get(node);
            Fill under = here == null ? null : here.get(here.size() - 1);
            // a reaction pill is a border fill with the pill on it: one piece of glass, not two
            if (under != null && ringed(under.box, box, GlassClassicBubbles.host.density)) return under;
            List<Fill> spare = row.spare.get(node);
            Fill f = spare == null || spare.isEmpty() ? new Fill() : spare.remove(spare.size() - 1);
            c.getMatrix(matrix);
            matrix.getValues(mv);
            f.x = mv[Matrix.MTRANS_X] + box.left * mv[Matrix.MSCALE_X];
            f.y = mv[Matrix.MTRANS_Y] + box.top * mv[Matrix.MSCALE_Y];
            if (!GlassClassicBubbles.paintFill(f, c, paint, box, radii)) return stay("no backdrop, or not a solid fill");
            f.box.set(box);
            row.fills.computeIfAbsent(node, k -> new ArrayList<>(2)).add(f);
            drawn++;
            if (!logged) {
                logged = true;
                ModuleLog.line(TAG + "first Compose bubble " + Math.round(box.width()) + "x" + Math.round(box.height()));
            }
            return f;
        } catch (Throwable t) {
            broken = true; // Instagram's own bubbles from here on, never an empty one
            lastReason = "draw: " + t;
            ModuleLog.error(TAG + "Compose bubble: " + t);
            return null;
        }
    }

    // ------------------------------------------------------------------ geometry

    /** Is there glass of this size in the row being drawn? The node it is in may not be placed yet. */
    static boolean covers(float w, float h) {
        if (row == null) return false;
        for (List<Fill> fills : row.fills.values()) {
            for (Fill f : fills) if (Math.abs(f.box.width() - w) < 1.5f && Math.abs(f.box.height() - h) < 1.5f) return true;
        }
        return false;
    }

    /** Is {@code in} a pill lying on {@code out} with only a thin even border of it left around? */
    static boolean ringed(RectF out, RectF in, float d) {
        if (out.height() > 48 * d) return false;
        float l = in.left - out.left, t = in.top - out.top, r = out.right - in.right, b = out.bottom - in.bottom;
        float lo = Math.min(Math.min(l, t), Math.min(r, b)), hi = Math.max(Math.max(l, t), Math.max(r, b));
        return lo >= 0 && hi > 0 && hi <= 5 * d && hi - lo <= 1.5f * d;
    }

    /**
     * The corner radii (top left, top right, bottom right, bottom left) of an outline given as
     * {@link Path#approximate} points, or null when it is not a rounded rect.
     */
    static float[] radii(float[] pts, float l, float t, float r, float b) {
        if (pts == null || pts.length < 12 || r - l < 1 || b - t < 1) return null;
        float topL = r, topR = l, bottomL = r, bottomR = l;
        for (int i = 0; i + 2 < pts.length; i += 3) {
            float x = pts[i + 1], y = pts[i + 2];
            if (y - t < 0.05f) { topL = Math.min(topL, x); topR = Math.max(topR, x); }
            if (b - y < 0.05f) { bottomL = Math.min(bottomL, x); bottomR = Math.max(bottomR, x); }
        }
        if (topL > topR || bottomL > bottomR) return null;
        float[] out = {topL - l, r - topR, r - bottomR, bottomL - l};
        float max = Math.min(r - l, b - t) / 2f;
        for (int i = 0; i < 4; i++) {
            if (out[i] > max + 1.5f) return null;
            out[i] = Math.max(0f, Math.min(max, out[i]));
        }
        for (int i = 0; i + 2 < pts.length; i += 3) {
            if (Math.abs(distance(pts[i + 1], pts[i + 2], l, t, r, b, out)) > 1.5f) return null;
            // the middle of every line too: other shapes can have all their corners on the edge
            if (i > 0 && Math.abs(distance((pts[i + 1] + pts[i - 2]) / 2f, (pts[i + 2] + pts[i - 1]) / 2f,
                    l, t, r, b, out)) > 1.5f) return null;
        }
        return out;
    }

    /** Signed distance of a point to the edge of a rounded rect. */
    private static float distance(float x, float y, float l, float t, float r, float b, float[] radii) {
        float cx = (l + r) / 2f, cy = (t + b) / 2f;
        float k = x < cx ? (y < cy ? radii[0] : radii[3]) : (y < cy ? radii[1] : radii[2]);
        float qx = Math.abs(x - cx) - (r - l) / 2f + k, qy = Math.abs(y - cy) - (b - t) / 2f + k;
        return (float) Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - k;
    }

    private static final int[] at = new int[2];

    /** Before every frame: keeps the chat background in place behind every bubble. */
    static void align() {
        for (Map.Entry<View, Row> e : rows.entrySet()) {
            View v = e.getKey();
            if (v != null && v.isAttachedToWindow()) align(v, e.getValue());
        }
    }

    /** Where a node is on the row: its own place in its parent and the place of every parent, added up. */
    static float[] offset(Object node, Map<Object, Edge> edges) {
        float x = 0, y = 0;
        for (int i = 0; i < 16 && node instanceof RenderNode n; i++) {
            x += n.getLeft() + n.getTranslationX();
            y += n.getTop() + n.getTranslationY();
            Edge edge = edges.get(n);
            if (edge == null) break;
            x += edge.dx;
            y += edge.dy;
            node = edge.parent.get();
        }
        return new float[]{x, y};
    }

    private static void align(View v, Row r) {
        GlassBubbleHook.Host host = GlassClassicBubbles.host;
        if (host == null || r.fills.isEmpty()) return;
        v.getLocationInWindow(at);
        for (Map.Entry<Object, List<Fill>> e : r.fills.entrySet()) {
            float[] o = offset(e.getKey(), r.edges);
            float x = at[0] + o[0], y = at[1] + o[1];
            for (Fill f : e.getValue()) {
                f.align.setTranslationX(host.at[0] - x - f.x);
                f.align.setTranslationY(host.at[1] - y - f.y);
            }
        }
    }

    /** Part of the glass report's line on chat bubbles. */
    static String status() {
        if (broken) return "Compose rows off after an error (" + lastReason + ")";
        return "Compose rows: " + drawn + " drawn, " + left + " left" + (lastReason.isEmpty() ? "" : " (last: " + lastReason + ")")
                + (GlassBubbleHook.redrawState.isEmpty() ? "" : ", " + GlassBubbleHook.redrawState);
    }
}
