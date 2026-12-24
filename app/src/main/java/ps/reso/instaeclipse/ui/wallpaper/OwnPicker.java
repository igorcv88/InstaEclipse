package ps.reso.instaeclipse.ui.wallpaper;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.function.Consumer;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedHelpers;
import ps.reso.instaeclipse.utils.i18n.I18n;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.toast.IeToast;

/**
 * The user's own chat wallpaper: a photo, GIF or short video picked from the gallery and copied
 * into {@link WallpaperStore}'s private folder. Photos are scaled down (long side at most
 * {@value #IMAGE_SIDE} px, rotation applied) and saved as WebP; GIFs and videos are copied as they
 * are within the size and length caps. The picker result arrives through a hook on
 * {@link Activity#onActivityResult} that only reacts to {@link #PICK_REQUEST}.
 */
public final class OwnPicker {
    public static final int PICK_REQUEST = 0x1F0B;

    static final int IMAGE_SIDE = 2560;
    static final int IMAGE_SOURCE_MB = 50;
    static final int GIF_MB = 15;
    static final int VIDEO_MB = 50;
    static final int VIDEO_SECONDS = 60;

    // The pending callback; cleared as soon as our request comes back (picked or cancelled),
    // and replaced by the next launch, so it never outlives one pick.
    @Nullable private static volatile Consumer<String> pending;
    private static volatile boolean installed;

    private OwnPicker() {}

    /** Opens the gallery / file picker for a photo, GIF or video. {@code onImported} gets the own file name. */
    public static void launch(Activity act, Consumer<String> onImported) {
        pending = onImported;
        String title = I18n.t(act, R.string.wp_pick_title);
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
            i.addCategory(Intent.CATEGORY_OPENABLE);
            act.startActivityForResult(Intent.createChooser(i, title), PICK_REQUEST);
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Intent.ACTION_PICK);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
                act.startActivityForResult(i, PICK_REQUEST);
            } catch (Throwable t2) {
                pending = null;
                toast(act, I18n.t(act, R.string.wp_picker_failed));
            }
        }
    }

    /** Installs the picker result hook once per process. */
    public static synchronized void install() {
        if (installed) return;
        installed = true;
        try {
            XposedHelpers.findAndHookMethod(Activity.class, "onActivityResult",
                    int.class, int.class, Intent.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) { ps.reso.instaeclipse.utils.core.JitGuard.tick(p.method);
                            try {
                                if ((int) p.args[0] != PICK_REQUEST) return;
                                Consumer<String> cb = pending;
                                pending = null;
                                if ((int) p.args[1] != Activity.RESULT_OK || p.args[2] == null) return;
                                Uri uri = ((Intent) p.args[2]).getData();
                                if (uri == null || cb == null) return;
                                Activity act = (Activity) p.thisObject;
                                Context app = act.getApplicationContext();
                                Handler main = new Handler(Looper.getMainLooper());
                                new Thread(() -> {
                                    String name = null;
                                    String err;
                                    try {
                                        name = importUri(app, uri);
                                        err = null;
                                    } catch (Rejected r) {
                                        err = r.getMessage();
                                    } catch (Throwable t) {
                                        ModuleLog.error("(InstaEclipse | Wallpaper) import: " + t);
                                        err = I18n.t(app, R.string.wp_import_failed);
                                    }
                                    final String done = name, msg = err;
                                    main.post(() -> {
                                        if (done != null) {
                                            try { cb.accept(done); } catch (Throwable t) { ModuleLog.error("(InstaEclipse | Wallpaper) import callback: " + t); }
                                        } else {
                                            toast(act.isFinishing() || act.isDestroyed() ? app : act, msg);
                                        }
                                    });
                                }, "ie-wallpaper-import").start();
                            } catch (Throwable t) { ModuleLog.error("(InstaEclipse | Wallpaper) result: " + t); }
                        }
                    });
        } catch (Throwable t) {
            ModuleLog.error("(InstaEclipse | Wallpaper) ⚠️ own wallpaper picker result hook failed, picked files won't be saved: " + t);
        }
    }

    /** A refusal with a message for the user. */
    static final class Rejected extends Exception {
        Rejected(String msg) { super(msg); }
    }

    /** Copies, checks and stores the picked file; returns its own file name. Blocking. */
    static String importUri(Context ctx, Uri uri) throws Exception {
        String hint = null;
        try { hint = ctx.getContentResolver().getType(uri); } catch (Throwable ignored) {}
        hint = hint == null ? "" : hint.toLowerCase(Locale.ROOT);
        long cap = hint.startsWith("image/") && !hint.equals("image/gif") ? IMAGE_SOURCE_MB : VIDEO_MB;
        if (hint.equals("image/gif")) cap = GIF_MB;
        cap *= 1024L * 1024;

        File raw = new File(ctx.getCacheDir(), "ie_wallpapers/import-" + System.nanoTime() + ".part");
        //noinspection ResultOfMethodCallIgnored
        raw.getParentFile().mkdirs();
        try {
            boolean fit;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no stream");
                fit = copyCapped(in, raw, cap);
            }
            if (!fit) {
                if (hint.equals("image/gif")) throw new Rejected(I18n.t(ctx, R.string.wp_too_big_gif, GIF_MB));
                if (hint.startsWith("image/")) throw new Rejected(I18n.t(ctx, R.string.wp_too_big_image, IMAGE_SOURCE_MB));
                throw new Rejected(I18n.t(ctx, R.string.wp_too_big_video, VIDEO_MB));
            }
            long ts = System.currentTimeMillis();
            switch (sniff(raw)) {
                case "gif": {
                    if (raw.length() > GIF_MB * 1024L * 1024) throw new Rejected(I18n.t(ctx, R.string.wp_too_big_gif, GIF_MB));
                    return store(ctx, raw, "gif-" + ts + ".gif");
                }
                case "mp4":
                case "webm": {
                    String ext = sniff(raw);
                    checkVideo(ctx, raw);
                    return store(ctx, raw, "vid-" + ts + "." + ext);
                }
                default: {
                    String name = "img-" + ts + ".webp";
                    File target = WallpaperStore.ownFile(ctx, name);
                    if (target == null) throw new IOException("bad name");
                    Bitmap bm = decodeScaled(raw);
                    if (bm == null) throw new Rejected(I18n.t(ctx, R.string.wp_not_media));
                    File part = WallpaperStore.partFile(target);
                    try {
                        try (FileOutputStream out = new FileOutputStream(part)) {
                            @SuppressWarnings("deprecation")
                            Bitmap.CompressFormat fmt = Build.VERSION.SDK_INT >= 30
                                    ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
                            if (!bm.compress(fmt, 88, out)) throw new IOException("compress failed");
                            out.getFD().sync();
                        }
                        WallpaperStore.commit(part, target);
                    } finally {
                        bm.recycle();
                        //noinspection ResultOfMethodCallIgnored
                        part.delete();
                    }
                    return name;
                }
            }
        } finally {
            //noinspection ResultOfMethodCallIgnored
            raw.delete();
        }
    }

    private static void checkVideo(Context ctx, File f) throws Exception {
        if (f.length() > VIDEO_MB * 1024L * 1024) throw new Rejected(I18n.t(ctx, R.string.wp_too_big_video, VIDEO_MB));
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            if (!"yes".equals(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))) {
                throw new Rejected(I18n.t(ctx, R.string.wp_not_media));
            }
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long ms = d == null ? -1 : Long.parseLong(d.trim());
            if (ms <= 0) throw new Rejected(I18n.t(ctx, R.string.wp_not_media));
            if (ms > VIDEO_SECONDS * 1000L + 500) throw new Rejected(I18n.t(ctx, R.string.wp_too_long_video, VIDEO_SECONDS));
        } catch (RuntimeException e) {
            throw new Rejected(I18n.t(ctx, R.string.wp_not_media));
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
    }

    /** Moves the checked copy into the own folder under {@code name}. */
    private static String store(Context ctx, File raw, String name) throws IOException {
        File target = WallpaperStore.ownFile(ctx, name);
        if (target == null) throw new IOException("bad name");
        File part = WallpaperStore.partFile(target);
        try {
            if (!raw.renameTo(part)) {
                try (InputStream in = new FileInputStream(raw)) {
                    if (!copyCapped(in, part, Long.MAX_VALUE)) throw new IOException("copy failed");
                }
            }
            WallpaperStore.commit(part, target);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }
        return name;
    }

    /** Photo decoded so its long side is at most {@link #IMAGE_SIDE}; EXIF rotation applied by ImageDecoder. */
    @Nullable
    private static Bitmap decodeScaled(File f) {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (decoder, info, src) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                int longSide = Math.max(w, h);
                if (longSide > IMAGE_SIDE) {
                    float s = IMAGE_SIDE / (float) longSide;
                    decoder.setTargetSize(Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)));
                }
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        } catch (Throwable t) {
            return null;
        }
    }

    /** "gif", "mp4", "webm" or "image" (to try as a photo) from the first bytes. */
    static String sniff(File f) {
        byte[] h = new byte[16];
        int n = 0;
        try (InputStream in = new FileInputStream(f)) {
            int r;
            while (n < h.length && (r = in.read(h, n, h.length - n)) > 0) n += r;
        } catch (IOException e) {
            return "image";
        }
        return sniff(h, n);
    }

    static String sniff(byte[] h, int n) {
        if (n >= 4 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "gif";
        if (n >= 4 && (h[0] & 0xff) == 0x1A && (h[1] & 0xff) == 0x45 && (h[2] & 0xff) == 0xDF && (h[3] & 0xff) == 0xA3) return "webm";
        if (n >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
            switch (brand) {
                case "heic": case "heix": case "hevc": case "hevx": case "heim": case "heis":
                case "mif1": case "msf1": case "avif": case "avis":
                    return "image";
                default:
                    return "mp4";
            }
        }
        return "image";
    }

    /** Copies at most {@code cap} bytes; false (and the file deleted) when the source is longer. */
    static boolean copyCapped(InputStream in, File out, long cap) throws IOException {
        long done = 0;
        boolean fit = true;
        try (FileOutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                done += n;
                if (done > cap) { fit = false; break; }
                o.write(buf, 0, n);
            }
        }
        if (!fit) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
        }
        return fit;
    }

    private static void toast(Context ctx, String msg) {
        if (msg == null) return;
        try { IeToast.makeText(ctx, msg, Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {}
    }
}
