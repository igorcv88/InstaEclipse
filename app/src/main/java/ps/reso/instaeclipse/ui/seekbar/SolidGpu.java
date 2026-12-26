package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.RuntimeShader;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Compiles the 3D story bar and typing dot programs from {@link SolidShaders} once and shares
 * them: every design uses the same two programs with its own colours, set as uniforms per draw
 * (setting a uniform makes a new native shader, so draws already recorded keep their own values).
 * A program that fails to compile is remembered and the place draws its Canvas version instead.
 */
final class SolidGpu {

    private static final String TAG = "(InstaEclipse | Solid): ";
    private static Object tube, dots;
    private static boolean tubeFailed, dotsFailed;

    private SolidGpu() {}

    /** The story bar program, or null below Android 13 or when it did not compile. */
    @Nullable
    static synchronized RuntimeShader tube() {
        if (Build.VERSION.SDK_INT < 33 || tubeFailed) return null;
        if (tube == null) {
            tube = make("story bar", SolidShaders.TUBE);
            tubeFailed = tube == null;
        }
        return (RuntimeShader) tube;
    }

    /** The typing dots program, or null below Android 13 or when it did not compile. */
    @Nullable
    static synchronized RuntimeShader dots() {
        if (Build.VERSION.SDK_INT < 33 || dotsFailed) return null;
        if (dots == null) {
            dots = make("typing dots", SolidShaders.DOTS);
            dotsFailed = dots == null;
        }
        return (RuntimeShader) dots;
    }

    /** A draw with the program threw: stop using it and draw the Canvas version from now on. */
    static synchronized void failed(boolean bar, Throwable t) {
        if (bar) tubeFailed = true;
        else dotsFailed = true;
        ModuleLog.error(TAG + "⚠️ " + (bar ? "story bar" : "typing dots") + " draw failed, using the Canvas look: " + t);
    }

    @Nullable
    private static Object make(String name, String src) {
        if (Build.VERSION.SDK_INT < 33) return null;
        try {
            return new RuntimeShader(src);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ " + name + " did not compile, using the Canvas look: " + t.getMessage());
            return null;
        }
    }

    /**
     * One played part of the story bar as a lit tube: {@code l..r} at {@code cy}, {@code half} its
     * half height; the bead (radius {@code bead}, 0 = none) sits at {@code tipX}; {@code col} holds the
     * three colours as rgb; {@code drip} is the ink drop (x, y, radius, alpha; radius 0 = none).
     */
    @RequiresApi(33)
    static void bar(android.graphics.Canvas c, android.graphics.Paint p, RuntimeShader s, float l, float r, float cy, float half,
                    float barL, float barR, float tipX, float bead, float[] col, float mat, float along, float t, float dp, float[] drip) {
        s.setFloatUniform("uSeg", l, r, cy, half);
        s.setFloatUniform("uBar", barL, barR, tipX, bead);
        s.setFloatUniform("uA", col[0], col[1], col[2], 1f);
        s.setFloatUniform("uB", col[3], col[4], col[5], 1f);
        s.setFloatUniform("uC", col[6], col[7], col[8], 1f);
        s.setFloatUniform("uK", mat, t, dp, along);
        s.setFloatUniform("uD", drip[0], drip[1], drip[2], drip[3]);
        p.setShader(s);
        float reach = Math.max(half, bead) + 4f * dp;
        float right = Math.max(r, bead > 0f ? tipX + bead : r) + 5f * dp;
        float bottom = Math.max(cy + reach, drip[2] > 0f ? drip[1] + drip[2] + 3f * dp : 0f);
        c.drawRect(Math.min(l, bead > 0f ? tipX - bead : l) - 3f * dp, cy - reach, right, bottom, p);
        p.setShader(null);
    }

    /**
     * The three typing balls in a {@code w} x {@code h} box: first ball at {@code x0}, {@code gap}
     * apart, radius {@code r}, resting on {@code floor}; {@code y} their centres, {@code sq} their squash.
     */
    @RequiresApi(33)
    static void dots(android.graphics.Canvas c, android.graphics.Paint p, RuntimeShader s, float w, float h, float x0, float gap,
                     float r, float floor, float[] y, float[] sq, float[] col, float mat, float along, float dp) {
        s.setFloatUniform("uP", x0, gap, r, floor);
        s.setFloatUniform("uY", y[0], y[1], y[2], dp);
        s.setFloatUniform("uS", sq[0], sq[1], sq[2], mat);
        s.setFloatUniform("uA", col[0], col[1], col[2], 1f);
        s.setFloatUniform("uB", col[3], col[4], col[5], 1f);
        s.setFloatUniform("uC", col[6], col[7], col[8], 1f);
        s.setFloatUniform("uK", 0f, along, 0f, 0f);
        p.setShader(s);
        c.drawRect(0f, 0f, w, h, p);
        p.setShader(null);
    }

    /** An opaque colour as rgb in 0..1, into {@code out} at {@code at}. */
    static void rgb(int c, float[] out, int at) {
        out[at] = (c >> 16 & 255) / 255f;
        out[at + 1] = (c >> 8 & 255) / 255f;
        out[at + 2] = (c & 255) / 255f;
    }
}
