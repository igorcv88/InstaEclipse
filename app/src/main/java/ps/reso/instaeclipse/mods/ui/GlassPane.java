package ps.reso.instaeclipse.mods.ui;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.view.View;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * One rounded piece of glass (a header button, a title pill, the message bar): records what is
 * behind it, blurs it and runs the {@link GlassLens} pass over it. Below Android 13 the lens is not
 * there, so the caller draws its wash and edge over the blurred backdrop.
 */
final class GlassPane {

    /** Draws what is behind the glass; window position {@code ox,oy} is at 0,0 of the canvas. */
    interface Behind {
        void draw(RecordingCanvas rc, float ox, float oy, int w, int h);
    }

    private final String name;
    private final int[] loc = new int[2], other = new int[2];
    private final GlassLook.Pace pace = new GlassLook.Pace();
    private Object clipNode, blurNode, shader;
    private int effectKey = Integer.MIN_VALUE;
    private boolean drawing, failedLogged, counted;
    /** Panes that drew at least once in this session, by name, for the health report. */
    private static final java.util.TreeMap<String, Integer> COUNTS = new java.util.TreeMap<>();

    static String drawn() {
        synchronized (COUNTS) { return COUNTS.isEmpty() ? "none yet" : COUNTS.toString(); }
    }

    GlassPane(String name) { this.name = name; }

    void invalidateEffect() { effectKey = Integer.MIN_VALUE; }

    /**
     * Draws the backdrop of {@code b} ({@code host} coordinates). {@code behind}: null records the
     * views behind {@code host}, paced; otherwise that source is recorded on every call.
     * {@code extraBlurDp} is added when the blur is not off. Returns false when nothing was drawn;
     * after true, a caller still draws the wash and the edge unless {@link GlassLook#usesLens}.
     */
    boolean draw(Canvas c, View host, Rect b, float radius, float density, int opaque, boolean dark,
                 GlassConfig.Params p, float extraBlurDp, Behind behind) {
        if (drawing || b.isEmpty() || !c.isHardwareAccelerated() || android.os.Build.VERSION.SDK_INT < 31
                || p.style == GlassConfig.Style.SOLID || !GlassLook.needsBackdrop(p)) return false;
        drawing = true;
        try {
            boolean drawn = record(c, host, b, radius, density, opaque | 0xFF000000, dark, p, extraBlurDp, behind);
            if (drawn && !counted) {
                counted = true;
                synchronized (COUNTS) { COUNTS.merge(name, 1, Integer::sum); }
            }
            return drawn;
        } catch (Throwable t) {
            if (!failedLogged) {
                synchronized (COUNTS) { COUNTS.merge(name + " (failed: " + t.getClass().getSimpleName() + ")", 1, Integer::sum); }
                failedLogged = true;
                ModuleLog.error("(InstaEclipse | Glass) ⚠️ " + name + ": " + t);
            }
            return false;
        } finally {
            drawing = false;
        }
    }

    @TargetApi(31)
    private boolean record(Canvas c, View host, Rect b, float radius, float density, int opaque, boolean dark,
                           GlassConfig.Params p, float extraBlurDp, Behind behind) {
        int w = b.width(), h = b.height();
        if (clipNode == null) {
            clipNode = new RenderNode("ie_" + name + "_clip");
            blurNode = new RenderNode("ie_" + name + "_blur");
        }
        RenderNode clip = (RenderNode) clipNode, blur = (RenderNode) blurNode;
        boolean lens = GlassLook.usesLens(p);
        pace.live = lens;
        int m = Math.round(GlassLook.MARGIN_DP * density);
        int key = (p.effectFingerprint() * 31) ^ (lens ? 1 : 0);
        boolean moved = false;
        if (lens) {
            if (shader == null) shader = GlassLook.newLens();
            moved = GlassLook.setUniforms(shader, m, w, h, radius, density, p,
                    GlassLook.wash(opaque, dark, p, 0, 0f), false);
        }
        if (key != effectKey || moved) {
            RenderEffect fx;
            try {
                float blurDp = p.blur > 0 ? p.blurDp() + extraBlurDp : 0f;
                fx = GlassLook.effect(blurDp * density, p, lens ? shader : null);
            } catch (Throwable t) {
                GlassLook.broken = true;
                ModuleLog.error("(InstaEclipse | Glass) ⚠️ lens: " + t);
                return false;
            }
            blur.setRenderEffect(fx);
            effectKey = key;
        }
        int bw = w + 2 * m, bh = h + 2 * m;
        host.getLocationInWindow(loc);
        float ox = loc[0] + b.left - m, oy = loc[1] + b.top - m;
        if (behind == null) {
            long geo = GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(
                    GlassLook.Pace.mix(GlassLook.Pace.mix(key, b.left), b.top), b.right), b.bottom), ox), oy), radius);
            geo = GlassLook.Pace.mix(geo, (long) opaque);
            if (!moved && !pace.due(host, geo, blur.hasDisplayList() && clip.hasDisplayList())) {
                c.drawRenderNode(clip);                          // the last backdrop, still in place
                return true;
            }
        }
        blur.setPosition(0, 0, bw, bh);
        RecordingCanvas rc = blur.beginRecording(bw, bh);
        try {
            rc.drawColor(opaque);
            if (behind != null) behind.draw(rc, ox, oy, bw, bh);
            else GlassLook.drawBehindPath(rc, host, ox, oy, bw, bh, other);
        } finally {
            blur.endRecording();
        }
        clip.setPosition(b.left, b.top, b.right, b.bottom);
        Outline o = new Outline();
        o.setRoundRect(0, 0, w, h, radius);
        clip.setOutline(o);
        clip.setClipToOutline(true);
        RecordingCanvas cc = clip.beginRecording(w, h);
        try {
            cc.translate(-m, -m);
            cc.drawRenderNode(blur);
        } finally {
            clip.endRecording();
        }
        c.drawRenderNode(clip);
        return true;
    }
}
