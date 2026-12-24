package ps.reso.instaeclipse.utils.feature;

import ps.reso.instaeclipse.R;

/**
 * The accent colours offered for "Recolor accent only" (FeatureFlags.themeAccentColor), the same
 * in the app and in the menu inside Instagram: a name for each, in the same order.
 */
public final class ThemeAccents {

    public static final int[] NAMES = {
            R.string.theme_accent_blue, R.string.theme_accent_purple, R.string.theme_accent_pink,
            R.string.theme_accent_red, R.string.theme_accent_orange, R.string.theme_accent_green,
            R.string.theme_accent_teal, R.string.theme_accent_indigo, R.string.theme_accent_magenta,
            R.string.theme_accent_amber
    };

    public static final int[] COLORS = {0xFF3897F0, 0xFF7638FA, 0xFFD6005A, 0xFFE0010D,
            0xFFD95700, 0xFF118841, 0xFF00838F, 0xFF5E5CE6, 0xFFFF2D92, 0xFFFFB300};

    private ThemeAccents() { }

    /** Position of {@code color} in {@link #COLORS}, or -1 for a colour not on the list. */
    public static int indexOf(int color) {
        int rgb = color | 0xFF000000;
        for (int i = 0; i < COLORS.length; i++) if (COLORS[i] == rgb) return i;
        return -1;
    }

    /** "#RRGGBB" for a colour not on the list. */
    public static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }
}
