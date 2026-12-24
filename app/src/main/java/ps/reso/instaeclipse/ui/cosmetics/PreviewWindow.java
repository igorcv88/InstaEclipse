package ps.reso.instaeclipse.ui.cosmetics;

/**
 * Which list rows keep a preview picture: the rows on screen and those within one screen above
 * or below it (so a short scroll finds them ready). Rows further away drop theirs, so a long
 * list holds a few screens of small bitmaps, never all of them.
 */
public final class PreviewWindow {

    private PreviewWindow() {}

    /**
     * True when a row from {@code top} to {@code bottom} (in the scrolled content) is near the
     * part shown: {@code scrollY} to {@code scrollY + viewH}, widened by one {@code viewH} each way.
     */
    public static boolean near(int top, int bottom, int scrollY, int viewH) {
        if (viewH <= 0) return false;
        int from = scrollY - viewH, to = scrollY + 2 * viewH;
        return bottom > from && top < to;
    }
}
