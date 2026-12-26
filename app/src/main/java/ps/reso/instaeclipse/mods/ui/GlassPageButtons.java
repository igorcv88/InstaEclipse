package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Outline;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass on the grey buttons and the "Suggested for you" cards of a profile header.
 *
 * <p>Instagram's colours are never changed: it sets them again on every press, bind and state
 * change, so a changed one kept falling back to grey. A grey fill is met while it is drawn and the
 * {@link GlassLens} material of the message bubbles is drawn in its place, every time. Coloured
 * fills (Follow) stay Instagram's. Nothing but the plain page lies behind these buttons, so that
 * is what the glass shows.
 */
@SuppressLint("NewApi") // runs only while the profile glass is on (Android 12+)
final class GlassPageButtons {
    private static final String TAG = "(InstaEclipse | GlassButtons) ";
    /** How much of Instagram's own grey stays: as on a message bubble, and more on a light page. */
    static final float DARK_FILL = GlassBubbleHook.BASE_ALPHA, LIGHT_FILL = 0.85f;

    private GlassPageButtons() {}

    /** The glass of one view. */
    private static final class Piece {
        final RenderNode node = new RenderNode("ieGlassButton");
        Object shader;
        Path clip;
    }

    /** A background shape of the header, and the view it belongs to. */
    private static final class Slot {
        final WeakReference<View> view;
        final Slot card;
        boolean glass;

        Slot(View v, Slot card) {
            view = new WeakReference<>(v);
            this.card = card;
        }
    }

    private static final class Header {
        Map<Drawable, Slot> slots = new IdentityHashMap<>(), next = new IdentityHashMap<>();
        ViewTreeObserver.OnPreDrawListener pre;
    }

    private static final Map<View, Header> headers = new WeakHashMap<>();
    private static final Map<View, Piece> pieces = new WeakHashMap<>();
    private static int headerId, cardId, cardFrameId;
    private static boolean installed, broken, sampling;
    static int drawn;
    static String lastReason = "";

    private static boolean on() { return !broken && GlassTopBarHook.profileOn(); }

    // ------------------------------------------------------------------ finding them

    /** A profile header is on screen (called again on every layout). */
    static void header(View root) {
        if (!on() || headers.containsKey(root) || !root.isAttachedToWindow()) return;
        try {
            String pkg = root.getContext().getPackageName();
            headerId = root.getId();
            cardId = root.getResources().getIdentifier("suggested_entity_card_container", "id", pkg);
            cardFrameId = root.getResources().getIdentifier("suggested_entity_card_top_frame", "id", pkg);
            install(root.getContext().getClassLoader());
            Header h = new Header();
            headers.put(root, h);
            WeakReference<View> ref = new WeakReference<>(root);
            h.pre = () -> {
                View r = ref.get();
                if (r != null) refresh(r, h);
                return true;
            };
            root.getViewTreeObserver().addOnPreDrawListener(h.pre);
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}

                @Override public void onViewDetachedFromWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    v.getViewTreeObserver().removeOnPreDrawListener(h.pre);
                    headers.remove(v);
                }
            });
            GlassLive.register(root, () -> {
                View r = ref.get();
                if (r != null) redraw(r);
            });
            redraw(root); // drawn before it was known
        } catch (Throwable t) {
            ModuleLog.errorOnce(TAG + "header: " + t);
        }
    }

    private static void redraw(View v) {
        v.invalidate();
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) redraw(g.getChildAt(i));
    }

    /** Before every frame: a background Instagram put on since the last one gets its glass right away. */
    private static void refresh(View root, Header h) {
        if (!on() || !root.isShown()) return;
        try {
            h.next.clear();
            if (root instanceof ViewGroup g) scan(g, h, null, root.getWidth(), 0);
            Map<Drawable, Slot> was = h.slots;
            h.slots = h.next;
            h.next = was;
            was.clear();
        } catch (Throwable t) {
            ModuleLog.errorOnce(TAG + "scan: " + t);
        }
    }

    private static void scan(ViewGroup g, Header h, Slot card, int width, int depth) {
        float d = g.getResources().getDisplayMetrics().density;
        for (int i = 0, n = g.getChildCount(); i < n; i++) {
            View v = g.getChildAt(i);
            if (v.getVisibility() != View.VISIBLE) continue;
            Slot inside = card;
            Drawable leaf = leaf(v.getBackground());
            if (leaf != null) {
                int id = v.getId();
                boolean isCard = id != View.NO_ID && (id == cardId || id == cardFrameId);
                if (fits(v.getWidth(), v.getHeight(), width, isCard, d)) {
                    Slot s = h.slots.get(leaf);
                    if (s == null || s.view.get() != v) {
                        s = new Slot(v, isCard ? card : null);
                        v.invalidate();
                    }
                    h.next.put(leaf, s);
                    if (isCard) inside = s;
                }
            }
            if (depth < 16 && v instanceof ViewGroup child) scan(child, h, inside, width, depth + 1);
        }
    }

    /** A button or a card, not a badge, a divider or a whole section. */
    static boolean fits(int w, int h, int pageW, boolean card, float d) {
        return w >= 24 * d && h >= 24 * d && w < pageW * 0.9f && (card || h <= 140 * d);
    }

    /** The one plain shape a background draws, or null when it is made of more than that. */
    static Drawable leaf(Drawable bg) {
        for (int i = 0; i < 4 && bg != null; i++) {
            if (bg instanceof GradientDrawable || bg instanceof ColorDrawable) return bg;
            if (bg instanceof StateListDrawable s) bg = s.getCurrent();
            else if (bg instanceof RippleDrawable r && r.getNumberOfLayers() > 0) bg = r.getDrawable(0);
            else if (bg instanceof LayerDrawable l && l.getNumberOfLayers() == 1) bg = l.getDrawable(0);
            else return null;
        }
        return null;
    }

    private static boolean inHeader(View v) {
        if (headers.isEmpty()) return false;
        ViewParent p = v.getParent();
        for (int i = 0; i < 24 && p instanceof View pv; i++, p = p.getParent()) {
            if (pv.getId() == headerId && headers.containsKey(pv)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ meeting the fill

    private static void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        XC_MethodHook shape = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (sampling || headers.isEmpty() || !(p.args[0] instanceof RecordingCanvas c) || !on()
                        || Looper.myLooper() != Looper.getMainLooper()) return;
                for (Header h : headers.values()) {
                    Slot s = h.slots.get(p.thisObject);
                    if (s == null) continue;
                    if (background(s, (Drawable) p.thisObject, c)) p.setResult(null);
                    return;
                }
            }
        };
        try {
            XposedBridge.hookMethod(GradientDrawable.class.getMethod("draw", Canvas.class), shape);
            XposedBridge.hookMethod(ColorDrawable.class.getMethod("draw", Canvas.class), shape);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "backgrounds: " + t);
            lastReason = "backgrounds: " + t.getClass().getSimpleName();
        }
        try {
            // It has no background: its fill is one rounded rect it paints itself, the text a child view.
            Class<?> button = cl.loadClass("com.instagram.igds.components.button.IgdsButton");
            XposedBridge.hookMethod(button.getDeclaredMethod("onDraw", Canvas.class), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!(p.args[0] instanceof RecordingCanvas c) || !(p.thisObject instanceof View v) || !on() || !inHeader(v)) return;
                    if (painted(p, v, c)) p.setResult(null);
                }
            });
        } catch (Throwable t) {
            ModuleLog.error(TAG + "buttons: " + t);
            lastReason = "buttons: " + t.getClass().getSimpleName();
        }
    }

    /** Takes what a button would paint: its shape and its colour. */
    static final class Fill extends Canvas {
        final RectF box = new RectF();
        float radius;
        int colour, fills;
        boolean plain = true;

        @Override public void drawRoundRect(RectF r, float rx, float ry, Paint p) {
            fills++;
            box.set(r);
            radius = Math.min(rx, ry);
            colour = p.getColor();
            if (p.getStyle() != Paint.Style.FILL || p.getShader() != null) plain = false;
        }

        @Override public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) {
            drawRoundRect(new RectF(l, t, r, b), rx, ry, p);
        }

        @Override public void drawPath(Path path, Paint p) { plain = false; }
        @Override public void drawRect(RectF r, Paint p) { plain = false; }
        @Override public void drawRect(float l, float t, float r, float b, Paint p) { plain = false; }
    }

    private static boolean painted(XC_MethodHook.MethodHookParam p, View v, RecordingCanvas c) {
        try {
            Fill f = new Fill();
            XposedBridge.invokeOriginalMethod(p.method, v, new Object[]{f});
            int page = page(v);
            if (f.fills != 1 || !f.plain || f.box.isEmpty() || !grey(f.colour, page)) return false;
            float r = Math.min(f.radius, Math.min(f.box.width(), f.box.height()) / 2f);
            paint(v, c, f.box, new float[]{r, r, r, r}, f.colour, page);
            return true;
        } catch (Throwable t) {
            return fail(t);
        }
    }

    private static boolean background(Slot s, Drawable shape, RecordingCanvas c) {
        s.glass = false;
        View v = s.view.get();
        Rect b = shape.getBounds();
        if (v == null || b.isEmpty()) return false;
        try {
            int page = page(v), colour = sample(shape, b);
            if (!grey(colour, page)) return false;
            // The upper part of a card has a fill of its own over the card's.
            if (s.card != null && s.card.glass) { s.glass = true; return true; }
            float[] radii = radii(shape, v, b);
            if (radii == null) return false;
            paint(v, c, new RectF(b), radii, colour, page);
            return s.glass = true;
        } catch (Throwable t) {
            return fail(t);
        }
    }

    private static boolean fail(Throwable t) {
        broken = true; // Instagram's own buttons from here on, never an empty one
        lastReason = String.valueOf(t);
        ModuleLog.error(TAG + t);
        return false;
    }

    private static Bitmap pixel;
    private static Canvas pixelCanvas;

    /** The colour in the middle, with every tint and filter Instagram put on it. */
    private static int sample(Drawable shape, Rect b) {
        if (pixel == null) {
            pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            pixelCanvas = new Canvas(pixel);
        }
        pixel.eraseColor(0);
        int save = pixelCanvas.save();
        pixelCanvas.translate(-b.centerX(), -b.centerY());
        sampling = true;
        try {
            shape.draw(pixelCanvas);
        } finally {
            sampling = false;
            pixelCanvas.restoreToCount(save);
        }
        return pixel.getPixel(0, 0);
    }

    /** Top left, top right, bottom right, bottom left; null when the shape can't be told. */
    private static float[] radii(Drawable shape, View v, Rect b) {
        float max = Math.min(b.width(), b.height()) / 2f, r = 0;
        if (shape instanceof GradientDrawable g) {
            if (g.getShape() == GradientDrawable.OVAL) return new float[]{max, max, max, max};
            if (g.getShape() != GradientDrawable.RECTANGLE) return null;
            float[] all = null;
            try { all = g.getCornerRadii(); } catch (Throwable none) { /* old versions throw without radii */ }
            if (all != null && all.length >= 8) {
                return new float[]{Math.min(max, all[0]), Math.min(max, all[2]), Math.min(max, all[4]), Math.min(max, all[6])};
            }
            r = g.getCornerRadius();
        }
        if (r <= 0 && v.getClipToOutline() && v.getOutlineProvider() != null) {
            Outline o = new Outline();
            v.getOutlineProvider().getOutline(v, o);
            r = Math.max(0, o.getRadius());
        }
        if (r <= 0) return null;
        r = Math.min(max, r);
        return new float[]{r, r, r, r};
    }

    /** A grey that stands out from the page: a button's surface, not a brand colour or a contrast button. */
    static boolean grey(int c, int page) {
        if (Color.alpha(c) < 0x30) return false;
        int seen = Color.alpha(c) == 255 ? c : GlassBubbleHook.over(c, Color.alpha(c) / 255f, page);
        int r = Color.red(seen), g = Color.green(seen), b = Color.blue(seen);
        if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 48) return false;
        float diff = Math.abs(GlassLook.luminance(seen) - GlassLook.luminance(page));
        return diff >= 0.012f && diff < 0.30f;
    }

    /** First opaque plain fill behind {@code v}, or the theme's page colour. */
    private static int page(View v) {
        for (ViewParent p = v.getParent(); p instanceof View pv; p = pv.getParent()) {
            // a card is glass itself: what lies behind it counts
            if (pv.getId() != View.NO_ID && (pv.getId() == cardId || pv.getId() == cardFrameId)) continue;
            Drawable bg = pv.getBackground();
            int c = bg instanceof ColorDrawable cd ? cd.getColor()
                    : bg instanceof GradientDrawable gd && gd.getColor() != null ? gd.getColor().getDefaultColor() : 0;
            if (Color.alpha(c) == 255) return c;
        }
        return GlassChatHook.pageColor(v);
    }

    // ------------------------------------------------------------------ drawing

    /** What fills the glass: the page with a part of Instagram's grey over it. No white is added. */
    static int body(int colour, int page) {
        boolean dark = GlassLook.luminance(page) < 0.5f;
        return GlassBubbleHook.over(colour | 0xFF000000, Color.alpha(colour) / 255f * (dark ? DARK_FILL : LIGHT_FILL), page | 0xFF000000);
    }

    private static final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static void paint(View v, RecordingCanvas c, RectF box, float[] radii, int colour, int page) {
        Piece g = pieces.computeIfAbsent(v, k -> new Piece());
        float d = v.getResources().getDisplayMetrics().density;
        int w = (int) Math.ceil(box.width()), h = (int) Math.ceil(box.height());
        g.node.setPosition(0, 0, w, h);
        RecordingCanvas rc = g.node.beginRecording(w, h);
        try {
            IgColorRemapEngine.withBypass(() -> rc.drawColor(body(colour, page)));
        } finally {
            g.node.endRecording();
        }
        int save = c.save();
        try {
            c.translate(box.left, box.top);
            if (GlassLook.lensAvailable()) {
                if (g.shader == null) g.shader = GlassLens.create();
                GlassConfig.Params p = GlassConfig.resolve(GlassConfig.Surface.TOP_BAR);
                if (GlassLens.set(g.shader, 0, 0, box.width(), box.height(), radii,
                        GlassLens.bubble(p, box.width(), box.height(), radii, d))) {
                    g.node.setRenderEffect(RenderEffect.createRuntimeShaderEffect((RuntimeShader) g.shader, "content"));
                }
                c.drawRenderNode(g.node);
            } else {
                if (g.clip == null) g.clip = new Path();
                g.clip.rewind();
                g.clip.addRoundRect(0, 0, box.width(), box.height(), new float[]{radii[0], radii[0], radii[1], radii[1],
                        radii[2], radii[2], radii[3], radii[3]}, Path.Direction.CW);
                c.clipPath(g.clip);
                c.drawRenderNode(g.node);
                IgColorRemapEngine.withBypass(() -> {
                    rim.setStyle(Paint.Style.STROKE);
                    rim.setStrokeWidth(Math.max(1f, 1.5f * d));   // the outer half is clipped away
                    rim.setColor(GlassLook.luminance(page) < 0.5f ? 0x30FFFFFF : 0x18000000);
                });
                c.drawPath(g.clip, rim);
            }
        } finally {
            c.restoreToCount(save);
        }
        if (drawn++ == 0) {
            ModuleLog.line(TAG + String.format(java.util.Locale.ROOT, "first %s %dx%d fill #%08X page #%08X",
                    v.getClass().getSimpleName(), w, h, colour, page));
        }
    }

    /** One line for the glass report. */
    static String status() {
        List<String> out = new ArrayList<>();
        out.add(drawn + " drawn");
        if (broken) out.add("off after an error");
        if (!lastReason.isEmpty()) out.add(lastReason);
        return String.join(", ", out);
    }
}
