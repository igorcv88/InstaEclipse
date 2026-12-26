package ps.reso.instaeclipse.utils.feature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ps.reso.instaeclipse.R;

/**
 * The choices of the story tray filter and the story ring size, the same in both menus.
 * storyFilterTypes is a CSV of Instagram reel types (Piko's values); storyFilterUsers is "",
 * "verified" or "unverified".
 */
public final class StoryTrayChoices {

    /** Reel types each "Hide in the tray" choice stands for. */
    public static final String[][] TYPE_VALUES = {
            {"ads_reel"},
            {"suggested_user_reel", "suggested_creator_reel", "suggested_user"},
            {"broadcast_reel"},
    };
    public static final int[] TYPE_LABELS = {
            R.string.ig_story_filter_ads, R.string.ig_story_filter_suggested, R.string.ig_story_filter_live};

    public static final String[] USER_VALUES = {"", "verified", "unverified"};
    public static final int[] USER_LABELS = {
            R.string.ig_story_filter_everyone, R.string.ig_story_filter_hide_verified, R.string.ig_story_filter_hide_unverified};

    /** Story ring sizes in dp. */
    public static final int[] RING_SIZES = {60, 80, 100, 120, 140, 160};

    private StoryTrayChoices() { }

    private static Set<String> parse(String csv) {
        Set<String> out = new LinkedHashSet<>();
        if (csv == null) return out;
        for (String s : csv.split(",")) if (!s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    /** True when every reel type of choice {@code i} is in {@code csv}. */
    public static boolean typeOn(String csv, int i) {
        return parse(csv).containsAll(Arrays.asList(TYPE_VALUES[i]));
    }

    /** {@code csv} with choice {@code i} added or removed; values no choice knows are kept. */
    public static String setType(String csv, int i, boolean on) {
        Set<String> set = parse(csv);
        if (on) set.addAll(Arrays.asList(TYPE_VALUES[i]));
        else set.removeAll(Arrays.asList(TYPE_VALUES[i]));
        return String.join(",", set);
    }

    /** Indexes of the choices that are on. */
    public static List<Integer> typesOn(String csv) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < TYPE_VALUES.length; i++) if (typeOn(csv, i)) out.add(i);
        return out;
    }

    /** Index of the user choice saved in {@code value}, 0 (everyone) when unknown. */
    public static int userIndex(String value) {
        for (int i = 0; i < USER_VALUES.length; i++) if (USER_VALUES[i].equals(value)) return i;
        return 0;
    }
}
