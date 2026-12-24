package ps.reso.instaeclipse.mods.ui;

import android.graphics.RectF;
import android.os.SystemClock;

/**
 * Spring-physics motion for the animated liquid selection lens: the glass bubble slides smoothly
 * to the newly selected tab, stretches along its travel axis like a liquid drop, tilts its
 * specular highlight with velocity, settles with tunable elasticity, and swells while pressed.
 *
 * <p>One instance per bar. Main thread only. {@link #step} advances one frame and returns true
 * while still moving so the host schedules the next frame; nothing runs once settled.
 */
public final class LiquidMotion {
    private static final float PRESS_STIFF = 900f;
    private static final float PRESS_DAMP = 2f * (float) Math.sqrt(PRESS_STIFF) * 0.7f;

    private float x = Float.NaN, w, y, h; // centre x, width, centre y, height now
    private float vx, vw;                  // speeds, px per second
    private float press, vPress;           // 0 = resting, 1 = pressed
    private float density = 1f;
    private int lastElasticity = 68;
    private long last;
    private boolean resting = true;        // settled after the last frame: the next move starts now

    /** Where the selection lens is drawn this frame. */
    public final RectF out = new RectF();

    /** Jump straight to the target (first frame, after a pause, or with animation disabled). */
    public void snap(RectF target) {
        x = target.centerX();
        w = target.width();
        y = target.centerY();
        h = target.height();
        vx = vw = 0f;
        last = SystemClock.uptimeMillis();
        resting = true;
        shape(lastElasticity);
    }

    /** Default animated step using standard elasticity. */
    public boolean step(RectF target, boolean pressed, float density) {
        return step(target, pressed, density, true, 68);
    }

    /**
     * Advances one frame towards {@code target}.
     *
     * @param animate    when false, snaps directly to {@code target} without spring slide/bounce
     * @param elasticity 0..100: 0 = crisp damped glide, 68 = iOS liquid drop, 100 = expressive jelly
     * @return true while still animating
     */
    public boolean step(RectF target, boolean pressed, float density, boolean animate, int elasticity) {
        long now = SystemClock.uptimeMillis();
        this.density = Math.max(1f, density);
        int el = Math.max(0, Math.min(100, elasticity));
        this.lastElasticity = el;

        if (!animate) {
            x = target.centerX();
            w = target.width();
            y = target.centerY();
            h = target.height();
            vx = vw = 0f;
            press = pressed ? 1f : 0f;
            vPress = 0f;
            last = now;
            resting = true;
            shape(0);
            return false;
        }

        if (resting && !Float.isNaN(x)) last = now - 16;  // a new move starts this frame, not at the last one
        if (Float.isNaN(x) || now - last > 1000) {
            snap(target);
            press = pressed ? 1f : 0f;
            vPress = 0f;
            shape(el);
            return false;
        }

        // Integrate the real time since the last frame in small steps: after Instagram blocks the
        // main thread (a tab opening for the first time) the lens lands where the spring would be
        // by now instead of crawling on from where it froze.
        float left = Math.max(0.001f, (now - last) / 1000f);
        last = now;
        y = target.centerY();
        h = target.height();

        float ef = el / 100f;
        float stiff = 400f + ef * 240f;                 // 400 .. 640
        float zeta = 0.90f - ef * 0.42f;                // 0.90 (damped) .. 0.48 (bouncy)
        float damp = 2f * (float) Math.sqrt(stiff) * zeta;
        float goal = pressed ? 1f : 0f;

        while (left > 0f) {
            float dt = Math.min(0.016f, left);
            left -= dt;

            float ax = stiff * (target.centerX() - x) - damp * vx;
            vx += ax * dt;
            x += vx * dt;

            float aw = stiff * (target.width() - w) - damp * vw;
            vw += aw * dt;
            w += vw * dt;

            float ap = PRESS_STIFF * (goal - press) - PRESS_DAMP * vPress;
            vPress += ap * dt;
            press += vPress * dt;
        }

        boolean moving = Math.abs(target.centerX() - x) > 0.5f || Math.abs(vx) > 5f
                || Math.abs(target.width() - w) > 0.5f || Math.abs(vw) > 5f
                || Math.abs(goal - press) > 0.01f || Math.abs(vPress) > 0.05f;
        if (!moving) {
            x = target.centerX();
            w = target.width();
            vx = vw = 0f;
            press = goal;
            vPress = 0f;
        }
        resting = !moving;
        shape(el);
        return moving;
    }

    /** Stretches width along velocity, squashes height slightly, and swells while pressed. */
    private void shape(int elasticity) {
        float ef = elasticity / 100f;
        float speed = Math.abs(vx) / density; // dp per second
        float stretchGain = 0.012f + ef * 0.022f;
        float stretch = Math.min(speed * stretchGain * density, w * (0.25f + ef * 0.30f));
        float squash = Math.min(speed / (12000f - ef * 4500f), 0.08f + ef * 0.10f);
        float growGain = 0.05f + ef * 0.09f;
        float grow = 1f + growGain * Math.max(0f, Math.min(1.25f, press));
        float ww = (w + stretch) * grow;
        float hh = h * (1f - squash) * grow;
        out.set(x - ww / 2f, y - hh / 2f, x + ww / 2f, y + hh / 2f);
    }

    /** 0..1: how pressed the lens is now, for interactive glow and swell. */
    public float pressAmount() {
        return Math.max(0f, Math.min(1f, press));
    }

    /** -1..+1: signed horizontal speed for directional sheen tilt while sliding. */
    public float velocityNorm() {
        float dpPerSec = vx / density;
        return Math.max(-1f, Math.min(1f, dpPerSec / 1400f));
    }
}
