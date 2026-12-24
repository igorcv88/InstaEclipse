package ps.reso.instaeclipse.mods.extras;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.ui.seekbar.StoryBarArt;
import ps.reso.instaeclipse.ui.wallpaper.ChatWallpapers;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperSpec;
import ps.reso.instaeclipse.ui.wallpaper.WallpaperView;
import ps.reso.instaeclipse.utils.ghost.CurrentConversation;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Living chat background: three soft blobs in the Characters design's colours drift slowly behind
 * the messages of a DM chat, and a wave rolls up from the message bar when you send. Drawn by our
 * own view, put into {@code thread_fragment_container} right above Instagram's chat background.
 * It runs at about 15 frames a second (full speed only for the second a send wave lasts), stops as
 * soon as the chat is not on screen, and stays still with phone animations off or battery saver on.
 */
public final class ChatBackdropHook {
    private static final String TAG = "(InstaEclipse | ChatBackdrop): ";

    private static int containerId = -1, backgroundId, editId;
    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<View> watchedEdits = Collections.newSetFromMap(new WeakHashMap<>());
    private static WeakReference<Backdrop> current = new WeakReference<>(null);
    private static WeakReference<WallpaperView> currentWall = new WeakReference<>(null);

    private ChatBackdropHook() {}

    private static int style() {
        int style = FeatureFlags.seekBarDesign(FeatureFlags.seekBarChat);
        // A downloaded chat scene (Cosmetics) needs the backdrop even with no character on.
        if (style <= 0 && ps.reso.instaeclipse.ui.cosmetics.Cosmetics.active(ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_CHAT)) return 1;
        return style;
    }

    /** Called on every activity resume. */
    @SuppressLint("DiscouragedApi")
    public static void watchActivity(Activity a) {
        if (a == null) return;
        try {
            if (containerId == -1) {
                String pkg = a.getPackageName();
                containerId = a.getResources().getIdentifier("thread_fragment_container", "id", pkg);
                backgroundId = a.getResources().getIdentifier("thread_background_view_container", "id", pkg);
                editId = a.getResources().getIdentifier("row_thread_composer_edittext", "id", pkg);
                if (containerId == 0) ModuleLog.line(TAG + "no thread_fragment_container in this Instagram");
            }
            if (containerId == 0) return;
            View root = a.getWindow().getDecorView();
            if (watched.add(root)) root.getViewTreeObserver().addOnGlobalLayoutListener(() -> findSoon(root));
            find(root);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ watch: " + t);
        }
    }

    private static long lastFind;
    private static boolean findQueued;

    /**
     * A layout happened: look for the chat at most every 200 ms. The look walks the whole window,
     * and a scrolling feed lays out many times a second; the first layout after a quiet moment
     * (a chat opening) still looks right away.
     */
    private static void findSoon(View root) {
        long now = SystemClock.uptimeMillis();
        if (now - lastFind >= FIND_GAP_MS) {
            lastFind = now;
            find(root);
        } else if (!findQueued) {
            findQueued = true;
            root.postDelayed(() -> {
                findQueued = false;
                lastFind = SystemClock.uptimeMillis();
                if (root.isAttachedToWindow()) find(root);
            }, FIND_GAP_MS - (now - lastFind));
        }
    }

    private static final long FIND_GAP_MS = 200;

    private static void find(View root) {
        try {
            View c = root.findViewById(containerId);
            if (c instanceof ViewGroup frame && c.isShown() && wallpaper(frame)) {
                watchEdit(frame);
                return;
            }
            int style = style();
            Backdrop known = current.get();
            if (known != null && known.isAttachedToWindow() && known.getRootView() == root.getRootView()) {
                known.restyle(style);
                return;
            }
            if (style <= 0) return;
            if (!(c instanceof ViewGroup frame) || !c.isShown()) return;
            Backdrop b = null;
            for (int i = 0; i < frame.getChildCount(); i++)
                if (frame.getChildAt(i) instanceof Backdrop old) b = old;
            if (b == null) {
                b = new Backdrop(frame.getContext());
                frame.addView(b, slot(frame), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                ModuleLog.line(TAG + "living background in chat, design " + style);
            }
            b.restyle(style);
            current = new WeakReference<>(b);
            watchEdit(frame);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ find: " + t);
        }
    }

    private static void watchEdit(ViewGroup frame) {
        View edit = editId == 0 ? null : frame.findViewById(editId);
        if (edit instanceof TextView tv && watchedEdits.add(tv)) tv.addTextChangedListener(new SendWatcher());
    }

    private static int headerId = -1;

    // CurrentConversation.resolve resets its binding when there is no chat header, so ask only when one is up.
    @SuppressLint("DiscouragedApi")
    private static boolean headerShown(View root) {
        if (headerId == -1) headerId = root.getResources().getIdentifier("direct_thread_header", "id", root.getContext().getPackageName());
        View h = headerId == 0 ? null : root.findViewById(headerId);
        return h != null && h.isShown();
    }

    /** Re-checks open chats after a wallpaper choice changed. */
    public static void refresh() {
        try {
            for (View root : watched.toArray(new View[0]))
                if (root != null && root.isAttachedToWindow()) find(root);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ refresh: " + t);
        }
    }

    /** Right above Instagram's own chat background. */
    private static int slot(ViewGroup frame) {
        View bg = backgroundId == 0 ? null : frame.findViewById(backgroundId);
        return bg != null && bg.getParent() == frame ? frame.indexOfChild(bg) + 1 : 0;
    }

    // Thread id per chat container, found once the chat header is up.
    private static final java.util.Map<View, String> threadOf = new WeakHashMap<>();

    /**
     * A picked wallpaper (this chat's own or the one for all chats) replaces the living background,
     * also a picked "Instagram's own". Nothing picked (empty pref) returns false, so the Characters
     * background shows as Sync with character says. Returns true when the pick decides the chat.
     */
    private static boolean wallpaper(ViewGroup frame) {
        Context ctx = frame.getContext();
        boolean dark = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        String thread = threadOf.get(frame);
        if (thread == null && ChatWallpapers.hasPerChat()) {
            Activity a = CurrentConversation.foreground();
            if (a != null && a.getWindow() != null && a.getWindow().getDecorView() == frame.getRootView()
                    && headerShown(frame.getRootView())) {
                CurrentConversation.Snapshot snap = CurrentConversation.resolve(a);
                if (snap != null && snap.threadId != null && !snap.threadId.isEmpty()) {
                    thread = snap.threadId;
                    threadOf.put(frame, thread);
                }
            }
        }
        String json = ChatWallpapers.json(thread, dark);
        WallpaperView wv = null;
        for (int i = 0; i < frame.getChildCount(); i++)
            if (frame.getChildAt(i) instanceof WallpaperView old) wv = old;
        WallpaperSpec spec = WallpaperSpec.fromJson(json);
        // Instagram's own, or the Character scene with no character on: nothing of ours behind the chat.
        boolean nothing = spec.isNone() || spec.kind == WallpaperSpec.CHARACTER && WallpaperView.characterStyle(spec.key) <= 0;
        if (json.isEmpty() || nothing) {
            if (wv != null) {
                wv.release();
                frame.removeView(wv);
            }
            if (json.isEmpty()) return false;
        }
        for (int i = 0; i < frame.getChildCount(); i++)
            if (frame.getChildAt(i) instanceof Backdrop b && b.getVisibility() != View.GONE) b.setVisibility(View.GONE);
        if (nothing) return true;
        if (wv == null) {
            wv = new WallpaperView(ctx);
            wv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            frame.addView(wv, slot(frame), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        currentWall = new WeakReference<>(wv);
        // A Character scene follows the character, so a new character redraws it.
        String key = json + "|" + dark + "|" + FeatureFlags.chatWallpaperTilt
                + (spec.kind == WallpaperSpec.CHARACTER ? "|" + WallpaperView.characterStyle(spec.key) : "")
                + (spec.kind == WallpaperSpec.CATALOG ? "|" + catalogVersion(ctx, spec.key) : "");
        if (!key.equals(wv.getTag())) {
            wv.setTag(key);
            wv.setDarkMode(dark);
            wv.setTiltEnabled(FeatureFlags.chatWallpaperTilt);
            wv.setSpec(spec, false);
            ModuleLog.line(TAG + "wallpaper in chat: kind " + spec.kind + " " + spec.key);
        }
        return true;
    }

    /** The downloaded version of a catalog wallpaper ("" while it isn't there), so a finished download or update redraws. */
    private static String catalogVersion(Context ctx, String id) {
        try {
            ps.reso.instaeclipse.ui.cosmetics.CosmeticCatalog.Item it = ps.reso.instaeclipse.ui.cosmetics.CosmeticStore.installed(ctx, id);
            return it == null ? "" : it.version();
        } catch (Throwable t) {
            return "";
        }
    }

    /** The open chat's thread id, for "this chat only" in the Wallpapers page; null outside a chat. */
    public static String openThreadId() {
        Activity a = CurrentConversation.foreground();
        if (a != null && headerShown(a.getWindow().getDecorView())) {
            CurrentConversation.Snapshot snap = CurrentConversation.resolve(a);
            if (snap != null && snap.threadId != null && !snap.threadId.isEmpty()) return snap.threadId;
        }
        return null;
    }

    /** Instagram empties the message box in one go when a message is sent. */
    private static final class SendWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void afterTextChanged(Editable s) {}

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (start != 0 || count != 0 || before == 0 || s.length() != 0) return;
            Backdrop b = current.get();
            if (b != null && b.isAttachedToWindow() && b.getVisibility() == View.VISIBLE) b.pulse();
            WallpaperView w = currentWall.get();
            if (w != null && w.isAttachedToWindow()) w.pulse();
        }
    }

    public static final class Backdrop extends View implements ps.reso.instaeclipse.ui.seekbar.CardStills.Pending {
        private static final float R0 = 1000f;          // shaders are made at this radius and scaled
        private static final long WAVE_MS = 1400;
        private static final float[] SX = {0.19f, 0.13f, 0.16f}, SY = {0.15f, 0.21f, 0.11f};
        private static final float[] OX = {0f, 2.1f, 4.2f}, OY = {1.3f, 3.6f, 0.4f};

        private final Paint paint = new Paint(Paint.DITHER_FLAG);
        private final Matrix m = new Matrix();
        private final RadialGradient[] blobs = new RadialGradient[3];
        private RadialGradient wave;
        private final Runnable tick = this::invalidate;
        private final ps.reso.instaeclipse.utils.pacing.FrameTrace trace = new ps.reso.instaeclipse.utils.pacing.FrameTrace("chat backdrop");
        private int style = -1;
        private int first;                               // which blob gets which colour, moves on each send
        private float phase = (SystemClock.uptimeMillis() % 100000) / 1000f;
        private long last, waveAt = -1;
        private boolean visible;
        private PowerManager pm;
        // A country's landmark along the bottom, our own outline in its colours.
        private android.graphics.Path sky;
        private int skyW, skyH;
        private final Paint skyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        // The character's own living scene (Android 13+), a RuntimeShader; null = the colour blobs.
        private Object scene;
        private long sceneMs = SystemClock.uptimeMillis() % ps.reso.instaeclipse.ui.seekbar.SceneShaders.CHAT_LOOP;

        public Backdrop(Context c) {
            super(c);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        /** Holds one frame of the scene (a still wallpaper): nothing ticks, no battery use. */
        public void setStill(boolean on) {
            if (still == on) return;
            still = on;
            if (on) sceneMs = STILL_MS;
            dirty = true;
            invalidate();
        }

        /** A card's still picture: one frame, drawn straight onto the canvas (the off-screen picture has no next frame to wait for). */
        public void stillFrame() {
            setStill(true);
            direct = true;
        }

        private static final long STILL_MS = 40000;
        private boolean still, direct;
        /** The scene's program is being compiled in the background; a still picture waits for it. */
        private volatile boolean compiling;
        private static final android.os.Handler BACKDROP_MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

        @Override
        public boolean stillPending() {
            return compiling;
        }

        public void restyle(int s) {
            if (s <= 0) {
                if (getVisibility() != GONE) setVisibility(GONE);
                return;
            }
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            if (s == style) return;
            style = s;
            build();
            invalidate();
        }

        private void build() {
            sky = null;
            builtColours = ps.reso.instaeclipse.ui.seekbar.CustomCharacter.coloursVersion;
            scene = android.os.Build.VERSION.SDK_INT >= 33 ? ps.reso.instaeclipse.ui.seekbar.SceneGpu.chatIfReady(style) : null;
            compiling = scene == null && ps.reso.instaeclipse.ui.seekbar.SceneGpu.hasChat(style);
            if (compiling) {
                // Never compile on the UI thread: the blobs show until the scene is ready (a moment).
                int want = style;
                ps.reso.instaeclipse.ui.seekbar.SceneGpu.compileChat(want, () -> BACKDROP_MAIN.post(() -> {
                    // not View.post: a detached still preview would never run it
                    if (style != want) return;
                    compiling = false;
                    Object made = ps.reso.instaeclipse.ui.seekbar.SceneGpu.chatIfReady(want);
                    if (made == null) return;
                    scene = made;
                    dirty = true;
                    invalidate();
                }));
            }
            dirty = true;
            int[] p = StoryBarArt.palette(style);
            float[] hsv = new float[3];
            Color.colorToHSV(blend(p[0], p[1]), hsv);
            hsv[0] = (hsv[0] + 40f) % 360f;
            int[] cols = {p[0], p[1], Color.HSVToColor(hsv)};
            boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            int alpha = dark ? 0x70 : 0x48;
            for (int i = 0; i < 3; i++) {
                int c = cols[i];
                blobs[i] = new RadialGradient(0, 0, R0,
                        new int[]{withAlpha(c, alpha), withAlpha(c, alpha / 3), withAlpha(c, 0)},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            }
            int w = cols[1];
            wave = new RadialGradient(0, 0, R0,
                    new int[]{withAlpha(w, 0), withAlpha(w, 0), withAlpha(w, dark ? 0x90 : 0x60), withAlpha(w, 0)},
                    new float[]{0f, 0.7f, 0.9f, 1f}, Shader.TileMode.CLAMP);
        }

        public void pulse() {
            first = (first + 1) % 3;
            waveAt = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override
        protected void onConfigurationChanged(Configuration c) {
            super.onConfigurationChanged(c);
            if (style > 0) build();
        }

        @Override
        public void onVisibilityAggregated(boolean isVisible) {
            super.onVisibilityAggregated(isVisible);
            visible = isVisible;
            if (isVisible) {
                last = 0;
                invalidate();
            } else {
                removeCallbacks(tick);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(tick);
            if (renderer != null && android.os.Build.VERSION.SDK_INT >= 33) ((ps.reso.instaeclipse.ui.seekbar.SceneRenderer) renderer).release();
            renderer = null;
            super.onDetachedFromWindow();
        }

        private boolean moving() {
            if (still) return false;
            if (!visible || !isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) return false;
            if (ps.reso.instaeclipse.ui.seekbar.PlacePreviewView.resting(this)) return false;   // a picker card not chosen
            if (pm == null) pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            return pm == null || !pm.isPowerSaveMode();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (style <= 0 || blobs[0] == null) return;
            boolean own = style == ps.reso.instaeclipse.ui.seekbar.CustomCharacter.STYLE;
            if (own && builtColours != ps.reso.instaeclipse.ui.seekbar.CustomCharacter.coloursVersion) build();
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            boolean moving = moving();
            long now = SystemClock.uptimeMillis();
            float k = waveAt < 0 ? 1f : (now - waveAt) / (float) WAVE_MS;
            if (k >= 1f) waveAt = -1;
            if (moving && last != 0) {
                float dt = Math.min(100, now - last) / 1000f;
                float rush = waveAt < 0 ? 0f : (1f - k) * (1f - k) * 6f;   // blobs rush for a moment after a send
                phase += dt * (1f + rush);
            }
            last = now;

            if (android.os.Build.VERSION.SDK_INT >= 33 && (scene != null || cosmetic() != null)) {
                drawScene(canvas, w, h, moving);
            } else {
                float r = Math.max(w, h) * 0.6f;
                for (int i = 0; i < 3; i++) {
                    float x = w * (0.5f + 0.42f * (float) Math.sin(phase * SX[i] + OX[i]));
                    float y = h * (0.5f + 0.42f * (float) Math.cos(phase * SY[i] + OY[i]));
                    m.setScale(r / R0, r / R0);
                    m.postTranslate(x, y);
                    RadialGradient g = blobs[(i + first) % 3];
                    g.setLocalMatrix(m);
                    paint.setShader(g);
                    paint.setAlpha(255);
                    canvas.drawRect(0, 0, w, h, paint);
                }
                if (ps.reso.instaeclipse.ui.seekbar.CountryArt.is(style)) drawSky(canvas, w, h);
                if (own) drawPicture(canvas, w, h);
            }
            if (waveAt >= 0 && moving) {
                float e = 1f - (1f - k) * (1f - k) * (1f - k);     // ease out
                float wr = Math.max(1f, h * 1.2f * e);
                m.setScale(wr / R0, wr / R0);
                m.postTranslate(w * 0.8f, h);
                wave.setLocalMatrix(m);
                paint.setShader(wave);
                paint.setAlpha((int) (255 * (1f - k)));
                canvas.drawRect(0, 0, w, h, paint);
            } else if (!moving) {
                waveAt = -1;
            }
            paint.setShader(null);

            removeCallbacks(tick);
            if (!moving) return;
            trace.frame();
            if (waveAt >= 0) postInvalidateOnAnimation();
            else postDelayed(tick, scene != null || cosmetic() != null ? 50 : 66);
        }

        /**
         * The scene at about 20 frames a second (its motions are slow drifts), drawn small off the UI thread and stretched over the
         * chat (SceneRenderer). Its clock only runs while it moves, so a pause keeps the frame.
         */
        @androidx.annotation.RequiresApi(33)
        private void drawScene(Canvas canvas, int w, int h, boolean moving) {
            ps.reso.instaeclipse.ui.cosmetics.CosmeticShader.Program cp = cosmetic();
            if (cp != null && cp != lastCosmetic) dirty = true;
            lastCosmetic = cp;
            android.graphics.RuntimeShader s = cp != null ? (android.graphics.RuntimeShader) cp.shader : (android.graphics.RuntimeShader) scene;
            if (s == null) return;
            if (renderer == null) renderer = new ps.reso.instaeclipse.ui.seekbar.SceneRenderer(this);
            if (direct) {
                boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                if (cp != null) {
                    ps.reso.instaeclipse.ui.cosmetics.CosmeticShader.bind(cp, w, h, sceneMs / 1000f, dark,
                            ps.reso.instaeclipse.ui.cosmetics.Cosmetics.accent(), 0f, 0f, 1f);
                } else {
                    s.setFloatUniform("uRes", w, h);
                    s.setFloatUniform("uT", sceneMs / 1000f);
                    s.setFloatUniform("uDark", dark ? 1f : 0f);
                }
                paint.setShader(s);
                paint.setAlpha(255);
                canvas.drawRect(0, 0, w, h, paint);
                paint.setShader(null);
                return;
            }
            ps.reso.instaeclipse.ui.seekbar.SceneRenderer sr = (ps.reso.instaeclipse.ui.seekbar.SceneRenderer) renderer;
            long now = SystemClock.uptimeMillis();
            android.graphics.Bitmap f = sr.frame();
            if (f == null || dirty || moving && now - sceneLast >= 45) {
                if (moving && sceneLast != 0) sceneMs = (sceneMs + Math.min(100, now - sceneLast)) % ps.reso.instaeclipse.ui.seekbar.SceneShaders.CHAT_LOOP;
                sceneLast = moving ? now : 0;
                dirty = false;
                boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                if (cp != null) {
                    ps.reso.instaeclipse.ui.cosmetics.CosmeticShader.bind(cp, sr.width(w), sr.height(h), sceneMs / 1000f, dark,
                            ps.reso.instaeclipse.ui.cosmetics.Cosmetics.accent(), 0f, 0f, 1f);
                } else {
                    s.setFloatUniform("uRes", sr.width(w), sr.height(h));
                    s.setFloatUniform("uT", sceneMs / 1000f);
                    s.setFloatUniform("uDark", dark ? 1f : 0f);
                }
                try {
                    sr.render(s, w, h);
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "⚠️ scene: " + t);
                    scene = null;
                }
            }
            if (f != null && canvas.isHardwareAccelerated()) {   // a software canvas (a capture) cannot draw a hardware bitmap
                dst.set(0, 0, w, h);
                canvas.drawBitmap(f, null, dst, bitmapPaint);
            }
        }

        private long sceneLast;
        private Object lastCosmetic;

        /** A downloaded chat scene in use and compiled, else null (the character's own scene draws). */
        @androidx.annotation.Nullable
        private ps.reso.instaeclipse.ui.cosmetics.CosmeticShader.Program cosmetic() {
            if (android.os.Build.VERSION.SDK_INT < 33) return null;
            ps.reso.instaeclipse.ui.cosmetics.CosmeticShader.Program p = ps.reso.instaeclipse.ui.cosmetics.Cosmetics.part(
                    getContext(), ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_CHAT);
            // a character whose chat scene is a downloaded pack (the plain sky until it is here)
            if (p == null && !ps.reso.instaeclipse.ui.cosmetics.Cosmetics.active(ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_CHAT)
                    && ps.reso.instaeclipse.ui.cosmetics.CharacterPacks.hosted(style)) {
                p = ps.reso.instaeclipse.ui.cosmetics.CharacterPacks.chat(getContext(), style);
            }
            return p != null && p.shader instanceof android.graphics.RuntimeShader ? p : null;
        }
        private boolean dirty = true;
        private Object renderer;
        private final android.graphics.Rect dst = new android.graphics.Rect();
        private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

        private int builtColours = -1;

        /**
         * "Your picture" in the chat: big, faint and slowly drifting in the middle, so the bubbles on
         * top stay easy to read.
         */
        private void drawPicture(Canvas canvas, int w, int h) {
            if (ps.reso.instaeclipse.ui.seekbar.CustomCharacter.drawable() == null) return;
            boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            float size = Math.min(w, h) * 0.46f;
            float x = w / 2f + w * 0.05f * (float) Math.sin(phase * 0.21f);
            float y = h * 0.46f + h * 0.025f * (float) Math.sin(phase * 0.33f + 1.1f);
            int n = canvas.saveLayerAlpha(x - size * 1.1f, y - size * 0.6f, x + size * 1.1f, y + size * 0.6f, dark ? 0x3C : 0x30);
            canvas.rotate(4f * (float) Math.sin(phase * 0.17f), x, y);
            ps.reso.instaeclipse.ui.seekbar.CustomCharacter.draw(canvas, x, y, size, picPaint);
            canvas.restoreToCount(n);
        }

        private final Paint picPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        private void drawSky(Canvas canvas, int w, int h) {
            if (sky == null || skyW != w || skyH != h) {
                skyW = w;
                skyH = h;
                float lw = Math.min(w * 0.9f, h * 0.42f * 40f / 30f);
                sky = ps.reso.instaeclipse.ui.seekbar.CountryArt.landmark(style, lw, lw * 0.75f);
                int[] p = ps.reso.instaeclipse.ui.seekbar.CountryArt.skyColours(style);
                boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                int a = dark ? 0x48 : 0x34;
                skyPaint.setShader(new android.graphics.LinearGradient(0f, -lw * 0.75f, 0f, 0f,
                        withAlpha(p[0], a), withAlpha(p[1], a * 3 / 4), Shader.TileMode.CLAMP));
            }
            int n = canvas.save();
            canvas.translate(w / 2f + w * 0.015f * (float) Math.sin(phase * 0.12f), h);
            canvas.drawPath(sky, skyPaint);
            canvas.restoreToCount(n);
            if (style >= 38 && ps.reso.instaeclipse.ui.seekbar.Motifs.has(style)) {
                // The vibe's own things (notes, planets, picks, roses...) float up slowly behind the chat.
                boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
                for (int i = 0; i < 9; i++) {
                    float hx = (float) ((Math.sin(i * 12.9898) * 43758.5453) % 1.0 + 1.0) % 1f;
                    float k = ((phase / 38f + i / 9f) % 1f + 1f) % 1f;
                    float x = w * (0.06f + 0.88f * hx) + w * 0.03f * (float) Math.sin(phase * 0.4f + i);
                    float y = h * (1.05f - 1.1f * k);
                    float a = Math.min(1f, Math.min(k, 1f - k) * 6f) * (dark ? 0.34f : 0.28f);
                    ps.reso.instaeclipse.ui.seekbar.Motifs.draw(canvas, motifPaint, style, i, x, y, w * (0.03f + 0.012f * (i % 3)),
                            18f * (float) Math.sin(phase * 0.5f + i), a, false);
                }
            }
        }

        private final Paint motifPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private static int blend(int a, int b) {
            return Color.rgb((Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2);
        }

        private static int withAlpha(int c, int a) {
            return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
        }
    }
}
