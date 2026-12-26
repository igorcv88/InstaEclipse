package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.Shape;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass messages in Instagram's View based chat list (a RecyclerView). {@link GlassBubbleHook} does
 * the same for the Compose list, {@link GlassComposeRows} for the Compose rows inside this one.
 *
 * <p>There a bubble is the background of a message view: a LayerDrawable of ShapeDrawables that all
 * share one app-defined Shape (fill, outline, overlay). That structure is how a bubble is found, so
 * no obfuscated name is used. When its fill is drawn, a RenderNode is drawn instead that holds the
 * blurred chat background and Instagram's own fill made translucent, run through the
 * {@link GlassLens}. Size and corners come from what the Shape itself draws.
 *
 * <p>While the list scrolls Instagram does not draw a bubble again, it only moves it. The chat
 * background inside each bubble is therefore a child node, moved before every frame to where the
 * bubble is now (the approach of WaEnhancerX's NativeBubbleGlass, GPL-3.0).
 *
 * <p>Anything unexpected leaves that bubble to Instagram.
 */
@SuppressLint("NewApi") // everything here runs only while GlassBubbleHook.on() is true (Android 12+)
final class GlassClassicBubbles {
    private static final String TAG = "(InstaEclipse | GlassBubbles) ";

    private static final int MAX_SHAPE_CLASSES = 4;
    private static final java.util.Set<Class<?>> hooked = new java.util.HashSet<>();

    private static Map<Shape, Slot> byShape = new IdentityHashMap<>();
    private static Map<Drawable, Slot> byDrawable = new IdentityHashMap<>();
    private static Map<Shape, Slot> nextShape = new IdentityHashMap<>();
    private static Map<Drawable, Slot> nextDrawable = new IdentityHashMap<>();
    static GlassBubbleHook.Host host;
    private static WeakReference<ViewGroup> listRef = new WeakReference<>(null);
    private static String look = "";
    private static boolean measuring, broken, logged;
    static int drawn, left;
    static String lastReason = "", seen = "", lastVeil = "";
    static int veils;

    private GlassClassicBubbles() {}

    /** The nodes one glass bubble is made of, and the colours it ended up with. */
    static class Glass {
        final RenderNode lens = new RenderNode("ieClassicBubble"), align = new RenderNode("ieClassicBubbleBehind");
        final Paint fill = new Paint();
        Object shader;
        Path clip;
        int deep, text;
        float alpha;
    }

    /** One bubble on screen. */
    private static final class Slot extends Glass {
        final WeakReference<View> view;
        final Drawable bubble;
        final ShapeDrawable[] parts;
        final RectF drawnBox = new RectF();
        boolean glass;

        Slot(View v, Drawable d, ShapeDrawable[] parts) {
            view = new WeakReference<>(v);
            bubble = d;
            this.parts = parts;
        }

        /** The fill of the bubble is one of the parts below its overlay. */
        boolean owns(Paint p) {
            for (int i = 0; i < parts.length - 1; i++) if (parts[i].getPaint() == p) return true;
            return false;
        }
    }

    static boolean isBroken() { return broken; }

    /** The list {@code v} is a part of when it is the View based list with glass, or null. */
    static ViewGroup listOf(View v) {
        ViewGroup list = listRef.get();
        if (list == null || host == null || broken) return null;
        android.view.ViewParent p = v.getParent();
        for (int i = 0; p != null && i < 14; i++, p = p.getParent()) if (p == list) return list;
        return null;
    }

    // ------------------------------------------------------------------ finding bubbles

    /** Before every frame of a chat with a View based list (main thread). */
    static void preDraw(ViewGroup list) {
        if (list == null) return;
        if (!GlassBubbleHook.on() || broken || !list.isAttachedToWindow()) {
            release();
            return;
        }
        if (!list.isShown() || list.getWidth() <= 0) return;
        try {
            if (listRef.get() != list) {
                release();
                listRef = new WeakReference<>(list);
                host = new GlassBubbleHook.Host(list);
                host.pageColor = GlassChatHook.pageColor(list);
                list.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {}

                    @Override public void onViewDetachedFromWindow(View v) {
                        v.removeOnAttachStateChangeListener(this);
                        if (listRef.get() == v) release();
                    }
                });
                GlassBubbleHook.Fills.activate(host, true);
                GlassComposeRows.start();
                ModuleLog.line(TAG + "View based chat list found");
            }
            host.refresh(list);
            nextShape.clear();
            nextDrawable.clear();
            GlassComposeRows.beginScan();
            for (int i = 0, n = list.getChildCount(); i < n; i++) scan(list.getChildAt(i), 0);
            seen = list.getChildCount() + " rows: " + nextDrawable.size() + " View bubbles, "
                    + GlassComposeRows.scanned() + " Compose";
            Map<Shape, Slot> s = byShape;
            byShape = nextShape;
            nextShape = s;
            Map<Drawable, Slot> d = byDrawable;
            byDrawable = nextDrawable;
            nextDrawable = d;
            nextShape.clear();
            nextDrawable.clear();
            for (Slot slot : byDrawable.values()) align(slot);
            GlassComposeRows.align();
            trace();
            String now = FeatureFlags.glassChatTint + FeatureFlags.glassChatTintColor + '/' + host.lastDark
                    + '/' + System.identityHashCode(GlassConfig.resolve(GlassConfig.Surface.CHATS));
            if (!now.equals(look)) {
                look = now;
                for (Slot slot : byDrawable.values()) redraw(slot);
                GlassComposeRows.redraw();
            }
        } catch (Throwable t) {
            ModuleLog.errorOnce(TAG + "list: " + t);
            lastReason = "list: " + t.getClass().getSimpleName();
        }
    }

    private static void scan(View v, int depth) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        if (GlassComposeRows.found(v)) return;
        ShapeDrawable[] parts = parts(v.getBackground());
        if (parts != null) {
            Drawable bg = v.getBackground();
            Slot slot = byDrawable.get(bg);
            Shape shape = parts[0].getShape();
            if (slot == null || slot.view.get() != v) {
                slot = new Slot(v, bg, parts);
                if (hook(shape.getClass())) v.invalidate();   // it may have been drawn without glass
            }
            nextDrawable.put(bg, slot);
            nextShape.put(shape, slot);
        }
        if (depth < 8 && v instanceof ViewGroup g) {
            for (int i = 0, n = g.getChildCount(); i < n; i++) scan(g.getChildAt(i), depth + 1);
        }
    }

    /**
     * The shape layers of a chat bubble, or null for any other background: at least two
     * ShapeDrawables of one LayerDrawable that use the same Shape object, of a class of the app.
     */
    static ShapeDrawable[] parts(Drawable bg) {
        if (!(bg instanceof LayerDrawable ld)) return null;
        int n = ld.getNumberOfLayers();
        if (n < 2 || n > 6) return null;
        List<ShapeDrawable> out = new ArrayList<>(3);
        Shape shape = null;
        for (int i = 0; i < n; i++) {
            if (!(ld.getDrawable(i) instanceof ShapeDrawable sd)) continue;
            Shape s = sd.getShape();
            if (s == null || (shape != null && s != shape)) return null;
            shape = s;
            out.add(sd);
        }
        if (out.size() < 2 || shape.getClass().getName().startsWith("android.")) return null;
        return out.toArray(new ShapeDrawable[0]);
    }

    private static boolean hook(Class<?> c) {
        if (hooked.contains(c)) return true;
        if (hooked.size() >= MAX_SHAPE_CLASSES) return false;
        hooked.add(c);
        try {
            Method m = null;
            for (Class<?> k = c; k != null && k != Shape.class && m == null; k = k.getSuperclass()) {
                try { m = k.getDeclaredMethod("draw", Canvas.class, Paint.class); } catch (NoSuchMethodException ignored) {}
            }
            if (m == null || java.lang.reflect.Modifier.isAbstract(m.getModifiers())) return false;
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    JitGuard.tick(p.method);
                    if (measuring || broken || byShape.isEmpty() || !(p.thisObject instanceof Shape s)
                            || !(p.args[0] instanceof RecordingCanvas rc) || !(p.args[1] instanceof Paint paint)) return;
                    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return;
                    Slot slot = byShape.get(s);
                    if (slot != null && draw(slot, s, rc, paint)) p.setResult(null);
                }
            });
            ModuleLog.line(TAG + "View bubbles: drawing of " + c.getName() + " hooked");
            return true;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "bubble shape " + c.getName() + ": " + t);
            lastReason = "hook: " + t.getClass().getSimpleName();
            return false;
        }
    }

    // ------------------------------------------------------------------ geometry

    /**
     * Takes the size and the four corner radii from what a Shape draws: one rounded rect, a rect
     * with eight radii, or (the way Messenger does it) one rounded rect per side or corner, each
     * clipped to its part.
     */
    static final class Probe extends Canvas {
        final RectF box = new RectF();
        private final List<float[]> pieces = new ArrayList<>();
        private float[] radii;
        private final RectF clip = new RectF();
        private boolean clipped, unknown;

        @Override public boolean clipRect(RectF r) { return clip(r.left, r.top, r.right, r.bottom); }
        @Override public boolean clipRect(Rect r) { return clip(r.left, r.top, r.right, r.bottom); }
        @Override public boolean clipRect(float l, float t, float r, float b) { return clip(l, t, r, b); }
        @Override public boolean clipRect(int l, int t, int r, int b) { return clip(l, t, r, b); }

        private boolean clip(float l, float t, float r, float b) {
            clip.set(l, t, r, b);
            clipped = true;
            return true;
        }

        @Override public void drawRoundRect(RectF r, float rx, float ry, Paint p) {
            drawRoundRect(r.left, r.top, r.right, r.bottom, rx, ry, p);
        }

        @Override public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) {
            box.union(l, t, r, b);
            if (clipped) pieces.add(new float[]{clip.left, clip.top, clip.right, clip.bottom, Math.min(rx, ry)});
            else pieces.add(new float[]{l, t, r, b, Math.min(rx, ry)});
            clipped = false;
        }

        @Override public void drawDoubleRoundRect(RectF o, float[] or, RectF i, float[] ir, Paint p) {
            if (!i.isEmpty() || or.length < 8) { unknown = true; return; }
            box.union(o);
            radii = new float[]{Math.min(or[0], or[1]), Math.min(or[2], or[3]), Math.min(or[4], or[5]), Math.min(or[6], or[7])};
        }

        @Override public void drawPath(Path path, Paint p) { unknown = true; }

        /** Top left, top right, bottom right, bottom left; null when the shape is drawn some other way. */
        float[] radii() {
            if (unknown || box.isEmpty()) return null;
            float[] out = radii;
            if (out == null) {
                out = new float[]{at(box.left, box.top), at(box.right, box.top), at(box.right, box.bottom), at(box.left, box.bottom)};
            }
            for (float r : out) if (Float.isNaN(r)) return null;
            float max = Math.min(box.width(), box.height()) / 2f;
            for (int i = 0; i < 4; i++) out[i] = Math.max(0f, Math.min(max, out[i]));
            return out;
        }

        private float at(float x, float y) {
            for (float[] p : pieces) {
                if (x >= p[0] - 1 && x <= p[2] + 1 && y >= p[1] - 1 && y <= p[3] + 1) return p[4];
            }
            return Float.NaN;
        }
    }

    // ------------------------------------------------------------------ drawing

    private static boolean stay(String why) {
        left++;
        lastReason = why;
        return false;
    }

    static void veil(Paint p) {
        veils++;
        lastVeil = String.format(java.util.Locale.ROOT, "#%08X", p.getColor());
    }

    /** Draws the glass bubble in place of its fill; false leaves the fill to Instagram. */
    private static boolean draw(Slot slot, Shape shape, RecordingCanvas c, Paint paint) {
        View v = slot.view.get();
        ViewGroup list = listRef.get();
        if (v == null || list == null || host == null || !host.recorded) return stay("no backdrop yet");
        if (slot.glass && !slot.owns(paint) && GlassBubbleHook.isVeil(paint)) {
            veil(paint);
            return true;
        }
        if (paint.getStyle() != Paint.Style.FILL || !slot.owns(paint)) return false;   // outline or overlay
        FillColour fill = FillColour.of(paint);
        if (fill == null) return false;
        try {
            float d = host.density;
            Probe probe = new Probe();
            measuring = true;
            try {
                shape.draw(probe, new Paint());
            } finally {
                measuring = false;
            }
            float[] radii = probe.radii();
            if (radii == null) return stay("shape " + shape.getClass().getName() + " is not a rounded rect");
            RectF box = probe.box;
            if (box.width() < 22 * d || box.height() < 18 * d) return stay("too small");

            // a reaction pill: the pill lies on a border fill of the same shape, one piece of glass
            boolean first = slot.parts[0].getPaint() == paint;
            if (!first && slot.glass && GlassComposeRows.ringed(slot.drawnBox, box, d)) return true;
            behind(slot, list);
            align(slot);
            int own = paint(slot, c, paint, fill, box, 0, 0, radii);
            drawn++;
            slot.drawnBox.set(box);
            slot.glass = true;
            if (!logged) {
                logged = true;
                ModuleLog.line(TAG + String.format(java.util.Locale.ROOT, "first View bubble %dx%d fill #%08X a=%.2f lens=%b",
                        Math.round(box.width()), Math.round(box.height()), own, slot.alpha, GlassLook.lensAvailable()));
            }
            return true;
        } catch (Throwable t) {
            broken = true; // Instagram's own bubbles from here on, never an empty one
            lastReason = "draw: " + t;
            ModuleLog.error(TAG + "View bubble: " + t);
            return false;
        }
    }

    /** {@link #paint} for a fill met while drawing a Compose row; false when its colour is no bubble's. */
    static boolean paintFill(Glass g, RecordingCanvas c, Paint paint, RectF box, float[] radii) {
        FillColour fill = FillColour.of(paint);
        ViewGroup list = listRef.get();
        if (fill == null || list == null || host == null || !host.recorded) return false;
        behind(g, list);
        int save = c.save();
        try {
            c.translate(box.left, box.top);
            paint(g, c, paint, fill, box, box.left, box.top, radii);
        } finally {
            c.restoreToCount(save);
        }
        return true;
    }

    /**
     * Records the glass of one bubble and draws it on {@code c}, whose origin is at {@code ox, oy}
     * of the coordinates {@code own} and the paint's shader are in. Returns the fill's own colour.
     */
    private static int paint(Glass g, RecordingCanvas c, Paint paint, FillColour fill, RectF own, float ox, float oy, float[] radii) {
        float d = host.density;
        boolean dark = host.lastDark;
        int colour = fill.average(own);
        boolean custom = "custom".equals(FeatureFlags.glassChatTint);
        int tint = custom ? GlassBubbleHook.Fills.customTint(colour) : colour;
        int text = GlassBubbleHook.textFor(tint, dark);
        int deep = GlassBubbleHook.readableTint(tint, dark);
        float alpha = GlassBubbleHook.alphaFor(deep, text, dark);
        // the gradient stays: deepened the same amount by black (white under black text)
        float toward = deepening(tint, deep, text);
        g.text = text;
        g.deep = deep;
        g.alpha = alpha;

        RectF box = new RectF(own);
        box.offset(-ox, -oy);
        int w = (int) Math.ceil(box.right), h = (int) Math.ceil(box.bottom);
        GlassConfig.Params p = GlassConfig.resolve(GlassConfig.Surface.CHATS);
        g.lens.setPosition(0, 0, w, h);
        RecordingCanvas rc = g.lens.beginRecording(w, h);
        try {
            rc.drawColor(host.base());
            rc.drawRenderNode(g.align);
            IgColorRemapEngine.withBypass(() -> {
                g.fill.set(paint);
                if (custom) {
                    g.fill.setShader(null);
                    g.fill.setColor(tint | 0xFF000000);
                }
                g.fill.setAlpha(Math.round(255 * alpha));
            });
            rc.translate(-ox, -oy);
            rc.drawRect(own, g.fill);
            if (toward > 0.01f) {
                int over = text == Color.WHITE ? Color.BLACK : Color.WHITE;
                IgColorRemapEngine.withBypass(() -> {
                    g.fill.reset();
                    g.fill.setColor((Math.round(255 * alpha * toward) << 24) | (over & 0xFFFFFF));
                });
                rc.drawRect(own, g.fill);
            }
        } finally {
            g.lens.endRecording();
        }
        if (GlassLook.lensAvailable()) {
            if (g.shader == null) g.shader = GlassLens.create();
            if (GlassLens.set(g.shader, box.left, box.top, box.width(), box.height(), radii,
                    GlassLens.bubble(p, box.width(), box.height(), radii, d))) {
                g.lens.setRenderEffect(RenderEffect.createRuntimeShaderEffect((RuntimeShader) g.shader, "content"));
            }
            c.drawRenderNode(g.lens);
        } else {
            clipped(g, c, box, radii, d, dark);
        }
        return colour;
    }

    /** How far {@code deep} is from {@code tint} toward black (or white): 0..1. */
    static float deepening(int tint, int deep, int text) {
        int over = text == Color.WHITE ? Color.BLACK : Color.WHITE;
        float best = 0f;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (tint >> shift) & 0xFF, b = (deep >> shift) & 0xFF, o = (over >> shift) & 0xFF;
            if (Math.abs(o - a) >= 32) best = Math.max(best, (b - a) / (float) (o - a));
        }
        return Math.max(0f, Math.min(1f, best));
    }

    private static final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Android 12: no lens there, a clipped fill with a thin edge. */
    private static void clipped(Glass slot, RecordingCanvas c, RectF box, float[] r, float d, boolean dark) {
        if (slot.clip == null) slot.clip = new Path();
        slot.clip.rewind();
        slot.clip.addRoundRect(box, new float[]{r[0], r[0], r[1], r[1], r[2], r[2], r[3], r[3]}, Path.Direction.CW);
        int save = c.save();
        c.clipPath(slot.clip);
        c.drawRenderNode(slot.lens);
        IgColorRemapEngine.withBypass(() -> {
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Math.max(1f, 1.5f * d));       // the outer half is clipped away
            rim.setColor(dark ? 0x40FFFFFF : 0x30FFFFFF);
        });
        c.drawPath(slot.clip, rim);
        c.restoreToCount(save);
    }

    /** The chat background node inside a bubble. Dropped by Android when the bubble leaves the screen. */
    private static void behind(Glass slot, ViewGroup list) {
        slot.align.setPosition(0, 0, list.getWidth(), list.getHeight());
        RecordingCanvas rc = slot.align.beginRecording(list.getWidth(), list.getHeight());
        try {
            float up = 1f / GlassBubbleHook.SCALE;
            rc.scale(up, up);
            rc.drawRenderNode(host.blur);
        } finally {
            slot.align.endRecording();
        }
    }

    private static final int[] at = new int[2];

    /** Keeps the background in place behind a moving bubble. Only node properties change. */
    private static void align(Slot slot) {
        View v = slot.view.get();
        if (v == null || host == null) return;
        v.getLocationInWindow(at);
        Rect b = slot.parts[0].getBounds();
        slot.align.setTranslationX(host.at[0] - at[0] - b.left);
        slot.align.setTranslationY(host.at[1] - at[1] - b.top);
    }

    private static void redraw(Slot slot) {
        View v = slot.view.get();
        if (v != null) v.invalidate();
    }

    /** Gives every bubble back to Instagram. */
    static void release() {
        if (host == null && byShape.isEmpty()) return;
        List<Slot> slots = new ArrayList<>(byDrawable.values());
        byShape.clear();
        byDrawable.clear();
        for (Slot slot : slots) redraw(slot);
        if (host != null) GlassBubbleHook.Fills.activate(host, false);
        GlassComposeRows.stop();
        if (host != null) host.blur.discardDisplayList();
        host = null;
        look = "";
        listRef = new WeakReference<>(null);
    }

    private static long tracedAt;
    private static String traced = "";

    /** Every other second at most, and only while the test trace is on. */
    private static void trace() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - tracedAt < 2000) return;
        tracedAt = now;
        if (!ps.reso.instaeclipse.library.android.DirectTrace.enabled()) return;
        String s = status();
        if (s.equals(traced)) return;
        traced = s;
        ps.reso.instaeclipse.library.android.DirectTrace.glass(s);
    }

    /** One line for the glass report. */
    static String status() {
        if (broken) return "off after an error (" + lastReason + ")";
        if (host == null && drawn == 0) return "no View based chat opened yet";
        return drawn + " drawn, " + left + " left to Instagram" + (lastReason.isEmpty() ? "" : " (last: " + lastReason + ")")
                + (veils == 0 ? "" : "; " + veils + " veils left out (last: " + lastVeil + ")")
                + "; " + GlassComposeRows.status() + "; on screen " + seen;
    }

    /** The colour of a fill, read by drawing it into a few pixels: a gradient's colours are not readable. */
    private static final class FillColour {
        private static final int N = 4;
        private static Bitmap px;
        private static Canvas canvas;
        private final Paint paint;

        private FillColour(Paint p) { paint = p; }

        static FillColour of(Paint p) {
            if (p.getAlpha() < 0xE0) return null;
            if (p.getShader() == null && Color.alpha(p.getColor()) < 0xE0) return null;
            return new FillColour(p);
        }

        int average(RectF box) {
            if (paint.getShader() == null) return paint.getColor() | 0xFF000000;
            if (px == null) {
                px = Bitmap.createBitmap(1, N, Bitmap.Config.ARGB_8888);
                canvas = new Canvas(px);
            }
            px.eraseColor(0);
            for (int i = 0; i < N; i++) {
                int save = canvas.save();
                canvas.clipRect(0, i, 1, i + 1);
                canvas.translate(-box.centerX(), i - (box.top + box.height() * (i + 0.5f) / N));
                canvas.drawPaint(paint);
                canvas.restoreToCount(save);
            }
            int r = 0, g = 0, b = 0;
            for (int i = 0; i < N; i++) {
                int c = px.getPixel(0, i);
                r += Color.red(c);
                g += Color.green(c);
                b += Color.blue(c);
            }
            return Color.rgb(r / N, g / N, b / N);
        }
    }
}
