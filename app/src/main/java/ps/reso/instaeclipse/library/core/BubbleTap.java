package ps.reso.instaeclipse.library.core;

/**
 * Tap recognition on a kept-copy bubble drawn in a row's overlay (Compose rows have no child view
 * to click). A tap opens only when it starts and ends inside the bubble without moving; a cancel
 * (the list took the gesture to scroll) or a second pointer ends it. Pure, so the gesture contract
 * is tested without a device.
 */
public final class BubbleTap {
    private final int left, top, right, bottom;
    private final float slop;
    private boolean tracking;
    private float downX, downY;

    public BubbleTap(int left, int top, int right, int bottom, float slop) {
        this.left = left; this.top = top; this.right = right; this.bottom = bottom; this.slop = slop;
    }

    public boolean inside(float x, float y) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    /** True when the row should take the gesture (it started on the bubble). */
    public boolean down(float x, float y) {
        tracking = inside(x, y);
        downX = x;
        downY = y;
        return tracking;
    }

    /** A movement beyond the slop is a scroll, not a tap. */
    public void move(float x, float y) {
        if (tracking && (Math.abs(x - downX) >= slop || Math.abs(y - downY) >= slop)) tracking = false;
    }

    /** True when this up completes a tap on the bubble. */
    public boolean up(float x, float y) {
        boolean tap = tracking && inside(x, y) && Math.abs(x - downX) < slop && Math.abs(y - downY) < slop;
        tracking = false;
        return tap;
    }

    public void cancel() { tracking = false; }

    public boolean tracking() { return tracking; }
}
