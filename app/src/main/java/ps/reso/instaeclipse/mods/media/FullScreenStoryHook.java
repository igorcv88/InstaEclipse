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
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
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

    private static final Map<View, Integer> heldFrames = new WeakHashMap<>();

    /** Called on every resume of an activity that can show stories. */
    public static void watchActivity(Activity a) {
        View decor = a == null || a.getWindow() == null ? null : a.getWindow().getDecorView();
        if (decor == null || !watched.add(decor)) return;
        dirty.add(decor);
        decor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            dirty.add(decor);
            try { frame(decor); } catch (Throwable ignored) {}
        });
        decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            dirty.add(decor);
            try { frame(decor); } catch (Throwable ignored) {}
        });
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            try {
                if (frame(decor)) {
                    int held = heldFrames.getOrDefault(decor, 0);
                    if (held < 2) {
                        heldFrames.put(decor, held + 1);
                        return false;
                    }
                }
                heldFrames.remove(decor);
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

    private static boolean frame(View decor) {
        if (!on()) {
            boolean moved = !hiddenFooters.isEmpty() || !offsets.isEmpty() || !scaled.isEmpty()
                    || !clippedPages.isEmpty() || !unclipped.isEmpty();
            // AMOLED surfaces alone: black bars, with everything else where Instagram has it.
            boolean black = FeatureFlags.themeOledSurfaces;
            if (moved || (!black && !blackBars.isEmpty())) restore();
            if (!black) return false;
        }
        opening(decor, on());
        java.lang.ref.WeakReference<View> known = ROOTS.get(decor);
        View root = known == null ? null : known.get();
        if (root == null || !root.isAttachedToWindow()) {
            if (root == null && known != null && !dirty.remove(decor)) return false;
            root = find(decor, "reel_viewer_root");
            ROOTS.put(decor, new java.lang.ref.WeakReference<>(root));
        }
        if (root == null || !root.isShown()) return false;
        boolean changed = pureBlack(root);
        if (root.getParent() instanceof View rp) changed |= pureBlack(rp);
        View pager = find(root, "view_pager");
        if (!on()) {
            if (pager instanceof ViewGroup g) {
                changed |= pureBlack(g);
                for (int i = 0; i < g.getChildCount(); i++) changed |= pureBlack(g.getChildAt(i));
            }
        } else if (pager instanceof ViewGroup g && g.getChildCount() > 0) {
            for (int i = 0; i < g.getChildCount(); i++) changed |= apply(decor, g.getChildAt(i));
        } else {
            changed |= apply(decor, root);
        }
        return changed;
    }

    private static final Map<View, Float> hiddenFooters = new WeakHashMap<>();

    /** Gives the page of the opening animation the look the viewer has when the animation ends. */
    static void opening(View decor, boolean fullScreen) {
        ViewGroup group = StoryOpening.group(decor);
        if (group == null) return;
        // Set again in every frame of the animation, from clear to grey.
        if (group.getBackground() instanceof ColorDrawable c) {
            int black = blackened(c.getColor());
            if (black != c.getColor()) group.setBackgroundColor(black);
        }
        for (View page : StoryOpening.pages(decor)) {
            View box = find(page, "reel_viewer_media_layout");
            // Everything that can show around the picture, on your own story as on any other.
            for (View v = box; v != null && v != group; v = v.getParent() instanceof View up ? up : null)
                if (v != box) pureBlack(v);
            if (!fullScreen) continue;
            if (!(box instanceof ViewGroup) || box.getHeight() <= 0) continue;
            positionFooter(page, box);
            noCorners(box);
            seeThrough(find(page, "viewer_reel_item_toolbar_container"), page);
            // On your own story Instagram draws another person's bar here, with a lone "Send" that the
            // viewer doesn't have. The page is used again for the next story, so this goes both ways.
            View footer = find(page, "reel_item_toolbar_footer_container");
            if (footer == null) continue;
            View pill = find(page, "message_composer_container");
            boolean replies = pill != null && pill.getWidth() > 0 && visibleIn(pill, page);
            if (!replies && !hiddenFooters.containsKey(footer)) hiddenFooters.put(footer, footer.getAlpha());
            if (!replies) footer.setAlpha(0f);
            else if (hiddenFooters.containsKey(footer)) footer.setAlpha(hiddenFooters.remove(footer));
        }
    }

    /** Instagram's grey as black, as see-through as it was. */
    static int blackened(int color) { return color & 0xFF000000; }

    private static boolean visibleIn(View v, View page) {
        for (View at = v; at != null && at != page; at = at.getParent() instanceof View p ? p : null)
            if (at.getVisibility() != View.VISIBLE) return false;
        return true;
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

    private static boolean apply(View decor, View page) {
        boolean changed = pureBlack(page);
        if (page.getParent() instanceof View vp) {
            changed |= pureBlack(vp);
            if (vp.getParent() instanceof View rootView) changed |= pureBlack(rootView);
        }
        View media = find(page, "reel_viewer_media_container");
        View box = find(page, "reel_viewer_media_layout");
        if (!(box instanceof ViewGroup) || box.getHeight() <= 0) return changed;
        // Footer geometry is known before the player has a first frame.
        changed |= positionFooter(page, box);
        if (media == null || !media.isLaidOut() || !box.isLaidOut()) return changed;
        int winH = decor.getHeight();
        int top = -layoutTop(page, decor); // the window's top edge, seen from the page
        if (winH <= page.getWidth() || page.getWidth() <= 0 || media.getWidth() <= 0 || media.getHeight() <= 0) return changed;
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
        seeThrough(find(page, "viewer_reel_item_toolbar_container"), page);
        seeThrough(find(page, "self_reel_item_toolbar_container"), page);
        last = media.getWidth() + "x" + media.getHeight() + " to " + page.getWidth() + "x" + winH + ", scale " + s;
        return changed;
    }

    /** Turns Instagram's #0E0F15 dark-grey story letterbox background pure black from the first frame. */
    private static boolean pureBlack(View v) {
        if (v == null) return false;
        if (v.getBackground() instanceof ColorDrawable c && Color.alpha(c.getColor()) == 255 && c.getColor() != Color.BLACK) {
            blackBars.putIfAbsent(v, c);
            v.setBackground(new ColorDrawable(Color.BLACK));
            return true;
        }
        return false;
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

    private static final Map<View, Float> offsets = new WeakHashMap<>();

    private static boolean offset(View view, float dy) {
        Float old = offsets.get(view);
        if (old == null && dy == 0f) return false;
        float value = view.getTranslationY();
        if (old != null && value == old) value = 0f;
        // Only yield when Instagram pushes the bar higher than our own target (keyboard / reply sheet),
        // never when a native open/close animation pulls it back down toward the bottom black bar.
        if (value < dy - 2f) return false;
        if (dy == 0f) offsets.remove(view);
        else offsets.put(view, dy);
        if (view.getTranslationY() != dy) {
            view.setTranslationY(dy);
            return old == null && dy < 0f;
        }
        return false;
    }

    static int commentOffset(int bottom, int footerTop, int gap) {
        return Math.min(0, footerTop - gap - bottom);
    }

    private static boolean contains(View parent, View child) {
        for (View v = child; v != null; v = v.getParent() instanceof View p ? p : null)
            if (v == parent) return true;
        return false;
    }

    private static boolean positionFooter(View page, View box) {
        View footer = find(page, "reel_item_toolbar_footer_container");
        if (footer == null || footer.getHeight() <= 0) return false;
        int inset = Math.round(8f * page.getResources().getDisplayMetrics().density);
        int y = layoutTop(footer, page);
        int mediaBottom = layoutTop(box, page) + box.getHeight();
        View media = find(page, "reel_viewer_media_container");
        if (media != null && media.isLaidOut() && media.getHeight() > 0) {
            mediaBottom = Math.min(mediaBottom, layoutTop(media, page) + media.getHeight());
        }
        int dy = toolbarOffset(mediaBottom, y + footer.getHeight(), inset);
        boolean moved = offset(footer, dy);
        View bubble = find(page, "comment_background");
        View avatar = find(page, "comment_profile_imageview");
        View row = bubble != null ? bubble : avatar;
        if (row != null && row.getParent() instanceof View p && p != page && p != box
                && !contains(p, footer) && p.getHeight() <= footer.getHeight() * 2
                && (avatar == null || contains(p, avatar))) row = p;
        ps.reso.instaeclipse.mods.ui.GlassProbe.record("story", footer, row);
        if (row == null || !row.isShown() || contains(row, footer)) return moved;
        int bottom = layoutTop(row, page) + row.getHeight();
        boolean separate = avatar != null && !contains(row, avatar);
        if (separate) bottom = Math.max(bottom, layoutTop(avatar, page) + avatar.getHeight());
        int shift = commentOffset(bottom, y + Math.round(footer.getTranslationY()), inset);
        offset(row, shift - (contains(footer, row) ? Math.round(footer.getTranslationY()) : 0));
        if (separate) offset(avatar, shift - (contains(footer, avatar) ? Math.round(footer.getTranslationY()) : 0));
        return moved;
    }

    static int toolbarOffset(int mediaBottom, int barBottom, int inset) {
        return Math.min(0, mediaBottom - inset - barBottom);
    }

    private static void restore() {
        for (View v : new ArrayList<>(offsets.keySet())) if (v != null) offset(v, 0f);
        offsets.clear();
        for (Map.Entry<View, Float> e : hiddenFooters.entrySet()) e.getKey().setAlpha(e.getValue());
        hiddenFooters.clear();
        List<View> views = new ArrayList<>(scaled.keySet());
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
            Drawable cur = e.getKey().getBackground();
            if (cur == null || (cur instanceof ColorDrawable c && c.getColor() == Color.BLACK)) {
                e.getKey().setBackground(e.getValue());
            }
        }
        blackBars.clear();
    }
}
