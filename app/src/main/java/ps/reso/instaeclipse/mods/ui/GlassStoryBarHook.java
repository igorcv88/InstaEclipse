package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass story reply bar (switch {@code glassStoryBar}): under a story, the outlined "Send
 * message" pill becomes a frosted glass capsule and the like / comment / share buttons sit on
 * glass, like Instagram on iOS. On your own story the Activity / Share / Highlight / Mention /
 * More buttons ({@code self_reel_item_toolbar_container}) each sit on a round glass drop.
 *
 * <p>The bar on IG 460 is {@code reel_item_toolbar_footer_container} &gt;
 * {@code viewer_reel_item_toolbar_container} with {@code message_composer_container} (the pill)
 * and {@code toolbar_buttons_container} (the buttons). It sits below the story media on the dark
 * page, or over the picture with full-screen stories. Nothing is sampled (a story video's
 * SurfaceView must never go into a blur): the glass is the {@link GlassLook#chatDrop} material with the Chats
 * surface's tint, glow, rim and shadow. Both are plain backgrounds, so they follow the bar's own
 * fades and slides and cost nothing per video frame. The row gets {@code clipChildren=false} so
 * the shadows aren't cut at the pill's edge. Everything is put back when the switch goes off.
 */
public final class GlassStoryBarHook {
    private static final String TAG = "(InstaEclipse | GlassStoryBar) ";
    private static final int MAX_BUTTONS = 8;

    private static final Set<View> watchedRoots = Collections.newSetFromMap(new WeakHashMap<>());
    /** Views given a glass background, with the background they had before (may be null). */
    private static final Map<View, Drawable> originals = new WeakHashMap<>();
    private static final Map<View, ColorStateList> originalTints = new WeakHashMap<>();
    /** Rows set to clipChildren=false, with their old value. */
    private static final Map<ViewGroup, Boolean> unclipped = new WeakHashMap<>();

    /** Space kept between the bar's glass and the sides of the screen. */
    private static final int SIDE_DP = 20;
    /** The outer margin Instagram gave the pill (start) and the buttons (end). */
    private static final Map<View, Integer> sides = new WeakHashMap<>();

    /** The glass reaches the edge of its row, a good 8dp nearer to the screen's edge than the bare icons were. */
    private static final Map<View, int[]> buttonPads = new WeakHashMap<>();
    /** The resize between two stories, by the buttons' container. */
    private static final Map<View, ReplyBarMotion> motions = new WeakHashMap<>();

    private static void keepSide(View v, boolean start) {
        if (!(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) return;
        float d = v.getResources().getDisplayMetrics().density;
        if (!start) {
            int extra = Math.round(6 * d);
            buttonPads.putIfAbsent(v, new int[]{v.getPaddingStart(), v.getPaddingEnd()});
            int[] pad = buttonPads.get(v);
            if (v.getPaddingStart() < pad[0] + extra || v.getPaddingEnd() < pad[1] + extra)
                v.setPaddingRelative(pad[0] + extra, v.getPaddingTop(), pad[1] + extra, v.getPaddingBottom());
        }
        int now = start ? lp.getMarginStart() : lp.getMarginEnd();
        int want = Math.round(SIDE_DP * d);
        if (now >= want) return;
        sides.put(v, now);
        if (start) lp.setMarginStart(want); else lp.setMarginEnd(want);
        v.setLayoutParams(lp);
    }

    private static int mediaId, rootId, pagerId, composerId, buttonsId, selfBarId;
    private static boolean idsResolved, loggedWatch, loggedMissing, loggedAttach;

    private GlassStoryBarHook() {}

    static boolean on() { return FeatureFlags.glassStoryBar && Build.VERSION.SDK_INT >= 31; }

    /** Called on every resume of the main activity (UIHookManager.setupHooks) and on live toggle. */
    public static void watchActivity(Activity a) {
        if (a == null || (!on() && originals.isEmpty())) return;
        try {
            ensureIds(a);
            if (rootId == 0 || composerId == 0) {
                if (!loggedMissing) {
                    loggedMissing = true;
                    ModuleLog.line(TAG + "❌ reel_viewer_root / message_composer_container id not found");
                }
                return;
            }
            View decor = a.getWindow() == null ? null : a.getWindow().getDecorView();
            if (decor == null) return;
            if (watchedRoots.add(decor)) {
                Watcher w = new Watcher(decor);
                decor.getViewTreeObserver().addOnGlobalLayoutListener(w::onLayout);
                // Instagram swaps the bar backgrounds without a layout pass (e.g. coming back
                // from your story's Activity sheet); put the glass back before that frame draws.
                decor.getViewTreeObserver().addOnPreDrawListener(w::onPreDraw);
                GlassLive.register(decor, w::onChange);
                if (!loggedWatch) {
                    loggedWatch = true;
                    ModuleLog.line(TAG + "✅ watching the story reply bar");
                }
            }
            if (on()) {
                View root = decor.findViewById(rootId);
                if (root != null && root.isShown()) scan(root);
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
        mediaId = res.getIdentifier("reel_viewer_media_container", "id", pkg);
        rootId = res.getIdentifier("reel_viewer_root", "id", pkg);
        pagerId = res.getIdentifier("view_pager", "id", pkg);
        composerId = res.getIdentifier("message_composer_container", "id", pkg);
        buttonsId = res.getIdentifier("toolbar_buttons_container", "id", pkg);
        selfBarId = res.getIdentifier("self_reel_item_toolbar_container", "id", pkg);
        idsResolved = true;
    }

    private static final class Watcher {
        private final WeakReference<View> decorRef;
        private WeakReference<View> rootRef = new WeakReference<>(null);
        private long lastSearch;

        Watcher(View decor) { decorRef = new WeakReference<>(decor); }

        void onLayout() {
            if (!on()) {
                if (!originals.isEmpty()) restoreAll();
                return;
            }
            lastSearch = 0;
            View root = root(0);
            if (root == null || !root.isShown()) return;
            scan(root);
            redrawMoved();
        }

        /**
         * Buttons that appeared, vanished, moved or faded in inside the row don't re-record the
         * row's background on their own (e.g. your own story's icons fading back in after the
         * Activity sheet closes).
         */
        private void redrawMoved() {
            for (View v : originals.keySet()) {
                if (v == null || !v.isShown()) continue;
                Drawable bg = v.getBackground();
                if ((bg instanceof PillGlass pg && pg.moved())
                        || (bg instanceof ButtonsGlass g && g.moved())
                        || (bg instanceof IconsGlass ig && ig.moved())) v.invalidate();
            }
        }

        boolean onPreDraw() {
            if (!on()) return true;
            try {
                if (scanOpening()) return false;
                // Closing your story's Activity sheet builds a new viewer: find it on the
                // first frames it draws, not up to half a second later.
                View r = root(40);
                if (r != null && r.isShown()) {
                    scan(r);
                    redrawMoved();
                }
            } catch (Throwable ignored) {}
            return true;
        }

        private int held;

        /** The page of the opening animation. True while it waits, not drawn yet, for the bar's new layout. */
        private boolean scanOpening() {
            boolean waits = false;
            java.util.List<View> pages = ps.reso.instaeclipse.mods.media.StoryOpening.pages(decorRef.get());
            for (View page : pages) {
                scanPage(page);
                waits |= page.isLayoutRequested();
            }
            if (pages.isEmpty()) held = 0;
            else redrawMoved();
            return waits && held++ < 2;
        }

        void onChange() {
            if (!on()) { restoreAll(); return; }
            View root = root();
            if (root != null && root.isShown()) scan(root);
            for (View v : originals.keySet()) if (v != null) v.invalidate();
        }

        private View root() { return root(500); }

        private View root(long minGap) {
            View r = rootRef.get();
            if (r != null && r.isAttachedToWindow()) return r;
            long now = SystemClock.uptimeMillis();
            if (now - lastSearch < minGap) return null;
            lastSearch = now;
            View decor = decorRef.get();
            r = decor == null ? null : decor.findViewById(rootId);
            rootRef = new WeakReference<>(r);
            return r;
        }
    }

    /** Each story page of the viewer's pager has its own bar; fall back to the first one. */
    private static void scan(View root) {
        View pager = pagerId == 0 ? null : root.findViewById(pagerId);
        if (pager instanceof ViewGroup vp && vp.getChildCount() > 0) {
            for (int i = 0; i < vp.getChildCount(); i++) {
                View page = vp.getChildAt(i);
                if (page != null && page.getVisibility() == View.VISIBLE) scanPage(page);
            }
        } else {
            scanPage(root);
        }
    }

    private static void scanPage(View page) {
        View media = mediaId == 0 ? null : page.findViewById(mediaId);
        View pill = page.findViewById(composerId);
        if (pill != null && pill.getVisibility() == View.VISIBLE && pill.getWidth() > 0 && pill.getHeight() > 0) {
            attach(pill, true);
            if (pill.getBackground() instanceof PillGlass glass) glass.bind(media);
            keepSide(pill, true);
        }
        View buttons = buttonsId == 0 ? null : page.findViewById(buttonsId);
        if (buttons instanceof ViewGroup && buttons.getVisibility() == View.VISIBLE && buttons.getWidth() > 0) {
            attach(buttons, false);
            if (buttons.getBackground() instanceof ButtonsGlass glass) glass.bind(media);
            keepSide(buttons, false);
        }
        followResize(page, pill, buttons);
        // Your own story: Activity / Share / Highlight / Mention / More, each on a glass drop.
        View self = selfBarId == 0 ? null : page.findViewById(selfBarId);
        if (self instanceof ViewGroup && self.getVisibility() == View.VISIBLE && self.getWidth() > 0) {
            attachIcons(self);
            if (self.getBackground() instanceof IconsGlass glass) glass.bind(media);
        }
    }

    private static void followResize(View page, View pill, View buttons) {
        if (!(buttons instanceof ViewGroup group)) return;
        ReplyBarMotion motion = motions.get(buttons);
        boolean shown = pill != null && pill.getVisibility() == View.VISIBLE && pill.getWidth() > 0
                && buttons.getVisibility() == View.VISIBLE && buttons.getWidth() > 0;
        if (!shown || !(pill.getBackground() instanceof PillGlass end)
                || !(buttons.getBackground() instanceof ButtonsGlass glass)) {
            if (motion != null) motion.forget();
            return;
        }
        if (motion == null) motions.put(buttons, motion = new ReplyBarMotion());
        end.motion = glass.motion = motion;
        motion.update(page, pill, group, glass.atRest());
    }

    private static void attachIcons(View v) {
        Drawable bg = v.getBackground();
        if (bg instanceof IconsGlass) return;
        boolean known = originals.containsKey(v);
        Drawable original = known ? originals.get(v) : bg;
        if (bg != null && bg != original) original = bg;
        originals.put(v, original);
        if (v.getParent() instanceof ViewGroup row && !unclipped.containsKey(row)) {
            unclipped.put(row, row.getClipChildren());
            row.setClipChildren(false);
        }
        v.setBackground(new IconsGlass(v, original));
        if (!known) ModuleLog.line(TAG + "glass on your own story bar (" + v.getWidth() + "x" + v.getHeight() + ")");
    }

    /** True when your own story's bar is showing next to this row (it replaces the like button). */
    private static boolean selfBarShown(View buttons) {
        if (selfBarId == 0) return false;
        // The two bars are siblings a few levels down the same toolbar.
        android.view.ViewParent p = buttons.getParent();
        for (int up = 0; up < 4 && p instanceof ViewGroup g; up++, p = g.getParent()) {
            View self = g.findViewById(selfBarId);
            if (self != null) return self.isShown() && self.getWidth() > 0;
        }
        return false;
    }

    private static void attach(View v, boolean pill) {
        Drawable bg = v.getBackground();
        if (bg instanceof PillGlass || bg instanceof ButtonsGlass) return;
        Drawable original = originals.containsKey(v) ? originals.get(v) : bg;
        // Instagram set a new background since: that one is the stock look now.
        if (bg != null && bg != original) original = bg;
        originals.put(v, original);
        // A tint on the stock outline would tint the glass too.
        ColorStateList tint = v.getBackgroundTintList();
        if (tint != null) {
            if (!originalTints.containsKey(v)) originalTints.put(v, tint);
            v.setBackgroundTintList(null);
        }
        if (v.getParent() instanceof ViewGroup row && !unclipped.containsKey(row)) {
            unclipped.put(row, row.getClipChildren());
            row.setClipChildren(false);
        }
        v.setBackground(pill ? new PillGlass(v) : new ButtonsGlass(v, original));
        if (!loggedAttach) {
            loggedAttach = true;
            ModuleLog.line(TAG + "glass on the story " + (pill ? "reply pill" : "buttons")
                    + " (" + v.getWidth() + "x" + v.getHeight() + ")");
        }
    }

    private static void restoreAll() {
        for (Map.Entry<View, Drawable> e : new ArrayList<>(originals.entrySet())) {
            View v = e.getKey();
            if (v == null) continue;
            Drawable bg = v.getBackground();
            if (bg instanceof PillGlass || bg instanceof ButtonsGlass || bg instanceof IconsGlass) v.setBackground(e.getValue());
        }
        originals.clear();
        for (Map.Entry<View, Integer> e : new ArrayList<>(sides.entrySet())) {
            View v = e.getKey();
            if (v == null || !(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) continue;
            if (v.getId() == composerId) lp.setMarginStart(e.getValue()); else lp.setMarginEnd(e.getValue());
            v.setLayoutParams(lp);
        }
        sides.clear();
        for (Map.Entry<View, int[]> e : buttonPads.entrySet()) {
            View v = e.getKey();
            v.setPaddingRelative(e.getValue()[0], v.getPaddingTop(), e.getValue()[1], v.getPaddingBottom());
        }
        buttonPads.clear();
        for (ReplyBarMotion motion : motions.values()) if (motion != null) motion.forget();
        motions.clear();
        for (Map.Entry<View, ColorStateList> e : new ArrayList<>(originalTints.entrySet())) {
            View v = e.getKey();
            if (v != null && v.getBackgroundTintList() == null) v.setBackgroundTintList(e.getValue());
        }
        originalTints.clear();
        for (Map.Entry<ViewGroup, Boolean> e : new ArrayList<>(unclipped.entrySet())) {
            ViewGroup g = e.getKey();
            if (g != null && Boolean.TRUE.equals(e.getValue())) g.setClipChildren(true);
        }
        unclipped.clear();
    }

    /** Story bar inherits the navigation bar's liquid glass settings with soft blur and subtle lens. */
    private static final float STORY_BLUR_SCALE = 0.75f;
    private static final long VIDEO_BLUR_MS = 15L;

    static GlassConfig.Params params() { return GlassConfig.resolve(GlassConfig.Surface.NAV_BAR); }

    private static boolean hasSurfaceView(View view) {
        if (view instanceof android.view.SurfaceView) return true;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View ch = group.getChildAt(i);
                if (ch != null && ch.getVisibility() == View.VISIBLE && hasSurfaceView(ch)) return true;
            }
        }
        return false;
    }

    /** True when any visible view inside the story media tree was invalidated for this frame. */
    private static boolean hasDirty(View v, int depth) {
        if (v == null || depth > 8 || v.getVisibility() != View.VISIBLE) return false;
        if (v.isDirty()) return true;
        if (v instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasDirty(g.getChildAt(i), depth + 1)) return true;
            }
        }
        return false;
    }

    /** Lightweight fingerprint of the story media tree to detect same-page story swaps immediately. */
    private static int mediaFingerprint(View v, int depth) {
        if (v == null || depth > 8) return 0;
        int vis = v.getVisibility();
        if (vis != View.VISIBLE) return vis;
        int h = vis * 31 + Math.round(v.getAlpha() * 255f);
        h = h * 31 + System.identityHashCode(v.getBackground());
        if (v instanceof android.widget.ImageView iv) {
            Drawable d = iv.getDrawable();
            h = h * 31 + System.identityHashCode(d);
            if (d instanceof android.graphics.drawable.BitmapDrawable bd) {
                h = h * 31 + System.identityHashCode(bd.getBitmap());
            }
        }
        if (v instanceof ViewGroup g) {
            int n = g.getChildCount();
            h = h * 31 + n;
            for (int i = 0; i < n; i++) {
                h = h * 31 + mediaFingerprint(g.getChildAt(i), depth + 1);
            }
        }
        return h;
    }

    /**
     * Live hardware backdrop + reduced blur + navigation-bar {@link GlassLens} refraction for a
     * single story bar capsule or button drop. Samples both photos (synchronously on the exact
     * frame the media tree invalidates) and live {@code TextureView} videos, and falls back
     * cleanly if a {@code SurfaceView} is behind the bar.
     */
    static final class StoryLensBackdrop {
        private Object clipNode, blurNode, lensShader;
        private int effectKey;
        private long lastGeo = Long.MIN_VALUE;
        private long lastRecordMs;
        private int lastHostX = Integer.MIN_VALUE, lastHostY = Integer.MIN_VALUE;
        private int lastMediaX = Integer.MIN_VALUE, lastMediaY = Integer.MIN_VALUE;
        private int lastScrollX = Integer.MIN_VALUE, lastScrollY = Integer.MIN_VALUE;
        private int lastMediaSig;
        private float lastMsx = Float.NaN, lastMsy = Float.NaN;
        private boolean sawVideo;
        private boolean dirtyPending;
        private final int[] hostLoc = new int[2];
        private final int[] mediaLoc = new int[2];
        private final android.graphics.Outline outline = new android.graphics.Outline();

        void reset() {
            lastGeo = Long.MIN_VALUE;
            lastHostX = Integer.MIN_VALUE;
            lastHostY = Integer.MIN_VALUE;
            lastMediaX = Integer.MIN_VALUE;
            lastMediaY = Integer.MIN_VALUE;
            lastScrollX = Integer.MIN_VALUE;
            lastScrollY = Integer.MIN_VALUE;
            lastMediaSig = 0;
            lastMsx = Float.NaN;
            lastMsy = Float.NaN;
            sawVideo = false;
            dirtyPending = true;
        }

        boolean moved(View host, View media) {
            if (host == null || media == null || !media.isShown()) return false;
            host.getLocationInWindow(hostLoc);
            media.getLocationInWindow(mediaLoc);
            if (hostLoc[0] != lastHostX || hostLoc[1] != lastHostY
                    || mediaLoc[0] != lastMediaX || mediaLoc[1] != lastMediaY
                    || media.getScrollX() != lastScrollX || media.getScrollY() != lastScrollY
                    || media.getScaleX() != lastMsx || media.getScaleY() != lastMsy
                    || mediaFingerprint(media, 0) != lastMediaSig) {
                dirtyPending = true;
                return true;
            }
            if (!sawVideo && hasDirty(media, 0)) {
                dirtyPending = true;
                return true;
            }
            return false;
        }

        @android.annotation.TargetApi(31)
        boolean draw(Canvas c, View host, View media, float left, float top, float width, float height,
                     float radius, float density, GlassConfig.Params p) {
            return draw(c, host, media, left, top, width, height, radius, density, p, 0, 0);
        }

        @android.annotation.TargetApi(31)
        boolean draw(Canvas c, View host, View media, float left, float top, float width, float height,
                     float radius, float density, GlassConfig.Params p, int offsetX, int offsetY) {
            if (Build.VERSION.SDK_INT < 31 || host == null || media == null || !media.isShown()
                    || !c.isHardwareAccelerated() || p == null || p.style == GlassConfig.Style.SOLID
                    || !GlassLook.needsBackdrop(p) || GlassTopBarHook.inside(host, media)
                    || hasSurfaceView(media)) {
                return false;
            }
            int l = Math.round(left), t = Math.round(top);
            int w = Math.round(width), h = Math.round(height);
            if (w <= 0 || h <= 0) return false;

            if (clipNode == null) {
                clipNode = new android.graphics.RenderNode("ie_story_clip");
                blurNode = new android.graphics.RenderNode("ie_story_blur");
            }
            android.graphics.RenderNode clip = (android.graphics.RenderNode) clipNode;
            android.graphics.RenderNode blur = (android.graphics.RenderNode) blurNode;
            boolean lens = GlassLook.usesLens(p);
            int m = (lens || p.blur > 0) ? Math.round(GlassLook.MARGIN_DP * density) : 0;
            int wash = GlassLook.wash(GlassLook.VIDEO_MATERIAL, true, p, 0, 0f);
            int key = (p.effectFingerprint() * 31) ^ (lens ? 1 : 0);
            boolean moved = false;
            if (lens) {
                try {
                    if (lensShader == null) lensShader = GlassLook.newLens();
                    float r = Math.min(radius, Math.min(w, h) / 2f);
                    GlassLens.Look look = GlassLens.look(p, w, h, r, density, wash, false);
                    look.band *= 0.85f;
                    look.shift *= 0.70f;
                    look.dispersion *= 0.30f;
                    look.core *= 0.65f;
                    moved = GlassLens.set(lensShader, m, m, w, h, new float[]{r, r, r, r}, look);
                } catch (Throwable err) {
                    GlassLook.broken = true;
                    ModuleLog.error(TAG + "⚠️ story lens: " + err);
                    return false;
                }
            }
            if (key != effectKey || moved) {
                android.graphics.RenderEffect fx;
                try {
                    float blurPx = p.blurDp() * density * STORY_BLUR_SCALE;
                    fx = GlassLook.effect(blurPx, p, lens ? lensShader : null);
                } catch (Throwable err) {
                    GlassLook.broken = true;
                    ModuleLog.error(TAG + "⚠️ story lens fx: " + err);
                    return false;
                }
                blur.setRenderEffect(fx);
                effectKey = key;
            }

            host.getLocationInWindow(hostLoc);
            media.getLocationInWindow(mediaLoc);
            float msx = media.getScaleX(), msy = media.getScaleY();
            int sx = media.getScrollX(), sy = media.getScrollY();
            int mediaSig = mediaFingerprint(media, 0);
            int winX = hostLoc[0] + l + offsetX;
            int winY = hostLoc[1] + t + offsetY;
            long geo = GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(
                    GlassLook.Pace.mix(key, w), h), winX - mediaLoc[0]), winY - mediaLoc[1]);
            geo = GlassLook.Pace.mix(GlassLook.Pace.mix(geo, msx * 31f + msy), radius);
            geo = GlassLook.Pace.mix(GlassLook.Pace.mix(geo, sx), sy);
            geo = GlassLook.Pace.mix(geo, mediaSig);
            long now = SystemClock.uptimeMillis();
            boolean hasList = blur.hasDisplayList() && clip.hasDisplayList();
            boolean geoChanged = geo != lastGeo;
            boolean needRecord = !hasList || moved || geoChanged || dirtyPending
                    || (sawVideo && now - lastRecordMs >= VIDEO_BLUR_MS);

            if (needRecord) {
                int bw = w + 2 * m, bh = h + 2 * m;
                blur.setPosition(0, 0, bw, bh);
                GlassLook.sawTextureVideo = false;
                android.graphics.RecordingCanvas rc = blur.beginRecording(bw, bh);
                try {
                    rc.drawColor(0xFF101010);
                    rc.translate(m + (mediaLoc[0] - winX), m + (mediaLoc[1] - winY));
                    if (msx != 1f || msy != 1f) rc.scale(msx, msy);
                    if (sx != 0 || sy != 0) rc.translate(-sx, -sy);
                    GlassLook.drawSkippingVideo(rc, media);
                } finally {
                    blur.endRecording();
                }
                sawVideo = GlassLook.sawTextureVideo;
                GlassLook.sawTextureVideo = false;
                dirtyPending = false;

                clip.setPosition(l, t, l + w, t + h);
                outline.setRoundRect(0, 0, w, h, Math.min(radius, Math.min(w, h) / 2f));
                clip.setOutline(outline);
                clip.setClipToOutline(true);
                android.graphics.RecordingCanvas cc = clip.beginRecording(w, h);
                try {
                    if (m != 0) cc.translate(-m, -m);
                    cc.drawRenderNode(blur);
                } finally {
                    clip.endRecording();
                }
                lastGeo = geo;
                lastRecordMs = now;
                lastHostX = hostLoc[0];
                lastHostY = hostLoc[1];
                lastMediaX = mediaLoc[0];
                lastMediaY = mediaLoc[1];
                lastScrollX = sx;
                lastScrollY = sy;
                lastMediaSig = mediaSig;
                lastMsx = msx;
                lastMsy = msy;
            }
            c.drawRenderNode(clip);
            if (sawVideo) host.postInvalidateOnAnimation();
            return true;
        }
    }

    /** Draws a consistent frosted fallback when live video/photo sampling is unavailable (e.g. SurfaceView). */
    static void drawFallback(Canvas c, RectF rect, float radius, float density, GlassConfig.Params p) {
        GlassLook.videoFrost(c, rect, radius, density, p);
        GlassLook.chatDrop(c, rect, radius, density, true, GlassLook.VIDEO_MATERIAL, p);
    }

    /** Draws live lens refraction when possible, or the frosted fallback when over a SurfaceView. */
    static void drawGlassPiece(Canvas c, View host, View media, StoryLensBackdrop backdrop,
                               RectF rect, float radius, float density, GlassConfig.Params p) {
        drawGlassPiece(c, host, media, backdrop, rect, radius, density, p, 0, 0);
    }

    static void drawGlassPiece(Canvas c, View host, View media, StoryLensBackdrop backdrop,
                               RectF rect, float radius, float density, GlassConfig.Params p,
                               int offsetX, int offsetY) {
        boolean refracted = false;
        try {
            refracted = backdrop.draw(c, host, media, rect.left, rect.top, rect.width(), rect.height(),
                    radius, density, p, offsetX, offsetY);
        } catch (RuntimeException ignored) {}
        if (!refracted) {
            drawFallback(c, rect, radius, density, p);
        } else if (!GlassLook.usesLens(p)) {
            GlassLook.chatDrop(c, rect, radius, density, true, GlassLook.VIDEO_MATERIAL, p);
        }
    }

    /** The reply pill: a liquid-glass capsule with live refraction over photos and videos. */
    private static final class PillGlass extends Drawable {
        private final float density;
        private final RectF rect = new RectF();
        private final WeakReference<View> hostRef;
        private WeakReference<View> mediaRef = new WeakReference<>(null);
        private final StoryLensBackdrop backdrop = new StoryLensBackdrop();
        private ReplyBarMotion motion;

        PillGlass(View host) {
            hostRef = new WeakReference<>(host);
            density = host.getResources().getDisplayMetrics().density;
        }

        void bind(View media) {
            if (mediaRef.get() == media) return;
            mediaRef = new WeakReference<>(media);
            backdrop.reset();
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (!on() || b.isEmpty()) return;
            try {
                rect.set(b);
                if (motion != null) rect.right = Math.max(rect.left + rect.height(), rect.right + motion.pillShift());
                drawGlassPiece(c, hostRef.get(), mediaRef.get(), backdrop, rect, rect.height() / 2f, density, params());
            } catch (Throwable ignored) {}
        }

        boolean moved() {
            View v = hostRef.get();
            return v != null && backdrop.moved(v, mediaRef.get());
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * The buttons beside the pill: a round liquid-glass drop under each button when they stand
     * apart, or one capsule around them when they sit side by side, with live refraction over
     * photos and videos.
     */
    private static final class ButtonsGlass extends DrawableWrapper {
        private final WeakReference<View> host;
        private WeakReference<View> mediaRef = new WeakReference<>(null);
        private final float density;
        private final float[] cx = new float[MAX_BUTTONS], cy = new float[MAX_BUTTONS];
        private final StoryLensBackdrop capsuleBackdrop = new StoryLensBackdrop();
        private final StoryLensBackdrop[] dropBackdrops = new StoryLensBackdrop[MAX_BUTTONS];
        private final RectF rect = new RectF();
        private ReplyBarMotion motion;
        private int count;
        private boolean lastCapsule;
        private float drawnSig = Float.NaN;

        ButtonsGlass(View host, Drawable original) {
            super(original);
            this.host = new WeakReference<>(host);
            this.density = host.getResources().getDisplayMetrics().density;
        }

        void bind(View media) {
            if (mediaRef.get() == media) return;
            mediaRef = new WeakReference<>(media);
            capsuleBackdrop.reset();
            for (StoryLensBackdrop b : dropBackdrops) if (b != null) b.reset();
            invalidateSelf();
        }

        private StoryLensBackdrop dropBackdrop(int i) {
            StoryLensBackdrop b = dropBackdrops[i];
            if (b == null) dropBackdrops[i] = b = new StoryLensBackdrop();
            return b;
        }

        @Override
        public void draw(Canvas c) {
            if (getDrawable() != null) super.draw(c);
            View v = host.get();
            if (v == null || !on()) return;
            try {
                drawnSig = sig(v);
                if (selfBarShown(v)) return;
                if (count == 0) return;
                float d = Math.min(v.getHeight(), 52f * density);
                if (d < 24f * density) return;
                GlassConfig.Params p = params();
                View media = mediaRef.get();
                boolean moving = motion != null && motion.glassAt(rested(v, rect, d));
                if (moving || capsule(rect, d)) {
                    lastCapsule = true;
                    drawGlassPiece(c, v, media, capsuleBackdrop, rect, d / 2f, density, p);
                } else {
                    lastCapsule = false;
                    for (int i = 0; i < count; i++) {
                        rect.set(cx[i] - d / 2f, cy[i] - d / 2f, cx[i] + d / 2f, cy[i] + d / 2f);
                        drawGlassPiece(c, v, media, dropBackdrop(i), rect, d / 2f, density, p);
                    }
                }
            } catch (Throwable ignored) {}
        }

        /** One shape around all buttons, or false when they stand apart and each has its own. */
        private boolean capsule(RectF out, float d) {
            float gap = Float.MAX_VALUE;
            for (int i = 1; i < count; i++) gap = Math.min(gap, cx[i] - cx[i - 1]);
            if (count < 2 || gap >= d + 6f * density) return false;
            around(out, d, gap);
            return true;
        }

        private void around(RectF out, float d, float gap) {
            float mid = 0f;
            for (int i = 0; i < count; i++) mid += cy[i];
            mid /= count;
            float half = Math.max((cx[count - 1] - cx[0] + gap) / 2f, d / 2f);
            float centre = (cx[0] + cx[count - 1]) / 2f;
            out.set(centre - half, mid - d / 2f, centre + half, mid + d / 2f);
        }

        /** The shape the resize ends in, without the buttons' own movement; empty when it isn't one. */
        private RectF rested(View v, RectF out, float d) {
            locate(v, false);
            if (count == 1) around(out, d, 0f);
            else if (count == 0 || !capsule(out, d)) out.setEmpty();
            locate(v, true);
            return out;
        }

        /** {@link #rested} for the resize to start from, or null when there is no single shape. */
        RectF atRest() {
            View v = host.get();
            float d = v == null ? 0f : Math.min(v.getHeight(), 52f * density);
            if (d < 24f * density || selfBarShown(v)) return null;
            RectF out = rested(v, new RectF(), d);
            return out.isEmpty() ? null : out;
        }

        private float locate(View v) { return locate(v, true); }

        /** Centres of the shown buttons, left to right; returns a signature of where they are. */
        private float locate(View v, boolean moved) {
            count = 0;
            if (v instanceof ViewGroup g) {
                for (int i = 0; i < g.getChildCount() && count < MAX_BUTTONS; i++) {
                    View ch = g.getChildAt(i);
                    if (ch instanceof ViewStub || ch.getVisibility() != View.VISIBLE
                            || ch.getWidth() <= 0 || ch.getHeight() <= 0) continue;
                    float x = ch.getLeft() + (moved ? ch.getTranslationX() : 0f) + ch.getWidth() / 2f;
                    float y = ch.getTop() + ch.getTranslationY() + ch.getHeight() / 2f;
                    int k = count;
                    while (k > 0 && cx[k - 1] > x) { cx[k] = cx[k - 1]; cy[k] = cy[k - 1]; k--; }
                    cx[k] = x;
                    cy[k] = y;
                    count++;
                }
            }
            float sig = count * 7919f + v.getWidth() * 3f + v.getHeight();
            for (int i = 0; i < count; i++) sig = sig * 1.0001f + cx[i] * 31f + cy[i];
            return sig;
        }

        /** Where the buttons are, and whether your own story's bar hides them. */
        private float sig(View v) { return locate(v) + (selfBarShown(v) ? 0.5f : 0f); }

        /** True when the buttons or the story backdrop moved since the glass was last drawn. */
        boolean moved() {
            View v = host.get();
            if (v == null) return false;
            if (sig(v) != drawnSig) return true;
            if (selfBarShown(v) || count == 0) return false;
            View media = mediaRef.get();
            if (lastCapsule) return capsuleBackdrop.moved(v, media);
            for (int i = 0; i < count; i++) {
                StoryLensBackdrop b = dropBackdrops[i];
                if (b != null && b.moved(v, media)) return true;
            }
            return false;
        }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Your own story's bar: a round liquid-glass drop behind every button's icon with live
     * refraction over photos and videos.
     */
    private static final class IconsGlass extends DrawableWrapper {
        private final WeakReference<View> host;
        private WeakReference<View> mediaRef = new WeakReference<>(null);
        private final float density;
        private final float[] cx = new float[MAX_BUTTONS], cy = new float[MAX_BUTTONS], ca = new float[MAX_BUTTONS];
        private final StoryLensBackdrop[] dropBackdrops = new StoryLensBackdrop[MAX_BUTTONS];
        private final RectF rect = new RectF();
        private int count;
        private float size;
        private float drawnSig = Float.NaN;

        IconsGlass(View host, Drawable original) {
            super(original);
            this.host = new WeakReference<>(host);
            this.density = host.getResources().getDisplayMetrics().density;
        }

        void bind(View media) {
            if (mediaRef.get() == media) return;
            mediaRef = new WeakReference<>(media);
            for (StoryLensBackdrop b : dropBackdrops) if (b != null) b.reset();
            invalidateSelf();
        }

        private StoryLensBackdrop dropBackdrop(int i) {
            StoryLensBackdrop b = dropBackdrops[i];
            if (b == null) dropBackdrops[i] = b = new StoryLensBackdrop();
            return b;
        }

        @Override
        public void draw(Canvas c) {
            if (getDrawable() != null) super.draw(c);
            View v = host.get();
            if (v == null || !on()) return;
            try {
                drawnSig = locate(v);
                if (count == 0) return;
                float d = Math.min(size, 52f * density);
                if (d < 24f * density) return;
                GlassConfig.Params p = params();
                View media = mediaRef.get();
                for (int i = 0; i < count; i++) {
                    rect.set(cx[i] - d / 2f, cy[i] - d / 2f, cx[i] + d / 2f, cy[i] + d / 2f);
                    if (ca[i] < 0.99f) {
                        int save = c.saveLayerAlpha(rect.left - d / 2f, rect.top - d / 2f,
                                rect.right + d / 2f, rect.bottom + d / 2f, Math.round(ca[i] * 255f));
                        drawGlassPiece(c, v, media, dropBackdrop(i), rect, d / 2f, density, p);
                        c.restoreToCount(save);
                    } else {
                        drawGlassPiece(c, v, media, dropBackdrop(i), rect, d / 2f, density, p);
                    }
                }
            } catch (Throwable ignored) {}
        }

        private float locate(View v) {
            count = 0;
            size = Float.MAX_VALUE;
            if (v instanceof ViewGroup g) collect(g, 0f, 0f, 1f);
            if (count == 0) size = 0f;
            float sig = count * 7919f + v.getWidth() * 3f + v.getHeight();
            for (int i = 0; i < count; i++) sig = sig * 1.0001f + cx[i] * 31f + cy[i] + Math.round(ca[i] * 20f) * 0.01f;
            return sig;
        }

        /** Shown icons (ImageViews of 24dp or more) below g, in the bar's coordinates. */
        private void collect(ViewGroup g, float ox, float oy, float alpha) {
            for (int i = 0; i < g.getChildCount() && count < MAX_BUTTONS; i++) {
                View ch = g.getChildAt(i);
                if (ch instanceof ViewStub || ch.getVisibility() != View.VISIBLE
                        || ch.getWidth() <= 0 || ch.getHeight() <= 0 || ch.getAlpha() <= 0f) continue;
                float x = ox + ch.getLeft() + ch.getTranslationX();
                float y = oy + ch.getTop() + ch.getTranslationY();
                float a = alpha * Math.min(1f, ch.getAlpha());
                if (ch instanceof ViewGroup cg) {
                    collect(cg, x, y, a);
                } else if (ch instanceof android.widget.ImageView && ch.getHeight() >= 24f * density) {
                    cx[count] = x + ch.getWidth() / 2f;
                    cy[count] = y + ch.getHeight() / 2f;
                    ca[count] = a;
                    size = Math.min(size, Math.min(ch.getWidth(), ch.getHeight()));
                    count++;
                }
            }
        }

        boolean moved() {
            View v = host.get();
            if (v == null) return false;
            if (locate(v) != drawnSig) return true;
            View media = mediaRef.get();
            for (int i = 0; i < count; i++) {
                StoryLensBackdrop b = dropBackdrops[i];
                if (b != null && b.moved(v, media)) return true;
            }
            return false;
        }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
