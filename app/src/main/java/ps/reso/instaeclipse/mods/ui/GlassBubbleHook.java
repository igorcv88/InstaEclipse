package ps.reso.instaeclipse.mods.ui;

import android.app.Activity;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeEngine;
import ps.reso.instaeclipse.utils.core.JitGuard;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass messages: inside a DM chat the message bubbles (sent and received), the quoted reply
 * bubble and the reaction pills become glass over the chat background.
 *
 * <p>Two parts, both cheap while scrolling:
 * <ul>
 *   <li><b>Backdrop</b> (per chat, on the chat list host {@code direct_thread_lazy_column_host}):
 *   one RenderNode holds the chat background (theme image, wallpaper, character scene) at a third
 *   of the size, blurred by a RenderEffect. The views behind the list are referenced by their own
 *   RenderNodes (a living background updates the blur with no recording on the UI thread); a view
 *   holding a projected ripple is copied through the shared ripple-safe
 *   {@link GlassLook#drawSkippingVideo} instead. The host's background draws it masked by the alpha of the chat list itself (a
 *   live reference to the list's own RenderNode), so the blur shows exactly under messages,
 *   replies and reactions and nowhere else. Scrolling only moves Instagram's own row layers: the
 *   blur node is re-recorded only when the background itself changes (a live wallpaper).</li>
 *   <li><b>Fills</b>: while the chat list records its drawing, the bubble fills Compose draws are
 *   made translucent (follow theme: Instagram's own colour, or one custom colour) and get a thin
 *   glass rim. Text drawn on a glass fill is kept at WCAG AA contrast (4.5:1) against the darkest
 *   and lightest the fill can look over the clamped backdrop.</li>
 * </ul>
 * The backdrop is clamped by a colour matrix (dimmed in dark mode, lifted in light mode), so the
 * worst case under a fill is known without reading pixels, for any wallpaper or living background.
 * Notes (DM inbox) are never touched: only the open chat's list is.
 */
// Every RenderNode, RenderEffect and BlendMode call here runs only while on() is true (Android 12+).
@android.annotation.SuppressLint("NewApi")
public final class GlassBubbleHook {
    private static final String TAG = "(InstaEclipse | GlassBubbles) ";

    /** Backdrop recorded at this scale: the blur hides it and the GPU blurs 9x fewer pixels. */
    static final float SCALE = 1f / 3f;
    /** Maximum blur radius (dp) at strength 100. */
    private static final float MAX_BLUR_DP = 36f;
    /** Backdrop luminance band under a fill (dark mode: 0..DARK_HI, light mode: LIGHT_LO..LIGHT_HI). */
    static final float DARK_HI = 0.30f, LIGHT_LO = 0.08f, LIGHT_HI = 0.40f;
    /** Base glass opacity of a fill before contrast needs more. */
    static final float BASE_ALPHA = 0.42f;
    /** Opacity a tint is made readable at: tints that need more are deepened instead. */
    static final float TARGET_ALPHA = 0.6f;
    static final double AA = 4.5;

    private static int lazyHostId;
    private static boolean idsResolved, installed;
    private static final java.util.Set<View> watched =
            java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<View, Host> hosts = new WeakHashMap<>();
    private static WeakReference<Host> lastHost = new WeakReference<>(null);

    private GlassBubbleHook() {}

    static boolean on() {
        return FeatureFlags.glassChatBubbles && Build.VERSION.SDK_INT >= 31;
    }

    // ------------------------------------------------------------------ discovery

    @android.annotation.SuppressLint("DiscouragedApi")
    public static void watchActivity(Activity a) {
        if (a == null) return;
        if (!on()) {
            restoreAll();
            return;
        }
        try {
            if (!idsResolved) {
                lazyHostId = a.getResources().getIdentifier("direct_thread_lazy_column_host", "id", a.getPackageName());
                idsResolved = true;
            }
            install(a.getClassLoader());
            if (lazyHostId == 0) return;
            View root = a.getWindow().getDecorView();
            if (watched.add(root)) root.getViewTreeObserver().addOnGlobalLayoutListener(() -> find(root));
            find(root);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "watch: " + t);
        }
    }

    private static void find(View root) {
        if (!on()) {
            restoreAll();
            return;
        }
        Host known = lastHost.get();
        if (known != null) {
            View h = known.hostRef.get();
            if (h != null && !known.restored && h.isAttachedToWindow() && h.isShown()
                    && h.getRootView() == root.getRootView()) {
                known.apply();
                return;
            }
        }
        View v = root.findViewById(lazyHostId);
        if (!(v instanceof ViewGroup g) || !g.isAttachedToWindow()) return;
        Host h = hosts.get(g);
        if (h != null && h.restored) return; // failed once in this chat: stay off
        if (h == null) {
            h = new Host(g);
            hosts.put(g, h);
            ModuleLog.line(TAG + "chat list found");
        }
        lastHost = new WeakReference<>(h);
        h.apply();
    }

    static void restoreAll() {
        if (hosts.isEmpty()) return;
        for (Host h : new ArrayList<>(hosts.values())) h.restore();
        hosts.clear();
        lastHost = new WeakReference<>(null);
        Fills.forget();
    }

    // ------------------------------------------------------------------ hooks

    private static synchronized void install(ClassLoader cl) {
        if (installed) return;
        installed = true;
        try {
            Class<?> acv = cl.loadClass("androidx.compose.ui.platform.AndroidComposeView");
            composeView = acv;
            XposedBridge.hookMethod(acv.getDeclaredMethod("dispatchDraw", Canvas.class), new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    Fills.enter((View) p.thisObject, p.args[0]);
                }

                @Override protected void afterHookedMethod(MethodHookParam p) {
                    Fills.exit((View) p.thisObject);
                }
            });
            Fills.hookGradients();
            ModuleLog.line(TAG + "hooked");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "install failed: " + t);
        }
    }

    /** AndroidComposeView of the app; null until {@link #install}. */
    static Class<?> composeView;

    /** The glass host of a chat list AndroidComposeView (or of a Compose row in the View based list), or null. */
    static Host hostOfList(View list) {
        if (GlassClassicBubbles.listOf(list) != null) return GlassClassicBubbles.host;
        ViewParent p = list.getParent();
        if (!(p instanceof View pv) || pv.getId() != lazyHostId || lazyHostId == 0) return null;
        Host h = hosts.get(pv);
        return h == null || h.restored ? null : h;
    }

    // ------------------------------------------------------------------ contrast maths (pure)

    /** WCAG relative luminance of an sRGB colour. */
    static double luminance(int c) {
        return 0.2126 * lin(Color.red(c)) + 0.7152 * lin(Color.green(c)) + 0.0722 * lin(Color.blue(c));
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** sRGB "over": {@code top} at {@code alpha} over opaque {@code under}. */
    static int over(int top, float alpha, int under) {
        float a = Math.max(0f, Math.min(1f, alpha));
        int r = Math.round(Color.red(top) * a + Color.red(under) * (1 - a));
        int g = Math.round(Color.green(top) * a + Color.green(under) * (1 - a));
        int b = Math.round(Color.blue(top) * a + Color.blue(under) * (1 - a));
        return Color.rgb(r, g, b);
    }

    /** Grey with this WCAG luminance. */
    static int greyOf(double lum) {
        double l = Math.max(0, Math.min(1, lum));
        double s = l <= 0.0031308 ? l * 12.92 : 1.055 * Math.pow(l, 1 / 2.4) - 0.055;
        int v = (int) Math.round(s * 255);
        return Color.rgb(v, v, v);
    }

    /** Darkest and lightest backdrop a fill can sit on (after the clamp), as greys. */
    static int[] backdropRange(boolean dark) {
        return dark ? new int[]{Color.BLACK, greyOf(DARK_HI)} : new int[]{greyOf(LIGHT_LO), greyOf(LIGHT_HI)};
    }

    /**
     * The text colour a glass fill of {@code tint} carries: white, or black on a light tint.
     */
    static int textFor(int tint, boolean dark) {
        // Instagram puts white text on its coloured and dark bubbles (even its mid blue), black on light ones
        return luminance(tint) > 0.4 ? Color.BLACK : Color.WHITE;
    }

    /**
     * A see-through white or grey Instagram lays over a whole bubble. On its own flat fill that is a
     * slightly lighter bubble; over glass it is a milky patch among clear ones.
     */
    static boolean isVeil(int colour) {
        int a = Color.alpha(colour), r = Color.red(colour), g = Color.green(colour), b = Color.blue(colour);
        int hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
        return a >= 0x08 && a < 0xE0 && lo >= 0x60 && hi - lo <= 24;
    }

    static boolean isVeil(Paint p) {
        return p.getStyle() == Paint.Style.FILL && p.getShader() == null && isVeil(p.getColor());
    }

    /** Worst-case contrast of {@code text} on {@code tint} at {@code alpha} over the clamped backdrop. */
    static double worstContrast(int text, int tint, float alpha, boolean dark) {
        int[] range = backdropRange(dark);
        return Math.min(contrast(text, over(tint, alpha, range[0])), contrast(text, over(tint, alpha, range[1])));
    }

    /**
     * The tint actually used: {@code tint} itself when it carries AA text at {@link #TARGET_ALPHA},
     * otherwise deepened (or lightened, for black text) until it does, so glass stays see-through.
     */
    static int readableTint(int tint, boolean dark) {
        int t = tint | 0xFF000000;
        int text = textFor(t, dark);
        int toward = text == Color.WHITE ? Color.BLACK : Color.WHITE;
        for (int i = 0; i <= 30 && worstContrast(text, t, TARGET_ALPHA, dark) < AA; i++) {
            t = over(toward, 0.08f, t);
        }
        return t;
    }

    /** Lowest glass opacity (from {@link #BASE_ALPHA}) that keeps AA text on {@code tint}. */
    static float alphaFor(int tint, int text, boolean dark) {
        for (float a = BASE_ALPHA; a < 1f; a += 0.02f) {
            if (worstContrast(text, tint, a, dark) >= AA) return a;
        }
        return 1f;
    }

    /** Worst-case contrast of {@code text} on {@code tint} at {@code alpha} over anything from black to white. */
    static double worstContrastAny(int text, int tint, float alpha) {
        return Math.min(contrast(text, over(tint, alpha, Color.BLACK)), contrast(text, over(tint, alpha, Color.WHITE)));
    }

    /**
     * Lowest opacity that keeps AA text on {@code tint} over any backdrop: for card parts that lie
     * over the card's own picture (a shared comment's footer over the reel thumbnail), not over the
     * clamped blur. The picture shows through a little and the text stays readable.
     */
    static float alphaOverAny(int tint, int text) {
        for (float a = BASE_ALPHA; a < 1f; a += 0.02f) {
            if (worstContrastAny(text, tint, a) >= AA) return a;
        }
        return 1f;
    }

    /** Like {@link #readableTint}, for a card part over the card's own picture (any backdrop). */
    static int readableTintAny(int tint) {
        int t = tint | 0xFF000000;
        int text = textFor(t, false);
        int toward = text == Color.WHITE ? Color.BLACK : Color.WHITE;
        for (int i = 0; i <= 30 && worstContrastAny(text, t, TARGET_ALPHA) < AA; i++) {
            t = over(toward, 0.08f, t);
        }
        return t;
    }

    /** Colour matrix clamping the backdrop into the band of {@link #backdropRange}. */
    static ColorMatrix clampMatrix(boolean dark) {
        // out = lo + in * (hi - lo), in sRGB: dark 0..DARK_HI, light LIGHT_LO..LIGHT_HI in luminance
        float lo = dark ? 0f : (float) Color.red(greyOf(LIGHT_LO)) / 255f;
        float hi = (float) Color.red(greyOf(dark ? DARK_HI : LIGHT_HI)) / 255f;
        float k = hi - lo;
        float o = lo * 255f;
        return new ColorMatrix(new float[]{
                k, 0, 0, 0, o,
                0, k, 0, 0, o,
                0, 0, k, 0, o,
                0, 0, 0, 1, 0});
    }

    private static Method drawChildMethod;
    private static boolean drawChildLooked;

    /** ViewGroup.drawChild: records a child as a reference to its own RenderNode. */
    static Method drawChild() {
        if (!drawChildLooked) {
            drawChildLooked = true;
            try {
                drawChildMethod = ViewGroup.class.getDeclaredMethod("drawChild", Canvas.class, View.class, long.class);
                drawChildMethod.setAccessible(true);
            } catch (Throwable t) {
                drawChildMethod = null;
            }
        }
        return drawChildMethod;
    }

    /** True when {@code v} or a child has a projected (borderless) ripple background. */
    static boolean projects(View v, int depth, int[] count) {
        if (++count[0] > 300 || depth > 16) return true;
        Drawable bg = v.getBackground();
        if (bg != null && bg.isProjected()) return true;
        if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) if (projects(g.getChildAt(i), depth + 1, count)) return true;
        }
        return false;
    }

    static final class Behind {
        final WeakReference<View> view;
        final WeakReference<ViewGroup> parent;
        boolean live;

        Behind(View view, ViewGroup parent, boolean live) {
            this.view = new WeakReference<>(view);
            this.parent = new WeakReference<>(parent);
            this.live = live;
        }
    }

    /** The method that marks every layer of a Compose tree dirty; a static one takes (root, view) or (view, root). */
    private static Method invalidateLayers, composeRoot;
    private static boolean invalidateRootFirst = true;
    private static boolean invalidateLooked;
    static String redrawState = "";

    /**
     * Makes Compose record every row again (fills are baked into each row's layer). The public
     * {@code invalidateDescendants} is gone from Instagram's build; {@code invalidateLayers(root)},
     * which the view calls when it is attached, is still there under another name.
     */
    static void redrawRows(View list) {
        if (list == null) return;
        if (!list.getClass().getName().contains("AndroidComposeView")) {
            list.invalidate();
            return;
        }
        try {
            if (!invalidateLooked) {
                invalidateLooked = true;
                resolveLayersMethod(list.getClass());
            }
            if (invalidateLayers != null) {
                if (invalidateLayers.getParameterCount() == 0) {
                    invalidateLayers.invoke(list);
                } else if (composeRoot != null) {
                    Object root = composeRoot.invoke(list);
                    if (invalidateRootFirst) invalidateLayers.invoke(null, root, list);
                    else invalidateLayers.invoke(null, list, root);
                }
            }
        } catch (Throwable t) {
            invalidateLayers = null;
            redrawState = "drawn rows are not redrawn (" + t.getClass().getSimpleName() + ")";
            ModuleLog.error(TAG + redrawState);
        }
        list.invalidate();
    }

    private static void resolveLayersMethod(Class<?> view) throws NoSuchMethodException {
        try {
            invalidateLayers = view.getMethod("invalidateDescendants");
            return;
        } catch (NoSuchMethodException renamed) {
            Method rootMethod = null;
            try {
                rootMethod = view.getMethod("getRoot");
            } catch (NoSuchMethodException ignored) {}
            Class<?> rootType = rootMethod == null ? null : rootMethod.getReturnType();
            String name = ps.reso.instaeclipse.utils.core.IgNames.m("acv.A0D()");
            Method fallback = null;
            boolean fallbackRootFirst = true;
            for (Class<?> c = view; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Method m : c.getDeclaredMethods()) {
                    Class<?>[] in = m.getParameterTypes();
                    if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())
                            || m.getReturnType() != void.class || in.length != 2) continue;
                    boolean rootFirst = in[1].isAssignableFrom(view)
                            && (in[0] == rootType || in[0].getName().endsWith(".LayoutNode"));
                    boolean viewFirst = !rootFirst && in[0].isAssignableFrom(view)
                            && (in[1] == rootType || in[1].getName().endsWith(".LayoutNode"));
                    if (!rootFirst && !viewFirst) continue;
                    m.setAccessible(true);
                    if (m.getName().equals(name)) {
                        invalidateLayers = m;
                        composeRoot = rootMethod;
                        invalidateRootFirst = rootFirst;
                        return;
                    }
                    if (fallback == null) {
                        fallback = m;
                        fallbackRootFirst = rootFirst;
                    }
                }
            }
            if (fallback != null && rootMethod != null) {
                invalidateLayers = fallback;
                composeRoot = rootMethod;
                invalidateRootFirst = fallbackRootFirst;
                return;
            }
            throw renamed;
        }
    }

    // ------------------------------------------------------------------ per chat: backdrop

    static final class Host {
        final WeakReference<ViewGroup> hostRef;
        final Drawable originalBg;
        final RenderNode blur = new RenderNode("ieGlassBubbles");
        final Backdrop backdrop = new Backdrop();
        final float density;
        final int[] at = new int[2], scratch = new int[2];
        /** Views drawn into the backdrop, farthest back first; live ones are referenced, not copied. */
        final List<Behind> behind = new ArrayList<>();
        boolean anyCopied;
        boolean applied, restored, recorded, dark, loggedDraw;
        int lastX = Integer.MIN_VALUE, lastY, lastW, lastH, lastBlur = -1, behindFrom;
        boolean lastDark;
        String lastTint;
        /** Page colour under the backdrop, for a list whose bubbles draw the backdrop themselves; 0 otherwise. */
        int pageColor;
        final ViewTreeObserver.OnPreDrawListener pre = this::preDraw;

        Host(ViewGroup host) {
            hostRef = new WeakReference<>(host);
            originalBg = host.getBackground();
            density = host.getResources().getDisplayMetrics().density;
        }

        void apply() {
            ViewGroup h = hostRef.get();
            if (h == null || restored) return;
            if (!applied) {
                applied = true;
                h.setBackground(backdrop);
                h.getViewTreeObserver().addOnPreDrawListener(pre);
                Fills.activate(this, true);
                h.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {
                        if (restored) return;
                        v.getViewTreeObserver().addOnPreDrawListener(pre);
                        Fills.activate(Host.this, true);
                    }

                    @Override public void onViewDetachedFromWindow(View v) {
                        v.getViewTreeObserver().removeOnPreDrawListener(pre);
                        Fills.activate(Host.this, false);
                    }
                });
            }
        }

        void restore() {
            if (restored) return;
            restored = true;
            ViewGroup h = hostRef.get();
            if (h != null) {
                h.getViewTreeObserver().removeOnPreDrawListener(pre);
                if (h.getBackground() == backdrop) h.setBackground(originalBg);
                h.invalidate();
                if (h.getChildCount() > 0) redrawRows(h.getChildAt(0));
            }
            if (lastHost.get() == this) lastHost = new WeakReference<>(null);
            Fills.activate(this, false);
            blur.discardDisplayList();
        }

        private boolean preDraw() {
            try {
                if (!on()) {
                    restoreAll();
                    return true;
                }
                ViewGroup h = hostRef.get();
                if (h == null || !h.isShown() || h.getWidth() <= 0) return true;
                boolean restyle = refresh(h);
                String tintKey = FeatureFlags.glassChatTint + FeatureFlags.glassChatTintColor;
                boolean tintChanged = lastTint != null && !tintKey.equals(lastTint);
                lastTint = tintKey;
                if ((restyle || tintChanged) && h.getChildCount() > 0) redrawRows(h.getChildAt(0));
            } catch (Throwable t) {
                ModuleLog.errorOnce(TAG + "backdrop: " + t);
            }
            return true;
        }

        /** Records the backdrop again when something it depends on changed; true when its style did. */
        boolean refresh(ViewGroup h) {
            h.getLocationInWindow(at);
            boolean nowDark = IgThemeEngine.isNightNow();
            boolean moved = at[0] != lastX || at[1] != lastY || h.getWidth() != lastW || h.getHeight() != lastH;
            boolean styled = FeatureFlags.glassChatBlur != lastBlur || nowDark != lastDark;
            boolean restyle = styled && recorded;
            // Android drops the recording once nothing on screen shows it
            boolean dropped = recorded && !blur.hasDisplayList();
            if (moved || styled || !recorded || dropped || behindDirty(h)) record(h, nowDark, moved || styled);
            return restyle;
        }

        /** Page colour as the backdrop shows it, for the place where nothing is behind the list. */
        int base() {
            int c = pageColor == 0 ? (dark ? Color.BLACK : Color.WHITE) : pageColor;
            float lo = dark ? 0f : Color.red(greyOf(LIGHT_LO)) / 255f;
            float k = Color.red(greyOf(dark ? DARK_HI : LIGHT_HI)) / 255f - lo;
            return Color.rgb(Math.round(255 * lo + Color.red(c) * k), Math.round(255 * lo + Color.green(c) * k),
                    Math.round(255 * lo + Color.blue(c) * k));
        }

        /**
         * Everything under the list in the order Android draws it: each container's background, then
         * the siblings below the list's branch. A chat theme can be such a background, and an opaque
         * one hides what lies under the chat (the inbox).
         */
        private void drawLevels(RecordingCanvas rc, View list) {
            List<View> path = new ArrayList<>();
            for (View v = list; v != null && v.getId() != android.R.id.content; ) {
                path.add(0, v);
                v = v.getParent() instanceof View p ? p : null;
            }
            for (View v : path) {
                Drawable bg = v.getBackground();
                if (bg != null && !bg.isProjected()) {
                    v.getLocationInWindow(scratch);
                    int save = rc.save();
                    rc.translate(scratch[0] - at[0], scratch[1] - at[1]);
                    bg.draw(rc);
                    rc.restoreToCount(save);
                }
                for (Behind b : behind) if (b.parent.get() == v) drawBehind(rc, b);
            }
        }

        /**
         * True when a copied view of the backdrop changed since the last frame. Referenced views (the
         * chat background, wallpapers, character scenes) update the blur by themselves.
         */
        private boolean behindDirty(ViewGroup h) {
            if (behind.isEmpty()) collectBehind(h);
            if (!anyCopied) return false;
            for (Behind b : behind) {
                View v = b.view.get();
                if (!b.live && v != null && v.isDirty()) return true;
            }
            return false;
        }

        /** Every sibling drawn before the list, level by level up to the content view (like drawBehindPath). */
        private void collectBehind(View target) {
            behind.clear();
            anyCopied = false;
            List<List<Behind>> levels = new ArrayList<>();
            View cur = target;
            while (cur != null && cur.getId() != android.R.id.content) {
                ViewParent p = cur.getParent();
                if (!(p instanceof ViewGroup g)) break;
                List<Behind> level = new ArrayList<>();
                int idx = g.indexOfChild(cur);
                for (int i = 0; i < idx; i++) {
                    View sib = g.getChildAt(i);
                    if (sib.getVisibility() != View.VISIBLE) continue;
                    boolean live = !projects(sib, 0, new int[1]);
                    if (!live) anyCopied = true;
                    level.add(new Behind(sib, g, live));
                }
                levels.add(0, level);
                cur = g;
            }
            for (List<Behind> l : levels) behind.addAll(l);
        }

        private void record(ViewGroup h, boolean nowDark, boolean relayout) {
            int w = h.getWidth(), hh = h.getHeight();
            int bw = Math.max(1, (int) Math.ceil(w * SCALE)), bh = Math.max(1, (int) Math.ceil(hh * SCALE));
            if (relayout) {
                behind.clear();
                blur.setPosition(0, 0, bw, bh);
                int strength = FeatureFlags.glassChatBlur;
                RenderEffect clamp = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(clampMatrix(nowDark)));
                if (strength > 0) {
                    float r = Math.max(0.5f, strength / 100f * MAX_BLUR_DP * density * SCALE);
                    blur.setRenderEffect(RenderEffect.createChainEffect(clamp,
                            RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)));
                } else {
                    blur.setRenderEffect(clamp);
                }
                lastBlur = strength;
                lastDark = nowDark;
                dark = nowDark;
            }
            if (behind.isEmpty()) collectBehind(h);
            RecordingCanvas rc = blur.beginRecording(bw, bh);
            try {
                rc.scale(SCALE, SCALE);
                rc.clipRect(0, 0, w, hh);
                if (pageColor != 0) {
                    rc.drawColor(pageColor);
                    drawLevels(rc, h);
                } else {
                    for (Behind b : behind) drawBehind(rc, b);
                }
            } finally {
                blur.endRecording();
            }
            if (relayout || !recorded) {
                lastX = at[0];
                lastY = at[1];
                lastW = w;
                lastH = hh;
                backdrop.invalidateSelf();
            }
            recorded = true;
        }

        /**
         * One view behind the list. A live one is drawn as a reference to its own RenderNode, so an
         * animated wallpaper updates the blur without recording anything again; a view holding a
         * projected ripple is copied through the shared ripple-safe {@link GlassLook#drawSkippingVideo}.
         */
        private void drawBehind(RecordingCanvas rc, Behind b) {
            View sib = b.view.get();
            ViewGroup g = b.parent.get();
            if (sib == null || g == null || sib.getVisibility() != View.VISIBLE || sib.getWidth() == 0) return;
            g.getLocationInWindow(scratch);
            float dx = scratch[0] - at[0] - g.getScrollX(), dy = scratch[1] - at[1] - g.getScrollY();
            int save = rc.save();
            try {
                rc.translate(dx, dy);
                if (b.live && drawChild() != null) {
                    drawChild().invoke(g, rc, sib, g.getDrawingTime());
                } else {
                    rc.translate(sib.getLeft(), sib.getTop());
                    float a = sib.getAlpha();
                    if (a < 0.995f) rc.saveLayerAlpha(0, 0, sib.getWidth(), sib.getHeight(), Math.round(255 * a));
                    rc.translate(-sib.getScrollX(), -sib.getScrollY());
                    GlassLook.drawSkippingVideo(rc, sib);
                }
            } catch (Throwable t) {
                b.live = false;
            } finally {
                rc.restoreToCount(save);
            }
        }

        /** Background of the chat list host: the blurred backdrop, masked to the list's own pixels. */
        final class Backdrop extends Drawable {
            private final Paint mask = new Paint();

            Backdrop() {
                ColorMatrix boost = new ColorMatrix(new float[]{
                        0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0,
                        0, 0, 0, 0, 0,
                        0, 0, 0, 24, 0});
                mask.setColorFilter(new ColorMatrixColorFilter(boost));
                mask.setBlendMode(BlendMode.DST_IN);
            }

            @Override public void draw(Canvas c) {
                if (originalBg != null) originalBg.draw(c);
                ViewGroup h = hostRef.get();
                if (h == null || restored || !recorded || !(c instanceof RecordingCanvas rc) || h.getChildCount() == 0) return;
                View list = h.getChildAt(0);
                if (list.getVisibility() != View.VISIBLE) return;
                int w = h.getWidth(), hh = h.getHeight();
                try {
                    Method drawChild = drawChild();
                    if (drawChild == null) return;
                    int save = rc.saveLayer(0, 0, w, hh, null);
                    rc.save();
                    rc.scale(1f / SCALE, 1f / SCALE);
                    rc.drawRenderNode(blur);
                    rc.restore();
                    rc.saveLayer(0, 0, w, hh, mask);
                    rc.translate(-h.getScrollX(), -h.getScrollY());
                    drawChild.invoke(h, rc, list, h.getDrawingTime());
                    rc.restoreToCount(save);
                    if (!loggedDraw) {
                        loggedDraw = true;
                        ModuleLog.line(TAG + "backdrop drawn " + w + "x" + hh + " dark=" + dark);
                    }
                } catch (Throwable t) {
                    ModuleLog.errorOnce(TAG + "backdrop draw: " + t);
                    restore();
                }
            }

            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        }
    }

    // ------------------------------------------------------------------ fills inside the list

    static final class Fills {
        private static int depth;
        private static final java.util.ArrayDeque<Host> stack = new java.util.ArrayDeque<>();
        private static Host current;
        private static boolean inOwn;
        private static float density = 3f;
        private static int hostW;
        private static boolean dark;

        // fill being drawn: restored in the after hook
        private static Paint pending;
        private static int pendingColor;
        private static Shader pendingShader;
        private static int pendingKind;
        private static final RectF box = new RectF();
        private static final Path shape = new Path();
        private static float rx, ry;

        // last glass fill on a canvas: text over it is kept readable
        private static Canvas glassCanvas;
        private static int glassW, glassH;
        private static final RectF glassBox = new RectF();
        private static final Matrix glassMatrix = new Matrix(), probe = new Matrix();
        private static int glassText, glassTint;
        private static float glassAlpha;
        private static boolean glassOverAny;
        private static Paint textPaint;
        private static int textWas;
        private static final float[] pt = new float[2], mv = new float[9];

        private static final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final Map<Shader, int[]> gradientColors = new WeakHashMap<>();
        private static boolean loggedFill, loggedText;

        static final int SHAPE_RRECT = 1, SHAPE_RRECT_F = 2, SHAPE_PATH = 3, SHAPE_RECT = 4, SHAPE_RECT_F = 5;

        static void forget() {
            glassCanvas = null;
            pending = null;
        }

        static void enter(View v, Object canvas) {
            if (!on()) return;
            Host h = depth == 0 ? hostOfList(v) : current;
            if (h == null) return;
            if (depth == 0) {
                density = v.getResources().getDisplayMetrics().density;
                View row = h == GlassClassicBubbles.host ? h.hostRef.get() : v;   // a row can be as narrow as its bubble
                hostW = row == null ? v.getWidth() : row.getWidth();
                dark = IgThemeEngine.isNightNow();
                if (h == GlassClassicBubbles.host) GlassComposeRows.enter(v, canvas);
            }
            stack.push(h);
            current = h;
            depth++;
        }

        static void exit(View v) {
            if (depth == 0) return;
            depth--;
            stack.pop();
            current = stack.peek();
            if (depth == 0) {
                glassCanvas = null;
                pending = null;
                GlassComposeRows.exit();
            }
        }

        /** True while this class or {@link GlassComposeRows} draws: nothing of that is a message. */
        static boolean own() { return inOwn; }

        private static final List<XC_MethodHook.Unhook> canvasHooks = new ArrayList<>();
        private static final java.util.Set<Host> active = java.util.Collections.newSetFromMap(new WeakHashMap<>());

        /**
         * The canvas hooks run for every rounded rect, path and text run Instagram draws, so they are
         * only in place while a glass chat is on screen.
         */
        static void activate(Host h, boolean on) {
            if (on) active.add(h); else active.remove(h);
            boolean want = !active.isEmpty();
            if (want == !canvasHooks.isEmpty()) return;
            if (want) {
                try {
                    int n = hookCanvas();
                    ModuleLog.line(TAG + "canvas hooks on (" + n + ")");
                } catch (Throwable t) {
                    ModuleLog.error(TAG + "canvas hooks: " + t);
                }
            } else {
                for (XC_MethodHook.Unhook u : canvasHooks) {
                    try { u.unhook(); } catch (Throwable ignored) {}
                }
                canvasHooks.clear();
                pending = null;
                glassCanvas = null;
            }
        }

        static int hookCanvas() throws Throwable {
            Class<?> base = RecordingCanvas.class.getSuperclass();
            int n = 0;
            n += hookFill(base, "drawRoundRect", SHAPE_RRECT, float.class, float.class, float.class, float.class, float.class, float.class, Paint.class);
            n += hookFill(base, "drawPath", SHAPE_PATH, Path.class, Paint.class);
            // a card part clipped by its own layer (the footer of a shared comment) fills it with a plain rect
            n += hookFill(base, "drawRect", SHAPE_RECT, float.class, float.class, float.class, float.class, Paint.class);
            n += hookFill(base, "drawRect", SHAPE_RECT_F, RectF.class, Paint.class);
            // Compose draws bubble text as text runs (android.text.TextLine)
            for (Method m : base.getDeclaredMethods()) {
                if (!m.getName().equals("drawTextRun")) continue;
                canvasHooks.add(XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (depth == 0 || glassCanvas == null) return;
                        JitGuard.tick(p.method);
                        text(p);
                    }

                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        Paint tp = textPaint;
                        if (tp == null) return;
                        textPaint = null;
                        IgColorRemapEngine.withBypass(() -> tp.setColor(textWas));
                    }
                }));
                n++;
            }
            return n;
        }

        private static int hookFill(Class<?> base, String name, int kind, Class<?>... types) {
            try {
                Method m = base.getDeclaredMethod(name, types);
                canvasHooks.add(XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (depth == 0 || inOwn) return;
                        JitGuard.tick(p.method);
                        if (pending != null) return; // RectF overload calling the float one
                        fillBefore(p, kind);
                    }

                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (pending == null || inOwn) return;
                        fillAfter(p, kind);
                    }
                }));
                return 1;
            } catch (Throwable t) {
                ModuleLog.error(TAG + name + ": " + t);
                return 0;
            }
        }

        /** Remembers gradient colours (Compose brushes), so a gradient bubble's tint is known. */
        static void hookGradients() {
            XC_MethodHook remember = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (depth == 0) return;
                    for (Object a : p.args) {
                        if (a instanceof int[] c && c.length > 0) {
                            synchronized (gradientColors) { gradientColors.put((Shader) p.thisObject, c.clone()); }
                            return;
                        }
                        if (a instanceof long[] lc && lc.length > 0) {
                            int[] c = new int[lc.length];
                            for (int i = 0; i < lc.length; i++) c[i] = Color.toArgb(lc[i]);
                            synchronized (gradientColors) { gradientColors.put((Shader) p.thisObject, c); }
                            return;
                        }
                    }
                }
            };
            try {
                XposedBridge.hookAllConstructors(LinearGradient.class, remember);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "gradients: " + t);
            }
        }

        private static boolean geometry(Object[] a, int kind) {
            switch (kind) {
                case SHAPE_RRECT:
                    box.set((Float) a[0], (Float) a[1], (Float) a[2], (Float) a[3]);
                    rx = (Float) a[4];
                    ry = (Float) a[5];
                    return true;
                case SHAPE_RRECT_F:
                    box.set((RectF) a[0]);
                    rx = (Float) a[1];
                    ry = (Float) a[2];
                    return true;
                case SHAPE_PATH:
                    Path path = (Path) a[0];
                    if (path == null || path.isInverseFillType()) return false;
                    path.computeBounds(box, true);
                    rx = ry = -1;
                    return true;
                case SHAPE_RECT:
                    box.set((Float) a[0], (Float) a[1], (Float) a[2], (Float) a[3]);
                    rx = ry = 0;
                    return true;
                case SHAPE_RECT_F:
                    box.set((RectF) a[0]);
                    rx = ry = 0;
                    return true;
                default:
                    return false;
            }
        }

        /**
         * Is this plain rect the whole background of its own layer? Compose clips a card part (the
         * footer of a shared comment) by its layer's outline and fills it with a rect from 0,0 to the
         * layer's size; anything else drawn as a rect (dividers, grid cells, scrims) is left alone.
         */
        static boolean fillsLayer(float l, float t, float r, float b, int cw, int ch, float tx, float ty) {
            return Math.abs(tx) < 0.5f && Math.abs(ty) < 0.5f && Math.abs(l) < 1f && Math.abs(t) < 1f
                    && Math.abs(r - cw) < 1f && Math.abs(b - ch) < 1f;
        }

        /** Is this fill a bubble, a quoted reply, a reaction pill or a card part filling its layer? */
        static boolean isGlassFill(Paint paint, float w, float h, float rx, int kind, float rowW, float d) {
            if (paint.getStyle() != Paint.Style.FILL) return false;
            BlendMode bm = paint.getBlendMode();
            if (bm != null && bm != BlendMode.SRC_OVER) return false;
            Shader s = paint.getShader();
            if (s != null && !(s instanceof LinearGradient)) return false;
            boolean rect = kind == SHAPE_RECT || kind == SHAPE_RECT_F;
            // 459 draws the shared comment footer at 60% (#99191B1E); small round buttons over
            // media use that too, so a translucent rect must be card sized
            int minA = rect && w >= 80 * d ? 0x99 : 0xE0;
            if (s == null && Color.alpha(paint.getColor()) < minA) return false;
            if (paint.getAlpha() < minA) return false;
            if (h < 18 * d || w < 22 * d) return false;
            if (rowW > 0 && w > rowW * 0.93f) return false;
            if (kind == SHAPE_PATH) return true;
            if (kind == SHAPE_RRECT || kind == SHAPE_RRECT_F) return rx >= 6 * d;
            // a rect only when it fills its layer (checked by the caller); never a gradient scrim
            return rect && s == null;
        }

        private static void fillBefore(XC_MethodHook.MethodHookParam p, int kind) {
            try {
                Object[] a = p.args;
                Paint paint = (Paint) a[a.length - 1];
                if (paint == null || !geometry(a, kind)) return;
                Canvas cv = (Canvas) p.thisObject;
                float rowW = hostW > 0 ? hostW : cv.getWidth();
                if (current != null && current == GlassClassicBubbles.host && isVeil(paint)
                        && GlassComposeRows.covers(box.width(), box.height())) {
                    GlassClassicBubbles.veil(paint);
                    p.setResult(null);
                    return;
                }
                boolean rect = kind == SHAPE_RECT || kind == SHAPE_RECT_F;
                if (rect) {
                    if (paint.getStyle() != Paint.Style.FILL) return;
                    cv.getMatrix(probe);
                    probe.getValues(mv);
                    // other rects never end the text check: they were never looked at before
                    if (mv[Matrix.MSCALE_X] != 1f || mv[Matrix.MSCALE_Y] != 1f
                            || !fillsLayer(box.left, box.top, box.right, box.bottom, cv.getWidth(), cv.getHeight(),
                            mv[Matrix.MTRANS_X], mv[Matrix.MTRANS_Y])) return;
                    if (!isGlassFill(paint, box.width(), box.height(), 0, kind, rowW, density)) return;
                } else if (!isGlassFill(paint, box.width(), box.height(), Math.min(rx, ry), kind, rowW, density)) {
                    // another fill (a card, a link preview) on the glass canvas ends the text check
                    if (p.thisObject == glassCanvas && paint.getStyle() != Paint.Style.STROKE) glassCanvas = null;
                    return;
                }
                if (!rect && current != null && current == GlassClassicBubbles.host) {
                    // no backdrop lies under these rows: the bubble is drawn whole, with its own
                    GlassClassicBubbles.Glass g;
                    inOwn = true;
                    try {
                        g = GlassComposeRows.draw(cv, paint, box, kind == SHAPE_PATH ? (Path) a[0] : null, Math.min(rx, ry));
                    } finally {
                        inOwn = false;
                    }
                    if (g == null) return;
                    p.setResult(null);
                    glassText = g.text;
                    glassTint = g.deep;
                    glassAlpha = g.alpha;
                    glassOverAny = false;
                    glassOn(cv);
                    return;
                }
                int original = paint.getColor();
                Shader shader = paint.getShader();
                int base = original;
                if (shader != null) {
                    int[] g;
                    synchronized (gradientColors) { g = gradientColors.get(shader); }
                    base = g != null ? average(g) : original;
                }
                boolean custom = "custom".equals(FeatureFlags.glassChatTint);
                int tint = custom ? customTint(base) : base;
                tint = rect ? readableTintAny(tint) : readableTint(tint, dark);
                int text = textFor(tint, dark);
                float alpha = rect ? alphaOverAny(tint, text) : alphaFor(tint, text, dark);
                pending = paint;
                pendingColor = original;
                pendingShader = shader;
                pendingKind = kind;
                int glass = (Math.round(alpha * 255) << 24) | (tint & 0xFFFFFF);
                boolean keepGradient = shader != null && !custom && tint == (base | 0xFF000000);
                IgColorRemapEngine.withBypass(() -> {
                    if (keepGradient) {
                        paint.setAlpha(Math.round(alpha * 255));
                    } else {
                        paint.setShader(null);
                        paint.setColor(glass);
                    }
                });
                glassText = text;
                glassTint = tint;
                glassAlpha = alpha;
                glassOverAny = rect;
                if (!loggedFill) {
                    loggedFill = true;
                    ModuleLog.line(TAG + String.format("first glass fill %dx%d base #%08X tint #%08X a=%.2f",
                            Math.round(box.width()), Math.round(box.height()), base, tint, alpha));
                }
            } catch (Throwable t) {
                pending = null;
            }
        }

        static int customTint(int base) {
            int custom = FeatureFlags.glassChatTintColor | 0xFF000000;
            // received bubbles (light or dark greys) keep a hint of their own colour
            float[] hsv = new float[3];
            Color.colorToHSV(base, hsv);
            return hsv[1] < 0.12f ? over(custom, 0.35f, base) : custom;
        }

        private static int average(int[] c) {
            int r = 0, g = 0, b = 0;
            for (int x : c) {
                r += Color.red(x);
                g += Color.green(x);
                b += Color.blue(x);
            }
            return Color.rgb(r / c.length, g / c.length, b / c.length);
        }

        private static void fillAfter(XC_MethodHook.MethodHookParam p, int kind) {
            Paint paint = pending;
            pending = null;
            Canvas c = (Canvas) p.thisObject;
            IgColorRemapEngine.withBypass(() -> {
                paint.setShader(pendingShader);
                paint.setColor(pendingColor);
            });
            if (paint != p.args[p.args.length - 1]) return;
            inOwn = true;
            try {
                // a layer-filling rect is shaped by the layer's clip: a rim there would be cut at the corners
                if (kind != SHAPE_RECT && kind != SHAPE_RECT_F) drawRim(c, p.args, kind);
            } catch (Throwable ignored) {
            } finally {
                inOwn = false;
            }
            glassOn(c);
        }

        private static void glassOn(Canvas c) {
            glassCanvas = c;
            glassW = c.getWidth();
            glassH = c.getHeight();
            glassBox.set(box);
            c.getMatrix(glassMatrix);
        }

        private static void drawRim(Canvas c, Object[] a, int kind) {
            float sw = Math.max(1f, density * 0.75f);
            IgColorRemapEngine.withBypass(() -> {
                rim.setStyle(Paint.Style.STROKE);
                rim.setStrokeWidth(sw);
                rim.setColor(dark ? 0x40FFFFFF : 0x30FFFFFF);
            });
            if (kind == SHAPE_PATH) {
                c.drawPath((Path) a[0], rim);
            } else {
                float in = sw / 2f;
                c.drawRoundRect(box.left + in, box.top + in, box.right - in, box.bottom - in,
                        Math.max(0, rx - in), Math.max(0, ry - in), rim);
            }
        }

        /** Text drawn over the last glass fill: switch it to the readable colour when it isn't. */
        private static void text(XC_MethodHook.MethodHookParam p) {
            try {
                Canvas c = (Canvas) p.thisObject;
                // canvases are pooled: the same object with another size is another layer
                if (c != glassCanvas || c.getWidth() != glassW || c.getHeight() != glassH) return;
                Paint paint = null;
                float x = Float.NaN, y = Float.NaN;
                Object[] a = p.args;
                for (Object o : a) if (o instanceof Paint pp) paint = pp;
                // x, y are the two floats right before the Paint (or before "isRtl, Paint" for runs)
                for (int i = a.length - 1, found = 0; i >= 0 && found < 2; i--) {
                    if (a[i] instanceof Float f) {
                        if (found == 0) y = f; else x = f;
                        found++;
                    }
                }
                if (paint == null || Float.isNaN(x)) return;
                // where the text sits, in the coordinates the glass fill was drawn in
                c.getMatrix(probe);
                pt[0] = x;
                pt[1] = y;
                probe.mapPoints(pt);
                Matrix inv = new Matrix();
                if (!glassMatrix.invert(inv)) return;
                inv.mapPoints(pt);
                if (!glassBox.contains(pt[0], pt[1])) return;
                int cur = paint.getColor();
                if (Color.alpha(cur) < 0x40) return;
                double worst = glassOverAny ? worstContrastAny(cur | 0xFF000000, glassTint, glassAlpha)
                        : worstContrast(cur | 0xFF000000, glassTint, glassAlpha, dark);
                if (worst >= AA) return;
                int want = 0xFF000000 | (glassText & 0xFFFFFF);
                Paint tp = paint;
                textPaint = tp;
                textWas = cur;
                IgColorRemapEngine.withBypass(() -> tp.setColor(want));
                if (!loggedText) {
                    loggedText = true;
                    ModuleLog.line(TAG + String.format("text kept readable #%08X -> #%08X", cur, want));
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
