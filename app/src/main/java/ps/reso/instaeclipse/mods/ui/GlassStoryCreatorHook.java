package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Liquid glass for Instagram's Story Creator post-capture controls (switch {@code glassStoryBar}):
 * <ul>
 *   <li>Top-left back button ({@code cancel_button}) over the captured photo/video gets live lens
 *       refraction sampling {@code post_capture_texture_view_container}.</li>
 *   <li>Right-side vertical Jetpack Compose toolbar ({@code post_capture_compose_view}: Aa,
 *       Stickers, Music, Restyle, Label AI, Effects, Mention, Draw, Save, More, chevron pill)
 *       replaces neutral dark button fills during {@code AndroidComposeView.dispatchDraw} with
 *       live-refracting glass drops (falling back cleanly to frosted glass when Compose records
 *       into an offscreen child RenderNode).</li>
 *   <li>Bottom neutral share shortcuts ({@code your_story_share_shortcut_button},
 *       {@code close_friends_story_share_shortcut_button}) get subtle dark glass capsules while
 *       preserving the accent {@code story_share_recipient_picker_button}.</li>
 * </ul>
 */
public final class GlassStoryCreatorHook {
    private static final String TAG = "(InstaEclipse | GlassStoryCreator) ";
    private static final String ACV = "androidx.compose.ui.platform.AndroidComposeView";

    private static final Set<View> watchedRoots = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<View, Drawable> originals = new WeakHashMap<>();
    private static final Map<View, ColorStateList> originalTints = new WeakHashMap<>();
    private static final Map<Drawable, Integer> clearedLayerAlphas = new WeakHashMap<>();
    private static final Map<ViewGroup, Boolean> unclipped = new WeakHashMap<>();
    private static final Set<View> seenComposeViews = Collections.newSetFromMap(new WeakHashMap<>());

    private static int controlsId, mediaId, cancelId, cameraId, composeViewId, yourStoryId, closeFriendsId;
    private static boolean idsResolved, loggedWatch, loggedAttach;

    private GlassStoryCreatorHook() {}

    static boolean on() { return FeatureFlags.glassStoryBar && Build.VERSION.SDK_INT >= 31; }

    /** Called on activity resume ({@code UIHookManager.setupHooks} / {@code noteResumed}) and live toggles. */
    public static void watchActivity(Activity a) {
        if (a == null || (!on() && !GlassSheetHook.on() && originals.isEmpty())) return;
        try {
            ensureIds(a);
            if (on() || GlassSheetHook.on()) ComposeToolbarFills.install(a.getClassLoader());
            if (controlsId == 0) return;
            View decor = a.getWindow() == null ? null : a.getWindow().getDecorView();
            if (decor == null) return;
            if (watchedRoots.add(decor)) {
                Watcher w = new Watcher(decor);
                decor.getViewTreeObserver().addOnGlobalLayoutListener(w::onLayout);
                decor.getViewTreeObserver().addOnPreDrawListener(w::onPreDraw);
                GlassLive.register(decor, w::onChange);
                if (!loggedWatch) {
                    loggedWatch = true;
                    ModuleLog.line(TAG + "✅ watching Story Creator post-capture controls");
                }
            }
            if (on()) {
                View controls = decor.findViewById(controlsId);
                if (controls != null && controls.isShown()) scan(controls);
            } else {
                restoreAll();
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ watch: " + t);
        }
    }

    @SuppressLint("DiscouragedApi")
    private static void ensureIds(Activity a) {
        if (idsResolved) return;
        String pkg = a.getPackageName();
        android.content.res.Resources res = a.getResources();
        controlsId = res.getIdentifier("post_capture_controls_container", "id", pkg);
        mediaId = res.getIdentifier("post_capture_texture_view_container", "id", pkg);
        cancelId = res.getIdentifier("cancel_button", "id", pkg);
        cameraId = res.getIdentifier("camera_button", "id", pkg);
        composeViewId = res.getIdentifier("post_capture_compose_view", "id", pkg);
        yourStoryId = res.getIdentifier("your_story_share_shortcut_button", "id", pkg);
        closeFriendsId = res.getIdentifier("close_friends_story_share_shortcut_button", "id", pkg);
        idsResolved = true;
    }

    private static final class Watcher {
        private final WeakReference<View> decorRef;
        private WeakReference<View> controlsRef = new WeakReference<>(null);
        private long lastSearch;

        Watcher(View decor) { decorRef = new WeakReference<>(decor); }

        void onLayout() {
            if (!on()) {
                if (!originals.isEmpty()) restoreAll();
                return;
            }
            lastSearch = 0;
            View controls = controls(0);
            if (controls == null || !controls.isShown()) return;
            scan(controls);
            redrawMoved();
        }

        boolean onPreDraw() {
            if (!on()) return true;
            try {
                View controls = controls(120);
                if (controls != null && controls.isShown()) {
                    scan(controls);
                    redrawMoved();
                }
            } catch (Throwable ignored) {}
            return true;
        }

        void onChange() {
            if (!on()) {
                restoreAll();
            } else {
                View controls = controls(0);
                if (controls != null && controls.isShown()) scan(controls);
            }
            for (View v : originals.keySet()) if (v != null) v.invalidate();
            for (View v : seenComposeViews) if (v != null) v.invalidate();
        }

        private void redrawMoved() {
            for (View v : originals.keySet()) {
                if (v == null || !v.isShown()) continue;
                Drawable bg = v.getBackground();
                if (bg instanceof CircleGlass cg && cg.moved()) v.invalidate();
            }
        }

        private View controls(long minGap) {
            View c = controlsRef.get();
            if (c != null && c.isAttachedToWindow()) return c;
            long now = SystemClock.uptimeMillis();
            if (now - lastSearch < minGap) return null;
            lastSearch = now;
            View decor = decorRef.get();
            c = decor == null ? null : decor.findViewById(controlsId);
            controlsRef = new WeakReference<>(c);
            return c;
        }
    }

    private static void scan(View controls) {
        View media = mediaId == 0 ? null : controls.findViewById(mediaId);
        if (cancelId != 0) attachCircle(controls.findViewById(cancelId), media);
        if (cameraId != 0) attachCircle(controls.findViewById(cameraId), media);
        if (yourStoryId != 0) attachShortcutPill(controls.findViewById(yourStoryId));
        if (closeFriendsId != 0) attachShortcutPill(controls.findViewById(closeFriendsId));
    }

    private static void attachCircle(View v, View media) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) return;
        Drawable bg = v.getBackground();
        if (bg instanceof CircleGlass existing) {
            existing.bind(media);
            clearIconDisc(v);
            return;
        }
        Drawable original = originals.containsKey(v) ? originals.get(v) : bg;
        if (bg != null && bg != original) original = bg;
        originals.put(v, original);
        ColorStateList tint = v.getBackgroundTintList();
        if (tint != null) {
            originalTints.putIfAbsent(v, tint);
            v.setBackgroundTintList(null);
        }
        if (v.getParent() instanceof ViewGroup row && !unclipped.containsKey(row)) {
            unclipped.put(row, row.getClipChildren());
            row.setClipChildren(false);
        }
        CircleGlass glass = new CircleGlass(v);
        glass.bind(media);
        v.setBackground(glass);
        clearIconDisc(v);
        if (!loggedAttach) {
            loggedAttach = true;
            ModuleLog.line(TAG + "glass on Story Creator buttons (" + v.getWidth() + "x" + v.getHeight() + ")");
        }
    }

    /** If IG wraps a dark circle disc as layer 0 of the ImageView drawable, hide only that disc. */
    private static void clearIconDisc(View v) {
        if (!(v instanceof ImageView iv)) return;
        Drawable d = iv.getDrawable();
        if (!(d instanceof LayerDrawable ld) || ld.getNumberOfLayers() < 2) return;
        Drawable base = ld.getDrawable(0);
        if (!(base instanceof GradientDrawable || base instanceof ShapeDrawable || base instanceof ColorDrawable)) return;
        if (clearedLayerAlphas.containsKey(base)) return;
        ld.mutate();
        base = ld.getDrawable(0);
        clearedLayerAlphas.put(base, base.getAlpha());
        base.setAlpha(0);
    }

    private static void attachShortcutPill(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) return;
        Drawable bg = v.getBackground();
        if (bg instanceof ShortcutPillGlass) return;
        Drawable original = originals.containsKey(v) ? originals.get(v) : bg;
        if (bg != null && bg != original) original = bg;
        originals.put(v, original);
        ColorStateList tint = v.getBackgroundTintList();
        if (tint != null) {
            originalTints.putIfAbsent(v, tint);
            v.setBackgroundTintList(null);
        }
        if (v.getParent() instanceof ViewGroup row && !unclipped.containsKey(row)) {
            unclipped.put(row, row.getClipChildren());
            row.setClipChildren(false);
        }
        v.setBackground(new ShortcutPillGlass(v));
    }

    private static void restoreAll() {
        for (Map.Entry<View, Drawable> e : new ArrayList<>(originals.entrySet())) {
            View v = e.getKey();
            if (v == null) continue;
            Drawable bg = v.getBackground();
            if (bg instanceof CircleGlass || bg instanceof ShortcutPillGlass) v.setBackground(e.getValue());
        }
        originals.clear();
        for (Map.Entry<View, ColorStateList> e : new ArrayList<>(originalTints.entrySet())) {
            View v = e.getKey();
            if (v != null && v.getBackgroundTintList() == null) v.setBackgroundTintList(e.getValue());
        }
        originalTints.clear();
        for (Map.Entry<Drawable, Integer> e : new ArrayList<>(clearedLayerAlphas.entrySet())) {
            if (e.getKey() != null) e.getKey().setAlpha(e.getValue());
        }
        clearedLayerAlphas.clear();
        for (Map.Entry<ViewGroup, Boolean> e : new ArrayList<>(unclipped.entrySet())) {
            ViewGroup g = e.getKey();
            if (g != null && Boolean.TRUE.equals(e.getValue())) g.setClipChildren(true);
        }
        unclipped.clear();
    }

    /** Centered round liquid-glass button over the live Story preview (e.g. top-left back button). */
    private static final class CircleGlass extends Drawable {
        private final WeakReference<View> hostRef;
        private WeakReference<View> mediaRef = new WeakReference<>(null);
        private final float density;
        private final RectF rect = new RectF();
        private final GlassStoryBarHook.StoryLensBackdrop backdrop = new GlassStoryBarHook.StoryLensBackdrop();

        CircleGlass(View host) {
            hostRef = new WeakReference<>(host);
            density = host.getResources().getDisplayMetrics().density;
        }

        void bind(View media) {
            if (mediaRef.get() == media) return;
            mediaRef = new WeakReference<>(media);
            backdrop.reset();
            invalidateSelf();
        }

        boolean moved() {
            View v = hostRef.get();
            return v != null && backdrop.moved(v, mediaRef.get());
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (!on() || b.isEmpty()) return;
            try {
                float d = Math.min(Math.min(b.width(), b.height()), Math.round(44f * density));
                if (d < 20f * density) return;
                float cx = b.exactCenterX(), cy = b.exactCenterY();
                rect.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f);
                GlassStoryBarHook.drawGlassPiece(c, hostRef.get(), mediaRef.get(), backdrop,
                        rect, d / 2f, density, GlassStoryBarHook.params());
            } catch (Throwable ignored) {}
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Subtle dark liquid-glass capsule for neutral bottom share shortcuts ("Your stories", "Close Friends"). */
    private static final class ShortcutPillGlass extends Drawable {
        private final float density;
        private final RectF rect = new RectF();

        ShortcutPillGlass(View host) {
            density = host.getResources().getDisplayMetrics().density;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (!on() || b.isEmpty()) return;
            try {
                rect.set(b);
                GlassConfig.Params p = GlassStoryBarHook.params();
                GlassLook.chatDrop(c, rect, rect.height() / 2f, density, true, GlassLook.VIDEO_MATERIAL, p);
            } catch (Throwable ignored) {}
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Pure geometry + color predicate for Compose Story Creator right-side toolbar buttons (44dp
     * round icons and the 44x26dp expand/collapse chevron pill). Rejects large containers, tiny
     * icons, white/light badges, faint ripples, and saturated accent buttons.
     */
    static boolean isToolbarButtonFill(float l, float t, float r, float b, float rx, float ry,
                                       boolean rounded, Paint paint, float density) {
        if (paint == null || paint.getStyle() != Paint.Style.FILL
                || paint.getShader() != null || paint.getColorFilter() != null) return false;
        int color = paint.getColor();
        if (Color.alpha(color) < 0x38) return false;
        if (saturated(color)) return false;
        if (GlassLook.luminance(color | 0xFF000000) >= 0.45f) return false;
        float w = r - l, h = b - t;
        float min = Math.min(w, h), max = Math.max(w, h);
        if (min < 20f * density || max > 64f * density || max > min * 2.4f) return false;
        if (rounded) {
            return Math.min(rx, ry) >= min * 0.25f;
        }
        return max <= min * 2.2f;
    }

    /**
     * Predicate for opaque dark neutral rounded cards/chips inside Story Creator {@code asset_picker}
     * Compose views (e.g. Music {@code tab_list_compose_view} pills and Compose Vibes cards).
     * Leaves selected white pills ("For you"), saturated artwork/accents, and full-sheet layers intact.
     */
    static boolean isAssetPickerCardFill(float l, float t, float r, float b, float rx, float ry,
                                         Paint paint, float density, float viewWidth) {
        if (paint == null || paint.getStyle() != Paint.Style.FILL
                || paint.getShader() != null || paint.getColorFilter() != null) return false;
        int color = paint.getColor();
        if (Color.alpha(color) < 180) return false;
        int cr = Color.red(color), cg = Color.green(color), cb = Color.blue(color);
        if (Math.max(cr, Math.max(cg, cb)) - Math.min(cr, Math.min(cg, cb)) > 48) return false;
        if (GlassLook.luminance(color | 0xFF000000) >= 0.18f) return false;
        float w = r - l, h = b - t;
        if (w < 28f * density || h < 24f * density || h > 190f * density) return false;
        if (viewWidth > 0f && w >= viewWidth * 0.92f) return false;
        return Math.min(rx, ry) >= 6f * density;
    }

    /** Accent buttons (recording red, brand blue, green Close Friends) keep Instagram's own fill. */
    static boolean saturated(int color) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max > 60 && (max - min) / (float) max >= 0.45f;
    }

    /**
     * Hooks Jetpack Compose's {@code AndroidComposeView.dispatchDraw} and {@code BaseRecordingCanvas}
     * shape draws for {@code post_capture_compose_view} (and {@code asset_picker} Compose tabs/cards)
     * so Story Creator tool buttons and Music chips/cards render as real glass instead of flat dark fills.
     */
    private static final class ComposeToolbarFills {
        private static volatile boolean tried;
        private static final Thread MAIN = Looper.getMainLooper().getThread();
        private static final Map<View, Boolean> isCreator = new WeakHashMap<>();
        private static final Map<View, WeakReference<View>> mediaByCompose = new WeakHashMap<>();
        private static final Map<View, Map<Integer, GlassStoryBarHook.StoryLensBackdrop>> backdropsByCompose = new WeakHashMap<>();
        private static final RectF rect = new RectF();
        private static final Matrix tmpMatrix = new Matrix();
        private static final float[] tmpVals = new float[9];
        private static final Paint cardFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final Paint cardRim = new Paint(Paint.ANTI_ALIAS_FLAG);
        static {
            cardFill.setStyle(Paint.Style.FILL);
            cardFill.setColor(0x26FFFFFF);
            cardRim.setStyle(Paint.Style.STROKE);
            cardRim.setColor(0x36FFFFFF);
        }

        private static int depth;
        private static boolean activeAssetPicker;
        private static boolean drawing;
        private static View activeCompose;
        private static Canvas activeCanvas;
        private static View activeMedia;
        private static float activeDensity;
        private static float activeWidth;
        private static int logBudget = 3, replaced, kept;

        static void install(ClassLoader cl) {
            if (tried || cl == null) return;
            tried = true;
            try {
                Class<?> acv = Class.forName(ACV, false, cl);
                XposedBridge.hookMethod(acv.getDeclaredMethod("dispatchDraw", Canvas.class), new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        JitGuard.tick(param.method);
                        if (Thread.currentThread() != MAIN || !(param.thisObject instanceof View v)) return;
                        boolean creator = on() && isCreatorCompose(v);
                        boolean picker = !creator && GlassSheetHook.on() && GlassSheetHook.isInsideAssetPicker(v);
                        if (!creator && !picker) return;
                        seenComposeViews.add(v);
                        if (depth++ == 0) {
                            activeCompose = v;
                            activeCanvas = (Canvas) param.args[0];
                            activeMedia = creator ? findMedia(v) : null;
                            activeAssetPicker = picker;
                            activeDensity = v.getResources().getDisplayMetrics().density;
                            activeWidth = v.getWidth();
                            replaced = kept = 0;
                        }
                        param.setObjectExtra("ie_creator", Boolean.TRUE);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        JitGuard.tick(param.method);
                        if (param.getObjectExtra("ie_creator") == null) return;
                        if (depth > 0 && --depth == 0) {
                            if (logBudget > 0 && (replaced > 0 || kept > 0)) {
                                logBudget--;
                                ModuleLog.line(TAG + (activeAssetPicker ? "asset picker compose: " : "compose toolbar: ")
                                        + replaced + " fill(s) drawn as glass, " + kept + " left as is");
                            }
                            activeCompose = null;
                            activeCanvas = null;
                            activeMedia = null;
                            activeAssetPicker = false;
                        }
                    }
                });

                Class<?> rc;
                try { rc = Class.forName("android.graphics.BaseRecordingCanvas"); }
                catch (Throwable t) { rc = Class.forName("android.graphics.RecordingCanvas"); }

                Method rr = rc.getDeclaredMethod("drawRoundRect", float.class, float.class, float.class,
                        float.class, float.class, float.class, Paint.class);
                XposedBridge.hookMethod(rr, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (depth == 0 || drawing || Thread.currentThread() != MAIN) return;
                        JitGuard.tick(param.method);
                        Object[] a = param.args;
                        if (activeAssetPicker) {
                            if (swapAssetCard((Canvas) param.thisObject, (Float) a[0], (Float) a[1],
                                    (Float) a[2], (Float) a[3], (Float) a[4], (Float) a[5], (Paint) a[6])) {
                                param.setResult(null);
                            }
                            return;
                        }
                        if (swap((Canvas) param.thisObject, (Float) a[0], (Float) a[1], (Float) a[2],
                                (Float) a[3], (Float) a[4], (Float) a[5], true, (Paint) a[6])) {
                            param.setResult(null);
                        }
                    }
                });

                Method dc = rc.getDeclaredMethod("drawCircle", float.class, float.class, float.class, Paint.class);
                XposedBridge.hookMethod(dc, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (depth == 0 || drawing || activeAssetPicker || Thread.currentThread() != MAIN) return;
                        JitGuard.tick(param.method);
                        Object[] a = param.args;
                        float cx = (Float) a[0], cy = (Float) a[1], rad = (Float) a[2];
                        if (swap((Canvas) param.thisObject, cx - rad, cy - rad, cx + rad, cy + rad,
                                rad, rad, true, (Paint) a[3])) {
                            param.setResult(null);
                        }
                    }
                });

                Method dov = rc.getDeclaredMethod("drawOval", float.class, float.class, float.class, float.class, Paint.class);
                XposedBridge.hookMethod(dov, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (depth == 0 || drawing || activeAssetPicker || Thread.currentThread() != MAIN) return;
                        JitGuard.tick(param.method);
                        Object[] a = param.args;
                        float l = (Float) a[0], t = (Float) a[1], r = (Float) a[2], b = (Float) a[3];
                        float rad = Math.min(r - l, b - t) / 2f;
                        if (swap((Canvas) param.thisObject, l, t, r, b, rad, rad, true, (Paint) a[4])) {
                            param.setResult(null);
                        }
                    }
                });

                Method rt = rc.getDeclaredMethod("drawRect", float.class, float.class, float.class, float.class, Paint.class);
                XposedBridge.hookMethod(rt, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (depth == 0 || drawing || activeAssetPicker || Thread.currentThread() != MAIN) return;
                        JitGuard.tick(param.method);
                        Object[] a = param.args;
                        float l = (Float) a[0], t = (Float) a[1], r = (Float) a[2], b = (Float) a[3];
                        float rad = Math.min(r - l, b - t) / 2f;
                        if (swap((Canvas) param.thisObject, l, t, r, b, rad, rad, false, (Paint) a[4])) {
                            param.setResult(null);
                        }
                    }
                });

                ModuleLog.line(TAG + "compose toolbar fills hooked (" + rc.getSimpleName() + ")");
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ compose toolbar fills: " + t);
            }
        }

        private static boolean swapAssetCard(Canvas c, float l, float t, float r, float b,
                                             float rx, float ry, Paint paint) {
            if (!isAssetPickerCardFill(l, t, r, b, rx, ry, paint, activeDensity, activeWidth)) return false;
            replaced++;
            drawing = true;
            try {
                float stroke = Math.max(1f, activeDensity * 0.75f);
                cardRim.setStrokeWidth(stroke);
                float half = stroke / 2f;
                IgColorRemapEngine.withBypass(() -> {
                    c.drawRoundRect(l, t, r, b, rx, ry, cardFill);
                    c.drawRoundRect(l + half, t + half, r - half, b - half,
                            Math.max(0f, rx - half), Math.max(0f, ry - half), cardRim);
                });
            } finally {
                drawing = false;
            }
            return true;
        }

        private static boolean isCreatorCompose(View v) {
            Boolean known = isCreator.get(v);
            if (known != null) return known;
            if (composeViewId == 0 || v.getParent() == null) return false;
            boolean found = false;
            ViewParent p = v.getParent();
            for (int i = 0; i < 4 && p instanceof View pv; i++, p = pv.getParent()) {
                if (pv.getId() == composeViewId) { found = true; break; }
            }
            isCreator.put(v, found);
            return found;
        }

        private static View findMedia(View compose) {
            if (mediaId == 0 || controlsId == 0) return null;
            WeakReference<View> ref = mediaByCompose.get(compose);
            View cached = ref == null ? null : ref.get();
            if (cached != null && cached.isAttachedToWindow()) return cached;
            ViewParent p = compose.getParent();
            for (int i = 0; i < 10 && p instanceof View pv; i++, p = pv.getParent()) {
                if (pv.getId() == controlsId) {
                    View m = pv.findViewById(mediaId);
                    mediaByCompose.put(compose, new WeakReference<>(m));
                    return m;
                }
            }
            return null;
        }

        private static GlassStoryBarHook.StoryLensBackdrop backdropFor(View compose, int slot) {
            Map<Integer, GlassStoryBarHook.StoryLensBackdrop> map = backdropsByCompose.get(compose);
            if (map == null) backdropsByCompose.put(compose, map = new HashMap<>());
            GlassStoryBarHook.StoryLensBackdrop b = map.get(slot);
            if (b == null) {
                if (map.size() >= 32) map.clear();
                b = new GlassStoryBarHook.StoryLensBackdrop();
                map.put(slot, b);
            }
            return b;
        }

        private static boolean swap(Canvas c, float l, float t, float r, float b,
                                    float rx, float ry, boolean rounded, Paint paint) {
            if (!isToolbarButtonFill(l, t, r, b, rx, ry, rounded, paint, activeDensity)) {
                if (paint != null && paint.getStyle() == Paint.Style.FILL && saturated(paint.getColor())) {
                    float min = Math.min(r - l, b - t);
                    if (min >= 20f * activeDensity && Math.max(r - l, b - t) <= 64f * activeDensity) kept++;
                }
                return false;
            }
            replaced++;
            rect.set(l, t, r, b);
            float min = Math.min(r - l, b - t);
            float rad = Math.min(Math.min(rx, ry), min / 2f);
            GlassConfig.Params p = GlassStoryBarHook.params();
            drawing = true;
            try {
                boolean canRefract = false;
                int ox = 0, oy = 0;
                if (c == activeCanvas && activeCompose != null && activeMedia != null) {
                    c.getMatrix(tmpMatrix);
                    tmpMatrix.getValues(tmpVals);
                    if (Math.abs(tmpVals[Matrix.MSCALE_X] - 1f) < 0.01f
                            && Math.abs(tmpVals[Matrix.MSCALE_Y] - 1f) < 0.01f
                            && Math.abs(tmpVals[Matrix.MSKEW_X]) < 0.01f
                            && Math.abs(tmpVals[Matrix.MSKEW_Y]) < 0.01f) {
                        ox = Math.round(tmpVals[Matrix.MTRANS_X]);
                        oy = Math.round(tmpVals[Matrix.MTRANS_Y]);
                        canRefract = true;
                    }
                }
                final boolean live = canRefract;
                final int fox = ox, foy = oy;
                IgColorRemapEngine.withBypass(() -> {
                    if (live) {
                        int slot = Math.round((t + foy) / (20f * activeDensity)) * 32
                                + Math.round((l + fox) / (20f * activeDensity));
                        GlassStoryBarHook.StoryLensBackdrop bd = backdropFor(activeCompose, slot);
                        GlassStoryBarHook.drawGlassPiece(c, activeCompose, activeMedia, bd,
                                rect, rad, activeDensity, p, fox, foy);
                    } else {
                        GlassStoryBarHook.drawFallback(c, rect, rad, activeDensity, p);
                    }
                });
            } finally {
                drawing = false;
            }
            return true;
        }
    }
}
