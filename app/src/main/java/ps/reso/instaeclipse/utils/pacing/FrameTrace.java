package ps.reso.instaeclipse.utils.pacing;

import android.os.SystemClock;

import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Test switch for animation stalls: {@code setprop debug.instaeclipse.frametrace 1} (read once
 * per start) logs, every 5 seconds per animation, how many frames it drew and its longest gap.
 * Off it costs one boolean check per frame.
 */
public final class FrameTrace {
    private static Boolean on;

    private final String name;
    private long last, windowStart, maxGap;
    private int frames;

    public FrameTrace(String name) {
        this.name = name;
    }

    public static boolean on() {
        if (!ps.reso.instaeclipse.BuildConfig.VERBOSE_LOG) return false;
        if (on == null) on = "1".equals(ps.reso.instaeclipse.Xposed.Module.debugProp("debug.instaeclipse.frametrace"));
        return on;
    }

    /** Call once per drawn frame of the animation. */
    public void frame() {
        if (!on()) return;
        long now = SystemClock.uptimeMillis();
        if (last != 0 && now - last < 1000) maxGap = Math.max(maxGap, now - last);   // a longer gap = it was off screen
        last = now;
        frames++;
        if (windowStart == 0) windowStart = now;
        if (now - windowStart >= 5000) {
            ModuleLog.line("(InstaEclipse | frametrace) " + name + ": " + frames + " frames in " + (now - windowStart)
                    + " ms, longest gap " + maxGap + " ms");
            windowStart = now;
            frames = 0;
            maxGap = 0;
        }
    }
}
