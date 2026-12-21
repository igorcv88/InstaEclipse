package ps.reso.instaeclipse.mods.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

import ps.reso.instaeclipse.xposedcompat.XC_MethodHook;
import ps.reso.instaeclipse.xposedcompat.XposedHelpers;
import ps.reso.instaeclipse.utils.core.SettingsManager;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.core.DexKitQueryCache;

/** Restrict text styling to default UI families and emoji to individual graphemes. */
public class CustomFontHook {

    public static final int FONT_PICK_REQUEST = 0x1F09;
    public static final int EMOJI_PICK_REQUEST = 0x1F0A;
    private static final String FONT_FILE = "ie_custom_font.ttf";
    private static final String EMOJI_FILE = "ie_custom_emoji.ttf";

    private static volatile Typeface userFont;
    private static volatile String loadedFrom;
    // Guards our own createFromFile(userPath) call from re-entering the hook (infinite recursion).
    private static final ThreadLocal<Boolean> loading = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public void install(ClassLoader cl) {
        installPickResultHook();
        if (FeatureFlags.customFontEnabled) {
            XC_MethodHook hook = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!FeatureFlags.customFontEnabled || call.thisObject instanceof android.widget.EditText) return;
                    Typeface original = (Typeface) call.args[0];
                    if (original != null && original != Typeface.DEFAULT && original != Typeface.DEFAULT_BOLD
                            && original != Typeface.SANS_SERIF) return;
                    Typeface face = getUserFont();
                    if (face != null) call.args[0] = original == null ? face
                            : Typeface.create(face, weightOf(original), original.isItalic());
                }
            };
            XposedHelpers.findAndHookMethod(android.widget.TextView.class, "setTypeface", Typeface.class, hook);
            XposedHelpers.findAndHookMethod(android.widget.TextView.class, "setTypeface", Typeface.class, int.class, hook);
            FeatureStatusTracker.setHooked("CustomFont");
        }
        if (!FeatureFlags.customEmojiEnabled || FeatureFlags.customEmojiPath == null) return;
        File file = new File(FeatureFlags.customEmojiPath);
        if (!file.isFile()) return;
        try {
            Typeface emoji = new Typeface.Builder(file).build();
            if (emoji == null) return;
            XposedHelpers.findAndHookMethod(android.widget.TextView.class, "setText", CharSequence.class,
                    android.widget.TextView.BufferType.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam call) {
                    if (!FeatureFlags.customEmojiEnabled || call.thisObject instanceof android.widget.EditText
                            || !(call.args[0] instanceof String text) || text.isEmpty()) return;
                    call.args[0] = styleEmoji(text, emoji);
                }
            });
            FeatureStatusTracker.setHooked("CustomEmoji");
        } catch (RuntimeException failure) {
            ModuleLog.line("(IE|Emoji) font unavailable");
        }
    }

    private static CharSequence styleEmoji(String text, Typeface emoji) {
        if (text.chars().noneMatch(c -> c > 127)) return text;
        android.icu.text.BreakIterator it = android.icu.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);
        it.setText(text);
        android.text.SpannableString result = null;
        android.graphics.Paint probe = null;
        for (int start = it.first(), end = it.next(); end != android.icu.text.BreakIterator.DONE;
                start = end, end = it.next()) {
            int cp = text.codePointAt(start);
            if (!android.icu.lang.UCharacter.hasBinaryProperty(cp, android.icu.lang.UProperty.EMOJI)) continue;
            String cluster = text.substring(start, end);
            if (cluster.indexOf(0xfe0e) >= 0 || (cluster.indexOf(0xfe0f) < 0 && cluster.indexOf(0x20e3) < 0
                    && !android.icu.lang.UCharacter.hasBinaryProperty(cp, android.icu.lang.UProperty.EMOJI_PRESENTATION))) continue;
            if (probe == null) {
                probe = new android.graphics.Paint();
                probe.setTypeface(emoji);
            }
            if (!probe.hasGlyph(cluster)) continue;
            if (result == null) result = new android.text.SpannableString(text);
            result.setSpan(new android.text.style.TypefaceSpan(emoji), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result == null ? text : result;
    }

    private void installPickResultHook() {
        // Receive the picked font file (launched from the module's "Pick font file" action).
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onActivityResult",
                    int.class, int.class, Intent.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) { ps.reso.instaeclipse.utils.core.JitGuard.tick(p.method);
                            try {
                                int req = (int) p.args[0];
                                if (req != FONT_PICK_REQUEST && req != EMOJI_PICK_REQUEST) return;
                                if ((int) p.args[1] != Activity.RESULT_OK || p.args[2] == null) return;
                                android.net.Uri uri = ((Intent) p.args[2]).getData();
                                if (uri == null) return;
                                Activity act = (Activity) p.thisObject;
                                if (req == EMOJI_PICK_REQUEST) {
                                    if (saveEmoji(act, uri)) {
                                        FeatureFlags.customEmojiEnabled = true;
                                        SettingsManager.saveAllFlags();
                                        ps.reso.instaeclipse.utils.toast.IeToast.makeText(act,
                                                "Emoji font saved — restart Instagram to apply", android.widget.Toast.LENGTH_LONG).show();
                                    } else {
                                        ps.reso.instaeclipse.utils.toast.IeToast.makeText(act,
                                                "Couldn't load that font file", android.widget.Toast.LENGTH_SHORT).show();
                                    }
                                    return;
                                }
                                if (saveFont(act, uri)) {
                                    FeatureFlags.customFontEnabled = true;
                                    SettingsManager.saveAllFlags();
                                    ps.reso.instaeclipse.utils.toast.IeToast.makeText(act,
                                            "Font saved — restart Instagram to apply", android.widget.Toast.LENGTH_LONG).show();
                                } else {
                                    ps.reso.instaeclipse.utils.toast.IeToast.makeText(act,
                                            "Couldn't load that font file", android.widget.Toast.LENGTH_SHORT).show();
                                }
                            } catch (Throwable t) { ModuleLog.line("(IE|Font) result: " + t); }
                        }
                    });
        } catch (Throwable ignored) {}
    }

    private static Typeface getUserFont() {
        String path = FeatureFlags.customFontPath;
        if (path == null || path.isEmpty()) return null;
        if (userFont != null && path.equals(loadedFrom)) return userFont;
        try {
            loading.set(Boolean.TRUE);
            userFont = Typeface.createFromFile(path);
            loadedFrom = path;
        } catch (Throwable t) {
            ModuleLog.line("(IE|Font) load failed: " + t);
            userFont = null;
        } finally {
            loading.set(Boolean.FALSE);
        }
        return userFont;
    }

    private static boolean saveFont(Activity act, android.net.Uri uri) {
        try {
            File out = new File(act.getFilesDir(), FONT_FILE);
            try (InputStream in = act.getContentResolver().openInputStream(uri);
                 FileOutputStream fo = new FileOutputStream(out)) {
                if (in == null) return false;
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            }
            // Validate it's a usable font before committing.
            Typeface test;
            try { loading.set(Boolean.TRUE); test = Typeface.createFromFile(out); }
            finally { loading.set(Boolean.FALSE); }
            if (test == null) return false;
            FeatureFlags.customFontPath = out.getAbsolutePath();
            userFont = test;
            loadedFrom = FeatureFlags.customFontPath;
            return true;
        } catch (Throwable t) {
            ModuleLog.line("(IE|Font) saveFont: " + t);
            return false;
        }
    }

    /** Launches the system font-file picker from the given Activity. */
    public static void launchPicker(Activity act) {
        launchPickerFor(act, FONT_PICK_REQUEST, "Pick a font (.ttf / .otf)");
    }

    /** Launches the picker for the emoji font. */
    public static void launchEmojiPicker(Activity act) {
        launchPickerFor(act, EMOJI_PICK_REQUEST, "Pick an EmojiCompat emoji font (.ttf)");
    }

    private static void launchPickerFor(Activity act, int req, String title) {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            act.startActivityForResult(Intent.createChooser(i, title), req);
        } catch (Throwable t) {
            ps.reso.instaeclipse.utils.toast.IeToast.makeText(act, "Can't open file picker here", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean saveEmoji(Activity act, android.net.Uri uri) {
        try {
            File out = new File(act.getFilesDir(), EMOJI_FILE);
            try (InputStream in = act.getContentResolver().openInputStream(uri);
                 FileOutputStream fo = new FileOutputStream(out)) {
                if (in == null) return false;
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            }
            Typeface test;
            try { loading.set(Boolean.TRUE); test = Typeface.createFromFile(out); }
            finally { loading.set(Boolean.FALSE); }
            if (test == null) return false;
            FeatureFlags.customEmojiPath = out.getAbsolutePath();
            return true;
        } catch (Throwable t) {
            ModuleLog.line("(IE|Emoji) saveEmoji: " + t);
            return false;
        }
    }

    /** Typeface.create(…, weight, …) only accepts 1..1000; getWeight() can report 0. */
    private static int weightOf(Typeface t) {
        int w = t.getWeight();
        return w < 1 || w > 1000 ? 400 : w;
    }
}
