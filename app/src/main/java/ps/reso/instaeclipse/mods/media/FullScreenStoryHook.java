package ps.reso.instaeclipse.mods.media;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.utils.feature.FeatureCatalog;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;
import ps.reso.instaeclipse.utils.ui.ResIds;

/** Preserve the complete frame and sticker coordinates. Extend only the chrome on tall screens. */
public final class FullScreenStoryHook {
    static final String KEY = "full_screen_stories";
    private static final String TAG = "(InstaEclipse | FullScreenStory) ";
    /** Beyond this the screen is not a phone held upright, and too much of the story would go. */
    static final float MAX_SCALE = 1.4f;

    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<View, float[]> scaled = new WeakHashMap<>();
    /** Views whose clipping or background was changed, with what they had. */
    private static final Map<ViewGroup, boolean[]> unclipped = new WeakHashMap<>();
    private static final Map<View, Drawable> blackBars = new WeakHashMap<>();
    private static final Map<View, Boolean> clippedPages = new WeakHashMap<>();
    private static Method cornerRadius;
    private static String last = "no story yet";

    private FullScreenStoryHook() {}

    static boolean on() { return FeatureCatalog.on(KEY); }

    public static String status() { return (on() ? "on" : "off") + ", " + last; }

    /** Called on every resume of an activity that can show stories. */
    public static void watchActivity(Activity a) {
        View decor = a == null || a.getWindow() == null ? null : a.getWindow().getDecorView();
        if (decor == null || !watched.add(decor)) return;
        dirty.add(decor);
        decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> dirty.add(decor));
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                frame(decor);
            } catch (Throwable t) {
                last = "error " + t;
                ModuleLog.error(TAG + "⚠️ " + t);
            }
            return true;
        });
        FeatureStatusTracker.setHooked("FullScreenStories");
    }

    private static View find(View in, String name) {
        int id = ResIds.id(in.getContext(), name);
        return id == 0 ? null : in.findViewById(id);
    }

    private static final Map<View, java.lang.ref.WeakReference<View>> ROOTS = new WeakHashMap<>();


    private static final Set<View> dirty = Collections.newSetFromMap(new WeakHashMap<>());

    private static void frame(View decor) {
        if (!on()) {
            if (!lifted.isEmpty() || !scaled.isEmpty() || !clippedPages.isEmpty() || !unclipped.isEmpty() || !blackBars.isEmpty()) restore();
            return;
        }
        java.lang.ref.WeakReference<View> known = ROOTS.get(decor);
        View root = known == null ? null : known.get();
        if (root == null || !root.isAttachedToWindow()) {
            if (root == null && known != null && !dirty.remove(decor)) return;
            root = find(decor, "reel_viewer_root");
            ROOTS.put(decor, new java.lang.ref.WeakReference<>(root));
        }
        if (root == null || !root.isShown()) return;
        View pager = find(root, "view_pager");
        if (pager instanceof ViewGroup g && g.getChildCount() > 0) {
            for (int i = 0; i < g.getChildCount(); i++) apply(decor, g.getChildAt(i));
        } else {
            apply(decor, root);
        }
    }

    /** Scale that makes a {@code w x h} box cover the window, or 1 when it already does or should be left alone. */
    static float cover(int w, int h, int winW, int winH) {
        if (w <= 0 || h <= 0 || winW <= 0 || winH <= winW) return 1f;
        float s = Math.max((float) winW / w, (float) winH / h);
        return s > 1.001f && s <= MAX_SCALE ? s : 1f;
    }

    static float fitScale(int w, int h, int winW, int winH) {
        if (w <= 0 || h <= 0 || winW <= 0 || winH <= winW) return 1f;
        return Math.min(cover(w, h, winW, winH), Math.min((float) winW / w, (float) winH / h));
    }

    private static final Map<View, Float> lifted = new WeakHashMap<>();
    private static final Map<View, Float> raisedZ = new WeakHashMap<>();

    static int toolbarOffset(int mediaBottom, int barBottom, int inset) {
        return Math.min(0, mediaBottom - inset - barBottom);
    }

    private static boolean containsDescendant(View ancestor, View target) {
        for (View v = target; v != null; v = v.getParent() instanceof View p ? p : null) {
            if (v == ancestor) return true;
        }
        return false;
    }

    private static View toolbarHost(View controls, View page, View media) {
        int groupId = ResIds.id(controls.getContext(), "reel_view_group");
        View host = controls;
        for (View p = controls.getParent() instanceof View parent ? parent : null;
             p != null && p != page;
             p = p.getParent() instanceof View parent ? parent : null) {
            if (groupId != 0 && p.getId() == groupId) break;
            if (containsDescendant(p, media)) break;
            host = p;
        }
        return host;
    }

    private static void overlayToolbar(View page, View media, View box) {
        View controls = find(page, "viewer_reel_item_toolbar_container");
        if (controls == null || !controls.isShown() || controls.getHeight() <= 0) {
            controls = find(page, "self_reel_item_toolbar_container");
        }
        if (controls == null || !controls.isShown() || controls.getHeight() <= 0) return;
        View bar = toolbarHost(controls, page, media);
        for (ViewGroup g = bar.getParent() instanceof ViewGroup p ? p : null;
             g != null;
             g = g.getParent() instanceof ViewGroup p ? p : null) {
            unclip(g);
            if (g == page) break;
        }
        android.view.WindowInsets insets = bar.getRootWindowInsets();
        boolean typing = android.os.Build.VERSION.SDK_INT >= 30 && insets != null
                && insets.isVisible(android.view.WindowInsets.Type.ime());
        int bottom = layoutTop(media, page) + media.getHeight();
        int offset = typing ? 0 : toolbarOffset(bottom, layoutTop(controls, page) + controls.getHeight(),
                Math.round(8 * media.getResources().getDisplayMetrics().density));
        if (-offset > media.getHeight() / 3) offset = 0;
        float previous = lifted.getOrDefault(bar, 0f);
        if (bar.getTranslationY() != previous && bar.getTranslationY() != 0f) return;
        if (offset != previous || bar.getTranslationY() != offset) {
            bar.setTranslationY(offset);
            lifted.put(bar, (float) offset);
        }
        if (offset < 0 && box != null) {
            float wantZ = box.getZ() + 1f;
            if (bar.getZ() < wantZ) {
                raisedZ.putIfAbsent(bar, bar.getTranslationZ());
                bar.setTranslationZ(bar.getTranslationZ() + (wantZ - bar.getZ()));
            }
        }
    }

    private static void apply(View decor, View page) {
        View media = find(page, "reel_viewer_media_container");
        View box = find(page, "reel_viewer_media_layout");
        if (media == null || !(box instanceof ViewGroup) || !media.isLaidOut() || !box.isLaidOut()) return;
        int winH = decor.getHeight();
        int top = -layoutTop(page, decor); // the window's top edge, seen from the page
        if (winH <= page.getWidth() || page.getWidth() <= 0 || media.getWidth() <= 0 || media.getHeight() <= 0) return;
        float s = fitScale(media.getWidth(), media.getHeight(), page.getWidth(), winH);
        for (ViewGroup g = (ViewGroup) box; g != null; g = g.getParent() instanceof ViewGroup p ? p : null) {
            unclip(g);
            if (g == decor) break;
        }
        noCorners(box);
        float x = page.getWidth() / 2f, y = top + winH / 2f;
        // Keep native positioning when already at full width, including during the opening animation.
        if (s != 1f || scaled.containsKey(media)) {
            fit(media, page, s, x, y);
            fit(find(page, "reel_sticker_overlay_container"), page, s, x, y);
        }
        int boxTop = layoutTop(box, page);
        // Instagram's soft shadows behind the header and the reply bar follow the picture's new edges.
        stretch(find(page, "reel_viewer_top_shadow"), boxTop - top, true);
        stretch(find(page, "reel_viewer_bottom_shadow"), top + winH - boxTop - box.getHeight(), false);
        Rect clip = new Rect(0, top, page.getWidth(), top + winH);
        if (!clip.equals(page.getClipBounds())) {
            page.setClipBounds(clip);
            clippedPages.put(page, true);
        }
        overlayToolbar(page, media, box);
        seeThrough(find(page, "viewer_reel_item_toolbar_container"), page);
        seeThrough(find(page, "self_reel_item_toolbar_container"), page);
        last = media.getWidth() + "x" + media.getHeight() + " to " + page.getWidth() + "x" + winH + ", scale " + s;
    }

    /** Top of a view inside an ancestor by layout alone: a swipe's or a drag's own movement doesn't count. */
    private static int layoutTop(View v, View ancestor) {
        int y = 0;
        while (v != null && v != ancestor) {
            y += v.getTop();
            v = v.getParent() instanceof View p ? p : null;
            if (v != null && v != ancestor) y -= v.getScrollY();
        }
        return y;
    }

    private static int layoutLeft(View v, View ancestor) {
        int x = 0;
        while (v != null && v != ancestor) {
            x += v.getLeft();
            v = v.getParent() instanceof View p ? p : null;
        }
        return x;
    }

    /** Scales a view about its middle and centres it on (x, y) of the page. */
    private static void fit(View v, View page, float s, float x, float y) {
        if (v == null || v.getWidth() == 0 || v.getHeight() == 0) return;
        float[] was = scaled.get(v);
        // Another scale is Instagram's own zoom or animation: let it be.
        if (v.getScaleX() != 1f && (was == null || v.getScaleX() != was[0])) return;
        float tx = x - layoutLeft(v, page) - v.getWidth() / 2f, ty = y - layoutTop(v, page) - v.getHeight() / 2f;
        if (was != null && was[0] == s && was[1] == tx && was[2] == ty && v.getScaleX() == s && v.getTranslationY() == ty) return;
        scaled.put(v, new float[]{s, tx, ty});
        v.setPivotX(v.getWidth() / 2f);
        v.setPivotY(v.getHeight() / 2f);
        v.setScaleX(s);
        v.setScaleY(s);
        v.setTranslationX(tx);
        v.setTranslationY(ty);
    }

    private static void stretch(View v, int more, boolean up) {
        if (v == null || v.getHeight() == 0 || more < 0) return;
        float s = (v.getHeight() + more) / (float) v.getHeight();
        if (v.getScaleY() == s) return;
        scaled.put(v, new float[]{1f, 0f, 0f});
        v.setPivotY(up ? v.getHeight() : 0);
        v.setScaleY(s);
    }

    private static void unclip(ViewGroup g) {
        if (!g.getClipChildren() && !g.getClipToPadding() && !g.getClipToOutline()) return;
        unclipped.putIfAbsent(g, new boolean[]{g.getClipChildren(), g.getClipToPadding(), g.getClipToOutline()});
        g.setClipChildren(false);
        g.setClipToPadding(false);
        g.setClipToOutline(false);
    }

    /** Instagram sets its rounded corners again for each story; the call does nothing when they are already 0. */
    private static void noCorners(View box) {
        try {
            if (cornerRadius == null) cornerRadius = box.getClass().getMethod("setCornerRadius", int.class);
            cornerRadius.invoke(box, 0);
        } catch (Throwable ignored) { /* the corners stay, inside the picture */ }
    }

    /** Takes the solid black off the bar and what holds it, up to the page. */
    private static void seeThrough(View bar, View page) {
        View v = bar;
        while (v != null && v != page && v.getId() != ResIds.id(v.getContext(), "reel_view_group")) {
            if (v.getBackground() instanceof ColorDrawable c && Color.alpha(c.getColor()) == 255) {
                blackBars.put(v, c);
                v.setBackground(null);
            }
            v = v.getParent() instanceof View p ? p : null;
        }
    }

    private static void restore() {
        List<View> views = new ArrayList<>(scaled.keySet());
        for (Map.Entry<View, Float> e : lifted.entrySet())
            if (e.getKey().getTranslationY() == e.getValue()) e.getKey().setTranslationY(0f);
        lifted.clear();
        for (Map.Entry<View, Float> e : raisedZ.entrySet()) e.getKey().setTranslationZ(e.getValue());
        raisedZ.clear();
        scaled.clear();
        for (View v : views) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            v.setTranslationX(0f);
            v.setTranslationY(0f);
        }
        for (Map.Entry<ViewGroup, boolean[]> e : unclipped.entrySet()) {
            e.getKey().setClipChildren(e.getValue()[0]);
            e.getKey().setClipToPadding(e.getValue()[1]);
            e.getKey().setClipToOutline(e.getValue()[2]);
        }
        unclipped.clear();
        for (View page : clippedPages.keySet()) page.setClipBounds(null);
        clippedPages.clear();
        for (Map.Entry<View, Drawable> e : blackBars.entrySet()) {
            if (e.getKey().getBackground() == null) e.getKey().setBackground(e.getValue());
        }
        blackBars.clear();
    }
}
