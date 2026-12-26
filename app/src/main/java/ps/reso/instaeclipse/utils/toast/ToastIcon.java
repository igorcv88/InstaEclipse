package ps.reso.instaeclipse.utils.toast;

import android.content.Context;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.i18n.I18n;

/**
 * The glyph on a toast: what the message is about. A toast built from one of our strings gets it
 * from the string's resource name, so the hundreds of places that show a toast don't each name an
 * icon; {@link IeToast#icon} sets one by hand.
 */
public enum ToastIcon {
    INFO(R.drawable.m3_info, 0xFF8AB4F8, 0xFF1967D2),
    SUCCESS(R.drawable.m3_check, 0xFF6DD58C, 0xFF146C2E),
    ERROR(R.drawable.m3_warn, 0xFFFFB4AB, 0xFFB3261E),
    DOWNLOAD(R.drawable.m3_down, 0xFF8AB4F8, 0xFF1967D2),
    COPY(R.drawable.m3_copy, 0xFF8AB4F8, 0xFF1967D2),
    FOLLOWS(R.drawable.m3_user_check, 0xFF6DD58C, 0xFF146C2E),
    NOT_FOLLOWS(R.drawable.m3_user_x, 0xFFFFB4AB, 0xFFB3261E),
    PERSON(R.drawable.m3_user, 0xFFD0BCFF, 0xFF6750A4),
    GHOST(R.drawable.ic_ghost, 0xFFD0BCFF, 0xFF6750A4),
    SEEN(R.drawable.ic_ui_eye, 0xFFD0BCFF, 0xFF6750A4),
    LOCK(R.drawable.m3_lock, 0xFFFFD18A, 0xFF8A5100),
    RESTART(R.drawable.m3_restart, 0xFFFFD18A, 0xFF8A5100),
    UNDO(R.drawable.m3_undo, 0xFFFFD18A, 0xFF8A5100),
    HEART(R.drawable.m3_heart, 0xFFFFB1C8, 0xFFB3255B),
    LINK(R.drawable.m3_link, 0xFF8AB4F8, 0xFF1967D2),
    FOLDER(R.drawable.ic_ui_folder, 0xFF8AB4F8, 0xFF1967D2),
    DELETE(R.drawable.m3_broom, 0xFFFFD18A, 0xFF8A5100);

    final int drawable;
    private final int onDark, onLight;

    ToastIcon(int drawable, int onDark, int onLight) {
        this.drawable = drawable;
        this.onDark = onDark;
        this.onLight = onLight;
    }

    int colour(boolean dark) { return dark ? onDark : onLight; }

    /** An icon name from the companion app; unknown ones (a newer app) become null. */
    public static ToastIcon parse(String name) {
        if (name == null || name.length() > 24) return null;
        for (ToastIcon i : values()) if (i.name().equals(name)) return i;
        return null;
    }

    /** The icon for a string resource name; null when the name says nothing. First match wins. */
    static ToastIcon forName(String resource) {
        if (resource == null) return null;
        String n = '_' + resource.toLowerCase(Locale.ROOT) + '_';
        if (has(n, "not_follows")) return NOT_FOLLOWS;
        if (has(n, "follows_you")) return FOLLOWS;
        if (has(n, "_fail", "_failed", "_error", "_err_", "invalid", "denied", "not_found", "_missing", "unavailable",
                "blocked", "refused", "no_answer", "not_installed", "no_link", "no_media", "no_instagram", "no_download_folder",
                "wrong_", "no_config", "not_specified", "_no_reel_url", "partial")) return ERROR;
        if (has(n, "copied", "copying", "_copy_", "copy_image")) return COPY;
        if (has(n, "undo")) return UNDO;
        if (has(n, "restart", "reopen")) return RESTART;
        if (has(n, "folder")) return FOLDER;
        if (has(n, "ig_data_", "_export", "download", "ie_dl_", "share_dl", "toast_saved", "file_saved", "photo_saved", "video_saved",
                "audio_saved", "reel_saved", "story_saved", "items_saved", "pic_saved", "merging")) return DOWNLOAD;
        if (has(n, "ghost")) return GHOST;
        if (has(n, "seen")) return SEEN;
        if (has(n, "lock", "passcode")) return LOCK;
        if (has(n, "deleted", "cleared")) return DELETE;
        if (has(n, "_like")) return HEART;
        if (has(n, "link")) return LINK;
        if (has(n, "alert_", "activity_alert")) return PERSON;
        if (has(n, "_done_", "saved", "applied", "updated", "_added", "success", "enabled", "imported", "restored", "loaded",
                "_sent", "_reset")) return SUCCESS;
        return null;
    }

    private static boolean has(String n, String... parts) {
        for (String p : parts) if (n.contains(p)) return true;
        return false;
    }

    private static final int REMEMBER = 48;
    /** Last strings our code looked up inside Instagram: text to resource id. */
    private static final LinkedHashMap<String, Integer> recent = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> e) { return size() > REMEMBER; }
    };
    private static Map<String, ToastIcon> own;
    private static Locale ownLocale;

    /** Called for every module string looked up in Instagram's process. */
    public static void remember(String text, int resId) {
        if (text == null || text.length() < 3) return;
        synchronized (recent) { recent.put(text, resId); }
    }

    /** The icon for a finished message; INFO when it is none of our strings. */
    static ToastIcon of(Context ctx, CharSequence message) {
        String text = String.valueOf(message);
        ToastIcon icon = null;
        synchronized (recent) {
            Integer id = recent.get(text);
            if (id != null) icon = forName(I18n.nameOf(id));
            else {
                int best = 0;                                  // our string with something added to it
                for (Map.Entry<String, Integer> e : recent.entrySet()) {
                    String k = e.getKey();
                    if (k.length() < 6 || k.length() <= best || !text.contains(k)) continue;
                    ToastIcon i = forName(I18n.nameOf(e.getValue()));
                    if (i == null) continue;
                    icon = i;
                    best = k.length();
                }
            }
        }
        if (icon == null && ctx != null && CommonUtils.MY_PACKAGE_NAME.equals(ctx.getPackageName())) icon = ownText(ctx, text);
        return icon != null ? icon : INFO;
    }

    /** The app itself reads strings with getString, so they are looked up by their text. */
    private static synchronized ToastIcon ownText(Context ctx, String text) {
        Locale locale = ctx.getResources().getConfiguration().getLocales().get(0);
        if (own == null || !locale.equals(ownLocale)) {
            own = new HashMap<>();
            ownLocale = locale;
            for (Map.Entry<Integer, String> e : I18n.names().entrySet()) {
                ToastIcon i = forName(e.getValue());
                if (i == null) continue;
                try { own.put(ctx.getResources().getText(e.getKey()).toString(), i); } catch (Throwable ignored) {}
            }
        }
        ToastIcon exact = own.get(text);
        if (exact != null) return exact;
        ToastIcon icon = null;
        int best = 0;
        for (Map.Entry<String, ToastIcon> e : own.entrySet()) {
            int fixed = matches(e.getKey(), text);
            if (fixed > best) {
                best = fixed;
                icon = e.getValue();
            }
        }
        return icon;
    }

    /** Length of the fixed text of a "%1$s saved" template that {@code text} was made from; 0 when it wasn't. */
    static int matches(String template, String text) {
        if (template.indexOf('%') < 0) return 0;
        int at = 0, fixed = 0;
        String[] parts = template.split("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z]", -1);
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].replace("%%", "%");
            if (p.isEmpty()) continue;
            int found = i == parts.length - 1 ? (text.endsWith(p) ? text.length() - p.length() : -1) : text.indexOf(p, at);
            if (found < at || (i == 0 && found != 0)) return 0;
            at = found + p.length();
            fixed += p.trim().length();
        }
        return fixed >= 5 ? fixed : 0;
    }
}
