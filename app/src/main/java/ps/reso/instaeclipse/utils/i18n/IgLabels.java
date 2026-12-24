package ps.reso.instaeclipse.utils.i18n;

import android.content.Context;

import androidx.annotation.StringRes;

/**
 * Instagram's own button words (Follow, Message, Edit profile, ...) in the phone's language.
 *
 * <p>Instagram ships its strings without resource names (string packs, names stripped from the
 * table), so they can't be looked up with getIdentifier. Our string files carry the words
 * Instagram uses instead, several separated by "|" where Instagram has more than one (for
 * example Follow and Follow back). English always matches too, for an Instagram left in English
 * on a phone in another language.
 */
public final class IgLabels {

    private IgLabels() {}

    /** True when {@code text} is one of the "|"-separated {@code variants} or of {@code english}, ignoring case. */
    public static boolean matches(CharSequence text, String variants, String... english) {
        if (text == null) return false;
        String t = text.toString().trim();
        if (t.isEmpty()) return false;
        for (String e : english) if (e != null && t.equalsIgnoreCase(e.trim())) return true;
        if (variants == null) return false;
        for (String v : variants.split("\\|")) {
            String w = v.trim();
            if (!w.isEmpty() && t.equalsIgnoreCase(w)) return true;
        }
        return false;
    }

    /** The first of the "|"-separated {@code variants}, or {@code english} when there is none. */
    public static String first(String variants, String english) {
        if (variants != null) {
            for (String v : variants.split("\\|")) {
                String w = v.trim();
                if (!w.isEmpty()) return w;
            }
        }
        return english;
    }

    /** Inside Instagram: our words for {@code res} (module strings, the phone's language). */
    public static String words(Context context, @StringRes int res) {
        try {
            return I18n.t(context, res);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Inside Instagram: whether {@code text} is the word of {@code res} or {@code english}. */
    public static boolean is(Context context, CharSequence text, @StringRes int res, String... english) {
        return matches(text, words(context, res), english);
    }

    /** Inside Instagram: the word to show for {@code res}, English when it can't be read. */
    public static String label(Context context, @StringRes int res, String english) {
        return first(words(context, res), english);
    }
}
