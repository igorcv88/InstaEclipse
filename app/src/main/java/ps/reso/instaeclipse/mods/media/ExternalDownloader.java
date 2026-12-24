package ps.reso.instaeclipse.mods.media;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import java.lang.reflect.Method;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.core.IgModels;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * "Open in external downloader": sends the post / reel permalink to another app as plain text.
 * A chosen package ({@link FeatureFlags#externalDownloaderPackage}) gets it directly; otherwise
 * (or when that app can't take it) the Android share chooser opens.
 *
 * <p>Post menu: a borrowed debug-only MediaOption ({@link #CARRIER}) carries the row, handled by
 * {@link PostDownloadContextMenuHook} like Copy image / Media info / Playback speed. Reel menu:
 * {@link ReelDownloadHook} adds a plain row.
 */
public final class ExternalDownloader {

    /** Debug-only MediaOption value that never shows for normal users (present on 459 and 460). */
    public static final String CARRIER = "SHOP_LANE_DEBUG";
    public static final String STATUS = "ExternalDownloader";

    private ExternalDownloader() {}

    /** Permalink of the post, or null when the Media has neither a code nor a usable id. */
    public static String link(Object media, boolean reel) {
        if (media == null) return null;
        String code = IgModels.readString(media, "code");
        String type = IgModels.readString(media, "product_type");
        String id = null;
        // A carousel slide has no code of its own and its pk is not the post: link the parent.
        if (code == null || code.isEmpty()) id = IgModels.readString(media, "carousel_parent_id");
        if (id == null) id = str(IgModels.read(media, "pk"));
        if (id == null) id = str(IgModels.read(media, "id"));
        if (id == null) id = getter(media, "getId");
        return PostLinks.permalink(code, type, id, reel);
    }

    public static void open(Context ctx, Object media, boolean reel) {
        String link = link(media, reel);
        if (link == null) {
            IeToast.makeText(ctx, I18n.t(ctx, R.string.ig_copy_link_none), Toast.LENGTH_SHORT).show();
            return;
        }
        ModuleLog.line("(InstaEclipse | ExternalDownloader) sending " + link);
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link);
        String pkg = FeatureFlags.externalDownloaderPackage == null ? "" : FeatureFlags.externalDownloaderPackage.trim();
        if (!pkg.isEmpty()) {
            try {
                ctx.startActivity(new Intent(send).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException e) {
                ModuleLog.error("(InstaEclipse | ExternalDownloader) ⚠️ " + pkg + " can't receive links, using the chooser");
            } catch (Throwable t) {
                ModuleLog.error("(InstaEclipse | ExternalDownloader) ⚠️ " + t);
            }
        }
        try {
            Intent chooser = Intent.createChooser(send, I18n.t(ctx, R.string.ig_external_downloader_title));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(chooser);
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | ExternalDownloader) ❌ " + t);
        }
    }

    private static String str(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static String getter(Object media, String name) {
        try {
            Method m = media.getClass().getMethod(name);
            return str(m.invoke(media));
        } catch (Throwable ignored) {
            return null;
        }
    }
}
