package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;

import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeEngine;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Glass top bar on Home: the feed scrolls under the Instagram logo row, drawn through the shared
 * {@link GlassConfig} / {@link GlassLook} optical engine (Liquid, Frosted, Clear, or Solid, with
 * live blur, refraction, vibrancy, tint, glow, edge highlight, and shadow).
 *
 * <p>Explore's search bar and Profile's username row get the same glass ({@link PageBar}), each
 * behind its own switch.
 *
 * <p>Also coordinates cleanly with top-positioned navigation ({@link GlassTabBarHook#topNavHeightPx})
 * by shifting the Home action bar below the top nav bar when top positioning is active.
 */
public final class GlassTopBarHook {
    private static final String TAG = "(InstaEclipse | GlassTopBar) ";
    /** Top bars over a scrolling feed re-record their backdrop at most 30 times a second. */
    static final long TOP_GAP_MS = 33;
    private static final Map<View, Bar> bars = new java.util.WeakHashMap<>();
    private static final java.util.Set<View> watched =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private static int panelId, outerId, titleId, buttonsId, dividerId, containerId, wrapperId, actionBarId;
    private static boolean idsResolved;
    private static WeakReference<View> lastTitle = new WeakReference<>(null);
    private static int backgroundAttr = -1;

    private GlassTopBarHook() {}

    /** Any of the three glass top bars (Home, Explore, Profile). */
    static boolean on() { return homeOn() || exploreOn() || profileOn(); }

    static boolean inboxListContains(View view) {
        if (!homeOn() || view.getWidth() < view.getRootView().getWidth() * .8f
                || view.getHeight() < view.getRootView().getHeight() * .35f) return false;
        for (PageBar bar : PageBar.all.values()) {
            if (bar.kind != PageBar.INBOX || bar.restored) continue;
            View list = bar.watchRef.get(), top = bar.topRef.get();
            if (list != null && top != null && top.isShown() && view.isShown()
                    && (view == list || inside(view, list))) return true;
        }
        return false;
    }

    static boolean homeOn() { return FeatureFlags.glassTopBar && Build.VERSION.SDK_INT >= 31; }

    static boolean exploreOn() { return FeatureFlags.glassExploreBar && Build.VERSION.SDK_INT >= 31; }

    static boolean profileOn() { return FeatureFlags.glassProfileBar && Build.VERSION.SDK_INT >= 31; }

    /** Called on every resume of the main activity (UIHookManager.setupHooks) and on live toggle. */
    @SuppressLint("DiscouragedApi")
    public static void watchActivity(Activity a) {
        if (a == null || !on()) return;
        try {
            if (!idsResolved) {
                String pkg = a.getPackageName();
                panelId = a.getResources().getIdentifier("layout_container_main_panel", "id", pkg);
                outerId = a.getResources().getIdentifier("action_bar_LinearLayout", "id", pkg);
                titleId = a.getResources().getIdentifier("main_feed_action_bar", "id", pkg);
                buttonsId = a.getResources().getIdentifier("action_bar_action_buttons", "id", pkg);
                dividerId = a.getResources().getIdentifier("action_bar_divider", "id", pkg);
                containerId = a.getResources().getIdentifier("action_bar_container", "id", pkg);
                wrapperId = a.getResources().getIdentifier("action_bar_wrapper", "id", pkg);
                actionBarId = a.getResources().getIdentifier("action_bar", "id", pkg);
                PageBar.resolveIds(a.getResources(), pkg);
                idsResolved = true;
            }
            if (homeOn() && FeatureFlags.themeOledSurfaces)
                GlassChatHook.ComposeHeaderFills.install(a.getClassLoader());
            View panel = panelId != 0 ? a.findViewById(panelId) : null;
            // Profiles opened over everything else (ModalActivity) have no main panel.
            View root = a.findViewById(android.R.id.content);
            if (root == null) root = panel;
            if (!(root instanceof ViewGroup g)) return;
            if (watched.add(root)) {
                root.getViewTreeObserver().addOnGlobalLayoutListener(() -> find(g));
            }
            find(g);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ watch: " + t);
        }
    }

    private static void find(ViewGroup root) {
        if (homeOn() && titleId != 0 && panelId != 0) {
            View panel = root.findViewById(panelId);
            if (panel instanceof ViewGroup group) findHome(group);
        }
        if (homeOn() || exploreOn() || profileOn()) PageBar.find(root);
    }

    private static void findHome(ViewGroup panel) {
        View known = lastTitle.get();
        if (known != null && known.isAttachedToWindow() && known.isShown()
                && known.getRootView() == panel.getRootView()) {
            Bar b = bars.get(known);
            if (b != null) {
                b.invalidateNow();
                return;
            }
        }
        try {
            View title = panel.findViewById(titleId);
            if (title == null || title.getHeight() == 0 || !title.isShown()) {
                View shared = containerId != 0 ? panel.findViewById(containerId) : null;
                if (shared == null || shared.getHeight() == 0 || !shared.isShown()) return;
                title = shared;
            }
            if (!bars.containsKey(title)) {
                Bar b = Bar.create(title);
                if (b == null) return;
                bars.put(title, b);
            }
            lastTitle = new WeakReference<>(title);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ find: " + t);
        }
    }

    /**
     * The strip behind the clock (edge to edge): drawn as the same glass as the bar under it so
     * strip and bar read as one piece. Home, Explore and Profile each bring their own.
     */
    static boolean strip(Canvas c, View page, Rect b, int strip, float solid) {
        if (!on() || page == null || !c.isHardwareAccelerated()) return false;
        try {
            if (homeOn()) for (Bar bar : bars.values()) {
                View carrier = bar.carrierRef.get();
                if (carrier == null || bar.restored || !carrier.isAttachedToWindow()
                        || carrier.getBackground() != bar.glass || !inside(carrier, page)) continue;
                if (bar.glass.coversClock) {             // the bar's own glass goes on up there
                    bar.stripHost = new WeakReference<>(page);
                    return true;
                }
                return bar.strip(c, page, b, strip, solid);
            }
            return PageBar.strip(c, page, b, strip, solid);
        } catch (Throwable t) {
            ModuleLog.error(TAG + "⚠️ strip: " + t);
        }
        return false;
    }

    /** Puts a Home bar that Instagram slid away back, before anything measures where it is. */
    static void holdHome() {
        View title = lastTitle.get();
        Bar b = title == null ? null : bars.get(title);
        if (b != null) b.hold();
    }

    private static String clock = "not drawn yet";

    /** For the report: whether the last bar with a soft end reached the top of the screen. */
    static String clock() { return clock; }

    /** What a bar's glass covers beyond the bar: the clock above it, a soft end below. */
    static void reach(TopGlass g, View carrier, View frame, float scrolled, float underDp) {
        int[] p = new int[2];
        frame.getLocationInWindow(p);
        int frameY = p[1];
        carrier.getLocationInWindow(p);
        g.over = over(p[1], frameY, g.density);
        g.under = under(scrolled, underDp, g.density);
        clock = "bar at " + p[1] + ", page at " + frameY + ", glass " + (g.coversClock ? "covers" : "does not cover") + " the clock";
        // Instagram's page lets nothing draw outside its own box.
        if (g.over > 0 || g.under > 0) open(g.opened, carrier, frame);
    }

    /** Up to the top of the screen, when the page itself starts there. */
    static int over(int barY, int frameY, float d) {
        return frameY <= 0 && barY > 0 && barY <= 96 * d ? barY : 0;
    }

    /** Nothing at the start of the page, so what rests right under the bar stays clear. */
    static int under(float scrolled, float dp, float d) {
        return Math.round(dp * d * Math.max(0f, Math.min(1f, scrolled / (24 * d))));
    }

    static void open(java.util.Set<ViewGroup> opened, View from, View last) {
        for (Object q = from.getParent(); q instanceof ViewGroup v; q = v.getParent()) {
            if (v.getClipChildren()) {
                v.setClipChildren(false);
                opened.add(v);
            }
            if (v == last) return;
        }
    }

    static void close(java.util.Set<ViewGroup> opened) {
        for (ViewGroup v : new java.util.ArrayList<>(opened)) if (v != null) v.setClipChildren(true);
        opened.clear();
    }

    static float approach(float gap, int height) {
        if (height <= 0) return 0f;
        float t = Math.max(0f, Math.min(1f, 1f - gap / height));
        return t * t * (3f - 2f * t);
    }

    // Recording origin already includes the blur margin. Do not subtract a bar height.
    static float sampleY(float originY, float sourceY, int scrollY) {
        return sourceY - originY - scrollY;
    }

    static boolean inside(View v, View parent) {
        for (Object p = v.getParent(); p instanceof View q; p = q.getParent()) if (q == parent) return true;
        return false;
    }

    static int fillColor(Drawable d) {
        if (d instanceof ColorDrawable cd) return cd.getColor();
        if (d instanceof GradientDrawable gd && gd.getColor() != null) return gd.getColor().getDefaultColor();
        return 0;
    }

    static String name(View v) {
        try { return v.getResources().getResourceEntryName(v.getId()); } catch (Throwable t) { return v.getClass().getSimpleName(); }
    }

    @SuppressLint("DiscouragedApi")
    static int pageColor(View v) {
        int c = Color.WHITE;
        try {
            TypedValue tv = new TypedValue();
            if (backgroundAttr == -1)
                backgroundAttr = v.getResources().getIdentifier("igds_color_primary_background", "attr", v.getContext().getPackageName());
            if (backgroundAttr != 0 && v.getContext().getTheme().resolveAttribute(backgroundAttr, tv, true)) {
                if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) c = tv.data;
                else if (tv.resourceId != 0) c = v.getContext().getColor(tv.resourceId);
            }
        } catch (Throwable ignored) {}
        return c | 0xFF000000;
    }

    private static final class Bar {
        final WeakReference<View> carrierRef, titleRef, listRef, dividerRef;
        final Drawable original;
        final Map<View, Drawable> cleared = new java.util.WeakHashMap<>();
        final TopGlass glass;
        TopGlass stripGlass;
        WeakReference<View> stripHost = new WeakReference<>(null);
        private final Rect stripRect = new Rect();
        final WeakReference<View> topRef;
        boolean listClipped, dividerHidden, raised;
        float topZ;
        int dividerVisibility = View.VISIBLE;
        boolean restored, lostLogged;
        int sigListY = Integer.MIN_VALUE, sigFirstTop, sigCount, sigBarY, sigTitleY;
        private final int[] at = new int[2];
        ViewTreeObserver.OnPreDrawListener pre;
        ViewTreeObserver.OnScrollChangedListener scroll;

        private Bar(View top, View carrier, View title, View list, View divider, Drawable original, int color, float density) {
            topRef = new WeakReference<>(top);
            carrierRef = new WeakReference<>(carrier);
            titleRef = new WeakReference<>(title);
            listRef = new WeakReference<>(list);
            dividerRef = new WeakReference<>(divider);
            this.original = original;
            glass = new TopGlass(carrier, top, title, color, original, density, GlassConfig.Surface.TOP_BAR);
            glass.fades(title);
            GlassLive.register(carrier, this::invalidateNow);
        }

        void invalidateNow() {
            View carrier = carrierRef.get();
            if (carrier == null) return;
            if (!homeOn()) {
                restore(carrier);
                return;
            }
            glass.invalidateEffect();
            if (stripGlass != null) stripGlass.invalidateEffect();
            carrier.invalidate();
            View page = stripHost.get();
            if (page != null && page.isAttachedToWindow()) page.invalidate();
        }

        static Bar create(View title) {
            View outer = title.getParent() instanceof View p && p.getId() == outerId ? p : null;
            View buttons = buttonsId != 0 ? title.findViewById(buttonsId) : null;
            View divider = dividerId != 0 ? title.findViewById(dividerId) : null;
            View top = outer != null ? outer : title;
            if (!(top.getParent() instanceof ViewGroup frame)) return null;
            View list = frame.findViewById(android.R.id.list);
            if (list == null) {
                ModuleLog.line(TAG + "no feed list next to the top bar");
                return null;
            }
            View wrapper = wrapperId != 0 && title.getId() == containerId ? title.findViewById(wrapperId) : null;
            View actionBar = actionBarId != 0 && title.getId() == containerId ? title.findViewById(actionBarId) : null;
            View[] chain = {outer, title, wrapper, actionBar, buttons};
            View carrier = null;
            int color = 0;
            StringBuilder seen = new StringBuilder();
            for (View v : chain) {
                if (v == null) continue;
                Drawable bg = v.getBackground();
                seen.append(' ').append(name(v)).append('=').append(bg == null ? "-" : bg.getClass().getSimpleName());
                if (bg instanceof TopGlass) return null;
                int c = fillColor(bg);
                if (carrier == null && c != 0 && Color.alpha(c) > 0) { carrier = v; color = c; }
                else if (carrier == null && bg != null && fillColor(bg) == 0 && !(bg instanceof ColorDrawable)) {
                    ModuleLog.line(TAG + "top bar background not plain, left alone:" + seen);
                    return null;
                }
            }
            if (carrier == null) {
                carrier = top;
                color = pageColor(top);
            }
            float density = carrier.getResources().getDisplayMetrics().density;
            Bar b = new Bar(top, carrier, title, list, divider, carrier.getBackground(), color, density);
            b.apply(chain, color, frame);
            carrier.getLocationInWindow(b.at);
            int barY = b.at[1];
            list.getLocationInWindow(b.at);
            ModuleLog.line(TAG + "✅ on " + name(carrier) + " #" + Integer.toHexString(color)
                    + " bar " + barY + "+" + carrier.getHeight() + ", list at " + b.at[1]
                    + " pad " + list.getPaddingTop() + (b.listClipped ? " (was clipped)" : "") + ";" + seen);
            return b;
        }

        private void apply(View[] chain, int color, ViewGroup frame) {
            View carrier = carrierRef.get(), list = listRef.get();
            if (carrier == null || list == null) return;
            carrier.setBackground(glass);
            boolean past = false;
            for (View v : chain) {
                if (v == null) continue;
                if (v == carrier) { past = true; continue; }
                if (!past) continue;
                int c = fillColor(v.getBackground());
                if (c != 0 && (c | 0xFF000000) == (color | 0xFF000000)) {
                    cleared.put(v, v.getBackground());
                    v.setBackground(null);
                }
            }
            if (list instanceof ViewGroup g && g.getClipToPadding()) {
                g.setClipToPadding(false);
                listClipped = true;
            }
            hideDivider();
            View top = topRef.get();
            if (top != null) {
                float feedZ = 0f;
                int idx = frame.indexOfChild(top);
                for (int i = 0; i < idx; i++) {
                    View s = frame.getChildAt(i);
                    if (s.getVisibility() == View.VISIBLE) feedZ = Math.max(feedZ, s.getZ());
                }
                if (top.getZ() < feedZ) {
                    topZ = top.getTranslationZ();
                    top.setTranslationZ(topZ + feedZ - top.getZ());
                    raised = true;
                }
            }
            pre = this::beforeDraw;
            scroll = () -> {
                View v = carrierRef.get();
                if (v != null && homeOn() && !restored && v.getBackground() == glass && v.isShown()) {
                    v.invalidate();
                    View page = stripHost.get();
                    if (page != null && page.isAttachedToWindow()) page.invalidate();
                }
            };
            carrier.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { listen(view, true); }
                @Override public void onViewDetachedFromWindow(View view) { listen(view, false); }
            });
            if (carrier.isAttachedToWindow()) listen(carrier, true);
        }

        private void listen(View v, boolean add) {
            if (restored) return;
            ViewTreeObserver o = v.getViewTreeObserver();
            if (add) {
                o.addOnPreDrawListener(pre);
                o.addOnScrollChangedListener(scroll);
            } else {
                o.removeOnPreDrawListener(pre);
                o.removeOnScrollChangedListener(scroll);
            }
        }

        boolean strip(Canvas c, View page, Rect b, int strip, float solid) {
            View top = topRef.get();
            if (top == null) return false;
            if (stripGlass == null || stripHost.get() != page) {
                stripGlass = new TopGlass(page, top, null, glass.color, null, glass.density, GlassConfig.Surface.TOP_BAR);
                stripHost = new WeakReference<>(page);
            }
            int more = Math.round((b.height() - strip) * Math.max(0f, 1f - solid));
            stripRect.set(b.left, b.top, b.right, b.top + strip + more);
            stripGlass.backdropArea.set(b);
            float alone = Math.max(0f, 1f - solid);
            stripGlass.heavy = alone > 0.5f;
            stripGlass.veil = alone;
            return stripGlass.paint(c, page, stripRect, more > 0 ? b.top + strip : stripRect.bottom, 1f);
        }

        private void hideDivider() {
            View d = dividerRef.get();
            if (d == null || d.getVisibility() != View.VISIBLE) return;
            if (!dividerHidden) dividerVisibility = d.getVisibility();
            dividerHidden = true;
            d.setVisibility(View.INVISIBLE);
        }

        private final GlassLook.Damage damage = new GlassLook.Damage();
        private final GlassPinnedBar pinned = new GlassPinnedBar();

        void hold() {
            View title = titleRef.get(), top = topRef.get();
            if (restored || !homeOn() || title == null || top == null || !(top.getParent() instanceof View frame)) return;
            pinned.hold(title, frame, true);
        }

        private boolean beforeDraw() {
            try {
                View carrier = carrierRef.get();
                if (carrier == null) return true;
                if (!homeOn()) { restore(carrier); return true; }
                hold();
                if (carrier.getBackground() != glass) {
                    if (!lostLogged) {
                        lostLogged = true;
                        ModuleLog.line(TAG + "Instagram set the top bar background again: "
                                + (carrier.getBackground() == null ? "-" : carrier.getBackground().getClass().getSimpleName()));
                    }
                    return true;
                }
                if (!carrier.isShown()) return true;
                hideDivider();
                View list = listRef.get(), title = titleRef.get();
                int listY = 0, firstTop = 0, count = 0, titleY = 0;
                if (list != null) {
                    list.getLocationInWindow(at);
                    listY = at[1];
                    if (list instanceof ViewGroup g && g.getChildCount() > 0) {
                        count = g.getChildCount();
                        firstTop = g.getChildAt(0).getTop();
                    }
                }
                carrier.getLocationInWindow(at);
                int barY = at[1];
                if (title != null && title != carrier) {
                    title.getLocationInWindow(at);
                    titleY = at[1];
                }
                boolean changed = false;
                View top = topRef.get();
                if (top != null && top.getParent() instanceof View frame) {
                    float scrolled = list == null || !list.canScrollVertically(-1) ? 0 : list.getPaddingTop() - firstTop;
                    reach(glass, carrier, frame, scrolled, 14);
                }
                if (listY != sigListY || firstTop != sigFirstTop || count != sigCount || barY != sigBarY || titleY != sigTitleY) {
                    sigListY = listY;
                    sigFirstTop = firstTop;
                    sigCount = count;
                    sigBarY = barY;
                    sigTitleY = titleY;
                    changed = true;
                }
                if (changed || damage.due(carrier)) {
                    carrier.invalidate();
                    View page = stripHost.get();
                    if (page != null && page.isAttachedToWindow()) page.invalidate();
                }
            } catch (Throwable t) {
                ModuleLog.errorOnce(TAG + "⚠️ " + t);
            }
            return true;
        }

        private void restore(View carrier) {
            if (restored) return;
            restored = true;
            try {
                listen(carrier, false);
            } catch (Throwable ignored) {}
            try {
                if (carrier.getBackground() == glass) carrier.setBackground(original);
                for (Map.Entry<View, Drawable> e : new LinkedHashMap<>(cleared).entrySet())
                    if (e.getKey() != null && e.getKey().getBackground() == null) e.getKey().setBackground(e.getValue());
                cleared.clear();
                View list = listRef.get();
                if (listClipped && list instanceof ViewGroup g) g.setClipToPadding(true);
                View d = dividerRef.get();
                if (dividerHidden && d != null && d.getVisibility() == View.INVISIBLE) d.setVisibility(dividerVisibility);
                View top = topRef.get();
                if (raised && top != null) top.setTranslationZ(topZ);
                close(glass.opened);
                View page = stripHost.get();
                if (page != null && page.isAttachedToWindow()) page.invalidate();
                bars.values().remove(this);
                if (lastTitle.get() == titleRef.get()) lastTitle = new WeakReference<>(null);
                ModuleLog.line(TAG + "off, top bar put back");
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ restore: " + t);
            }
        }
    }

    /**
     * Explore's search bar and Profile's username row (own profile and the ones opened from search
     * or the feed) as the same glass as Home's bar, over a page that scrolls under it. Each has its
     * own switch; turning it off puts Instagram's look back.
     *
     * <p>Explore: the grid already runs the full height under the bar (its first row starts below
     * it), so the grid only needs to stop clipping at its top padding. When the pill row lies over
     * the grid as its own plain row (not inside the grid), it becomes glass too and the search bar
     * joins it without a fade in between.
     *
     * <p>Profile: Instagram lays the app bar (header, then the tabs) one bar height down with a top
     * margin, and as the header collapses it moves up under the bar, so the glass blurs it there.
     * Nothing in the layout is changed: no clip, no Z. The bar glass has no fade at its foot and
     * blurs only what is behind the bar itself, so the header resting under it stays out of it.
     */
    private static final class PageBar {
        static final int EXPLORE = 0, PROFILE = 1, SEARCH = 2, INBOX = 3;
        private static int tabIconId, pagerId, clipsGridId, exploreBarId, exploreRowId, gridId, pillId, profileBarId, profileRowId, coordinatorId, appBarId, tabsId, profileHeaderId, searchHintsId, searchEditId, searchBarId, searchWrapperId, searchActionBarId, inboxBarId, inboxListId;
        private static final Map<View, PageBar> all = new java.util.WeakHashMap<>();
        private static final java.util.Set<View> skipped =
                java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        private static final Map<View, Long> lastScan = new java.util.WeakHashMap<>();
        private static final Map<View, Boolean> scanPending = new java.util.WeakHashMap<>();
        private static final int[] pos = new int[2];

        final int kind;
        final WeakReference<View> topRef, watchRef, clipRef;
        final java.util.List<WeakReference<View>> hosts = new java.util.ArrayList<>(2);
        final java.util.List<Drawable> originals = new java.util.ArrayList<>(2);
        final java.util.List<TopGlass> glasses = new java.util.ArrayList<>(2);
        final Map<View, Drawable> cleared = new java.util.WeakHashMap<>();
        final Map<View, Float> raisedZ = new java.util.WeakHashMap<>();
        final int color;
        final float density;
        boolean clipped, restored, lostLogged;
        TopGlass stripGlass;
        TopGlass tail;
        WeakReference<View> tailParent = new WeakReference<>(null);

        private void removeTail() {
            View parent = tailParent.get();
            if (parent != null && tail != null) parent.getOverlay().remove(tail);
            tailParent.clear();
            tail = null;
        }

        // The Compose list and profile pager start below their bars. A background
        // on the title can be clipped there. Draw the fade inside the viewport,
        // on the parent so sampling the child cannot capture the fade itself.
        private void fadeViewport(View source, int dp) {
            if (source == null || !source.isShown() || !(source.getParent() instanceof View parent)
                    || source.getWidth() <= 0 || Math.abs(source.getX() - parent.getScrollX()) > density
                    || GlassConfig.resolve(GlassConfig.Surface.TOP_BAR).style == GlassConfig.Style.SOLID) {
                if (tail != null) removeTail();
                return;
            }
            if (tail == null || tailParent.get() != parent || tail.edgeSource.get() != source) {
                removeTail();
                tailParent = new WeakReference<>(parent);
                tail = new TopGlass(parent, source, null, color, null, density, GlassConfig.Surface.TOP_BAR);
                tail.gate = this::kindOn;
                tail.edgeSource = new WeakReference<>(source);
                tail.profileGradient = true;
                tail.insetInbox = kind == INBOX;
                tail.hideWhenNested = true;
                tail.lensEdge = false;
                tail.fadeFraction = 1f;
                parent.getOverlay().add(tail);
                GlassProbe.record(kind == INBOX ? "inbox" : "tabs", parent, source);
            }
            int y = Math.round(source.getY()) - parent.getScrollY();
            tail.setBounds(0, y, source.getWidth(), y + Math.round(dp * density));
        }
        WeakReference<View> stripHost = new WeakReference<>(null);
        private final Rect stripRect = new Rect();
        int sigWatchY = Integer.MIN_VALUE, sigFirstTop, sigCount, sigTopY;
        int looks, lookKey;
        private final int[] at = new int[2];
        ViewTreeObserver.OnPreDrawListener pre;
        ViewTreeObserver.OnScrollChangedListener scroll;

        @SuppressLint("DiscouragedApi")
        static void resolveIds(android.content.res.Resources r, String pkg) {
            exploreBarId = r.getIdentifier("explore_action_bar", "id", pkg);
            exploreRowId = r.getIdentifier("explore_action_bar_container", "id", pkg);
            gridId = r.getIdentifier("recycler_view", "id", pkg);
            pillId = r.getIdentifier("pill_bar_rv", "id", pkg);
            profileBarId = r.getIdentifier("profile_action_bar", "id", pkg);
            profileRowId = r.getIdentifier("action_bar_layout", "id", pkg);
            profileHeaderId = r.getIdentifier("profile_header_container", "id", pkg);
            coordinatorId = r.getIdentifier("coordinator_root_layout", "id", pkg);
            appBarId = r.getIdentifier("tab_appbar", "id", pkg);
            tabIconId = r.getIdentifier("profile_tab_icon_view", "id", pkg);
            pagerId = r.getIdentifier("profile_viewpager", "id", pkg);
            clipsGridId = r.getIdentifier("clips_grid_recyclerview", "id", pkg);
            tabsId = r.getIdentifier("profile_tabs_container", "id", pkg);
            searchHintsId = r.getIdentifier("action_bar_search_hints_text_layout", "id", pkg);
            searchEditId = r.getIdentifier("action_bar_search_edit_text", "id", pkg);
            searchBarId = r.getIdentifier("action_bar_container", "id", pkg);
            searchWrapperId = r.getIdentifier("action_bar_wrapper", "id", pkg);
            searchActionBarId = r.getIdentifier("action_bar", "id", pkg);
            inboxBarId = r.getIdentifier("direct_inbox_action_bar", "id", pkg);
            inboxListId = r.getIdentifier("inbox_refreshable_thread_list_recyclerview", "id", pkg);
        }

        /** The search page (Explore search field tapped): Instagram's shared bar holding a search field. */
        private static boolean searchShown(View bar) {
            View edit = searchEditId != 0 ? bar.findViewById(searchEditId) : null;
            return edit != null && edit.isShown() && edit.getWidth() > 0;
        }

        private static boolean inboxContainer(View bar) {
            if (inboxListId == 0 || !(bar.getParent() instanceof ViewGroup parent)) return false;
            View list = parent.findViewById(inboxListId);
            return list != null && list.isShown();
        }

        String what() { return kind == EXPLORE ? "Explore" : kind == SEARCH ? "Search" : kind == INBOX ? "Inbox" : "Profile"; }

        private PageBar(int kind, View top, View watch, View clip, int color, float density) {
            this.kind = kind;
            topRef = new WeakReference<>(top);
            watchRef = new WeakReference<>(watch);
            clipRef = new WeakReference<>(clip);
            this.color = color;
            this.density = density;
            GlassLive.register(top, this::invalidateNow);
        }

        boolean kindOn() { return kind == PROFILE ? profileOn() : kind == INBOX ? homeOn() : exploreOn(); }

        /** On every layout of the watched root: look for new bars (at most every 250 ms). */
        static void find(ViewGroup root) {
            if (!all.isEmpty()) {
                for (PageBar p : new java.util.ArrayList<>(all.values())) p.refresh();
            }
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastScan.getOrDefault(root, 0L) < 250) {
                if (scanPending.put(root, true) == null) {
                    root.postDelayed(() -> {
                        scanPending.remove(root);
                        if (!root.isAttachedToWindow()) return;
                        if (homeOn() || exploreOn() || profileOn()) find(root);
                    }, 260);
                }
                return;
            }
            lastScan.put(root, now);
            try {
                scan(root, 0);
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ page bar scan: " + t);
            }
        }

        private static void scan(ViewGroup g, int depth) {
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getVisibility() == View.GONE) continue;
                int id = c.getId();
                if (id != View.NO_ID) {
                    if (id == exploreBarId) { if (exploreOn()) attach(c, EXPLORE); continue; }
                    if (id == profileBarId) { if (profileOn()) attach(c, PROFILE); continue; }
                    if (id == inboxBarId && inboxBarId != 0) { if (homeOn()) attach(c, INBOX); continue; }
                    if (id == searchBarId && searchBarId != 0) {
                        if (exploreOn() && searchShown(c)) attach(c, SEARCH);
                        else if (homeOn() && inboxContainer(c)) attach(c, INBOX);
                        continue;
                    }
                    // Header buttons (Edit profile, Share profile, Follow/Message...) as glass bubbles.
                    if (id == profileHeaderId && profileHeaderId != 0) {
                        if (profileOn()) GlassPageButtons.header(c);
                        continue;
                    }
                    // Feed and grid rows: never hold a page bar, and they are most of the tree.
                    if (id == android.R.id.list || id == gridId) continue;
                }
                if (c instanceof ViewGroup cg && depth < 48) scan(cg, depth + 1);
            }
        }

        private static void attach(View top, int kind) {
            if (all.containsKey(top) || skipped.contains(top)) return;
            if (top.getHeight() == 0 || !top.isAttachedToWindow()) return;
            PageBar p = create(top, kind);
            if (p != null) all.put(top, p);
        }

        // A compact action-bar wrapper can be a sibling of the page instead of its parent.
        private static ViewGroup pageScope(ViewGroup frame, int kind) {
            if (kind != PROFILE && kind != INBOX) return frame;
            ViewGroup scope = frame;
            for (int i = 0; i < 5 && scope.getId() != android.R.id.content; i++) {
                int id = kind == PROFILE ? appBarId : inboxListId;
                if (id != 0 && scope.findViewById(id) != null) break;
                if (!(scope.getParent() instanceof ViewGroup up)
                        || scope.getHeight() > scope.getRootView().getHeight() * .55f) break;
                scope = up;
            }
            return scope;
        }

        private static View visibleCompose(View v, int width, int height, int depth) {
            if (depth > 8 || v.getVisibility() != View.VISIBLE || v.getWidth() < .8f * width
                    || v.getHeight() < height || !(v instanceof ViewGroup group)) return null;
            if (v.getClass().getName().equals("androidx.compose.ui.platform.AndroidComposeView")) return v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = visibleCompose(group.getChildAt(i), width, height, depth + 1);
                if (match != null) return match;
            }
            return null;
        }

        static PageBar create(View top, int kind) {
            if (!(top.getParent() instanceof ViewGroup frame)) return null;
            String what = kind == EXPLORE ? "Explore" : kind == SEARCH ? "Search" : kind == INBOX ? "Inbox" : "Profile";
            int rowId = kind == EXPLORE ? exploreRowId : (kind == SEARCH || kind == INBOX) ? searchWrapperId : profileRowId;
            View row = rowId != 0 ? top.findViewById(rowId) : null;
            View inner = (kind == SEARCH || kind == INBOX) && searchActionBarId != 0 ? top.findViewById(searchActionBarId) : null;
            View[] chain = {top, row, inner};
            View carrier = null;
            int color = 0;
            StringBuilder seen = new StringBuilder();
            for (View v : chain) {
                if (v == null) continue;
                Drawable bg = v.getBackground();
                seen.append(' ').append(name(v)).append('=').append(bg == null ? "-" : bg.getClass().getSimpleName());
                if (bg instanceof TopGlass) return null;
                int c = fillColor(bg);
                if (carrier == null && c != 0 && Color.alpha(c) > 0) { carrier = v; color = c; }
                else if (carrier == null && bg != null && c == 0 && !(bg instanceof ColorDrawable)) {
                    if (kind == PROFILE || kind == INBOX) {
                        int sampled = GlassMenuHook.sampleColor(bg, v.getWidth(), v.getHeight());
                        int hi = Math.max(Color.red(sampled), Math.max(Color.green(sampled), Color.blue(sampled)));
                        int lo = Math.min(Color.red(sampled), Math.min(Color.green(sampled), Color.blue(sampled)));
                        if (Color.alpha(sampled) >= 200 && hi - lo <= 36) {
                            carrier = v;
                            color = sampled;
                            continue;
                        }
                        if (Color.alpha(sampled) == 0) continue;
                        return null;
                    }
                    skipped.add(top);
                    ModuleLog.line(TAG + what + " bar background not plain, left alone:" + seen);
                    return null;
                }
            }
            if (carrier == null) {
                carrier = top;
                color = pageColor(top);
            }
            ViewGroup scope = pageScope(frame, kind);
            View watch, clip;
            View pillTop = null, pillHost = null;
            java.util.ArrayDeque<View> pills = new java.util.ArrayDeque<>();
            if (kind == EXPLORE) {
                View grid = gridId != 0 ? frame.findViewById(gridId) : null;
                if (grid == null) return null; // Not laid out yet: the next scan tries again.
                watch = grid;
                clip = grid;
                View pill = pillId != 0 ? frame.findViewById(pillId) : null;
                if (pill != null && !inside(pill, grid)) {
                    View v = pill;
                    while (v.getParent() instanceof View q && q != frame) v = q;
                    if (v.getParent() == frame && frame.indexOfChild(v) < frame.indexOfChild(top)) pillTop = v;
                }
                if (pillTop != null) {
                    // Topmost plain row of the pill overlay in the bar's colour carries the glass.
                    for (View v = pill; v != null; v = v != pillTop && v.getParent() instanceof View q ? q : null) pills.push(v);
                    for (View v : pills) {
                        int c = fillColor(v.getBackground());
                        if (Color.alpha(c) == 255 && (c | 0xFF000000) == (color | 0xFF000000)) { pillHost = v; break; }
                    }
                    seen.append("; pills ").append(pillHost == null ? "clear" : name(pillHost));
                }
            } else if (kind == SEARCH) {
                // Recent searches / results list under the bar (may not be there yet, that's fine).
                View list = gridId != 0 ? frame.findViewById(gridId) : null;
                watch = list;
                clip = list;
            } else if (kind == INBOX) {
                View list = inboxListId != 0 ? scope.findViewById(inboxListId) : null;
                if (list != null && (list.getHeight() == 0 || !list.isShown())) {
                    // The legacy RecyclerView stays GONE next to the Compose inbox.
                    View parent = list.getParent() instanceof View v ? v : null;
                    list = null;
                    for (int i = 0; parent != null && i < 3 && list == null; i++) {
                        list = visibleCompose(parent, top.getWidth(), top.getRootView().getHeight() / 3, 0);
                        if (parent == scope) break;
                        parent = parent.getParent() instanceof View v ? v : null;
                    }
                    if (list == null) return null; // Retry on the next layout.
                }
                if (list == null && gridId != 0) list = scope.findViewById(gridId);
                if (list == null) list = scope.findViewById(android.R.id.list);
                if (list == null) {
                    for (int i = 0; i < scope.getChildCount(); i++) {
                        View ch = scope.getChildAt(i);
                        if (ch != top && !inside(top, ch) && ch.getVisibility() == View.VISIBLE && ch.getHeight() > top.getHeight()) {
                            list = ch;
                            break;
                        }
                    }
                }
                watch = list;
                clip = list;
            } else {
                View coordinator = coordinatorId != 0 ? scope.findViewById(coordinatorId) : null;
                View appBar = appBarId != 0 ? scope.findViewById(appBarId) : null;
                // Instagram already lays the app bar out one bar height down (top margin = bar
                // height) and scrolls it up under the bar: the layout is left exactly as it is.
                watch = appBar != null ? appBar : coordinator;
                clip = null;
            }
            float density = carrier.getResources().getDisplayMetrics().density;
            PageBar p = new PageBar(kind, top, watch, clip, color, density);
            p.apply(chain, carrier, frame, pillTop, pillHost, pills);
            if (kind == INBOX && watch != null && !p.glasses.isEmpty()
                    && watch.getClass().getName().equals("androidx.compose.ui.platform.AndroidComposeView"))
                p.glasses.get(0).edgeSource = new WeakReference<>(watch);
            if (scope != frame && !p.glasses.isEmpty()) {
                View branch = top;
                while (branch.getParent() instanceof View q && q != scope) branch = q;
                p.glasses.get(0).pageBranch = new WeakReference<>(branch);
            }
            carrier.getLocationInWindow(p.at);
            int barY = p.at[1];
            String under = "";
            if (watch != null) {
                watch.getLocationInWindow(p.at);
                under = ", " + name(watch) + " at " + p.at[1] + " pad " + watch.getPaddingTop();
                // Which child of the bar's parent holds the page, and where it is drawn.
                View w = watch;
                while (w.getParent() instanceof View q && q != frame) w = q;
                if (w.getParent() == frame) {
                    under += " (page child " + frame.indexOfChild(w) + " z " + w.getZ() + ", bar child "
                            + frame.indexOfChild(top) + " z " + top.getZ() + ")";
                }
            }
            ModuleLog.line(TAG + "✅ " + what + " on " + name(carrier) + " #" + Integer.toHexString(color)
                    + " bar " + barY + "+" + carrier.getHeight() + under
                    + (p.clipped ? " (was clipped)" : "") + ";" + seen);
            return p;
        }

        private TopGlass glassOn(View host, View branch) {
            TopGlass g = new TopGlass(host, branch, null, color, host.getBackground(), density, GlassConfig.Surface.TOP_BAR);
            g.gate = kind == PROFILE ? GlassTopBarHook::profileOn : kind == INBOX ? GlassTopBarHook::homeOn : GlassTopBarHook::exploreOn;
            g.hideWhenNested = true;
            hosts.add(new WeakReference<>(host));
            originals.add(host.getBackground());
            glasses.add(g);
            host.setBackground(g);
            return g;
        }

        private void clear(View v) {
            Drawable bg = v.getBackground();
            if (bg == null) return;
            cleared.put(v, bg);
            v.setBackground(null);
        }

        private void apply(View[] chain, View carrier, ViewGroup frame, View pillTop, View pillHost,
                           Iterable<View> pills) {
            View top = topRef.get();
            if (top == null) return;
            boolean pillCoversBar = false;
            if (pillHost != null) {
                pillHost.getLocationInWindow(at);
                int pillY = at[1];
                carrier.getLocationInWindow(at);
                pillCoversBar = pillY <= at[1] + 1;
                glassOn(pillHost, pillTop);
                boolean past = false;
                for (View v : pills) {
                    if (v == pillHost) { past = true; continue; }
                    int c = fillColor(v.getBackground());
                    if (past && c != 0 && (c | 0xFF000000) == (color | 0xFF000000)) clear(v);
                }
            }
            if (pillCoversBar) {
                clear(carrier);
            } else {
                TopGlass g = glassOn(carrier, top);
                // Joined to the glass pill row right under it: no fade between the two.
                if (pillHost != null) g.fadeFraction = 0f;
                if (kind == SEARCH) g.noPage = true;
                if (kind == PROFILE) {
                    g.fades(top);
                    g.fadeFraction = 1f;
                    g.profileGradient = true;
                    g.backdropOwnRect = true;
                } else if (kind == INBOX) {
                    g.fades(top);
                    g.fadeFraction = 1f;
                    g.backdropOwnRect = false;
                    g.profileGradient = true;
                }
            }
            boolean past = false;
            for (View v : chain) {
                if (v == null) continue;
                if (v == carrier) { past = true; continue; }
                if (!past) continue;
                int c = fillColor(v.getBackground());
                if (c != 0 && (c | 0xFF000000) == (color | 0xFF000000)) clear(v);
            }
            View clip = clipRef.get();
            if (clip instanceof ViewGroup g && g.getClipToPadding()) {
                g.setClipToPadding(false);
                clipped = true;
            }
            if (kind == EXPLORE || kind == INBOX) {
                raise(frame, top);
                if (pillTop != null) raise(frame, pillTop);
            }
            pre = this::beforeDraw;
            scroll = () -> {
                if (kindOn() && !restored) redraw(false);
            };
            top.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { listen(view, true); }
                @Override public void onViewDetachedFromWindow(View view) { listen(view, false); }
            });
            if (top.isAttachedToWindow()) listen(top, true);
        }

        /** Above the page under it, like Home's bar, so the glass is drawn over the content. */
        private void raise(ViewGroup frame, View v) {
            float pageZ = 0f;
            int idx = frame.indexOfChild(v);
            for (int i = 0; i < idx; i++) {
                View s = frame.getChildAt(i);
                if (s.getVisibility() == View.VISIBLE) pageZ = Math.max(pageZ, s.getZ());
            }
            if (v.getZ() < pageZ) {
                raisedZ.put(v, v.getTranslationZ());
                v.setTranslationZ(v.getTranslationZ() + pageZ - v.getZ());
            }
        }

        private void listen(View v, boolean add) {
            if (restored) return;
            ViewTreeObserver o = v.getViewTreeObserver();
            if (add) {
                o.addOnPreDrawListener(pre);
                o.addOnScrollChangedListener(scroll);
            } else {
                o.removeOnPreDrawListener(pre);
                o.removeOnScrollChangedListener(scroll);
            }
        }

        private void redraw(boolean effect) {
            View top = topRef.get();
            if (top == null || !top.isShown()) return;
            for (int i = 0; i < hosts.size(); i++) {
                View h = hosts.get(i).get();
                if (h == null) continue;
                if (effect) glasses.get(i).invalidateEffect();
                h.invalidate();
            }
            if (effect && stripGlass != null) stripGlass.invalidateEffect();
            if (tail != null) {
                if (effect) tail.invalidateEffect();
                tail.invalidateSelf();
            }
            View page = stripHost.get();
            if (page != null && page.isAttachedToWindow()) page.invalidate();
        }

        void refresh() {
            if (!kindOn()) { restore(); return; }
            View top = topRef.get();
            if (kind == SEARCH && top != null && top.isShown() && !searchShown(top)) {
                // The same shared bar now carries another page's title: stock look there.
                restore();
                return;
            }
            if (kind != PROFILE && top != null) searchPill(top);
            if (top != null && top.isAttachedToWindow() && top.isShown()) redraw(false);
        }

        private WeakReference<View> pillRef = new WeakReference<>(null);
        private Drawable pillOriginal;

        /** The search field itself as a glass capsule (iOS look), over whatever the bar blurs. */
        private void searchPill(View top) {
            View host = null;
            for (int id : new int[]{searchEditId, searchHintsId}) {
                View v = id != 0 ? top.findViewById(id) : null;
                if (v == null || v.getWidth() == 0) continue;
                Drawable bg = v.getBackground();
                if (bg instanceof SearchPill) return;
                if (host == null || bg != null) host = v;
                if (bg != null) break;
            }
            if (host == null) return;
            Drawable bg = host.getBackground();
            pillOriginal = bg;
            pillRef = new WeakReference<>(host);
            boolean dark = Color.luminance(color) < 0.5f;
            host.setBackground(new SearchPill(density, dark));
            if (host.getBackgroundTintList() != null) host.setBackgroundTintList(null);
            if (host.getParent() instanceof ViewGroup row) row.setClipChildren(false);
        }

        private void restorePill() {
            View h = pillRef.get();
            if (h != null && h.getBackground() instanceof SearchPill) h.setBackground(pillOriginal);
            pillRef = new WeakReference<>(null);
        }

        void invalidateNow() {
            if (!kindOn()) { restore(); return; }
            redraw(true);
        }

        private final GlassLook.Damage damage = new GlassLook.Damage();
        private final GlassPinnedBar pinned = new GlassPinnedBar();
        private View visibleGrid(View node, int left, int width, int depth) {
            if (node == null || depth > 5 || !node.isShown() || node.getAlpha() <= .01f) return null;
            int id = node.getId();
            if (id == android.R.id.list || (clipsGridId != 0 && id == clipsGridId)
                    || node.getClass().getSimpleName().endsWith("RecyclerView")) {
                node.getLocationInWindow(at);
                return onProfilePage(at[0] - left, node.getWidth(), width) ? node : null;
            }
            if (node instanceof ViewGroup group) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View match = visibleGrid(group.getChildAt(i), left, width, depth + 1);
                    if (match != null) return match;
                }
            }
            return null;
        }

        private final Rect inboxRect = new Rect();
        private int gapBelowTitle;
        private float joinFade;
        private final Map<android.widget.ImageView, ColorFilter> tabFilters = new java.util.WeakHashMap<>();
        private final ColorFilter lightGlyph = new android.graphics.PorterDuffColorFilter(
                0xffeff2f5, android.graphics.PorterDuff.Mode.SRC_IN);

        private void restoreGlyphs() {
            for (Map.Entry<android.widget.ImageView,ColorFilter> e : tabFilters.entrySet()) {
                android.widget.ImageView icon = e.getKey();
                if (icon != null && icon.getColorFilter() == lightGlyph) icon.setColorFilter(e.getValue());
            }
            tabFilters.clear();
        }

        private final GridHistory history = new GridHistory();
        private int lastGridY = Integer.MIN_VALUE;
        private WeakReference<View> gridRef = new WeakReference<>(null);

        /** Profile: the bar stays, the tabs stop under it, and its glass fades out over what scrolls by. */
        private void stay(View top) {
            if (!(top.getParent() instanceof View frame) || glasses.isEmpty()) return;
            pinned.hold(top, frame, false);
            gapBelowTitle = 0;
            joinFade = 1f;
            View appBar = watchRef.get(), host = hosts.get(0).get();
            float scrolled = 0;
            if (appBar instanceof ViewGroup g && appBar.getId() == appBarId) {
                View tabs = tabsId != 0 ? g.findViewById(tabsId) : null;
                if (tabs != null) {
                    // Offset profiles already have a native stop below the title.
                    boolean offset = appBar.getParent() instanceof View page && page.getTop() > 0;
                    GlassPinnedBar.keepTabs(appBar, tabs, top, !offset);
                    if (tabs.getWidth() > 0 && !(tabs.getBackground() instanceof TopGlass)) {
                        TopGlass pane = null;
                        for (int index = 1; index < hosts.size(); index++) {
                            if (hosts.get(index).get() == tabs) {
                                pane = glasses.get(index);
                                tabs.setBackground(pane);
                                break;
                            }
                        }
                        if (pane == null) pane = glassOn(tabs, appBar);
                        pane.fadeFraction = TopGlass.SOFT_END;
                        pane.lensEdge = false;
                        pane.backdropOwnRect = true;
                        pane.profileGradient = true;
                    }
                    // In the offset profile layout, the grid begins below the pinned tabs.
                    // The regular full-bleed profile still uses normal sibling sampling.
                    if (appBar.getParent() instanceof View coordinator && coordinator.getTop() > 0
                            && tabs.getBackground() instanceof TopGlass pane) {
                        tabs.getLocationInWindow(at);
                        int left = at[0];
                        View pager = pagerId == 0 ? null : coordinator.findViewById(pagerId);
                        View grid = visibleGrid(pager != null ? pager : coordinator, left, tabs.getWidth(), 0);
                        if (grid != gridRef.get()) {
                            history.clear();
                            gridRef = new WeakReference<>(grid);
                            lastGridY = Integer.MIN_VALUE;
                            if (host != null) host.invalidate();
                            tabs.invalidate();
                        }
                        TopGlass title = glasses.get(0);
                        pane.edgeSource = title.edgeSource = gridRef;
                        pane.history = title.history = history;
                        top.getLocationInWindow(at);
                        int inset = clockReach(at[1], density);
                        int gridY = history.update(gridRef.get(), top.getHeight() + tabs.getHeight() + inset);
                        if (gridY != lastGridY) {
                            lastGridY = gridY;
                            tabs.invalidate();
                            if (host != null) host.invalidate();
                        }
                        pane.backdropOwnRect = false;
                        // Keep the tab background on the tab itself. Only the title's
                        // contribution changes as the row approaches its native stop.
                        pane.under = 0;
                        pane.fadeFraction = 0f;
                        fadeViewport(gridRef.get(), 24);
                        tabs.getLocationInWindow(at);
                        int tabY = at[1];
                        top.getLocationInWindow(at);
                        int gap = tabY - at[1] - top.getHeight();
                        gapBelowTitle = bridge(gap, top.getHeight());
                        joinFade = 1f - approach(2f * gap - top.getHeight(), top.getHeight());
                        history.gap = Math.max(0, Math.min(top.getHeight(), gap));
                        title.edgeWeight = approach(gap, top.getHeight());
                        title.headerSource = watchRef;
                        GlassProbe.record("tabs", tabs, gridRef.get());
                    }
                    if (Color.luminance(color) >= .5f) restoreGlyphs();
                    clearNestedFills(tabs, tabs.getWidth(), 0);
                    // Clear solid bands on every wrapper up through profile_header_container and tab_appbar
                    // so the grid/content behind appBar is never hidden by an opaque black strip.
                    for (View strip = tabs.getParent() instanceof View p ? p : null; strip != null;
                         strip = strip.getParent() instanceof View parent ? parent : null) {
                        if (!(strip.getBackground() instanceof TopGlass) && solidFill(strip.getBackground()) != 0) {
                            clear(strip);
                        }
                        if (strip == appBar) break;
                    }
                }
                scrolled = (appBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp ? lp.topMargin : 0) - appBar.getY();
            }
            if (host == null) return;
            TopGlass g = glasses.get(0);
            View branch = g.pageBranch == null ? null : g.pageBranch.get();
            reach(g, host, branch != null && branch.getParent() instanceof View page ? page : frame, scrolled, 10);
            GlassProbe.record("profile", host, appBar);
            if (g.headerSource != null) {
                g.under = gapBelowTitle;
                host.getLocationInWindow(at);
                g.over = clockReach(at[1], density);
                if (g.over > 0 || g.under > 0) open(g.opened, host, host.getRootView());
            }
            g.fadeFraction = TopGlass.SOFT_END * (g.edgeSource != null && g.edgeSource.get() != null ? joinFade : 1f);
            g.backdropOwnRect = false;
        }

        private void clearNestedFills(View v, int minWidth, int depth) {
            if (!(v instanceof ViewGroup row) || depth > 4) return;
            for (int j = 0; j < row.getChildCount(); j++) {
                View child = row.getChildAt(j);
                if (tabIconId != 0 && child.getId() == tabIconId && child instanceof android.widget.ImageView icon
                        && Color.luminance(color) < .5f && icon.getColorFilter() != lightGlyph) {
                    tabFilters.put(icon, icon.getColorFilter());
                    icon.setColorFilter(lightGlyph);
                }
                if (child.getWidth() >= minWidth * .85f && !(child.getBackground() instanceof TopGlass)
                        && solidFill(child.getBackground()) != 0) {
                    clear(child);
                }
                clearNestedFills(child, minWidth, depth + 1);
            }
        }

        private static int solidFill(Drawable bg) {
            if (bg == null) return 0;
            int c = fillColor(bg);
            if (c == 0 && bg instanceof android.graphics.drawable.StateListDrawable sl) c = fillColor(sl.getCurrent());
            return Color.alpha(c) > 0 ? c : 0;
        }

        private boolean beforeDraw() {
            try {
                if (!kindOn()) { restore(); return true; }
                View top = topRef.get();
                if (kind == PROFILE && top != null && top.isAttachedToWindow() && !restored) stay(top);
                if (kind == INBOX && top != null && top.isAttachedToWindow() && !restored
                        && top.getParent() instanceof View frame && !glasses.isEmpty()) {
                    View host = hosts.get(0).get();
                    View list = watchRef.get();
                    if (host != null) {
                        float scrolled = 0f;
                        if (list != null && (glasses.get(0).edgeSource != null || list.canScrollVertically(-1))) {
                            scrolled = 24f * density;
                        }
                        TopGlass glass = glasses.get(0);
                        View branch = glass.pageBranch == null ? null : glass.pageBranch.get();
                        reach(glass, host, branch != null && branch.getParent() instanceof View page ? page : frame, scrolled, 14);
                        glass.fadeFraction = TopGlass.SOFT_END;
                        if (glass.edgeSource != null) {
                            glass.insetInbox = true;
                            glass.under = 0;
                            glass.fadeFraction = 0f;
                            fadeViewport(list, 30);
                        }

                        GlassProbe.record("inbox", host, list);
                    }
                }
                if (top == null || !top.isShown()) return true;
                for (int i = 0; i < hosts.size(); i++) {
                    View h = hosts.get(i).get();
                    if (h != null && h.getBackground() != glasses.get(i) && i == 0
                            && (kind == PROFILE || kind == INBOX) && solidFill(h.getBackground()) == color) {
                        originals.set(i, h.getBackground());
                        h.setBackground(glasses.get(i));
                    }
                    if (h != null && h.getBackground() != glasses.get(i) && !lostLogged) {
                        lostLogged = true;
                        ModuleLog.line(TAG + "Instagram set the " + what()
                                + " bar background again on " + name(h));
                    }
                }
                View watch = watchRef.get();
                int watchY = 0, firstTop = 0, count = 0;
                if (watch != null) {
                    watch.getLocationInWindow(at);
                    watchY = at[1];
                    if (watch instanceof ViewGroup g && g.getChildCount() > 0) {
                        count = g.getChildCount();
                        firstTop = g.getChildAt(0).getTop();
                    }
                }
                top.getLocationInWindow(at);
                int topY = at[1];
                if (kind == PROFILE && looks < 6) lookAtProfile(top, watch, topY, watchY);
                boolean changed = false;
                if (watchY != sigWatchY || firstTop != sigFirstTop || count != sigCount || topY != sigTopY) {
                    sigWatchY = watchY;
                    sigFirstTop = firstTop;
                    sigCount = count;
                    sigTopY = topY;
                    changed = true;
                }
                // Compose scrolls inside a stationary host. Its dirty frames
                // must refresh both pieces before the 100ms idle throttle.
                boolean composeFrame = kind == INBOX && watch != null && watch.isDirty()
                        && watch.isShown() && watch.getGlobalVisibleRect(inboxRect);
                if (changed || composeFrame || damage.due(top)) redraw(false);
            } catch (Throwable t) {
                ModuleLog.errorOnce(TAG + "⚠️ " + t);
            }
            return true;
        }

        /**
         * Log line for the profile when the bar or the app bar under it moves on its own (a few
         * times per bar): where they are, the app bar's top margin, the bar's shift, fade and Z.
         */
        private void lookAtProfile(View top, View appBar, int topY, int appBarY) {
            int margin = appBar != null && appBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams mp ? mp.topMargin : -1;
            int vis = top.getVisibility() == View.VISIBLE && top.getAlpha() > 0.01f ? 1 : 0;
            int key = ((((margin * 31 + top.getHeight()) * 31 + Math.round(top.getTranslationY())) * 31 + vis) * 31
                    + Math.round(top.getZ())) * 31 + (appBar != null && appBar.getTop() == margin ? 1 : 0);
            if (key == lookKey) return;
            lookKey = key;
            looks++;
            ModuleLog.line(TAG + "Profile bar " + topY + "+" + top.getHeight() + " ty " + top.getTranslationY()
                    + " a " + top.getAlpha() + " z " + top.getZ() + "; app bar at " + appBarY
                    + " top " + (appBar == null ? "-" : appBar.getTop()) + " margin " + margin);
        }

        /** The clock strip above Explore's bar (edge to edge), as one piece with the bar. */
        static boolean strip(Canvas c, View page, Rect b, int strip, float solid) {
            if (all.isEmpty()) return false;
            for (PageBar p : all.values()) {
                View top = p.topRef.get();
                if (p.restored || !p.kindOn() || top == null || !top.isAttachedToWindow() || !top.isShown()
                        || p.glasses.isEmpty() || !inside(top, page)) continue;
                View host = p.hosts.get(0).get();
                if (host == null || host.getBackground() != p.glasses.get(0)) continue;
                // Only for a bar that sits under the strip, not one at the very top of its page.
                top.getLocationInWindow(pos);
                int barY = pos[1];
                page.getLocationInWindow(pos);
                if (barY - pos[1] < strip / 2) continue;
                if (p.kind == PROFILE) {
                    TopGlass title = p.glasses.get(0);
                    if (title.coversClock) return true;
                    if (title.headerSource == null) continue;
                }
                return p.strip(c, page, b, strip, solid, top);
            }
            return false;
        }

        boolean strip(Canvas c, View page, Rect b, int strip, float solid, View top) {
            if (stripGlass == null || stripHost.get() != page) {
                stripGlass = new TopGlass(page, top, null, color, null, density, GlassConfig.Surface.TOP_BAR);
                stripGlass.noPage = kind == SEARCH;
                stripGlass.gate = kind == PROFILE ? GlassTopBarHook::profileOn : GlassTopBarHook::exploreOn;
                stripHost = new WeakReference<>(page);
            }
            if (kind == PROFILE) {
                TopGlass title = glasses.get(0);
                stripGlass.edgeSource = title.edgeSource;
                stripGlass.headerSource = title.headerSource;
                stripGlass.edgeWeight = title.edgeWeight;
                stripGlass.history = history;
                stripGlass.profileGradient = true;
                stripRect.set(b.left, b.top, b.right, b.top + strip);
                return stripGlass.paint(c, page, stripRect, stripRect.bottom, 1f);
            }
            int more = Math.round((b.height() - strip) * Math.max(0f, 1f - solid));
            stripRect.set(b.left, b.top, b.right, b.top + strip + more);
            stripGlass.backdropArea.set(b);
            float alone = Math.max(0f, 1f - solid);
            stripGlass.heavy = alone > 0.5f;
            stripGlass.veil = alone;
            return stripGlass.paint(c, page, stripRect, more > 0 ? b.top + strip : stripRect.bottom, 1f);
        }

        private void restore() {
            if (restored) return;
            restored = true;
            removeTail();
            restoreGlyphs();
            history.clear();
            View top = topRef.get();
            restorePill();
            try {
                if (top != null) listen(top, false);
            } catch (Throwable ignored) {}
            try {
                for (int i = 0; i < hosts.size(); i++) {
                    View h = hosts.get(i).get();
                    if (h != null && h.getBackground() == glasses.get(i)) h.setBackground(originals.get(i));
                }
                for (Map.Entry<View, Drawable> e : new LinkedHashMap<>(cleared).entrySet())
                    if (e.getKey() != null && e.getKey().getBackground() == null) e.getKey().setBackground(e.getValue());
                cleared.clear();
                for (TopGlass g : glasses) close(g.opened);
                if (kind == PROFILE && watchRef.get() != null) GlassPinnedBar.keepTabs(watchRef.get(), null, null, false);
                View clip = clipRef.get();
                if (clipped && clip instanceof ViewGroup g) g.setClipToPadding(true);
                for (Map.Entry<View, Float> e : new LinkedHashMap<>(raisedZ).entrySet())
                    if (e.getKey() != null) e.getKey().setTranslationZ(e.getValue());
                raisedZ.clear();
                all.values().remove(this);
                View page = stripHost.get();
                if (page != null && page.isAttachedToWindow()) page.invalidate();
                ModuleLog.line(TAG + "off, " + what() + " bar put back");
            } catch (Throwable t) {
                ModuleLog.error(TAG + "⚠️ restore: " + t);
            }
        }
    }

    /** Explore's search field as a frosted glass capsule. */
    private static final class SearchPill extends Drawable {
        private final float density;
        private final boolean dark;
        private final RectF rect = new RectF();

        SearchPill(float density, boolean dark) { this.density = density; this.dark = dark; }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            if (!exploreOn() || b.isEmpty()) return;
            try {
                rect.set(b);
                GlassLook.chatDrop(c, rect, rect.height() / 2f, density, dark,
                        dark ? 0xFF2C2C2E : 0xFFFFFFFF, GlassConfig.resolve(GlassConfig.Surface.TOP_BAR));
            } catch (Throwable ignored) {}
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Glass backdrop for the top bar, status strip, and DM chat header, driven live by
     * {@link GlassConfig} and {@link GlassLook}.
     */
    static volatile String lastTopSource = "not drawn";
    static boolean onProfilePage(int offset, int width, int viewport) {
        return viewport > 0 && width >= .85f * viewport && Math.abs(offset) <= .2f * viewport;
    }

    static int bridge(int gap, int height) {
        if (gap <= 0 || height <= 0 || gap >= height) return 0;
        // Close the whole gap nearby. Ease out farther away so the
        // backdrop never jumps over profile content as the tabs recede.
        return Math.round(gap * approach(2f * gap - height, height));
    }

    static int clockReach(int y, float density) {
        return y > 0 && y <= 80f * density ? y : 0;
    }

    static int missingBand(int firstTop, int reach) {
        return Math.max(0, Math.min(reach, reach + firstTop));
    }

    // Retain only the foot of the outgoing photo row, keyed to its successor.
    // RecyclerView detaches it at y=0 even though the bars extend above y=0.
    private static final class GridHistory {
        WeakReference<View> owner = new WeakReference<>(null), next = new WeakReference<>(null);
        RenderNode previous, outgoing;
        WeakReference<View> leading = new WeakReference<>(null);
        final java.util.ArrayList<RenderNode> earlier = new java.util.ArrayList<>();
        int y, span, width, gap;

        void clear() {
            previous = outgoing = null;
            earlier.clear();
            leading.clear();
            owner.clear();
            next.clear();
        }

        int update(View source, int reach) {
            if (!(source instanceof ViewGroup grid) || grid.getChildCount() < 2
                    || reach <= 0 || grid.getWidth() <= 0 || Build.VERSION.SDK_INT < 31) {
                clear();
                return 0;
            }
            View first = grid.getChildAt(0);
            int columns = 1;
            while (columns < grid.getChildCount() && grid.getChildAt(columns).getTop() < first.getBottom())
                columns++;
            View second = columns < grid.getChildCount() ? grid.getChildAt(columns) : null;
            if (owner.get() != grid || width != grid.getWidth() || span != reach
                    || !grid.canScrollVertically(-1)) clear();
            owner = new WeakReference<>(grid);
            width = grid.getWidth();
            span = reach;
            y = Math.round(first.getY()) - grid.getScrollY();
            if (leading.get() != first) {
                if (next.get() == first) {
                    if (earlier.size() >= 8) earlier.remove(0);
                    earlier.add(previous);
                    previous = outgoing;
                    outgoing = null;
                } else if (second != null && leading.get() == second) {
                    outgoing = previous;
                    previous = earlier.isEmpty() ? null : earlier.remove(earlier.size() - 1);
                } else {
                    earlier.clear();
                    previous = outgoing = null;
                }
                leading = new WeakReference<>(first);
            }
            if (next.get() != second) next = new WeakReference<>(second);
            if (outgoing == null && y < 0 && first.getHeight() >= reach && second != null
                    && second.getTop() - first.getBottom() < reach / 5) {
                RenderNode node = new RenderNode("ie_profile_row_end");
                int w = (width + 1) / 2, h = (reach + 1) / 2;
                node.setPosition(0, 0, w, h);
                RecordingCanvas canvas = node.beginRecording(w, h);
                try {
                    canvas.scale(w / (float)width, h / (float)reach);
                    canvas.translate(0, reach - second.getTop());
                    for (int i = 0; i < columns; i++) {
                        View cell = grid.getChildAt(i);
                        int saved = canvas.save();
                        canvas.translate(cell.getX(), cell.getY());
                        GlassLook.drawSkippingVideo(canvas, cell);
                        canvas.restoreToCount(saved);
                    }
                } finally { node.endRecording(); }
                outgoing = node;
            }
            return y;
        }

        void draw(Canvas canvas, View grid, float x, float top) {
            if (Build.VERSION.SDK_INT < 31 || owner.get() != grid || previous == null || !previous.hasDisplayList()
                    || missingBand(y, span) == 0) return;
            int save = canvas.save();
            canvas.translate(x, top + y - span);
            canvas.scale(width / (float)previous.getWidth(), span / (float)previous.getHeight());
            canvas.drawRenderNode(previous);
            canvas.restoreToCount(save);
        }
    }

    static final class TopGlass extends Drawable {
        final int color;
        final float density;
        final GlassConfig.Surface surface;
        private final WeakReference<View> host, branch, row;
        private WeakReference<View> pageBranch;
        private final Drawable original;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edgeLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fade = new Paint();
        private final Rect glassRect = new Rect();
        private final RectF areaF = new RectF();
        private final int[] loc = new int[2];
        private final int[] other = new int[2];
        private Object clipNode, blurNode, lensShader;
        private final GlassLook.Pace pace = new GlassLook.Pace(TOP_GAP_MS);
        /**
         * Status strips grow while the header slides away: their backdrop is recorded once for the
         * full strip and only clipped to what shows, so a slide doesn't re-record every frame.
         */
        final Rect backdropArea = new Rect();
        private int effectKey = Integer.MIN_VALUE, fadeFrom = -1, fadeTo = -1;
        private boolean drawing, failedLogged;
        boolean heavy;
        float veil;
        java.util.function.BooleanSupplier gate = GlassTopBarHook::homeOn;
        /** Optional cap on veil opacity (0..1); below 0 uses the resolved config directly. */
        float veilScale = 1f;
        boolean profileGradient, insetInbox;
        private Object ambientNode;
        GridHistory history;
        float fadeFraction = 0.42f;
        /** The lower edge bends what passes under it; off where the bar fades into the page. */
        boolean lensEdge = true;
        /**
         * Draw nothing while another top glass records its backdrop: two glass pieces stacked on
         * Explore (search bar over the pill row) then blur the page itself, not each other.
         */
        boolean hideWhenNested;
        /** Blur only what lies behind the bar itself, nothing above or below it bleeds in. */
        boolean backdropOwnRect;
        /**
         * Glass colour only, no page drawn into it: the search page's list starts below its bar
         * and its rows' tap ripples are projected outside the row, which hwui cannot replay in
         * another node (RenderThread crash leaving the page).
         */
        boolean noPage;
        boolean photoOnly;
        WeakReference<View> edgeSource, headerSource;
        float edgeWeight = 1f;
        /** Where the soft end of a bar starts, from its foot; the icons stay above it. */
        static final float SOFT_END = 0.38f;
        /** Drawn beyond the bar's own box: up behind the clock, and down over the page. */
        int over, under;
        /** The last frame drew the part behind the clock too. */
        boolean coversClock;
        /** Views that let it draw there. */
        final java.util.Set<ViewGroup> opened = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
        private GlassDrops drops;
        private WeakReference<View> buttons = new WeakReference<>(null);
        private static int recording;

        /** The look of the chat header: the blur runs out at the foot, the buttons are the glass. */
        void fades(View buttonRow) {
            lensEdge = false;
            fadeFraction = SOFT_END;
            drops = new GlassDrops(density);
            buttons = new WeakReference<>(buttonRow);
        }

        TopGlass(View host, View branch, View row, int color, Drawable original, float density,
                 GlassConfig.Surface surface) {
            this.host = new WeakReference<>(host);
            this.branch = new WeakReference<>(branch);
            this.row = new WeakReference<>(row);
            this.color = color;
            this.original = original;
            this.density = density;
            this.surface = surface == null ? GlassConfig.Surface.TOP_BAR : surface;
            fade.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT));
        }

        void invalidateEffect() {
            effectKey = Integer.MIN_VALUE;
            if (drops != null) drops.invalidateEffect();
        }

        @Override
        protected void onBoundsChange(Rect b) {
            if (original != null) original.setBounds(b);
        }

        @Override
        public void draw(Canvas c) {
            View v = host.get();
            Rect b = getBounds();
            coversClock = false;
            if (hideWhenNested && recording > 0 && gate.getAsBoolean()) return;
            if (!gate.getAsBoolean() || v == null || b.isEmpty() || drawing || !c.isHardwareAccelerated()) {
                if (original != null) original.draw(c);
                return;
            }
            float rowAlpha = 1f;
            glassRect.set(b);
            View r = row.get();
            if (r != null && r != v && r.isAttachedToWindow()) {
                v.getLocationInWindow(loc);
                r.getLocationInWindow(other);
                int dx = other[0] - loc[0], dy = other[1] - loc[1];
                if (!glassRect.intersect(dx, dy, dx + r.getWidth(), dy + r.getHeight())) return;
                for (View q = r; q != null && q != v; q = q.getParent() instanceof View p ? p : null)
                    rowAlpha *= q.getVisibility() == View.VISIBLE ? q.getAlpha() : 0f;
                if (rowAlpha <= 0f) return;
            }
            glassRect.top -= over;
            if (GlassConfig.resolve(surface).style != GlassConfig.Style.SOLID) glassRect.bottom += under;
            int from = glassRect.bottom - Math.round(glassRect.height() * fadeFraction);
            boolean drawn = paint(c, v, glassRect, from, rowAlpha);
            if (!drawn && original != null) original.draw(c);
            coversClock = drawn && over > 0 && rowAlpha > 0.99f;
            View row = buttons.get();
            if (drawn && drops != null && row != null && row.isAttachedToWindow()) {
                try {
                    int base = themed(color) | 0xFF000000;
                    drops.draw(c, v, row, base, GlassLook.luminance(base) < 0.5f, GlassConfig.resolve(surface));
                } catch (Throwable t) {
                    drops = null;
                    ModuleLog.error(TAG + "⚠️ buttons: " + t);
                }
            }
        }

        private final GlassLook.Cache cache = new GlassLook.Cache();
        private boolean painted, textureBehind;

        boolean paint(Canvas c, View v, Rect area, int from, float alpha) {
            if (drawing || area.isEmpty()) return false;
            GlassConfig.Params p = GlassConfig.resolve(surface);
            long key = GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(
                    GlassLook.Pace.mix(GlassLook.Pace.mix(System.identityHashCode(p), from), alpha), veil), veilScale),
                    (long) themed(color)), heavy ? 1 : 0), IgThemeEngine.isActive() ? 1 : 0);
            key = GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(key,
                    backdropArea.left), backdropArea.top), backdropArea.right), backdropArea.bottom);
            key = GlassLook.Pace.mix(GlassLook.Pace.mix(key, (backdropOwnRect ? 1 : 0) + (noPage ? 2 : 0)), fadeFraction);
            if (edgeSource != null) {
                key = GlassLook.Pace.mix(key, edgeWeight);
                key = GlassLook.Pace.mix(key, System.identityHashCode(edgeSource.get()));
            }
            boolean backdrop = p.style != GlassConfig.Style.SOLID && GlassLook.needsBackdrop(p);
            cache.live = pace.live = (insetInbox || history != null || GlassLook.usesLens(p)) && !textureBehind;
            boolean fresh = backdrop && pace.timeToRecord(v);
            if (cache.draw(c, area.left, area.top, area.right, area.bottom, key, fresh,
                    rc -> painted = paintNow(rc, v, area, from, alpha))) return painted;
            return paintNow(c, v, area, from, alpha);
        }

        private static int themed(int base) {
            if (IgThemeEngine.isActive()) {
                try { return IgColorRemapEngine.remap(base); } catch (Throwable ignored) {}
            }
            return base;
        }

        private boolean paintNow(Canvas c, View v, Rect area, int from, float alpha) {
            int base = color;
            if (IgThemeEngine.isActive()) {
                try { base = IgColorRemapEngine.remap(base); } catch (Throwable ignored) {}
            }
            GlassConfig.Params p = GlassConfig.resolve(surface);
            boolean dark = GlassLook.luminance(base) < 0.5f;
            // A bar as wide as the page must melt into it: the page's own colour, not plain black
            // or white, which drew a darker strip behind the title on a page that isn't black.
            int tintRgb = p.tintMode == GlassConfig.TintMode.AUTO ? base : GlassLook.resolveTintColor(base, dark, p);
            boolean solidStyle = p.style == GlassConfig.Style.SOLID;
            boolean edge = !profileGradient && !solidStyle && !heavy && lensEdge && from < area.bottom && backdropArea.isEmpty()
                    && GlassLook.usesLens(p) && p.usesLens();
            boolean blurred = false;
            drawing = true;
            int save = c.save();
            try {
                c.saveLayerAlpha(area.left, area.top, area.right, area.bottom, Math.round(255 * alpha));
                if (!solidStyle && GlassLook.needsBackdrop(p)) {
                    blurred = blur(c, area, v, base | 0xFF000000, p, edge);
                } else {
                    blurred = true; // Solid or 0-blur Clear draws directly over the live feed.
                }
                if (!blurred && profileGradient && !solidStyle) blurred = true;
                if (blurred) {
                    float a = p.tintAlpha(dark, !solidStyle);
                    if (!solidStyle && p.style != GlassConfig.Style.CLEAR) {
                        // Gently keep icons readable when top bar sits directly over bright photos.
                        a = Math.min(0.92f, (a + 0.08f) * veilScale);
                    } else if (!solidStyle) {
                        a = Math.min(0.92f, a * veilScale);
                    }
                    a += (0.84f - a) * veil;
                    if (profileGradient && !solidStyle) a = Math.min(a, insetInbox ? .06f : history != null ? .18f : .38f);
                    fill.setColor((tintRgb & 0x00FFFFFF) | (Math.round(255 * Math.max(0f, Math.min(1f, a))) << 24));
                    c.drawRect(area, fill);

                    // Top bar and status strip join seamlessly at y = statusBarHeight: omit per-rect
                    // top sheen glow so no bright horizontal seam appears between clock and header.

                    // Soft edge line along the lower edge in Solid style (only when not seamlessly joined below).
                    if (p.edgeHighlight > 0 && solidStyle && from < area.bottom) {
                        edgeLine.setColor((Math.round(255 * (dark ? 0.18f : 0.12f) * p.edgeFactor()) << 24)
                                | (dark ? 0x00FFFFFF : 0x00000000));
                        edgeLine.setStrokeWidth(Math.max(1f, density * 0.75f));
                        c.drawLine(area.left, area.bottom - 0.5f, area.right, area.bottom - 0.5f, edgeLine);
                    }

                    if (!solidStyle && !edge && from < area.bottom) {
                        if (from != fadeFrom || area.bottom != fadeTo) {
                            fade.setShader(new LinearGradient(0, from, 0, area.bottom,
                                    new int[]{0x00000000, 0x30000000, 0xA0000000, 0xFF000000},
                                    new float[]{0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP));
                            fadeFrom = from;
                            fadeTo = area.bottom;
                        }
                        c.drawRect(area.left, Math.max(from, area.top), area.right, area.bottom, fade);
                    }
                }
            } catch (Throwable t) {
                blurred = false;
                if (!failedLogged) {
                    failedLogged = true;
                    ModuleLog.error(TAG + "⚠️ draw: " + t);
                }
            } finally {
                c.restoreToCount(save);
                drawing = false;
            }
            return blurred;
        }

        @android.annotation.TargetApi(31)
        private boolean blur(Canvas c, Rect g, View v, int opaque, GlassConfig.Params p, boolean edge) {
            if (clipNode == null) {
                clipNode = new RenderNode("ie_topbar_clip");
                blurNode = new RenderNode("ie_topbar_blur");
            }
            RenderNode clip = (RenderNode) clipNode;
            RenderNode blur = (RenderNode) blurNode;
            Rect shown = g;
            if (!backdropArea.isEmpty() && backdropArea.contains(g)) g = backdropArea;
            int w = g.width(), h = g.height();
            float blurDp = heavy ? Math.max(24f, p.blurDp() + 12f)
                    : (p.blur > 0 ? p.blurDp() + (edge || p.style == GlassConfig.Style.CLEAR ? 2f : 8f) : 0f);
            // Compose starts below the title. Diffuse the actual edge over a
            // wider kernel without translating the avatars into the header.
            if (insetInbox && blurDp > 0f) blurDp = Math.min(blurDp, 16f);
            int m = Math.max(Math.round(GlassLook.MARGIN_DP * density),
                    Math.min(Math.round(64f * density), Math.round(blurDp * 2f * density)));
            // The bar's lower edge is a lens like every other glass ({@code edge}); status strips
            // use blur + vibrancy alone, so no seam shows across y = statusBarHeight.
            // A wide blur hides detail anyway: the backdrop is drawn and blurred at a third (or
            // half) of its size, so the GPU blurs far fewer pixels on every scrolled frame.
            float blurPx = blurDp * density;
            if (insetInbox) m = Math.round(72f * density);
            int down = insetInbox ? 2 : history != null ? 2 : blurPx >= 24f ? 3 : blurPx >= 12f ? 2 : 1;
            int key = ((p.effectFingerprint() * 31) ^ (heavy ? 2 : 0) ^ (edge ? 4 : 0)) * 7 + down;
            boolean moved = false;
            if (edge) {
                if (lensShader == null) lensShader = GlassLook.newLens();
                moved = GlassLook.setBarUniforms(lensShader, m, w, h, density, p, down);
            }
            if (key != effectKey || moved) {
                RenderEffect fx = GlassLook.effect(blurPx / down, p, edge ? lensShader : null);
                blur.setRenderEffect(fx);
                effectKey = key;
            }
            int bw = w + 2 * m, bh = h + 2 * m;
            v.getLocationInWindow(loc);
            float ox = loc[0] + g.left - m, oy = loc[1] + g.top - m;

            long geo = GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(GlassLook.Pace.mix(
                    GlassLook.Pace.mix(key, g.width()), g.height()), bw), bh), 0f), 0f);   // not its place: the header slides every frame while the feed scrolls, a frame-old blur there looks the same
            View edgeView = edgeSource == null ? null : edgeSource.get();
            if (edgeView != null) {
                edgeView.getLocationInWindow(other);
                geo = GlassLook.Pace.mix(geo, sampleY(oy, other[1], edgeView.getScrollY()));
                geo = GlassLook.Pace.mix(geo, System.identityHashCode(edgeView));
                geo = GlassLook.Pace.mix(geo, edgeWeight);
                if (history != null) geo = GlassLook.Pace.mix(geo, history.y);
            }
            geo = GlassLook.Pace.mix(GlassLook.Pace.mix(geo, opaque), (backdropOwnRect ? 1 : 0) + (noPage ? 2 : 0));
            int save = c.save();
            c.clipRect(shown);
            try {
                if (!moved && !pace.due(v, geo, blur.hasDisplayList() && clip.hasDisplayList())) {
                    c.drawRenderNode(clip);                      // the last backdrop, still in place
                    return true;
                }
                record(clip, blur, g, v, opaque, w, h, m, bw, bh, ox, oy, down);
                c.drawRenderNode(clip);
                return true;
            } finally {
                c.restoreToCount(save);
            }
        }

        @android.annotation.TargetApi(31)
        private void record(RenderNode clip, RenderNode blur, Rect g, View v, int opaque,
                            int w, int h, int m, int bw, int bh, float ox, float oy, int down) {
            int sw = (bw + down - 1) / down, sh = (bh + down - 1) / down;
            blur.setPosition(0, 0, sw, sh);
            RecordingCanvas rc = blur.beginRecording(sw, sh);
            recording++;
            try {
                if (!profileGradient || history != null && edgeWeight >= 1f) rc.drawColor(opaque);
                if (down > 1) rc.scale(1f / down, 1f / down);
                if (backdropOwnRect) rc.clipRect(0, m, bw, m + h);
                boolean previousTexture = GlassLook.sawTextureVideo;
                GlassLook.sawTextureVideo = false;
                try {
                    if (!noPage && !sampleEdge(rc, v, ox, oy, m, h))
                        drawBehind(rc, pageBranch == null ? branch.get() : pageBranch.get(), ox, oy, bw, bh);
                    textureBehind = GlassLook.sawTextureVideo;
                    if (!noPage && !profileGradient) lastTopSource = textureBehind ? "texture" : "view";
                    if (textureBehind && v.isShown()) v.postInvalidateDelayed(33);
                } finally {
                    GlassLook.sawTextureVideo = previousTexture;
                }
            } finally {
                recording--;
                blur.endRecording();
            }
            clip.setPosition(g.left, g.top, g.right, g.bottom);
            clip.setClipToBounds(true);
            RecordingCanvas cc = clip.beginRecording(w, h);
            try {
                if (!profileGradient) cc.drawColor(opaque);
                cc.translate(-m, -m);
                if (down > 1) cc.scale(down, down);
                cc.drawRenderNode(blur);
            } finally {
                clip.endRecording();
            }
        }

        // Draw only at the live window coordinates. Compose clips its own rows,
        // so only the part under the soft tail is available on an inset inbox.
        private boolean sampleEdge(Canvas rc, View hostView, float ox, float oy, int margin, int height) {
            View source = edgeSource == null ? null : edgeSource.get();
            if (headerSource != null && (edgeWeight < 1f || source == null)) {
                View header = headerSource.get();
                if (header != null && header.isShown() && !inside(hostView, header)) {
                    header.getLocationInWindow(other);
                    int layer = rc.save();
                    try {
                        rc.saveLayerAlpha(0, 0, hostView.getWidth() + 2 * margin, height + 2 * margin,
                                source == null ? 255 : Math.round(255 * (1f - edgeWeight)));
                        rc.translate(other[0] - ox - header.getScrollX(), other[1] - oy - header.getScrollY());
                        GlassLook.drawSkippingVideo(rc, header);
                    } finally { rc.restoreToCount(layer); }
                    if (edgeWeight <= 0f || source == null) return true;
                }
            }
            if (source == null || !source.isShown() || source.getWidth() <= 0 || source.getHeight() <= 0
                    || source.getRootView() != hostView.getRootView() || inside(hostView, source)) return false;
            source.getLocationInWindow(other);
            float dx = other[0] - ox, dy = sampleY(oy, other[1], 0);
            if (Math.abs(dx - margin) > source.getWidth() * .2f || edgeWeight <= 0f) return false;
            int save = rc.save();
            try {
                if (edgeWeight < 1f)
                    rc.saveLayerAlpha(0, 0, source.getWidth() + 2 * margin, height + 2 * margin,
                            Math.round(255 * edgeWeight));
                // Use the same boundary for both halves of the gradient.
                // When no prior row exists, fill only the missing part behind the bars.
                if (Build.VERSION.SDK_INT >= 31 && (insetInbox || history != null)) {
                    float end = history == null ? dy : dy + Math.min(0, history.y);
                    if (end > 0f) drawEdgeColour(rc, source, dx, dy, end);
                }
                // Attached grid rows may really extend above the RecyclerView.
                // Replay just that clipped region, never a copy of the next row.
                if (history != null && source instanceof ViewGroup grid && dy > 0f) {
                    int above = rc.save();
                    // A recycled row may have been captured before its images
                    // arrived. Never let it replace the live edge completely.
                    if (history.previous != null && history.y > -history.span) {
                        int retained = rc.saveLayerAlpha(dx, 0f, dx + grid.getWidth(), dy, 160);
                        history.draw(rc, grid, dx, dy);
                        rc.restoreToCount(retained);
                    }
                    rc.clipRect(dx, 0f, dx + grid.getWidth(), dy);
                    for (int i = 0; i < grid.getChildCount(); i++) {
                        View row = grid.getChildAt(i);
                        if (!row.isShown() || row.getAlpha() <= 0f || row.getY() >= grid.getScrollY()) continue;
                        row.getLocationInWindow(other);
                        float y = sampleY(oy, other[1], row.getScrollY());
                        if (y + row.getHeight() <= 0 || y >= height + 2 * margin) continue;
                        int item = rc.save();
                        rc.translate(other[0] - ox - row.getScrollX(), y);
                        rc.clipRect(0, 0, row.getWidth(), row.getHeight());
                        GlassLook.drawSkippingVideo(rc, row);
                        rc.restoreToCount(item);
                    }
                    rc.restoreToCount(above);
                }
                if (dy < height + 2 * margin) {
                    rc.translate(dx, dy);
                    rc.clipRect(0, 0, source.getWidth(), source.getHeight());
                    rc.translate(-source.getScrollX(), -source.getScrollY());
                    GlassLook.drawSkippingVideo(rc, source);
                }
            } finally { rc.restoreToCount(save); }
            return true;
        }

        @android.annotation.TargetApi(31)
        private void drawEdgeColour(Canvas rc, View source, float x, float boundary, float end) {
            if (ambientNode == null) {
                RenderNode node = new RenderNode("ie_edge_colour");
                node.setPosition(0, 0, 96, 24);
                node.setRenderEffect(RenderEffect.createBlurEffect(1.8f, insetInbox ? 10f : 5f, android.graphics.Shader.TileMode.CLAMP));
                ambientNode = node;
            }
            RenderNode node = (RenderNode) ambientNode;
            RecordingCanvas field = node.beginRecording(96, 24);
            try {
                field.scale(96f / source.getWidth(), 24f / ((insetInbox ? 40f : 104f) * density));
                GlassLook.drawSkippingVideo(field, source);
            } finally { node.endRecording(); }
            float span = insetInbox ? 56f * density : history.span + history.gap + 64f * density;
            // Include the blur kernel beyond the top, including during docking.

            int saved = rc.save();
            rc.clipRect(x, 0, x + source.getWidth(), end);
            rc.translate(x, boundary - span);
            rc.scale(source.getWidth() / 96f, span / 24f);
            rc.drawRenderNode(node);
            rc.restoreToCount(saved);
        }

        private void drawBehind(Canvas rc, View branch, float ox, float oy, int bw, int bh) {
            if (branch == null) return;
            if (photoOnly) {
                branch.getLocationInWindow(other);
                int save = rc.save();
                try {
                    rc.translate(other[0] - ox - branch.getScrollX(), other[1] - oy - branch.getScrollY());
                    rc.scale(branch.getScaleX(), branch.getScaleY());
                    GlassLook.drawSkippingVideo(rc, branch);
                } finally { rc.restoreToCount(save); }
                return;
            }
            for (int up = 0; up < 3 && branch.getParent() instanceof ViewGroup p && p.getChildCount() == 1
                    && p.getId() != android.R.id.content; up++) {
                branch = p;
            }
            if (!(branch.getParent() instanceof ViewGroup parent)) return;
            int idx = parent.indexOfChild(branch);
            float bz = branch.getZ();
            // What Android draws before the bar: lower Z first, then the earlier siblings of the
            // same Z. A page added after the bar but kept under it by the bar's elevation (Explore
            // with the Meta AI search bar) is behind it too.
            for (int i = 0, n = parent.getChildCount(); i < n; i++) {
                if (i == idx) continue;
                View s = parent.getChildAt(i);
                float sz = s.getZ();
                if (i < idx ? sz > bz : sz >= bz) continue;
                if (s.getVisibility() != View.VISIBLE || s.getAlpha() <= 0f || s.getWidth() == 0) continue;
                s.getLocationInWindow(other);
                float dx = other[0] - ox, dy = other[1] - oy;
                if (dx >= bw || dy >= bh || dx + s.getWidth() <= 0 || dy + s.getHeight() <= 0) continue;
                int save = rc.save();
                rc.translate(dx - s.getScrollX(), dy - s.getScrollY());
                GlassLook.drawSkippingVideo(rc, s);
                rc.restoreToCount(save);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
