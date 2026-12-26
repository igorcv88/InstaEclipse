package ps.reso.instaeclipse.ui.seekbar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

import ps.reso.instaeclipse.utils.core.CommonUtils;
import ps.reso.instaeclipse.utils.core.PrefsSyncProvider;

/**
 * "Your picture": a picture or GIF the user picked from the gallery rides the bar (and plays on
 * refresh, likes and stories) instead of one of our drawings. The companion keeps one small file
 * ({@link #FILE}); Instagram copies it through {@link PrefsSyncProvider} and decodes it scaled down,
 * so only a frame of about {@link #MAX_PX} pixels is ever in memory, never the full photo.
 */
public final class CustomCharacter {

    /** The design number of "Your picture". */
    public static final int STYLE = 20;
    /** Settings key: when the picture last changed (seconds), 0 when there is none. */
    public static final String PREF = "characterPicture";
    public static final String FILE = "character_picture";
    /** Settings key: the part of the picture to use, see {@link #packCrop}; 0 = all of it. */
    public static final String CROP_PREF = "characterPictureCrop";
    /** Longest side of the decoded picture (after the crop). */
    static final int MAX_PX = 256;
    /** Longest side a still picture is stored at, so a crop still has pixels to work with. */
    private static final int STORE_PX = 768;
    /** Biggest GIF we keep as it is (still pictures are always shrunk). */
    public static final int MAX_ANIMATED_BYTES = 3 * 1024 * 1024;
    private static final int MAX_INPUT_BYTES = 24 * 1024 * 1024;

    private static volatile Drawable current;
    private static volatile int loadedStamp, stamp, crop;
    private static volatile int[] colours;
    /** Goes up each time the picture's colours change, so tinted places can redo theirs. */
    public static volatile int coloursVersion;
    private static volatile boolean loading;
    private static volatile long retryAt;

    private CustomCharacter() {}

    /** The current picture stamp from the settings (both processes keep it up to date). */
    public static void stamp(int value) {
        stamp = value;
    }

    /** The part of the picture to use (packed, see {@link #packCrop}); set before the stamp. */
    public static void crop(int value) {
        crop = value;
    }

    /**
     * A crop as one int: left, top, right and bottom in 1/255ths of the picture. 0 (or anything
     * that is not a real box) means the whole picture.
     */
    public static int packCrop(float l, float t, float r, float b) {
        int pl = Math.round(clamp01(l) * 255), pt = Math.round(clamp01(t) * 255);
        int pr = Math.round(clamp01(r) * 255), pb = Math.round(clamp01(b) * 255);
        if (pr - pl < 8 || pb - pt < 8 || pl == 0 && pt == 0 && pr == 255 && pb == 255) return 0;
        return pl << 24 | pt << 16 | pr << 8 | pb;
    }

    /** {@link #packCrop} back to {l, t, r, b} in 0..1, or null for the whole picture. */
    @Nullable
    public static float[] unpackCrop(int v) {
        if (v == 0) return null;
        float l = (v >>> 24 & 255) / 255f, t = (v >>> 16 & 255) / 255f, r = (v >>> 8 & 255) / 255f, b = (v & 255) / 255f;
        return r - l > 0.02f && b - t > 0.02f ? new float[]{l, t, r, b} : null;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** Two colours taken from the picture (most colourful, then the rest), or null before it loads. */
    @Nullable
    public static int[] colours() {
        drawable();
        return colours;
    }

    /** The picture to draw, or null while it loads or when there is none (then the plain bar shows). */
    @Nullable
    public static Drawable drawable() {
        int want = stamp;
        if (want == 0) return null;
        if (want == loadedStamp) return current;
        if (!loading && SystemClock.uptimeMillis() >= retryAt) {
            loading = true;
            new Thread(() -> load(want), "IE-character").start();
        }
        return current;
    }

    private static void load(int want) {
        Drawable d = null;
        try {
            Context ctx = ps.reso.instaeclipse.compat.AndroidAppHelper.currentApplication();
            if (ctx != null) {
                File f;
                if (CommonUtils.MY_PACKAGE_NAME.equals(ctx.getPackageName())) {
                    f = new File(ctx.getFilesDir(), FILE);
                } else {
                    // Written next to it and swapped in: a GIF that is playing keeps reading the old file.
                    f = new File(ctx.getCacheDir(), "ie_" + FILE);
                    File part = new File(ctx.getCacheDir(), "ie_" + FILE + ".part");
                    try (ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(
                            Uri.withAppendedPath(PrefsSyncProvider.URI, FILE), "r");
                         InputStream in = new FileInputStream(pfd.getFileDescriptor());
                         FileOutputStream out = new FileOutputStream(part)) {
                        copy(in, out, MAX_ANIMATED_BYTES + 1);
                    }
                    if (!part.renameTo(f)) throw new java.io.IOException("rename");
                }
                if (f.length() > 0) d = decode(ImageDecoder.createSource(f), crop);
            }
        } catch (Throwable t) {
            android.util.Log.w("InstaEclipse", "character picture: " + t);
        }
        Drawable done = d;
        int[] cols = d != null ? pickColours(d) : null;
        new Handler(Looper.getMainLooper()).post(() -> {
            if (done instanceof AnimatedImageDrawable a) {
                a.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) a.start();
            }
            Drawable old = current;
            current = done;
            if (old instanceof AnimatedImageDrawable a && old != done) a.stop();
            if (done != null) {
                loadedStamp = want;
                colours = cols;
                coloursVersion++;
            }
            else retryAt = SystemClock.uptimeMillis() + 30_000;
            loading = false;
        });
    }

    /** Decodes a picture with its longest side at most {@link #MAX_PX}; GIFs stay animated. */
    static Drawable decode(ImageDecoder.Source src) throws java.io.IOException {
        return decode(src, 0, MAX_PX);
    }

    /** As {@link #decode(ImageDecoder.Source)}, cut to {@code crop} first (it works on GIFs too). */
    static Drawable decode(ImageDecoder.Source src, int crop) throws java.io.IOException {
        return decode(src, crop, MAX_PX);
    }

    static Drawable decode(ImageDecoder.Source src, int crop, int maxPx) throws java.io.IOException {
        float[] box = unpackCrop(crop);
        Drawable d = ImageDecoder.decodeDrawable(src, (dec, info, s) -> {
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);   // also fine on software canvases
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float cw = box == null ? w : w * (box[2] - box[0]), ch = box == null ? h : h * (box[3] - box[1]);
            float k = Math.min(1f, maxPx / Math.max(1f, Math.max(cw, ch)));
            int tw = Math.max(1, Math.round(w * k)), th = Math.max(1, Math.round(h * k));
            if (k < 1f) dec.setTargetSize(tw, th);
            if (box != null) {
                android.graphics.Rect r = new android.graphics.Rect(Math.round(box[0] * tw), Math.round(box[1] * th),
                        Math.round(box[2] * tw), Math.round(box[3] * th));
                if (r.width() > 0 && r.height() > 0) dec.setCrop(r);
            }
        });
        d.setBounds(0, 0, Math.max(1, d.getIntrinsicWidth()), Math.max(1, d.getIntrinsicHeight()));
        return d;
    }

    /**
     * Companion side: checks and stores the picked picture. Still pictures are shrunk and saved as
     * PNG; a GIF or animated WebP is kept as it is when small enough. Returns 0 on success, or a
     * string resource saying what was wrong.
     */
    public static int save(Context ctx, Uri uri) {
        File tmp = new File(ctx.getFilesDir(), FILE + ".part");
        try {
            try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                if (in == null) return ps.reso.instaeclipse.R.string.sb_pic_failed;
                copy(in, out, MAX_INPUT_BYTES);
            }
            Drawable d = decode(ImageDecoder.createSource(tmp), 0, STORE_PX);
            if (d instanceof AnimatedImageDrawable) {
                if (tmp.length() > MAX_ANIMATED_BYTES) return ps.reso.instaeclipse.R.string.sb_pic_too_big;
            } else {
                Bitmap b = Bitmap.createBitmap(d.getIntrinsicWidth(), d.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
                d.draw(new Canvas(b));
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, png);
                b.recycle();
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    png.writeTo(out);
                }
            }
            File dest = new File(ctx.getFilesDir(), FILE);
            if (!tmp.renameTo(dest)) return ps.reso.instaeclipse.R.string.sb_pic_failed;
            return 0;
        } catch (TooBig e) {
            return ps.reso.instaeclipse.R.string.sb_pic_too_big;
        } catch (Throwable t) {
            android.util.Log.w("InstaEclipse", "character picture save: " + t);
            return ps.reso.instaeclipse.R.string.sb_pic_failed;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** Whether the companion has a picture saved. */
    public static boolean has(Context ctx) {
        return new File(ctx.getFilesDir(), FILE).length() > 0;
    }

    /** The stored picture at editing size (for the crop screen), or null. Companion side, off the main thread. */
    @Nullable
    public static Drawable forEditing(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), FILE);
            return f.length() > 0 ? decode(ImageDecoder.createSource(f), 0, STORE_PX) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The most colourful quarter of the picture's pixels and the rest, averaged, as two colours. */
    private static int[] pickColours(Drawable d) {
        try {
            Bitmap b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Drawable.ConstantState cs = d.getConstantState();
            Drawable copy = cs != null ? cs.newDrawable().mutate() : d;
            android.graphics.Rect old = new android.graphics.Rect(d.getBounds());
            copy.setBounds(0, 0, 16, 16);
            copy.draw(c);
            if (copy == d) d.setBounds(old);
            int[] px = new int[256];
            b.getPixels(px, 0, 16, 0, 0, 16, 16);
            b.recycle();
            java.util.List<float[]> hsv = new java.util.ArrayList<>();
            for (int p : px) {
                if ((p >>> 24) < 128) continue;
                float[] v = new float[3];
                android.graphics.Color.colorToHSV(p, v);
                hsv.add(v);
            }
            if (hsv.size() < 4) return null;
            hsv.sort((x, y) -> Float.compare(y[1] * y[2], x[1] * x[2]));
            int q = Math.max(1, hsv.size() / 4);
            return new int[]{mean(hsv.subList(0, q)), mean(hsv.subList(q, hsv.size()))};
        } catch (Throwable t) {
            return null;
        }
    }

    private static int mean(java.util.List<float[]> list) {
        float r = 0, g = 0, b = 0;
        for (float[] v : list) {
            int c = android.graphics.Color.HSVToColor(v);
            r += (c >> 16 & 255);
            g += (c >> 8 & 255);
            b += (c & 255);
        }
        int n = list.size();
        return 0xFF000000 | Math.round(r / n) << 16 | Math.round(g / n) << 8 | Math.round(b / n);
    }

    private static final class TooBig extends java.io.IOException {}

    private static void copy(InputStream in, java.io.OutputStream out, int max) throws java.io.IOException {
        byte[] buf = new byte[16384];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new TooBig();
            out.write(buf, 0, n);
        }
    }

    // ---- drawing ----

    /**
     * Draws the picture centred on (cx, cy), {@code h} tall (width follows the picture), or a
     * plain white dot while there is none.
     */
    public static void draw(Canvas c, float cx, float cy, float h, android.graphics.Paint dotPaint) {
        Drawable d = drawable();
        if (d == null) {
            dotPaint.setShader(null);
            dotPaint.setStyle(android.graphics.Paint.Style.FILL);
            dotPaint.setColor(0xFFFFFFFF);
            c.drawCircle(cx, cy, h * 0.22f, dotPaint);
            return;
        }
        int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
        float k = h / ih;
        float w = iw * k;
        if (w > h * 2f) {          // very wide pictures: keep them to twice the height
            k = h * 2f / iw;
            w = h * 2f;
        }
        int n = c.save();
        c.translate(cx - w / 2f, cy - ih * k / 2f);
        c.scale(k, k);
        d.draw(c);
        c.restoreToCount(n);
    }
}
