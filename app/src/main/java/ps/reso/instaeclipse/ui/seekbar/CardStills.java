package ps.reso.instaeclipse.ui.seekbar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Still pictures of the Characters cards. Each card is drawn once, off screen, at one moment of
 * its loop, and kept on disk, so a grid of cards costs one bitmap each instead of a full shader
 * every frame. Only the chosen card and the one under the finger run live.
 */
public final class CardStills {

    private CardStills() {}

    /** Bitmaps in memory, by key; about 24 MB (two screens of cards). */
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap b) {
            return b.getAllocationByteCount();
        }
    };
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Bumped when a grid is rebuilt: jobs of the old grid are skipped. */
    private static volatile int generation;

    /** The grid was rebuilt or closed: drop the stills still waiting to be drawn for the old one. */
    public static void cancelPending() {
        generation++;
    }

    /** The on-disk folder; old pictures from a previous build are cleared once. */
    private static File dir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "card-stills");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /**
     * Shows the still for {@code key} in {@code into}: from memory, from disk, or drawn now from
     * the view {@code make} builds (a detached preview of that size). Drawing waits behind the
     * shader compiles on the shared background thread, so programs are ready when it records.
     */
    @android.annotation.SuppressLint("NewApi") // SeekBarGpu.background is a plain thread, fine on every Android
    public static void show(ImageView into, String key, int w, int h, Supplier<View> make) {
        if (w <= 0 || h <= 0) return;
        String full = key + "_" + w + "x" + h + "_" + buildStamp(into.getContext());
        into.setTag(full);
        Bitmap hit = MEM.get(full);
        if (hit != null) {
            into.setImageBitmap(hit);
            return;
        }
        into.setImageDrawable(null);
        Context app = into.getContext().getApplicationContext();
        int gen = generation;
        java.lang.ref.WeakReference<ImageView> ref = new java.lang.ref.WeakReference<>(into);
        SeekBarGpu.background(() -> {
            if (gen != generation) return;
            Bitmap b = load(app, full);
            if (b == null) {
                waitForRest();
                if (gen != generation) return;
                b = render(make, w, h);
                if (b != null) save(app, full, b);
            }
            if (b == null) return;
            MEM.put(full, b);
            Bitmap done = b;
            MAIN.post(() -> {
                ImageView iv = ref.get();
                if (iv != null && full.equals(iv.getTag())) iv.setImageBitmap(done);
            });
        });
    }

    private static String stamp;
    private static volatile long quietAt;

    /**
     * The page holding the cards scrolls: new stills wait until it rests (drawing one uses the same
     * render thread as the screen, so it would cost the scroll frames).
     */
    public static void scrolling() {
        quietAt = android.os.SystemClock.uptimeMillis() + 250;
    }

    private static void waitForRest() {
        long until = android.os.SystemClock.uptimeMillis() + 2000;
        try {
            while (android.os.SystemClock.uptimeMillis() < Math.min(quietAt, until)) Thread.sleep(40);
        } catch (InterruptedException ignored) {
        }
    }

    /**
     * The drawing code's version: the last commit that changed the previews (a build that changed
     * nothing there keeps the stills, so a new test build opens without redrawing every card). A
     * build made from edited files has no such commit and draws its own.
     */
    private static String buildStamp(Context ctx) {
        if (stamp == null) {
            String art = ps.reso.instaeclipse.BuildConfig.ART_SHA;
            if (art.isEmpty() || art.contains("unknown") || art.contains("edited")) {
                long at = 0;
                try {
                    at = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).lastUpdateTime;
                } catch (Throwable ignored) {
                }
                art = ps.reso.instaeclipse.BuildConfig.STAMP + "." + Long.toString(at, 36);
            }
            stamp = "a" + art.replaceAll("[^A-Za-z0-9.]", "") + "-" + Build.VERSION.SDK_INT;
            String keep = stamp;
            File d = dir(ctx);
            File[] old = d.listFiles();
            if (old != null) for (File f : old) if (!f.getName().contains("_" + keep)) f.delete();
        }
        return stamp;
    }

    @Nullable
    private static Bitmap load(Context ctx, String key) {
        File f = new File(dir(ctx), key + ".webp");
        if (!f.isFile()) return null;
        try {
            return BitmapFactory.decodeFile(f.getPath());
        } catch (Throwable t) {
            return null;
        }
    }

    private static void save(Context ctx, String key, Bitmap b) {
        File f = new File(dir(ctx), key + ".webp");
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            Bitmap.CompressFormat fmt = Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSLESS : Bitmap.CompressFormat.PNG;
            b.compress(fmt, Build.VERSION.SDK_INT >= 30 ? 30 : 100, out);
        } catch (Throwable t) {
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(f)) tmp.delete();
    }

    /**
     * A preview whose picture isn't ready yet (its program still compiling in the background, its
     * file still loading): the still waits for it instead of keeping the stand-in look.
     */
    public interface Pending {
        boolean stillPending();
    }

    private static boolean pending(View v) {
        if (v instanceof Pending p && p.stillPending()) return true;
        if (v instanceof android.view.ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) if (pending(g.getChildAt(i))) return true;
        }
        return false;
    }

    /**
     * Records the preview on the main thread (it shares programs with the live cards), draws it here.
     * A preview still compiling is asked again every 100 ms, for up to 5 s.
     */
    @Nullable
    private static Bitmap render(Supplier<View> make, int w, int h) {
        if (Build.VERSION.SDK_INT < 29) return renderSoftware(make, w, h);
        RenderNode node = new RenderNode("ie-card-still");
        node.setPosition(0, 0, w, h);
        View[] hold = {null};
        for (int attempt = 0; attempt < 50; attempt++) {
            CountDownLatch recorded = new CountDownLatch(1);
            int[] state = {-1};                          // -1 failed, 0 not ready yet, 1 recorded
            MAIN.post(() -> {
                try {
                    if (hold[0] == null) {
                        hold[0] = make.get();
                        if (hold[0] == null) return;
                        layout(hold[0], w, h);
                    }
                    if (pending(hold[0])) {
                        state[0] = 0;
                        return;
                    }
                    RecordingCanvas c = node.beginRecording(w, h);
                    try {
                        hold[0].draw(c);
                    } finally {
                        node.endRecording();
                    }
                    state[0] = 1;
                } catch (Throwable ignored) {
                    // no still: the card stays empty until it is pressed or chosen
                } finally {
                    recorded.countDown();
                }
            });
            try {
                if (!recorded.await(3, TimeUnit.SECONDS) || state[0] < 0) return null;
                if (state[0] == 1) return draw29(node, w, h);
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return null;
            }
        }
        return null;
    }

    /** One off-screen renderer for the card size being drawn (every card of a grid has the same size); only the stills thread uses it. */
    private static HardwareRenderer renderer;
    private static ImageReader reader;
    private static int readerW, readerH;

    @RequiresApi(29)
    @Nullable
    private static Bitmap draw29(RenderNode node, int w, int h) {
        Image img = null;
        try {
            if (reader == null || readerW != w || readerH != h) {
                if (renderer != null) renderer.destroy();
                if (reader != null) reader.close();
                reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
                renderer = new HardwareRenderer();
                renderer.setSurface(reader.getSurface());
                renderer.setOpaque(false);
                readerW = w;
                readerH = h;
            }
            renderer.setContentRoot(node);
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
            for (int i = 0; i < 40 && img == null; i++) {
                img = reader.acquireLatestImage();
                if (img == null) Thread.sleep(10);
            }
            if (img == null) return null;
            HardwareBuffer hb = img.getHardwareBuffer();
            if (hb == null) return null;
            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB));
            hb.close();
            if (hw == null) return null;
            Bitmap out = hw.copy(Bitmap.Config.ARGB_8888, false);
            hw.recycle();
            return out;
        } catch (Throwable t) {
            // a broken renderer is made again for the next card
            if (renderer != null) renderer.destroy();
            if (reader != null) reader.close();
            renderer = null;
            reader = null;
            return null;
        } finally {
            if (img != null) img.close();
            if (renderer != null) renderer.setContentRoot(null);
            node.discardDisplayList();
        }
    }

    /** Android 9: no off-screen GPU renderer, and no shader designs either, so a plain canvas draws it. */
    @Nullable
    private static Bitmap renderSoftware(Supplier<View> make, int w, int h) {
        Bitmap[] out = {null};
        CountDownLatch done = new CountDownLatch(1);
        MAIN.post(() -> {
            try {
                View v = make.get();
                if (v == null) return;
                layout(v, w, h);
                Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                v.draw(new Canvas(b));
                out[0] = b;
            } catch (Throwable ignored) {
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return out[0];
    }

    private static void layout(View v, int w, int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
    }
}
