package ps.reso.instaeclipse.ui.wallpaper;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Display;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import java.io.File;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticShader;
import ps.reso.instaeclipse.ui.cosmetics.CosmeticStore;
import ps.reso.instaeclipse.ui.cosmetics.Cosmetics;
import ps.reso.instaeclipse.mods.extras.ChatBackdropHook;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Draws one chat wallpaper ({@link WallpaperSpec}) behind a chat or in a preview card: live shaders,
 * parallax scenes, images (blur, tilt, slow pan), GIFs, muted looping videos and the Characters
 * backdrop, with a dim / readability scrim on top. Animates only while shown, at 60 fps at most
 * (30 in previews), and holds one still frame in battery saver or with animations off.
 */
public final class WallpaperView extends FrameLayout implements ps.reso.instaeclipse.ui.seekbar.CardStills.Pending {
    private static final String TAG = "(InstaEclipse | Wallpaper) ";
    private static final float TWO_PI = (float) (Math.PI * 2);
    private static final int PREVIEW_MAX = 480;      // longest side of a preview decode

    private static final int M_NONE = 0, M_LIVE = 1, M_MOVING = 2, M_IMAGE = 3, M_GIF = 4, M_VIDEO = 5, M_CHAR = 6;

    private static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ie-wallpaper");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- state ----
    @NonNull private WallpaperSpec spec = new WallpaperSpec();
    private boolean preview;
    private boolean tiltOn = true;
    private boolean dark, darkExplicit;
    private boolean live = true;
    private boolean visibleAgg;
    private String loadedId;
    private int token;
    private int mode = M_NONE;
    private int idx;
    private File file;

    // stable content height: the keyboard shrinking the view does not move the picture
    private int stableW, stableH;

    // time
    private float tSec = 10f;
    private int fpsCap = 60;     // a downloaded live wallpaper's own frame rate
    private long lastFrameMs;

    // frame pacing
    private boolean frameQueued;
    private int vsyncs, vsyncEvery = 1;
    private final Choreographer.FrameCallback frameCb = this::onVsync;

    // power
    private PowerManager pm;
    private boolean powerSave;
    private long powerCheckedAt;

    // drawing
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint overlay = new Paint();
    private final Paint fill = new Paint(Paint.DITHER_FLAG);
    private final Matrix mtx = new Matrix();
    private final Matrix videoMtx = new Matrix();
    private final float[] crop = new float[3];   // scale, tx, ty
    private Canvas drawCanvas;
    private final Runnable drawUnder = () -> drawContent(drawCanvas);
    private final Runnable drawOver = () -> drawOverlay(drawCanvas);

    // live fallback gradient
    private final RadialGradient[] blobs = new RadialGradient[3];
    private int blobBase;
    private int blobsFor = Integer.MIN_VALUE; // never a real key: catalog programs use idx -1, so -1 is one (dark)
    private Object gpu;          // LiveGpu on API 33+

    // image / gif
    private Bitmap bitmap;
    private AnimatedImageDrawable gif;
    private boolean decoding;
    private int decodedW, decodedH;
    private float mediaLuma = -1f;

    // video
    private TextureView texture;
    private SurfaceTexture surfaceTex;
    private Surface surface;
    private MediaPlayer player;
    private boolean prepared;
    private int videoW, videoH;
    private boolean videoLumaDone;

    // character
    private ChatBackdropHook.Backdrop backdrop;

    // tilt
    private SensorManager sm;
    private Sensor sensor;
    private boolean sensorRot, registered, based;
    private float baseA, baseB, tiltX, tiltY, drawnX, drawnY;
    private final float[] rotM = new float[9], orient = new float[3];
    private final SensorEventListener sensorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) { onSensor(e); }

        @Override
        public void onAccuracyChanged(Sensor s, int a) {}
    };

    public WallpaperView(Context c) {
        super(c);
        setWillNotDraw(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setClickable(false);
        setFocusable(false);
        dark = isNight(c.getResources().getConfiguration());
    }

    // ---- public API ----

    /** Shows {@code s}. {@code preview}: a small card or the editor, so no sensors, 30 fps and small decodes. */
    public void setSpec(WallpaperSpec s, boolean preview) {
        WallpaperSpec n = s == null ? new WallpaperSpec() : s.copy();
        boolean isImage = n.kind == WallpaperSpec.LIBRARY || n.kind == WallpaperSpec.OWN || n.kind == WallpaperSpec.CATALOG;
        String id = n.kind + "\n" + n.key + "\n" + (isImage ? n.blur : 0) + "\n" + preview;
        if (n.kind == WallpaperSpec.CATALOG) {
            // a download or update of the item swaps the stand-in or the old file for the new one
            ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog.Item have = null;
            try { have = ps.reso.instaeclipse.ui.cosmetics.CosmeticStore.installed(getContext(), n.key); } catch (Throwable ignored) {}
            id += "\n" + (have == null ? "" : have.version());
        }
        spec = n;
        this.preview = preview;
        if (!id.equals(loadedId)) {
            loadedId = id;
            teardown();
            setup();
        } else {
            applyCheap();
        }
        updateRunning();
        invalidate();
    }

    /** The global tilt switch. */
    public void setTiltEnabled(boolean on) {
        if (tiltOn == on) return;
        tiltOn = on;
        updateRunning();
        invalidate();
    }

    /** Overrides the dark / light choice taken from the configuration. */
    public void setDarkMode(boolean d) {
        darkExplicit = true;
        if (dark == d) return;
        dark = d;
        blobsFor = Integer.MIN_VALUE;
        invalidate();
    }

    /** Estimated brightness 0..1 of what is shown, after the dim and scrim. */
    public float effectiveLuma() {
        if (mode == M_NONE) return contentLuma();
        overlayAlpha();
        return lastEffLuma;
    }

    /** Lets a grid stop cards scrolled out of sight. */
    public void setLive(boolean on) {
        if (live == on) return;
        live = on;
        updateRunning();
        invalidate();
    }

    /**
     * A grid card's still picture: one frame of the wallpaper, drawn off screen once and kept as a
     * bitmap (see CardStills). Nothing ticks, no sensors, no player.
     */
    public void stillPicture() {
        live = false;
        if (backdrop != null) backdrop.stillFrame();
        updateRunning();
    }

    /** Whether the kind of wallpaper {@code s} is can be shown as a still picture in a grid card. */
    public static boolean stillable(WallpaperSpec s) {
        return s.kind == WallpaperSpec.LIVE || s.kind == WallpaperSpec.MOVING
                || s.kind == WallpaperSpec.CHARACTER && characterStyle(s.key) > 0
                && characterStyle(s.key) != ps.reso.instaeclipse.ui.seekbar.CustomCharacter.STYLE;   // your picture changes: drawn live
    }

    @Override
    public boolean stillPending() {
        // The live program is still compiling: the still waits instead of keeping the blob stand-in.
        return mode == M_LIVE && Build.VERSION.SDK_INT >= 33 && gpu instanceof LiveGpu g && g.program == null && !g.failed;
    }

    /** Frees the picture, player, sensors and children. The view shows nothing until the next setSpec. */
    public void release() {
        teardown();
        unregisterSensor();
        cancelFrame();
        spec = new WallpaperSpec();
        loadedId = null;
        invalidate();
    }

    // ---- setup / teardown ----

    private void setup() {
        mode = M_NONE;
        idx = 0;
        file = null;
        mediaLuma = -1f;
        fpsCap = 60;
        try {
            switch (spec.kind) {
                case WallpaperSpec.LIVE: {
                    int i = WallShaders.indexOf(spec.key);
                    if (i < 0 && WallShaders.count() > 0) i = 0;
                    if (i < 0) break;
                    idx = i;
                    mode = M_LIVE;
                    blobsFor = Integer.MIN_VALUE;
                    if (Build.VERSION.SDK_INT >= 33) gpu = LiveGpu.builtin(this, i);
                    break;
                }
                case WallpaperSpec.CATALOG:
                    setupCatalog();
                    break;
                case WallpaperSpec.MOVING: {
                    int i = MovingScenes.indexOf(spec.key);
                    idx = Math.max(0, i);
                    mode = M_MOVING;
                    break;
                }
                case WallpaperSpec.LIBRARY:
                case WallpaperSpec.OWN: {
                    File f = spec.kind == WallpaperSpec.LIBRARY
                            ? WallpaperStore.libraryFile(getContext(), spec.key)
                            : WallpaperStore.ownFile(getContext(), spec.key);
                    if (f == null || !f.isFile()) {
                        ModuleLog.line(TAG + "missing file for " + spec.kind + "/" + spec.key);
                        break;
                    }
                    file = f;
                    int type = WallpaperStore.ownType(f.getName());
                    if (type == WallpaperStore.TYPE_VIDEO) {
                        mode = M_VIDEO;
                        setupVideo();
                    } else {
                        mode = type == WallpaperStore.TYPE_GIF ? M_GIF : M_IMAGE;
                        maybeDecode();
                    }
                    break;
                }
                case WallpaperSpec.CHARACTER: {
                    mode = M_CHAR;
                    backdrop = new ChatBackdropHook.Backdrop(getContext());
                    addView(backdrop, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                    backdrop.setStill(spec.motion == WallpaperSpec.CHAR_STILL);
                    backdrop.restyle(characterStyle(spec.key));
                    break;
                }
                default:
                    break;
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "setup failed: " + t);
            mode = M_NONE;
        }
        applyBlurEffect();
    }

    /**
     * A downloaded cosmetic: a live program, a video or a picture from {@link CosmeticStore}. Until
     * it is there (or when it is broken) the built-in live wallpaper shows; the choice is kept.
     */
    private void setupCatalog() {
        Context ctx = getContext();
        CosmeticCatalog.Item it = CosmeticStore.installed(ctx, spec.key);
        File main = it == null ? null : CosmeticStore.file(ctx, it, "main");
        if (it == null || main == null || !it.isWallpaper()) {
            if (it == null) ModuleLog.line(TAG + "cosmetic " + spec.key + " not downloaded yet, showing the built-in one");
            mode = M_LIVE;
            idx = 0;
            blobsFor = Integer.MIN_VALUE;
            if (Build.VERSION.SDK_INT >= 33) gpu = LiveGpu.builtin(this, 0);
            return;
        }
        if (CosmeticCatalog.WALL_LIVE.equals(it.kind)) {
            if (Build.VERSION.SDK_INT >= 33) {
                mode = M_LIVE;
                idx = -1;
                blobsFor = Integer.MIN_VALUE;
                fpsCap = it.fps();
                gpu = LiveGpu.request(this, "c:" + it.main().sha256, () -> Cosmetics.program(ctx, it, "main", it.kind));
                return;
            }
            // Android 12 and older can't run it: its preview as a still picture.
            main = CosmeticStore.file(ctx, it, "preview");
            if (main == null) return;
            file = main;
            mode = M_IMAGE;
            maybeDecode();
            return;
        }
        file = main;
        if (CosmeticCatalog.WALL_MOVING.equals(it.kind)) {
            mode = M_VIDEO;
            setupVideo();
        } else {
            mode = M_IMAGE;
            maybeDecode();
        }
    }

    /** Options that need no reload: focus, zoom, dim, scrim, motion. */
    private void applyCheap() {
        if (mode == M_VIDEO) applyVideoTransform();
        if (mode == M_CHAR && backdrop != null) {
            backdrop.setStill(spec.motion == WallpaperSpec.CHAR_STILL);
            backdrop.restyle(characterStyle(spec.key));
            charTilt();
        }
    }

    /** A character scene with Tilt moves as one layer, a little over-sized so no edge shows. */
    private void charTilt() {
        if (backdrop == null) return;
        boolean on = mode == M_CHAR && usesTilt();
        float s = on ? 1.06f : 1f;
        if (backdrop.getScaleX() != s) {
            backdrop.setScaleX(s);
            backdrop.setScaleY(s);
        }
        backdrop.setTranslationX(on ? -tiltX * getWidth() * 0.03f : 0f);
        backdrop.setTranslationY(on ? -tiltY * getHeight() * 0.02f : 0f);
    }

    private void teardown() {
        token++;
        decoding = false;
        bitmap = null;
        decodedW = decodedH = 0;
        if (gif != null) {
            try {
                gif.stop();
            } catch (Throwable ignored) {
            }
            gif.setCallback(null);
            gif = null;
        }
        releasePlayer();
        texture = null;
        surfaceTex = null;
        backdrop = null;
        videoLumaDone = false;
        videoW = videoH = 0;
        if (getChildCount() > 0) removeAllViews();
        gpu = null;
        mode = M_NONE;
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                setRenderEffect(null);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * The design a Character scene wallpaper draws: its own number, else the living chat
     * background's design (the synced character, or the chat place's own). 0 = no character is on.
     */
    public static int characterStyle(String key) {
        try {
            int k = Integer.parseInt(key == null ? "" : key.trim());
            if (k > 0 && !ps.reso.instaeclipse.ui.seekbar.SeekBarArt.gone(k)) return k;
        } catch (NumberFormatException ignored) {
        }
        return Math.max(0, FeatureFlags.seekBarDesign(FeatureFlags.seekBarChat));
    }

    /** The send wave of a Character scene. */
    public void pulse() {
        if (mode == M_CHAR && backdrop != null) backdrop.pulse();
    }

    /** GIFs and videos blur on the GPU (Android 12+); still images are blurred once when decoded. */
    private void applyBlurEffect() {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            float r = spec.blur > 0 && (mode == M_GIF || mode == M_VIDEO) ? blurRadiusPx() : 0f;
            setRenderEffect(r >= 1f ? RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) : null);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "blur effect: " + t);
        }
    }

    /** Blur radius in view pixels; a preview card keeps the full-screen look at its own scale. */
    private float blurRadiusPx() {
        float dpx = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        float k = getWidth() > 0 && screenW > 0 ? Math.min(1f, getWidth() / (float) screenW) : 1f;
        return spec.blur / 100f * 40f * dpx * k;
    }

    // ---- lifecycle ----

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateRunning();
    }

    @Override
    protected void onDetachedFromWindow() {
        unregisterSensor();
        cancelFrame();
        releasePlayer();
        if (gif != null) {
            try {
                gif.stop();
            } catch (Throwable ignored) {
            }
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        visibleAgg = isVisible;
        lastFrameMs = 0;
        updateRunning();
        if (isVisible) invalidate();
    }

    @Override
    protected void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (!darkExplicit) {
            boolean d = isNight(c);
            if (d != dark) {
                dark = d;
                blobsFor = Integer.MIN_VALUE;
                invalidate();
            }
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w != stableW) {
            stableW = w;
            stableH = h;
        } else {
            stableH = Math.max(stableH, h);
        }
        if (mode == M_IMAGE || mode == M_GIF) maybeDecode();
        if (mode == M_VIDEO) applyVideoTransform();
        if (mode == M_GIF || mode == M_VIDEO) applyBlurEffect();
        updateRunning();
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return who == gif || super.verifyDrawable(who);
    }

    private static boolean isNight(Configuration c) {
        return (c.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    // ---- running state ----

    private boolean shown() {
        return visibleAgg && isAttachedToWindow() && getWidth() > 0 && getHeight() > 0;
    }

    private boolean motionAllowed() {
        if (!live || !ValueAnimator.areAnimatorsEnabled()) return false;
        long now = SystemClock.uptimeMillis();
        if (now - powerCheckedAt > 2000 || powerCheckedAt == 0) {
            powerCheckedAt = now;
            try {
                if (pm == null) pm = (PowerManager) getContext().getApplicationContext().getSystemService(Context.POWER_SERVICE);
                powerSave = pm != null && pm.isPowerSaveMode();
            } catch (Throwable t) {
                powerSave = false;
            }
        }
        return !powerSave;
    }

    private boolean running() {
        return shown() && motionAllowed();
    }

    private boolean continuous() {
        switch (mode) {
            case M_LIVE:
            case M_MOVING:
                return true;
            case M_IMAGE:
            case M_GIF:
                return spec.motion == WallpaperSpec.MOTION_PAN;
            default:
                return false;
        }
    }

    private boolean usesTilt() {
        if (preview || !tiltOn) return false;
        switch (mode) {
            case M_LIVE:
            case M_MOVING:
                return true;
            case M_IMAGE:
            case M_GIF:
                return spec.motion == WallpaperSpec.MOTION_TILT;
            case M_CHAR:
                return spec.motion == WallpaperSpec.CHAR_TILT;
            default:
                return false;
        }
    }

    private void updateRunning() {
        boolean run = running();
        if (run && usesTilt()) registerSensor();
        else unregisterSensor();
        if (gif != null) {
            try {
                if (run) {
                    if (!gif.isRunning()) gif.start();
                } else if (gif.isRunning()) {
                    gif.stop();
                }
            } catch (Throwable ignored) {
            }
        }
        if (mode == M_VIDEO) {
            if (shown()) {
                ensurePlayer();
                if (player != null && prepared) {
                    try {
                        if (run && !player.isPlaying()) player.start();
                        else if (!run && player.isPlaying()) player.pause();
                    } catch (Throwable t) {
                        ModuleLog.error(TAG + "video play/pause: " + t);
                    }
                }
            } else {
                releasePlayer();
            }
        }
        if (!run) {
            lastFrameMs = 0;
            cancelFrame();
        } else if (continuous()) {
            scheduleFrame();
        }
    }

    // ---- frame pacing: 60 fps at most (30 in previews), also on 90/120 Hz screens ----

    private void scheduleFrame() {
        if (frameQueued) return;
        frameQueued = true;
        Display d = getDisplay();
        float hz = d != null ? d.getRefreshRate() : 60f;
        float target = Math.min(preview ? 30f : 60f, fpsCap);
        vsyncEvery = Math.max(1, (int) (hz / target + 0.25f));
        Choreographer.getInstance().postFrameCallback(frameCb);
    }

    private void cancelFrame() {
        if (!frameQueued) return;
        frameQueued = false;
        vsyncs = 0;
        Choreographer.getInstance().removeFrameCallback(frameCb);
    }

    private void onVsync(long frameNanos) {
        frameQueued = false;
        if (!shown()) return;
        if (++vsyncs >= vsyncEvery) {
            vsyncs = 0;
            invalidate();
        } else {
            frameQueued = true;
            Choreographer.getInstance().postFrameCallback(frameCb);
        }
    }

    // ---- drawing ----

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (mode == M_NONE || w <= 0 || h <= 0) {
            super.dispatchDraw(canvas);
            return;
        }
        boolean run = running();
        boolean cont = run && continuous();
        if (cont) {
            long now = SystemClock.uptimeMillis();
            if (lastFrameMs != 0) tSec += Math.min(100, now - lastFrameMs) / 1000f;
            lastFrameMs = now;
        }
        drawCanvas = canvas;
        try {
            IgColorRemapEngine.withBypass(drawUnder);
            super.dispatchDraw(canvas);
            IgColorRemapEngine.withBypass(drawOver);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "draw failed, mode " + mode + ": " + t);
            mode = M_NONE;
            loadedId = null;
        } finally {
            drawCanvas = null;
        }
        if (cont) scheduleFrame();
    }

    private void drawContent(Canvas c) {
        int w = getWidth();
        int h = Math.max(getHeight(), stableW == w ? stableH : 0);
        float tx = usesTilt() ? tiltX : 0f, ty = usesTilt() ? tiltY : 0f;
        drawnX = tx;
        drawnY = ty;
        int save = c.save();
        c.clipRect(0, 0, w, getHeight());
        switch (mode) {
            case M_LIVE:
                if (Build.VERSION.SDK_INT < 33 || gpu == null || !LiveGpu.draw(gpu, c, w, h, tSec, tx, ty, dark)) {
                    drawBlobs(c, w, h);
                }
                break;
            case M_MOVING:
                MovingScenes.draw(c, idx, w, h, tx, ty, tSec, dark);
                break;
            case M_IMAGE:
                if (bitmap != null) {
                    imageMatrix(bitmap.getWidth(), bitmap.getHeight(), w, h, tx, ty);
                    c.drawBitmap(bitmap, mtx, bmpPaint);
                }
                break;
            case M_GIF:
                if (gif != null) {
                    imageMatrix(gif.getIntrinsicWidth(), gif.getIntrinsicHeight(), w, h, tx, ty);
                    c.concat(mtx);
                    gif.draw(c);
                }
                break;
            default:
                break;
        }
        c.restoreToCount(save);
    }

    private float lastEffLuma;

    /** Alpha of the dim / scrim layer; also leaves the resulting brightness in {@link #lastEffLuma}. */
    private float overlayAlpha() {
        float l = contentLuma();
        float a = spec.dim / 100f;
        if (dark) {
            if (spec.scrim && l * (1f - a) > 0.30f) a = Math.max(a, 1f - 0.30f / l);
            a = Math.min(a, 0.85f);
            lastEffLuma = l * (1f - a);
        } else {
            if (spec.scrim && l + (1f - l) * a < 0.72f && l < 0.999f) a = Math.max(a, (0.72f - l) / (1f - l));
            a = Math.min(a, 0.85f);
            lastEffLuma = l + (1f - l) * a;
        }
        return a;
    }

    private float contentLuma() {
        switch (mode) {
            case M_LIVE: return WallShaders.luma(idx, dark);
            case M_MOVING: return MovingScenes.luma(idx, dark);
            case M_IMAGE:
            case M_GIF:
            case M_VIDEO: return mediaLuma >= 0f ? mediaLuma : 0.5f;
            case M_CHAR: return dark ? 0.12f : 0.9f;
            default: return dark ? 0.05f : 0.97f;
        }
    }

    private void drawOverlay(Canvas c) {
        float a = overlayAlpha();
        if (a <= 0.004f) return;
        overlay.setColor(dark ? Color.argb((int) (a * 255), 0, 0, 0) : Color.argb((int) (a * 255), 255, 255, 255));
        c.drawRect(0, 0, getWidth(), getHeight(), overlay);
    }

    /**
     * Centre-crop to fill, zoom about the focus, then the motion: tilt shifts a 6% over-scaled picture,
     * pan is a slow Ken Burns loop (about 40 s). Leaves scale / offsets in {@link #crop}.
     */
    private void cropFor(int bw, int bh, int w, int h, float extra, float ax, float ay) {
        float s = Math.max(w / (float) bw, h / (float) bh) * Math.max(1f, spec.zoom) * extra;
        float cw = bw * s, ch = bh * s;
        float x = w / 2f - spec.focusX * cw + ax * (cw - w) / 2f;
        float y = h / 2f - spec.focusY * ch + ay * (ch - h) / 2f;
        crop[0] = s;
        crop[1] = Math.max(w - cw, Math.min(0f, x));
        crop[2] = Math.max(h - ch, Math.min(0f, y));
    }

    private void imageMatrix(int bw, int bh, int w, int h, float tx, float ty) {
        if (bw <= 0 || bh <= 0) {
            mtx.reset();
            return;
        }
        float extra = 1f, ax = 0f, ay = 0f;
        if (spec.motion == WallpaperSpec.MOTION_TILT) {
            extra = 1.06f;
            ax = -tx * 0.9f;
            ay = -ty * 0.9f;
        } else if (spec.motion == WallpaperSpec.MOTION_PAN) {
            float ph = tSec * TWO_PI / 40f;
            extra = 1.09f + 0.05f * (float) Math.sin(ph);
            ax = 0.7f * (float) Math.sin(ph + 1.1f);
            ay = 0.5f * (float) Math.cos(ph * 2f + 0.3f);
        }
        cropFor(bw, bh, w, h, extra, ax, ay);
        mtx.setScale(crop[0], crop[0]);
        mtx.postTranslate(crop[1], crop[2]);
    }

    private static final float R0 = 1000f;

    /** Below Android 13 (or while the shader compiles): soft drifting colour blobs from the shader's palette. */
    private void drawBlobs(Canvas c, int w, int h) {
        int key = idx * 2 + (dark ? 1 : 0);
        if (blobsFor != key) {
            blobsFor = key;
            int[] p;
            try {
                p = WallShaders.palette(idx, dark);
            } catch (Throwable t) {
                p = null;
            }
            if (p == null || p.length < 3) p = dark ? new int[]{0xFF1B2140, 0xFF3A2357, 0xFF12404A} : new int[]{0xFFDCE6FA, 0xFFF0DDF5, 0xFFD8F2EC};
            blobBase = mix(p[0], dark ? Color.BLACK : Color.WHITE, 0.35f);
            for (int i = 0; i < 3; i++) {
                int col = p[(i + 1) % 3];
                blobs[i] = new RadialGradient(0, 0, R0, new int[]{withAlpha(col, 0xE0), withAlpha(col, 0x60), withAlpha(col, 0)},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            }
        }
        fill.setShader(null);
        fill.setColor(blobBase);
        c.drawRect(0, 0, w, h, fill);
        float r = Math.max(w, h) * 0.7f;
        for (int i = 0; i < 3; i++) {
            float x = w * (0.5f + 0.42f * (float) Math.sin(tSec * (0.11f + 0.04f * i) + i * 2.1f)) - tiltX * w * 0.03f;
            float y = h * (0.5f + 0.42f * (float) Math.cos(tSec * (0.09f + 0.03f * i) + i * 1.3f)) - tiltY * h * 0.02f;
            mtx.setScale(r / R0, r / R0);
            mtx.postTranslate(x, y);
            blobs[i].setLocalMatrix(mtx);
            fill.setShader(blobs[i]);
            c.drawRect(0, 0, w, h, fill);
        }
        fill.setShader(null);
    }

    // ---- images / GIFs ----

    private void maybeDecode() {
        if (file == null || decoding) return;
        int w = getWidth(), h = Math.max(getHeight(), stableH);
        if (w <= 0 || h <= 0) return;
        int tw = w, th = h;
        if (preview) {
            float k = Math.min(1f, PREVIEW_MAX / (float) Math.max(w, h));
            tw = Math.max(1, (int) (w * k));
            th = Math.max(1, (int) (h * k));
        }
        boolean have = mode == M_IMAGE ? bitmap != null : gif != null;
        if (have && tw <= decodedW * 1.3f && th <= decodedH * 1.3f) return;
        decoding = true;
        final int my = token, fw = tw, fh = th;
        final File f = file;
        final boolean asGif = mode == M_GIF;
        final float blurView = mode == M_IMAGE ? blurRadiusPx() * (tw / (float) w) : 0f;
        BG.execute(() -> {
            if (asGif) decodeGif(f, fw, fh, my);
            else decodeImage(f, fw, fh, blurView, my);
        });
    }

    private static int sampleFor(int iw, int ih, int tw, int th) {
        int s = 1;
        while (iw / (s * 2) >= tw && ih / (s * 2) >= th) s *= 2;
        return s;
    }

    /** Background thread. */
    private void decodeImage(File f, int tw, int th, float blurPx, int my) {
        Bitmap out = null;
        float luma = 0.5f;
        try {
            Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (dec, info, src) -> {
                dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                dec.setTargetSampleSize(sampleFor(info.getSize().getWidth(), info.getSize().getHeight(), tw, th));
            });
            // Down to just covering the target.
            float cover = Math.max(tw / (float) b.getWidth(), th / (float) b.getHeight());
            if (cover < 0.75f) {
                Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * cover)), Math.max(1, Math.round(b.getHeight() * cover)), true);
                if (s != b) b.recycle();
                b = s;
                cover = Math.max(tw / (float) b.getWidth(), th / (float) b.getHeight());
            }
            if (blurPx >= 1f) {
                float r = blurPx / Math.max(0.01f, cover);        // in bitmap pixels
                float k = Math.min(1f, 10f / r);                  // blur small, bilinear scaling smooths the rest
                if (k < 1f) {
                    Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
                    if (s != b) b.recycle();
                    b = s;
                }
                if (!b.isMutable() || b.getConfig() != Bitmap.Config.ARGB_8888) {
                    Bitmap m = b.copy(Bitmap.Config.ARGB_8888, true);
                    b.recycle();
                    b = m;
                }
                boxBlur(b, Math.max(1, Math.round(r * k / 2f)));
            }
            b.prepareToDraw();
            luma = averageLuma(b);
            out = b;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "image decode failed: " + t);
        }
        final Bitmap res = out;
        final float l = luma;
        MAIN.post(() -> {
            if (my != token) return;
            decoding = false;
            if (res == null) return;
            bitmap = res;
            decodedW = tw;
            decodedH = th;
            mediaLuma = l;
            updateRunning();
            invalidate();
        });
    }

    /** Background thread. */
    private void decodeGif(File f, int tw, int th, int my) {
        Drawable d = null;
        float luma = 0.5f;
        try {
            d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(f), (dec, info, src) -> {
                dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);   // a still GIF is a plain bitmap: hardware ones crash a software capture
                dec.setTargetSampleSize(sampleFor(info.getSize().getWidth(), info.getSize().getHeight(), tw, th));
            });
            int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
            d.setBounds(0, 0, iw, ih);
            Bitmap small = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(small);
            cv.scale(16f / iw, 16f / ih);
            try {
                d.draw(cv);
                luma = averageLuma(small);
            } catch (Throwable ignored) {
            }
            small.recycle();
        } catch (Throwable t) {
            ModuleLog.error(TAG + "gif decode failed: " + t);
        }
        final Drawable res = d;
        final float l = luma;
        MAIN.post(() -> {
            if (my != token) return;
            decoding = false;
            if (res == null) return;
            mediaLuma = l;
            decodedW = tw;
            decodedH = th;
            if (res instanceof AnimatedImageDrawable) {
                if (gif != null) {
                    gif.stop();
                    gif.setCallback(null);
                }
                gif = (AnimatedImageDrawable) res;
                gif.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                gif.setCallback(this);
            } else if (res instanceof BitmapDrawable) {
                // A single-frame "GIF": treat it as a still image.
                bitmap = ((BitmapDrawable) res).getBitmap();
                mode = M_IMAGE;
                applyBlurEffect();
            }
            updateRunning();
            invalidate();
        });
    }

    private static float averageLuma(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 16, 16, true);
        int[] px = new int[256];
        s.getPixels(px, 0, 16, 0, 0, 16, 16);
        if (s != b) s.recycle();
        float sum = 0f, wsum = 0f;
        for (int c : px) {
            float a = Color.alpha(c) / 255f;
            sum += a * (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f;
            wsum += a;
        }
        return wsum > 0f ? sum / wsum : 0.5f;
    }

    /** Three box passes (close to a Gaussian) in place, edges clamped. */
    private static void boxBlur(Bitmap b, int r) {
        int w = b.getWidth(), h = b.getHeight();
        int[] a = new int[w * h], t = new int[w * h];
        b.getPixels(a, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 3; pass++) {
            boxLine(a, t, w, h, r, true);
            boxLine(t, a, w, h, r, false);
        }
        b.setPixels(a, 0, w, 0, 0, w, h);
    }

    private static void boxLine(int[] in, int[] out, int w, int h, int r, boolean horiz) {
        int lines = horiz ? h : w, len = horiz ? w : h;
        int step = horiz ? 1 : w;
        float div = 2 * r + 1;
        for (int l = 0; l < lines; l++) {
            int start = horiz ? l * w : l;
            int sa = 0, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int c = in[start + Math.max(0, Math.min(len - 1, i)) * step];
                sa += c >>> 24; sr += (c >> 16) & 0xFF; sg += (c >> 8) & 0xFF; sb += c & 0xFF;
            }
            for (int i = 0; i < len; i++) {
                out[start + i * step] = ((int) (sa / div) << 24) | ((int) (sr / div) << 16) | ((int) (sg / div) << 8) | (int) (sb / div);
                int cOut = in[start + Math.max(0, i - r) * step];
                int cIn = in[start + Math.min(len - 1, i + r + 1) * step];
                sa += (cIn >>> 24) - (cOut >>> 24);
                sr += ((cIn >> 16) & 0xFF) - ((cOut >> 16) & 0xFF);
                sg += ((cIn >> 8) & 0xFF) - ((cOut >> 8) & 0xFF);
                sb += (cIn & 0xFF) - (cOut & 0xFF);
            }
        }
    }

    // ---- video ----

    private void setupVideo() {
        texture = new TextureView(getContext());
        texture.setOpaque(false);
        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int w, int h) {
                surfaceTex = st;
                updateRunning();
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int w, int h) {
                applyVideoTransform();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                releasePlayer();
                surfaceTex = null;
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {
                if (videoLumaDone || texture == null) return;
                videoLumaDone = true;
                try {
                    Bitmap b = texture.getBitmap(16, 16);
                    if (b != null) {
                        mediaLuma = averageLuma(b);
                        b.recycle();
                        invalidate();
                    }
                } catch (Throwable ignored) {
                }
            }
        });
        addView(texture, 0, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void ensurePlayer() {
        if (player != null || surfaceTex == null || file == null || mode != M_VIDEO) return;
        final int my = token;
        try {
            MediaPlayer mp = new MediaPlayer();
            player = mp;
            surface = new Surface(surfaceTex);
            mp.setSurface(surface);
            mp.setDataSource(file.getAbsolutePath());
            mp.setLooping(true);
            mp.setVolume(0f, 0f);
            mp.setOnVideoSizeChangedListener((p, vw, vh) -> {
                if (p != player) return;
                videoW = vw;
                videoH = vh;
                applyVideoTransform();
            });
            mp.setOnPreparedListener(p -> {
                if (p != player || my != token) return;
                prepared = true;
                videoW = p.getVideoWidth();
                videoH = p.getVideoHeight();
                applyVideoTransform();
                try {
                    p.setVolume(0f, 0f);
                    if (running()) p.start();
                    else p.seekTo(0);              // battery saver: just the first frame
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "video start: " + t);
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                ModuleLog.error(TAG + "video error " + what + "/" + extra);
                if (p == player) releasePlayer();
                return true;
            });
            mp.prepareAsync();
        } catch (Throwable t) {
            ModuleLog.error(TAG + "video open failed: " + t);
            releasePlayer();
        }
    }

    private void releasePlayer() {
        MediaPlayer p = player;
        player = null;
        prepared = false;
        if (p != null) {
            try {
                p.setOnPreparedListener(null);
                p.setOnErrorListener(null);
                p.setOnVideoSizeChangedListener(null);
                p.release();
            } catch (Throwable ignored) {
            }
        }
        if (surface != null) {
            try {
                surface.release();
            } catch (Throwable ignored) {
            }
            surface = null;
        }
    }

    /** TextureView stretches the video to the view; undo that and crop like an image. */
    private void applyVideoTransform() {
        if (texture == null || videoW <= 0 || videoH <= 0) return;
        int w = texture.getWidth(), h = texture.getHeight();
        if (w <= 0 || h <= 0) return;
        cropFor(videoW, videoH, w, h, 1f, 0f, 0f);
        float cw = videoW * crop[0], ch = videoH * crop[0];
        videoMtx.setScale(cw / w, ch / h);
        videoMtx.postTranslate(crop[1], crop[2]);
        texture.setTransform(videoMtx);
        texture.invalidate();
    }

    // ---- tilt ----

    private void registerSensor() {
        if (registered) return;
        try {
            if (sm == null) {
                sm = (SensorManager) getContext().getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
                if (sm == null) return;
                sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
                sensorRot = sensor != null;
                if (sensor == null) sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY);
                if (sensor == null) sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            }
            if (sensor == null) return;
            based = false;
            registered = sm.registerListener(sensorListener, sensor, SensorManager.SENSOR_DELAY_GAME);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "sensor register failed: " + t);
        }
    }

    private void unregisterSensor() {
        if (!registered) return;
        registered = false;
        try {
            sm.unregisterListener(sensorListener);
        } catch (Throwable ignored) {
        }
    }

    private void onSensor(SensorEvent e) {
        float a, b;
        if (sensorRot) {
            SensorManager.getRotationMatrixFromVector(rotM, e.values);
            SensorManager.getOrientation(rotM, orient);
            a = orient[2];     // roll
            b = orient[1];     // pitch
        } else {
            float x = e.values[0], y = e.values[1], z = e.values[2];
            a = (float) -Math.atan2(x, z);
            b = (float) Math.atan2(y, z);
        }
        if (!based) {
            based = true;
            baseA = a;
            baseB = b;
        }
        float da = wrap(a - baseA), db = wrap(b - baseB);
        baseA = wrap(baseA + da * 0.002f);     // the neutral pose follows a long hold very slowly
        baseB = wrap(baseB + db * 0.002f);
        float rx = clamp1(da / 0.35f), ry = clamp1(db / 0.35f);
        float k = sensorRot ? 0.12f : 0.06f;
        tiltX += (rx - tiltX) * k;
        tiltY += (ry - tiltY) * k;
        if (mode == M_CHAR) charTilt();
        if (!continuous() && (Math.abs(tiltX - drawnX) + Math.abs(tiltY - drawnY) > 0.004f) && shown()) scheduleFrame();
    }

    private static float wrap(float v) {
        while (v > Math.PI) v -= TWO_PI;
        while (v < -Math.PI) v += TWO_PI;
        return v;
    }

    private static float clamp1(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }

    private static int withAlpha(int c, int a) {
        return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    // ---- live shaders, Android 13+ ----

    @RequiresApi(33)
    private static final class LiveGpu {
        // Compiled programs by key, so a card or chat that comes back draws at once.
        private static final ConcurrentHashMap<String, CosmeticShader.Program> CACHE = new ConcurrentHashMap<>();

        final String key;
        volatile CosmeticShader.Program program;
        volatile boolean failed;
        final Paint paint = new Paint();
        RenderNode node;

        private LiveGpu(String key) { this.key = key; }

        /** A built-in program ({@link WallShaders}, same uniforms as the catalog ones). */
        static Object builtin(WallpaperView v, int i) {
            String src = WallShaders.source(i);
            return request(v, "b:" + WallShaders.KEYS[i], () -> CosmeticShader.compile(
                    "b:" + WallShaders.KEYS[i] + ":" + src.hashCode(), src, CosmeticCatalog.WALL_LIVE, java.util.Collections.emptyMap()));
        }

        /** Compiles off the main thread (once per key); the view draws the blob fallback meanwhile. */
        static Object request(WallpaperView v, String key, java.util.concurrent.Callable<CosmeticShader.Program> make) {
            LiveGpu g = new LiveGpu(key);
            CosmeticShader.Program c = CACHE.get(key);
            if (c != null) {
                g.program = c;
                return g;
            }
            final int my = v.token;
            BG.execute(() -> {
                CosmeticShader.Program made = CACHE.get(key);
                if (made == null) {
                    try {
                        made = make.call();
                    } catch (Throwable t) {
                        ModuleLog.error(TAG + "shader " + key + " failed: " + t);
                    }
                    if (made == null || made.shader == null) {
                        g.failed = true;                 // the blob stand-in stays; a still doesn't wait for it
                        return;
                    }
                    CACHE.put(key, made);
                }
                final CosmeticShader.Program done = made;
                MAIN.post(() -> {
                    if (v.token != my || v.gpu != g) return;
                    g.program = done;
                    v.invalidate();
                });
            });
            return g;
        }

        static boolean draw(Object o, Canvas c, int w, int h, float t, float tx, float ty, boolean dark) {
            LiveGpu g = (LiveGpu) o;
            CosmeticShader.Program cs = g.program;
            if (cs == null || !(cs.shader instanceof RuntimeShader s)) return false;
            boolean hw = c.isHardwareAccelerated();
            // Half resolution in a layer, scaled up: a quarter of the shader work, still smooth.
            int rw = hw ? Math.max(1, (w + 1) / 2) : w, rh = hw ? Math.max(1, (h + 1) / 2) : h;
            CosmeticShader.bind(cs, rw, rh, t, dark, Cosmetics.accent(), 0f, 0f, 1f);
            g.paint.setShader(s);
            int save = c.save();
            if (tx != 0f || ty != 0f) {
                // Tilt moves the whole layer a few %, a little over-sized so no edge shows.
                c.translate(-tx * w * 0.03f, -ty * h * 0.02f);
                c.scale(1.06f, 1.06f, w / 2f, h / 2f);
            }
            if (!hw) {
                c.drawRect(0, 0, w, h, g.paint);
                c.restoreToCount(save);
                return true;
            }
            if (g.node == null) {
                g.node = new RenderNode("ie-wallpaper");
                g.node.setUseCompositingLayer(true, null);
            }
            RenderNode n = g.node;
            if (n.getWidth() != rw || n.getHeight() != rh) n.setPosition(0, 0, rw, rh);
            RecordingCanvas rc = n.beginRecording(rw, rh);
            try {
                rc.drawRect(0, 0, rw, rh, g.paint);
            } finally {
                n.endRecording();
            }
            c.scale(w / (float) rw, h / (float) rh);
            c.drawRenderNode(n);
            c.restoreToCount(save);
            return true;
        }
    }
}
