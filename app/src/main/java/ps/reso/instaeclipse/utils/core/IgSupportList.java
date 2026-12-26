package ps.reso.instaeclipse.utils.core;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import ps.reso.instaeclipse.utils.update.IgSupportHttp;

/**
 * The hosted list of Instagram builds (get.eclipsemods.com/instaeclipse/instagram.json), so a newly
 * checked or released Instagram shows on Home without an app update:
 * <pre>
 * {"version": 1, "updated": "2026-12-22",
 *  "supported": [{"version": "460.0.0.30.74", "channel": "beta", "check": "device"}, ...],
 *  "latest_released": {"stable": "...", "beta": "...", "alpha": "..."},
 *  "recommended": "460.0.0.30.74"}
 * </pre>
 * Fetched at most once a day through the update client (that one file only), kept in the app's
 * cache folder and handed to {@link IgCompat}, which merges it with its built-in lists and the
 * over-the-air ones. Nothing in it can remove a built-in build.
 */
public final class IgSupportList {

    /** What the list says, after every value was checked. */
    public static final class Data {
        /** Checked on a phone, and checked offline only (hook check). */
        public final List<String> device = new ArrayList<>(), offline = new ArrayList<>();
        @Nullable public String stable, beta, alpha, recommended;
    }

    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_ENTRIES = 200;
    private static final String VERSION = "\\d{1,4}(\\.\\d{1,6}){2,5}";
    private static final AtomicBoolean fetching = new AtomicBoolean();
    /** When this process last asked; a failed try waits an hour before the next one. */
    private static volatile long lastTry;

    private IgSupportList() {}

    /** Null when the text isn't a version 1 list. Unknown fields and bad entries are skipped. */
    @Nullable
    static Data parse(String json) {
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("version", 0) != 1) return null;
            Data d = new Data();
            JSONArray arr = root.optJSONArray("supported");
            for (int i = 0; arr != null && i < arr.length() && i < MAX_ENTRIES; i++) {
                JSONObject o = arr.optJSONObject(i);
                String v = o == null ? null : version(o.optString("version", null));
                if (v == null) continue;
                String channel = o.optString("channel", "");
                // An alpha build looks like x.0.0.0.y; a list that says otherwise is wrong about one of them.
                if ("alpha".equals(channel) != IgCompat.isAlpha(v)) continue;
                List<String> into = "offline".equals(o.optString("check", "device")) ? d.offline : d.device;
                if (!d.device.contains(v) && !d.offline.contains(v)) into.add(v);
            }
            JSONObject out = root.optJSONObject("latest_released");
            if (out != null) {
                d.stable = version(out.optString("stable", null));
                d.beta = version(out.optString("beta", null));
                d.alpha = version(out.optString("alpha", null));
                if (d.stable != null && IgCompat.isAlpha(d.stable)) d.stable = null;
                if (d.beta != null && IgCompat.isAlpha(d.beta)) d.beta = null;
                if (d.alpha != null && !IgCompat.isAlpha(d.alpha)) d.alpha = null;
            }
            d.recommended = version(root.optString("recommended", null));
            if (d.recommended != null && !d.device.contains(d.recommended) && !d.offline.contains(d.recommended))
                d.recommended = null; // only a build the list itself calls supported
            return d;
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static String version(@Nullable String v) {
        if (v == null) return null;
        v = v.trim();
        return v.matches(VERSION) ? v : null;
    }

    private static File file(Context ctx) {
        return new File(ctx.getApplicationContext().getCacheDir(), "ie_instagram.json");
    }

    /** Hands the cached copy to {@link IgCompat}. Small file read; fine on any thread. */
    public static void loadCached(@NonNull Context ctx) {
        File f = file(ctx);
        if (!f.isFile()) return;
        try {
            Data d = parse(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (d != null) IgCompat.setHosted(d);
        } catch (Throwable t) {
            android.util.Log.i("InstaEclipse", "instagram list cache: " + t);
        }
    }

    /**
     * Fetches the list when the cached copy is a day old or missing, on its own thread, then runs
     * {@code done} on that thread if it changed what {@link IgCompat} knows. Without a hosted
     * source, or while a fetch runs, it does nothing.
     */
    public static void refresh(@NonNull Context ctx, @Nullable Runnable done) {
        Context app = ctx.getApplicationContext();
        File f = file(app);
        if (!IgSupportHttp.available()) return;
        if (f.isFile() && System.currentTimeMillis() - f.lastModified() < DAY_MS) return;
        long now = System.currentTimeMillis();
        if (now - lastTry < DAY_MS / 24 || !fetching.compareAndSet(false, true)) return;
        lastTry = now;
        new Thread(() -> {
            try {
                byte[] body = IgSupportHttp.get(MAX_BYTES);
                Data d = parse(new String(body, StandardCharsets.UTF_8));
                if (d == null) return;
                File tmp = new File(f.getPath() + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(body);
                }
                if (!tmp.renameTo(f)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
                IgCompat.setHosted(d);
                if (done != null) done.run();
            } catch (Throwable t) {
                android.util.Log.i("InstaEclipse", "instagram list: " + t);
            } finally {
                fetching.set(false);
            }
        }, "ie-instagram-list").start();
    }
}
