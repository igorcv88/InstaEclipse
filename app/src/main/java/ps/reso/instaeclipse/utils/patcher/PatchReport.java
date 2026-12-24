package ps.reso.instaeclipse.utils.patcher;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.text.format.Formatter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import ps.reso.instaeclipse.BuildConfig;

/**
 * The first lines of the patch log, so a shared log says what phone and versions it came from:
 * the phone model, Android, InstaEclipse and Instagram versions, free space and memory.
 * Nothing about the person or their accounts.
 */
final class PatchReport {
    private PatchReport() { }

    static List<String> header(@NonNull Context ctx, @Nullable String source, @Nullable InstalledInstagram phone) {
        List<String> out = new ArrayList<>();
        out.add("InstaEclipse " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")");
        out.add("Phone: " + Build.MANUFACTURER + " " + Build.MODEL);
        out.add("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        if (source != null) out.add("Instagram to patch: " + source);
        if (phone != null && phone.maker != InstalledInstagram.Maker.NONE) {
            out.add("Instagram on the phone: " + phone.pkg + " " + phone.version + " (" + phone.versionCode + ", "
                    + phone.maker.name().toLowerCase(Locale.ROOT) + ")");
        }
        out.addAll(now(ctx));
        return out;
    }

    /** Free space and memory right now; repeated when something fails. */
    static List<String> now(@NonNull Context ctx) {
        List<String> out = new ArrayList<>();
        File dir = ctx.getCacheDir();
        out.add("Free space: " + Formatter.formatShortFileSize(ctx, dir.getUsableSpace())
                + " of " + Formatter.formatShortFileSize(ctx, dir.getTotalSpace()));
        ActivityManager am = ctx.getSystemService(ActivityManager.class);
        Runtime rt = Runtime.getRuntime();
        String app = "app " + Formatter.formatShortFileSize(ctx, rt.totalMemory() - rt.freeMemory())
                + " used of " + Formatter.formatShortFileSize(ctx, rt.maxMemory());
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            out.add("Memory: " + Formatter.formatShortFileSize(ctx, mi.availMem) + " free of "
                    + Formatter.formatShortFileSize(ctx, mi.totalMem) + (mi.lowMemory ? " (low)" : "") + ", " + app);
        } else {
            out.add("Memory: " + app);
        }
        return out;
    }
}
