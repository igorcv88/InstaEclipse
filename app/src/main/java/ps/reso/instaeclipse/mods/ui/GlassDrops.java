package ps.reso.instaeclipse.mods.ui;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/** Round glass behind the icon buttons of a top bar, like the ones of the chat header. */
final class GlassDrops {
    private final float density;
    private final Map<View, GlassPane> panes = new WeakHashMap<>();
    private final List<View> buttons = new ArrayList<>();
    private final RectF drop = new RectF();
    private final Rect area = new Rect();
    private final int[] loc = new int[2], other = new int[2];
    private Object rawNode;
    private boolean rawReady, rawFailed;

    GlassDrops(float density) { this.density = density; }

    void invalidateEffect() {
        for (GlassPane p : panes.values()) p.invalidateEffect();
    }

    /** Draws them on {@code host}'s canvas, for the buttons inside {@code row}. */
    @TargetApi(31)
    void draw(Canvas c, View host, View row, int colour, boolean dark, GlassConfig.Params p) {
        draw(c, host, row, colour, dark, p, null);
    }

    /** Same as {@link #draw}, using {@code source} as the backdrop when the page behind {@code host} is clipped. */
    @TargetApi(31)
    void draw(Canvas c, View host, View row, int colour, boolean dark, GlassConfig.Params p,
              GlassPane.Behind source) {
        buttons.clear();
        collect(row, 0);
        if (buttons.isEmpty()) return;
        host.getLocationInWindow(loc);
        rawReady = false;
        float[] x = new float[buttons.size()], y = new float[x.length];
        for (int i = 0; i < x.length; i++) {
            View b = buttons.get(i);
            b.getLocationInWindow(other);
            x[i] = other[0] - loc[0] + b.getWidth() / 2f;
            y[i] = other[1] - loc[1] + b.getHeight() / 2f;
        }
        float r = radius(x, host.getWidth(), host.getHeight(), density);
        if (r <= 0) return;
        for (int i = 0; i < x.length; i++) {
            drop.set(x[i] - r, y[i] - r, x[i] + r, y[i] + r);
            piece(c, host, buttons.get(i), r, colour, dark, p, source);
        }
    }

    /** As large as fits between neighbours, the screen's edges and the bar; 0 when that is too small. */
    static float radius(float[] x, int width, int height, float d) {
        float r = Math.min(20 * d, height / 2f - d);
        for (int i = 0; i < x.length; i++) {
            r = Math.min(r, Math.min(x[i], width - x[i]) - 2 * d);
            for (int j = 0; j < i; j++) r = Math.min(r, Math.abs(x[i] - x[j]) / 2f - 1.5f * d);
        }
        return r < 12 * d ? 0 : r;
    }

    private void collect(View v, int depth) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || v.getWidth() == 0 || buttons.size() >= 8) return;
        float w = v.getWidth(), h = v.getHeight();
        boolean small = w >= 20 * density && h >= 20 * density && w <= 72 * density && h <= 72 * density;
        if (small && (v.isClickable() || v instanceof ImageView && v.hasOnClickListeners()) && !hasText(v, 0)) {
            buttons.add(v);
            return;
        }
        if (depth < 8 && v instanceof ViewGroup g) {
            for (int i = 0, n = g.getChildCount(); i < n; i++) collect(g.getChildAt(i), depth + 1);
        }
    }

    /** A word or a name; the count on a badge isn't one. */
    private static boolean hasText(View v, int depth) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView t) return t.getText() != null && t.getText().toString().matches(".*\\p{L}.*");
        if (depth < 4 && v instanceof ViewGroup g) {
            for (int i = 0, n = g.getChildCount(); i < n; i++) if (hasText(g.getChildAt(i), depth + 1)) return true;
        }
        return false;
    }

    @TargetApi(31)
    private void piece(Canvas c, View host, View owner, float r, int colour, boolean dark,
                       GlassConfig.Params p, GlassPane.Behind source) {
        drop.round(area);
        if (!rawFailed && GlassLook.needsBackdrop(p) && p.style != GlassConfig.Style.SOLID) {
            GlassPane pane = panes.computeIfAbsent(owner, k -> new GlassPane("top_button"));
            if (p.shadow > 0) GlassLook.shadow(c, drop, r, density, dark, p);
            if (pane.draw(c, host, area, r, density, colour, dark, p, 0f,
                    (rc, ox, oy, w, h) -> behind(rc, host, ox, oy, source))) {
                if (!GlassLook.usesLens(p)) {
                    GlassConfig.Params.Builder flat = p.toBuilder();
                    flat.shadow = 0; // already drawn
                    GlassLook.chatDrop(c, drop, r, density, dark, colour, flat.build());
                }
                return;
            }
        }
        GlassLook.chatDrop(c, drop, r, density, dark, colour, p);
    }

    /** What lies behind the bar, recorded once for all its buttons. */
    @TargetApi(31)
    private void behind(RecordingCanvas rc, View host, float ox, float oy, GlassPane.Behind source) {
        int m = Math.round(GlassLook.MARGIN_DP * density);
        RenderNode raw = (RenderNode) rawNode;
        if (raw == null) rawNode = raw = new RenderNode("ie_top_buttons_behind");
        if (!rawReady) {
            rawReady = true;
            int w = host.getWidth() + 2 * m, h = host.getHeight() + 2 * m;
            raw.setPosition(0, 0, w, h);
            RecordingCanvas r = raw.beginRecording(w, h);
            try {
                if (source != null) {
                    source.draw(r, loc[0] - m, loc[1] - m, w, h);
                } else {
                    GlassLook.drawBehindPath(r, host, loc[0] - m, loc[1] - m, w, h, other);
                }
            } catch (Throwable t) {
                rawFailed = true;
                ModuleLog.error("(InstaEclipse | GlassDrops) behind the bar: " + t);
            } finally {
                raw.endRecording();
            }
        }
        rc.translate(loc[0] - m - ox, loc[1] - m - oy);
        rc.drawRenderNode(raw);
    }
}
