package ps.reso.instaeclipse.mods.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;

import androidx.annotation.NonNull;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;
import ps.reso.instaeclipse.mods.ui.theme.IgThemeEngine;
import ps.reso.instaeclipse.utils.feature.FeatureFlags;
import ps.reso.instaeclipse.utils.feature.FeatureStatusTracker;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Edge to edge: Instagram draws behind the status bar and the navigation bar.
 *
 * Instagram's window already covers the whole screen; it only keeps its own containers out of the
 * two bars. Here those containers get the full height back:
 *  - Home, Search and Reels run behind the status bar. Their top bar stays below the clock.
 *  - Every other page keeps its gap at the top, so no title or button ends up under the clock.
 *  - At the bottom, pages run behind the navigation buttons. The tab bar is Instagram's own
 *    floating one (see {@link GlassTabBarHook}), lifted above the buttons.
 *
 * Works on view ids only, no obfuscated names. A view that isn't there is left out. Instagram sets
 * some of these values again (keyboard, tab change), so they are checked after every layout.
 * Main thread only.
 */
public final class EdgeToEdgeHook {
    private static final String TAG = "(InstaEclipse | EdgeToEdge) ";
    private static final Map<String, Integer> ids = new HashMap<>();
    private static final Map<View, Screen> screens = new WeakHashMap<>();
    /** Height of the navigation bar, for the space Instagram leaves under its floating tab bar. */
    private static volatile int navHeight;

    private EdgeToEdgeHook() {}

    private static final LayoutFights fights = new LayoutFights();
    /** {@code setprop debug.instaeclipse.e2etrace 1}: log every change made here (read once). */
    private static Boolean trace;

    /**
     * Asked before each change to a view: false when the same change keeps coming back (Instagram
     * sets its own value on every layout), then it is left alone so frames are never held for it.
     */
    static boolean may(View v, String what, int from, int to) {
        int r = fights.note(v, what + " " + from + ">" + to, android.os.SystemClock.uptimeMillis());
        if (trace == null) trace = "1".equals(ps.reso.instaeclipse.Xposed.Module.debugProp("debug.instaeclipse.e2etrace"));
        if (r == LayoutFights.STOPPED_NOW || (trace && r == LayoutFights.OK))
            ModuleLog.line(TAG + (r == LayoutFights.OK ? "change " : "layout fight, left alone: ") + name(v) + " " + what + " " + from + " -> " + to);
        return r == LayoutFights.OK;
    }

    /** True when the tab bar's own bottom padding already keeps it clear of the navigation buttons. */
    static boolean padsForButtons(int padding, int nav) {
        return nav > 0 && padding >= nav;
    }

    /** A view's id name and class, for the log. */
    static String name(View v) {
        String id = "no-id";
        try {
            if (v.getId() != View.NO_ID) id = v.getResources().getResourceEntryName(v.getId());
        } catch (Throwable ignored) {
            id = "0x" + Integer.toHexString(v.getId());
        }
        return id + "(" + v.getClass().getSimpleName() + ")";
    }

    /** The option itself. Without it, only the top of Home and profiles is changed, for their glass bars. */
    private static boolean whole() { return FeatureFlags.edgeToEdge; }

    /** Called on every resume of the main activity (UIHookManager.setupHooks). */
    public static void watchActivity(Activity a) {
        if (a == null || !whole() && !GlassTopBarHook.homeOn() && !GlassTopBarHook.profileOn()) return;
        try {
            View coordinator = a.findViewById(id(a, "layout_container_center_right_coordinator_layout"));
            View panel = a.findViewById(id(a, "layout_container_main_panel"));
            if (coordinator == null || panel == null) {
                if (!whole()) return;
                // Highlights and stories opened from a profile come in a modal activity.
                if (ModalStory.watch(a)) return;
                FeatureStatusTracker.setMissing("EdgeToEdge", "Main screen layout not found");
                return;
            }
            if (screens.containsKey(panel)) return;
            Screen s = new Screen(a, coordinator, panel);
            screens.put(panel, s);
            panel.getViewTreeObserver().addOnGlobalLayoutListener(() -> s.dirty = true);
            panel.getViewTreeObserver().addOnPreDrawListener(s::beforeDraw);
            panel.requestLayout();
            GlassLive.register(panel, () -> {
                s.dirty = true;
                panel.requestLayout();
            });
            if (whole()) FeatureStatusTracker.setHooked("EdgeToEdge");
            ModuleLog.line(TAG + "✅ on");
        } catch (Throwable t) {
            ModuleLog.error(TAG + "❌ " + t);
        }
    }

    /** What the theme may paint the navigation bar of one of our windows. */
    public static int navigationColor(Object window) {
        for (Screen s : screens.values()) if (s.window == window) return s.navColor;
        return Color.TRANSPARENT;
    }

    static int navigationHeight() { return FeatureFlags.edgeToEdge ? navHeight : 0; }

    /** Windows whose clock lies over a glass bar: whoever asked, and the colour to put back. */
    private static final Map<Window, java.util.Set<Object>> glassClocks = new WeakHashMap<>();
    private static final Map<Window, Integer> clockColors = new WeakHashMap<>();

    /** A glass bar reaches behind the clock of {@code w}, or no longer does. */
    static void glassClock(Window w, Object who, boolean on) {
        java.util.Set<Object> asked = glassClocks.computeIfAbsent(w, k -> java.util.Collections.newSetFromMap(new WeakHashMap<>()));
        if (on) asked.add(who); else asked.remove(who);
        boolean want = !asked.isEmpty();
        if (!want) glassClocks.remove(w);
        for (Screen s : screens.values()) if (s.window == w) return;        // the main window: clearBars does it
        if (want && !clockColors.containsKey(w)) {
            clockColors.put(w, w.getStatusBarColor());
            w.setStatusBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) w.setStatusBarContrastEnforced(false);
        } else if (!want && clockColors.containsKey(w)) {
            w.setStatusBarColor(clockColors.remove(w));
        }
    }

    /** True for a window whose bars must stay see-through (asked by the theme's colour hook). */
    public static boolean owns(Object window) {
        if (window instanceof Window w && glassClocks.containsKey(w)) return true;
        for (Screen s : screens.values()) if (s.window == window) return whole() || s.clockCovered;
        return false;
    }

    /** The same for the navigation bar, which only the option itself changes. */
    public static boolean ownsNavigation(Object window) {
        for (Screen s : screens.values()) if (s.window == window) return whole();
        return false;
    }

    /**
     * Height of the camera cutout at the top, 0 without one. Instagram keeps the story picture a gap
     * below the top of its page, and works that gap out as if the page started below the cutout.
     * At the very top the picture slid under the clock on phones with a camera hole and sat off
     * centre: there the story page starts below the cutout.
     */
    static int cutoutTop(Window window) {
        if (Build.VERSION.SDK_INT < 28) return 0;
        WindowInsets in = window.getDecorView().getRootWindowInsets();
        android.view.DisplayCutout cut = in == null ? null : in.getDisplayCutout();
        return cut == null ? 0 : cut.getSafeInsetTop();
    }

    /** Story toolbars given room at the bottom here, with the padding set. */
    private static final Map<View, Integer> storyPads = new WeakHashMap<>();

    /**
     * The story picture keeps the whole screen, but its reply box, like and share buttons end above
     * the navigation buttons (they were under them on phones with the three buttons). Returns true
     * when something moved.
     */
    @SuppressLint("DiscouragedApi")
    static boolean storyToolbar(View root, int nav) {
        boolean moved = false;
        try {
            int tid = root.getResources().getIdentifier("reel_item_toolbar_container", "id", root.getContext().getPackageName());
            int pid = root.getResources().getIdentifier("view_pager", "id", root.getContext().getPackageName());
            if (tid == 0) return false;
            View decor = root.getRootView();
            if (!(decor instanceof ViewGroup d)) return false;
            java.util.List<View> bars = new java.util.ArrayList<>();
            View pager = pid == 0 ? null : root.findViewById(pid);
            if (pager instanceof ViewGroup g) {
                for (int i = 0; i < g.getChildCount(); i++) {
                    View t = g.getChildAt(i).findViewById(tid);
                    if (t != null) bars.add(t);
                }
            }
            if (bars.isEmpty() && root.findViewById(tid) != null) bars.add(root.findViewById(tid));
            Rect r = new Rect();
            for (View t : bars) {
                if (!t.isLaidOut() || t.getHeight() == 0) continue;
                Integer ours = storyPads.get(t);
                int pad = t.getPaddingBottom();
                // Instagram's own padding, without ours.
                int base = ours != null && pad == ours ? storyBase.getOrDefault(t, 0) : pad;
                r.set(0, 0, t.getWidth(), t.getHeight());
                d.offsetDescendantRectToMyCoords(t, r);
                int want = base + Math.max(0, Math.min(nav, r.bottom - (d.getHeight() - nav)));
                if (want == pad || !may(t, "story toolbar bottom padding", pad, want)) continue;
                storyBase.put(t, base);
                storyPads.put(t, want);
                t.setPadding(t.getPaddingLeft(), t.getPaddingTop(), t.getPaddingRight(), want);
                moved = true;
            }
        } catch (Throwable t) {
            ModuleLog.error(TAG + "story toolbar: " + t);
        }
        return moved;
    }

    private static final Map<View, Integer> storyBase = new WeakHashMap<>();

    @SuppressLint("DiscouragedApi")
    private static int id(Activity a, String name) {
        Integer v = ids.get(name);
        if (v == null) {
            v = a.getResources().getIdentifier(name, "id", a.getPackageName());
            ids.put(name, v);
        }
        return v == 0 ? View.NO_ID - 1 : v;
    }

    /**
     * Instagram's modal activity (highlights, stories opened from a profile, chats) keeps its page
     * out of both bars, which letterboxes a story. While a story is open there it gets the whole
     * screen, as in the main activity; other pages keep Instagram's gaps.
     */
    private static final class ModalStory {
        private static final Map<View, ModalStory> watched = new WeakHashMap<>();
        final Window window;
        final View main;
        /** Instagram's margins, its parent's padding and the bar colours, kept while a story uses the whole screen. */
        int[] saved;
        int held;
        /** The window was set to draw behind the bars here, and its parent stopped keeping clear of them. */
        boolean behindBars, parentFits;
        final StoryInsets insets = new StoryInsets();

        ModalStory(Activity a, View main) {
            window = a.getWindow();
            this.main = main;
        }

        static boolean watch(Activity a) {
            View main = a.findViewById(id(a, "layout_container_main"));
            if (main == null || a.findViewById(id(a, "layout_container_parent")) == null) return false;
            if (watched.containsKey(main)) return true;
            ModalStory m = new ModalStory(a, main);
            watched.put(main, m);
            main.getViewTreeObserver().addOnPreDrawListener(m::beforeDraw);
            main.requestLayout();
            ModuleLog.line(TAG + "✅ modal " + a.getClass().getSimpleName());
            return true;
        }

        boolean beforeDraw() {
            try {
                if (!(main.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) return true;
                boolean story = FeatureFlags.edgeToEdge && main.findViewById(viewId(main, "reel_viewer_root")) != null;
                boolean moved = false;
                if (story) {
                    View parent = (View) main.getParent();
                    if (saved == null) saved = new int[]{lp.topMargin, lp.bottomMargin,
                            window.getStatusBarColor(), window.getNavigationBarColor(),
                            parent.getPaddingTop(), parent.getPaddingBottom()};
                    // Newer Android: Instagram pads the parent instead.
                    if (parent.getPaddingTop() != 0 || parent.getPaddingBottom() != 0) {
                        parent.setPadding(parent.getPaddingLeft(), 0, parent.getPaddingRight(), 0);
                        moved = true;
                    }
                    // Instagram keeps the reply bar above the navigation bar by itself here.
                    if (insets.apply(main, cutoutTop(window), 0)) moved = true;
                    if (lp.topMargin != 0 || lp.bottomMargin != 0) {
                        lp.topMargin = 0;
                        lp.bottomMargin = 0;
                        main.setLayoutParams(lp);
                        moved = true;
                    }
                    if (!behindBars && (window.getDecorView().getSystemUiVisibility() & View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN) == 0) {
                        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
                        behindBars = true;
                        moved = true;
                    }
                    // The page's parent lays it out between the bars by itself.
                    if (main.getParent() instanceof ViewGroup p && p.getFitsSystemWindows()) {
                        p.setFitsSystemWindows(false);
                        p.requestApplyInsets();
                        parentFits = true;
                        moved = true;
                    }
                    if (window.getStatusBarColor() != Color.TRANSPARENT) window.setStatusBarColor(Color.TRANSPARENT);
                    if (window.getNavigationBarColor() != Color.TRANSPARENT) window.setNavigationBarColor(Color.TRANSPARENT);
                    WindowInsets in = window.getDecorView().getRootWindowInsets();
                    if (in != null && storyToolbar(main, in.getStableInsetBottom())) moved = true;
                } else if (saved != null) {
                    lp.topMargin = saved[0];
                    lp.bottomMargin = saved[1];
                    main.setLayoutParams(lp);
                    window.setStatusBarColor(saved[2]);
                    window.setNavigationBarColor(saved[3]);
                    View parent = (View) main.getParent();
                    parent.setPadding(parent.getPaddingLeft(), saved[4], parent.getPaddingRight(), saved[5]);
                    insets.restore(main);
                    if (behindBars) {
                        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true);
                        behindBars = false;
                    }
                    if (parentFits && main.getParent() instanceof ViewGroup p) {
                        p.setFitsSystemWindows(true);
                        p.requestApplyInsets();
                        parentFits = false;
                    }
                    saved = null;
                    moved = true;
                }
                // Skip the frame with the old size, but never hold drawing for long.
                if (moved && held++ < 3) return false;
                held = 0;
            } catch (Throwable t) {
                ModuleLog.error(TAG + "❌ modal " + t);
            }
            return true;
        }

        @SuppressLint("DiscouragedApi")
        private static int viewId(View v, String name) {
            Integer r = ids.get(name);
            if (r == null) {
                r = v.getResources().getIdentifier(name, "id", v.getContext().getPackageName());
                ids.put(name, r);
            }
            return r == 0 ? View.NO_ID - 1 : r;
        }
    }

    private static final class Screen {
        final java.lang.ref.WeakReference<Activity> activity;
        final Window window;
        final View coordinator, panel;
        final Map<View, Page> pages = new WeakHashMap<>();
        /** Views raised by {@link #lift}, with the margin set there. */
        final Map<View, Integer> lifted = new WeakHashMap<>();
        /** The margin each of them had before. */
        final Map<View, Integer> liftBase = new WeakHashMap<>();
        /** Extra bottom margin for a taller glass bar: {amount, the margin it left}. */
        final Map<View, int[]> grown = new WeakHashMap<>();
        /** Those of them raised while the tab bar was hidden. */
        final java.util.Set<View> alone = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        final int[] at = new int[2];
        final Scrim bottomScrim = new Scrim();
        /** Fills the gap under a lifted sheet, behind the navigation buttons, in the sheet's colour. */
        final ColorDrawable sheetStrip = new ColorDrawable();
        boolean sheetStripOn;
        java.lang.ref.WeakReference<View> sheetInner;
        /** The margin {@link #keyboardCheck} gave a sheet to keep it above the keyboard, 0 if none. */
        int sheetKeyboard;
        boolean bottomScrimOn, whiteIcons, lightPage;
        int top, bottom, cutout;
        /** Behind the navigation buttons: see-through, or the colour of a bar that isn't floating. */
        int navColor = Color.TRANSPARENT;
        boolean failed, dirty = true, moved;
        int held;
        /** Without the whole option: a page with a glass bar is on screen, and lies under the clock. */
        boolean clockCovered;
        /** What Instagram painted behind the clock, for its other pages. */
        int statusColor = Color.TRANSPARENT;
        /** Without the whole option: Reels keeps its black strip behind the clock. */
        final ColorDrawable reelsStrip = new ColorDrawable(Color.BLACK);
        boolean reelsStripOn;
        /** Instagram's page colour, read once per {@link #layout}. */
        int pageColor = Color.BLACK;

        Screen(Activity a, View coordinator, View panel) {
            activity = new java.lang.ref.WeakReference<>(a);
            window = a.getWindow();
            this.coordinator = coordinator;
            this.panel = panel;
        }

        /** Corrects the layout before it is drawn, so a wrong frame is never seen. */
        boolean beforeDraw() {
            if (failed) return true;
            if (dirty) {
                dirty = false;
                moved = false;
                layout();
                if (moved && held++ < 3) return false;
            }
            held = 0;
            follow();
            return true;
        }

        void move(View v) {
            moved = true;
            v.requestLayout();
        }

        void layout() {
            Activity a = activity.get();
            if (failed || a == null) return;
            try {
                WindowInsets in = window.getDecorView().getRootWindowInsets();
                if (in == null) return;
                top = in.getStableInsetTop();
                bottom = whole() ? in.getStableInsetBottom() : 0;
                navHeight = bottom;
                cutout = cutoutTop(window);
                clearBars();
                // Instagram cuts its pages off at this padding.
                if (coordinator instanceof ViewGroup g && g.getClipToPadding()) g.setClipToPadding(false);
                // The keyboard sets its own, larger margin here: leave that one alone.
                if (margin(coordinator).bottomMargin == bottom && bottom > 0 && may(coordinator, "bottom margin", bottom, 0)) {
                    margin(coordinator).bottomMargin = 0;
                    move(coordinator);
                }
                panel.getLocationInWindow(at);
                int off = at[1] - Math.round(panel.getTranslationY());
                if (!whole() && panel.isLaidOut() && off != 0 && off != top && off != -top) {
                    failed = true;
                    ModuleLog.line(TAG + "pages start at " + off + ", clock " + top + ": glass bars stay below the clock");
                    return;
                }
                if (panel.isLaidOut() && (off == top || off == -top) && off != 0) {
                    // Within these limits, as the position can still be the one before the last change.
                    int to = Math.max(-top, Math.min(top, margin(panel).topMargin - off));
                    if (to != margin(panel).topMargin && may(panel, "top margin", margin(panel).topMargin, to)) {
                        margin(panel).topMargin = to;
                        move(panel);
                    }
                }
                pageColor = color(a);
                lightPage = Color.luminance(pageColor) > 0.5f;
                if (whole()) {
                    sheet(a);
                    bar(a);
                }
                View pager = a.findViewById(id(a, "swipeable_nav_view_pager_inner_recycler_view"));
                if (pager instanceof ViewGroup list) {
                    for (int i = 0; i < list.getChildCount(); i++)
                        page(a, list.getChildAt(i).findViewById(id(a, "layout_container_swipeable")));
                }
                page(a, a.findViewById(id(a, "layout_container_main")));
                titleBar(a);
            } catch (Throwable t) {
                failed = true;
                ModuleLog.error(TAG + "❌ " + t);
            }
        }

        /**
         * The title bar that Notifications and other pages share. It lies next to the pages, not
         * inside them, so it needs the gap for the clock itself.
         */
        void titleBar(Activity a) {
            if (!(a.findViewById(id(a, "layout_container_main_wrapper")) instanceof ViewGroup g)) return;
            int bar = id(a, "action_bar_container");
            for (int i = 0; i < g.getChildCount(); i++)
                if (g.getChildAt(i).getId() == bar && setTop(g.getChildAt(i), top)) moved = true;
        }

        /** Comments, share and other sheets end above the navigation buttons, or on the keyboard. */
        void sheet(Activity a) {
            View inner = a.findViewById(id(a, "layout_container_bottom_sheet"));
            View sheet = inner;
            sheetInner = inner == null ? null : new java.lang.ref.WeakReference<>(inner);
            while (sheet != null && sheet.getParent() != coordinator) sheet = sheet.getParent() instanceof View v ? v : null;
            if (sheet == null) {
                sheetKeyboard = 0;
                return;
            }
            boolean typing = keyboardOpen();
            if (typing) {
                // Looked at once the keyboard and the sheet have stopped moving.
                coordinator.removeCallbacks(keyboardCheck);
                rowY = Integer.MIN_VALUE;
                checks = 0;
                coordinator.postDelayed(keyboardCheck, 350);
            }
            int now = margin(sheet).bottomMargin;
            if (sheetKeyboard != 0) {
                if (typing && now == sheetKeyboard) return;
                boolean ours = now == sheetKeyboard;
                sheetKeyboard = 0;
                if (!ours) return;
                now = -1;
            }
            if (bottom == 0) {
                if (now == -1 && may(sheet, "bottom margin", now, 0)) {
                    margin(sheet).bottomMargin = 0;
                    move(sheet);
                }
                return;
            }
            int want = margin(coordinator).bottomMargin == 0 ? bottom : 0;
            if (now == want || (now != 0 && now != bottom && now != -1) || !may(sheet, "bottom margin", now, want)) return;
            margin(sheet).bottomMargin = want;
            move(sheet);
        }

        /** Keyboard up and taking space at the bottom (not floating). */
        boolean keyboardOpen() {
            if (Build.VERSION.SDK_INT < 30) return false;
            WindowInsets in = window.getDecorView().getRootWindowInsets();
            return in != null && in.isVisible(WindowInsets.Type.ime())
                    && in.getInsets(WindowInsets.Type.ime()).bottom > 0;
        }

        final Runnable keyboardCheck = this::keyboardCheck;
        int rowY = Integer.MIN_VALUE, checks;

        /**
         * Instagram slides the row with the message box and Send up by the keyboard height less
         * the navigation bar. Some phones (Samsung keyboard on Android 17) leave that row partly
         * under the keys; the sheet is then raised by what is still covered.
         */
        void keyboardCheck() {
            if (Build.VERSION.SDK_INT < 30) return; // keyboardOpen() is false there too
            try {
                View inner = sheetInner == null ? null : sheetInner.get();
                if (failed || inner == null || !inner.isShown() || !keyboardOpen()) return;
                View sheet = inner;
                while (sheet != null && sheet.getParent() != coordinator) sheet = sheet.getParent() instanceof View v ? v : null;
                View focus = inner.findFocus();
                if (sheet == null || focus == null) return;
                // The row holding the focused box: its biggest ancestor that is still a small part of the sheet.
                View row = focus;
                for (View v = focus; v != null && v != inner; v = v.getParent() instanceof View p ? p : null) {
                    if (v.getHeight() * 2 >= inner.getHeight()) break;
                    row = v;
                }
                WindowInsets in = window.getDecorView().getRootWindowInsets();
                int ime = in.getInsets(WindowInsets.Type.ime()).bottom;
                int keysTop = window.getDecorView().getHeight() - ime;
                row.getLocationInWindow(at);
                // Still sliding (sheet opening, keyboard animating): look again once it stands still.
                if (at[1] != rowY && checks++ < 20) {
                    rowY = at[1];
                    coordinator.postDelayed(keyboardCheck, 150);
                    return;
                }
                checks = 0;
                rowY = Integer.MIN_VALUE;
                int covered = at[1] + row.getHeight() - keysTop;
                int now = margin(sheet).bottomMargin;
                int nav = in.getInsets(WindowInsets.Type.navigationBars()).bottom;
                // The short slide is about one nav bar. A sheet that lifts its box some other way
                // (comments) can look covered by almost the whole keyboard: leave that one alone.
                float dp = inner.getResources().getDisplayMetrics().density;
                int most = Math.max(Math.max(nav, bottom), (int) (48 * dp)) + (int) (32 * dp);
                if (covered > most) {
                    ModuleLog.line(TAG + "sheet row under the keyboard by " + covered + " px, more than " + most + ": left alone");
                    return;
                }
                if (covered <= 2 && sheetKeyboard == 0) {
                    ModuleLog.line(TAG + "sheet row clear of the keyboard (row bottom " + (at[1] + row.getHeight())
                            + ", keys top " + keysTop + ", keyboard " + ime + ", nav " + nav + ", stable " + bottom
                            + ", sheet margin " + now + ", page margin " + margin(coordinator).bottomMargin + ")");
                }
                if (covered > 2 && covered < ime && sheetKeyboard == 0) {
                    ModuleLog.line(TAG + "sheet row under the keyboard by " + covered + " px (keyboard " + ime
                            + ", nav " + nav + ", stable " + bottom
                            + ", sheet margin " + now + ", page margin " + margin(coordinator).bottomMargin + "): raised");
                    // Once per keyboard opening, so it can never climb.
                    margin(sheet).bottomMargin = now + covered;
                    sheetKeyboard = now + covered;
                    sheet.requestLayout();
                }
            } catch (Throwable t) {
                failed = true;
                ModuleLog.error(TAG + "❌ keyboard " + t);
            }
        }

        /** Keeps the tab bar above the navigation buttons, and pages above a bar that isn't floating. */
        void bar(Activity a) {
            View bar = a.findViewById(id(a, "tab_bar"));
            View[] holders = {a.findViewById(id(a, "swipeable_tab_view_pager")), a.findViewById(id(a, "layout_container_main"))};
            if (bar == null || bar.getVisibility() != View.VISIBLE) {
                navColor = Color.TRANSPARENT;
                for (View v : holders) if (v != null) grow(v, 0);
                // A reel or post opened without the tab bar has its comment box at the very bottom.
                for (View v : holders) {
                    if (v == null || !v.isShown() || !v.isLaidOut() || bottom == 0) continue;
                    // Stories size themselves to the whole screen: a shorter container letterboxes them.
                    if (story(a, v)) {
                        drop(v);
                        if (storyToolbar(v, bottom)) moved = true;
                        continue;
                    }
                    v.getLocationInWindow(at);
                    if (at[1] + v.getHeight() == window.getDecorView().getHeight() && lift(v, bottom)) alone.add(v);
                }
                return;
            }
            // Hidden, its position is an old one: nothing to go by.
            if (!bar.isShown() || !bar.isLaidOut() || bar.getHeight() == 0) return;
            int screen = window.getDecorView().getHeight();
            // Where the bar's box is, without the glass bar's translation and scale (Compact, Bar size):
            // read through those, a taller bar looked higher and a shorter one lower, and was lifted wrong.
            int start;
            if (bar.getParent() instanceof View parent) {
                parent.getLocationInWindow(at);
                start = at[1] + bar.getTop();
            } else {
                bar.getLocationInWindow(at);
                start = at[1] - Math.round(bar.getTranslationY()) - Math.round(bar.getPivotY() * (1f - bar.getScaleY()));
            }
            int end = start + bar.getHeight();
            if (padsForButtons(bar.getPaddingBottom(), bottom)) {
                // Instagram (459+ on Android 15+) keeps its icons above the buttons by itself with
                // this padding. Lifting the bar as well counted the buttons twice: a tall box with
                // empty space under the icons, high above the buttons.
                if (unlift(bar)) {
                    ModuleLog.line(TAG + "tab bar padded for the buttons by Instagram (" + bar.getPaddingBottom() + ", nav " + bottom + "): not lifted");
                    return;
                }
            } else if (end > screen - bottom && end <= screen) {
                ModuleLog.once(TAG + "tab bar " + start + ".." + end + " padding " + bar.getPaddingTop() + "/" + bar.getPaddingBottom()
                        + ", screen " + screen + ", nav " + bottom + ", margin " + margin(bar).bottomMargin);
                if (lift(bar, end - (screen - bottom))) return;
            }
            boolean floating = bar.getBackground() instanceof android.graphics.drawable.InsetDrawable;
            if (floating != bottomScrimOn) {
                if (floating) panel.getOverlay().add(bottomScrim); else panel.getOverlay().remove(bottomScrim);
                bottomScrimOn = floating;
            }
            boolean reelsNow = isReelsVisible();
            bottomScrim.bottom(panel.getWidth(), panel.getHeight(), bottom,
                    reelsNow ? Color.BLACK : pageColor, reelsNow);
            navColor = floating ? Color.TRANSPARENT : fill(bar.getBackground());
            if (floating) {
                for (View v : holders) if (v != null) { grow(v, 0); drop(v); }
                return;
            }
            // The video's touch strip reaches a little over the bar. Without this it covers the tabs.
            View strip = a.findViewById(id(a, "clips_expanded_touch_view"));
            if (strip != null && strip.isShown() && strip.isLaidOut()) {
                strip.getLocationInWindow(at);
                if (bottom > 0 && at[1] + strip.getHeight() - start >= bottom) lift(strip, bottom);
            }
            // Reels: the bar is fixed and Instagram leaves room for the bar alone.
            for (View v : holders) {
                // Raised for a page without the bar: that margin can look the same as Instagram's own for the bar.
                if (alone.remove(v)) lifted.remove(v);
                if (v == null || !v.isShown() || !v.isLaidOut()) continue;
                v.getLocationInWindow(at);
                int over = at[1] + v.getHeight() - start;
                if (over != bottom || over == 0) continue;
                lift(v, over);
            }
            // A taller glass bar (Bar size) reaches above its own box: pages that end at the box end above the bar.
            int growth = barGrowth(bar);
            for (View v : holders) {
                if (v == null || !v.isShown() || !v.isLaidOut()) continue;
                int[] g = grown.get(v);
                int was = g != null && g[1] == margin(v).bottomMargin ? g[0] : 0;
                if (growth > 0) {
                    v.getLocationInWindow(at);
                    if (Math.abs(at[1] + v.getHeight() + was - start) > 2) {
                        grow(v, 0);
                        continue;
                    }
                }
                grow(v, growth);
            }
        }

        private int barGrowth(View bar) {
            if (!FeatureFlags.glassTabBar || GlassTabBarHook.isTopPosition()) return 0;
            float h = GlassNavSizePanel.clampHeight(FeatureFlags.glassNavHeight) / 100f;
            return h > 1f ? Math.round(bar.getHeight() * (h - 1f)) : 0;
        }

        /** Sets the extra margin for a taller bar, keeping {@link #lift}'s bookkeeping in step. */
        void grow(View v, int want) {
            ViewGroup.MarginLayoutParams m = margin(v);
            int[] g = grown.get(v);
            int was = g != null && g[1] == m.bottomMargin ? g[0] : 0;
            if (was == want) return;
            int before = m.bottomMargin;
            m.bottomMargin = Math.max(0, before + want - was);
            Integer ours = lifted.get(v);
            if (ours != null && ours == before) lifted.put(v, m.bottomMargin);
            if (want == 0) grown.remove(v); else grown.put(v, new int[]{want, m.bottomMargin});
            move(v);
        }

        /** Adds to the bottom margin, once: never again on top of a margin that is already ours. */
        boolean lift(View v, int by) {
            Integer ours = lifted.get(v);
            if (ours != null && ours == margin(v).bottomMargin) return false;
            if (!may(v, "bottom margin", margin(v).bottomMargin, margin(v).bottomMargin + by)) return false;
            liftBase.put(v, margin(v).bottomMargin);
            margin(v).bottomMargin += by;
            lifted.put(v, margin(v).bottomMargin);
            move(v);
            return true;
        }

        /** Takes back what {@link #lift} added, if the margin is still ours. True when it moved. */
        boolean unlift(View v) {
            Integer ours = lifted.get(v), base = liftBase.get(v);
            if (ours == null || base == null || ours != margin(v).bottomMargin) return false;
            lifted.remove(v);
            liftBase.remove(v);
            margin(v).bottomMargin = base;
            move(v);
            return true;
        }

        /** Takes back what {@link #lift} added for a page without the tab bar. */
        void drop(View v) {
            if (!alone.remove(v)) return;
            Integer ours = lifted.remove(v);
            if (ours == null || ours != margin(v).bottomMargin || ours != bottom) return;
            margin(v).bottomMargin = 0;
            move(v);
        }

        /** True while the story viewer is open in this container. */
        boolean story(Activity a, View v) {
            return v.findViewById(id(a, "reel_viewer_root")) != null
                    || v.findViewById(id(a, "reel_viewer_media_container")) != null;
        }

        private boolean isReelsVisible() {
            // If layout_container_main has a visible non-Reels page stacked on top of the tab pager,
            // that page owns the screen (e.g. a creator's Profile opened from Reels).
            Activity a = activity.get();
            if (a != null) {
                View mainContainer = a.findViewById(id(a, "layout_container_main"));
                Page mainPage = mainContainer == null ? null : pages.get(mainContainer);
                if (mainPage != null && !mainPage.reels && mainPage.content.get() != null
                        && mainPage.content.get().isShown() && mainPage.view.isShown()) {
                    return false;
                }
            }
            for (Page p : pages.values()) {
                if (!p.reels || !p.view.isShown()) continue;
                p.view.getLocationInWindow(at);
                if (Math.abs(at[0]) <= 8) return true;
            }
            return false;
        }

        /**
         * Reels is dark in light mode too: white clock and buttons there. Instagram sets them for its
         * other pages; only what was changed for Reels is put back.
         */
        void icons() {
            boolean reels = isReelsVisible();
            if (bottomScrimOn && bottom > 0) {
                bottomScrim.bottom(panel.getWidth(), panel.getHeight(), bottom,
                        reels ? Color.BLACK : pageColor, reels);
            }
            if (!reels && !whiteIcons) return;
            androidx.core.view.WindowInsetsControllerCompat bars =
                    new androidx.core.view.WindowInsetsControllerCompat(window, window.getDecorView());
            boolean dark = !reels && lightPage;
            if (bars.isAppearanceLightStatusBars() != dark) bars.setAppearanceLightStatusBars(dark);
            if (bars.isAppearanceLightNavigationBars() != dark) bars.setAppearanceLightNavigationBars(dark);
            whiteIcons = reels;
        }

        void page(Activity a, View v) {
            if (!(v instanceof ViewGroup g)) return;
            Page p = pages.get(v);
            View first = g.getChildCount() > 0 ? g.getChildAt(g.getChildCount() - 1) : null;
            // A page without a top bar of ours is looked at again for a few layouts only (it may
            // still be filling in), not on every layout: each look walks the whole page.
            if (p == null || p.content.get() != first || (p.bar == null && p.finds < 20)) {
                if (p == null) pages.put(v, p = new Page(g));
                p.find(a, first);
            }
            // A page off screen (Search kept beside Home in the pager) is set up, but frames are
            // never held back for it.
            if (p.layout(top, cutout, bottom, pageColor) && onScreen(v)) moved = true;
        }

        /** True while some of {@code v} is on screen. */
        boolean onScreen(View v) {
            if (!v.isShown()) return false;
            v.getLocationInWindow(at);
            int w = window.getDecorView().getWidth();
            return at[0] < w && at[0] + v.getWidth() > 0;
        }

        void follow() {
            // The keyboard went down without a new layout: put the raised sheet back.
            if (sheetKeyboard != 0 && !keyboardOpen()) {
                dirty = true;
                coordinator.requestLayout();
            }
            clearBars();
            for (Page p : pages.values()) p.follow(top);
            if (!whole()) reelsStrip();
            icons();
            sheetStrip();
        }

        /**
         * A sheet ends above the navigation buttons; with the window see-through there, the page
         * behind showed in that gap. The strip follows the sheet while it slides or is dragged.
         */
        void sheetStrip() {
            View inner = sheetInner == null ? null : sheetInner.get();
            boolean show = false;
            if (inner != null && bottom > 0 && inner.isShown() && inner.isLaidOut() && inner.getHeight() > 0) {
                int screen = window.getDecorView().getHeight();
                inner.getLocationInWindow(at);
                int left = at[0], end = at[1] + inner.getHeight();
                if (end < screen && end >= screen - bottom - 2) {
                    coordinator.getLocationInWindow(at);
                    sheetStrip.setBounds(left - at[0], end - at[1], left - at[0] + inner.getWidth(), screen - at[1]);
                    sheetStrip.setColor(sheetColor(inner));
                    show = true;
                }
            }
            if (show != sheetStripOn) {
                if (show) coordinator.getOverlay().add(sheetStrip); else coordinator.getOverlay().remove(sheetStrip);
                sheetStripOn = show;
            }
        }

        /** The sheet's own background colour, from it or its first children; else the page colour. */
        int sheetColor(View inner) {
            View v = inner;
            for (int depth = 0; v != null && depth < 3; depth++) {
                int c = solid(v.getBackground());
                if (c != Color.TRANSPARENT) return c;
                v = v instanceof ViewGroup g && g.getChildCount() > 0 ? g.getChildAt(0) : null;
            }
            return pageColor;
        }

        /** Reels starts below the clock here, on black like Instagram's own. */
        void reelsStrip() {
            boolean show = !failed && isReelsVisible();
            if (show) reelsStrip.setBounds(0, 0, panel.getWidth(), top);
            if (show == reelsStripOn) return;
            if (show) panel.getOverlay().add(reelsStrip); else panel.getOverlay().remove(reelsStrip);
            reelsStripOn = show;
        }

        void clearBars() {
            if (!whole()) {
                boolean covered = glassClocks.containsKey(window);
                for (Page p : pages.values()) if (p.underClock() && onScreen(p.view)) covered = true;
                clockCovered = covered;
                int now = window.getStatusBarColor();
                if (now != Color.TRANSPARENT) statusColor = now;
                int want = covered ? Color.TRANSPARENT : statusColor;
                if (now != want) window.setStatusBarColor(want);
                if (covered && Build.VERSION.SDK_INT >= 29 && window.isStatusBarContrastEnforced()) window.setStatusBarContrastEnforced(false);
                return;
            }
            if (window.getStatusBarColor() != Color.TRANSPARENT) window.setStatusBarColor(Color.TRANSPARENT);
            if (window.getNavigationBarColor() != navColor) window.setNavigationBarColor(navColor);
            if (Build.VERSION.SDK_INT >= 29) {
                if (window.isNavigationBarContrastEnforced()) window.setNavigationBarContrastEnforced(false);
                if (window.isStatusBarContrastEnforced()) window.setStatusBarContrastEnforced(false);
            }
        }
    }

    /** One page of the tab pager, or the container Instagram opens posts and profiles in. */
    private static final class Page {
        final ViewGroup view;
        java.lang.ref.WeakReference<View> content = new java.lang.ref.WeakReference<>(null);
        View bar, title, list, profile;
        boolean reels, story, ownGap, profileLogged;
        static boolean storyLogged;
        final StoryInsets storyInsets = new StoryInsets();
        /** Layouts left in which {@link #ownGap} may turn out wrong; -1: it did, don't try again. */
        int ownGapChecks;
        /** Looks at the same content so far, see {@link Screen#page}. */
        int finds;
        /** The space set above each list. The same list comes back when a page over it is closed. */
        final Map<View, Integer> listTop = new WeakHashMap<>();
        /** Lists whose padding Instagram sets on every layout: they get a top margin instead. */
        final java.util.Set<View> movedLists = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        /** Frames left to bring a list that was at its start back there after it got more room. */
        int toTop;
        final java.util.Set<View> shifted = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        final Scrim scrim = new Scrim();
        boolean scrimOn;
        static boolean homeUsed;
        /** The profile in this page, when there is one. */
        ProfileTop under;

        /** Its own glass bar covers the strip behind the clock. */
        boolean underClock() { return bar != null && !reels || under != null && under.on; }

        Page(ViewGroup v) {
            view = v;
            scrim.host = new java.lang.ref.WeakReference<>(v);
        }

        void find(Activity a, View first) {
            if (content.get() != first) {
                ownGap = false;
                ownGapChecks = 0;
                finds = 0;
            }
            finds++;
            content = new java.lang.ref.WeakReference<>(first);
            bar = title = list = null;
            profile = view.findViewById(id(a, "profile_action_bar"));
            reels = story = false;
            under = null;
            if (first == null) return;
            View own = first.findViewById(id(a, "profile_action_bar"));
            if (own != null) under = ProfileTop.of(first, own, first.findViewById(id(a, "coordinator_root_layout")),
                    first.findViewById(id(a, "tab_appbar")),
                    first.findViewById(id(a, "swipe_refresh_animated_progressbar_container")),
                    first.findViewById(id(a, "swipe_refresh_animated_progressbar_container_background")));
            if (first.findViewById(id(a, "reel_viewer_root")) != null
                    || first.findViewById(id(a, "reel_viewer_media_container")) != null) {
                // Stories run full screen by themselves, below a camera cutout (see cutoutTop).
                story = true;
                return;
            }
            if (first.findViewById(id(a, "root_clips_layout")) != null) {
                bar = first.findViewById(id(a, "clips_viewer_action_bar"));
                reels = bar != null;
                if (!whole()) bar = null;
            } else if (view.findViewById(id(a, "main_feed_action_bar")) != null) {
                // Once set up it stays so for the session: with the glass off, the strip is the page colour.
                homeUsed |= whole() || GlassTopBarHook.homeOn();
                if (!homeUsed) return;
                bar = view.findViewById(id(a, "action_bar_LinearLayout"));
                title = view.findViewById(id(a, "main_feed_action_bar"));
                list = view.findViewById(android.R.id.list);
            } else if (whole() && view.findViewById(id(a, "explore_action_bar")) != null) {
                bar = view.findViewById(id(a, "explore_action_bar"));
                title = view.findViewById(id(a, "explore_action_bar_container"));
                list = view.findViewById(id(a, "recycler_view"));
            }
            if (!reels && list == null) bar = null;
        }

        /**
         * On some phones Instagram keeps its profile below the clock by itself. Together with our
         * gap that is one too many. Measured once the page is laid out; kept while it scrolls.
         */
        boolean ownGap(int top) {
            if (ownGap && ownGapChecks > 0) {
                // It went away together with ours: then ours has to stay.
                ownGapChecks--;
                if (profile != null && profile.isShown() && view.getTop() == 0
                        && contentTop(profile) < top / 2) {
                    ownGap = false;
                    ownGapChecks = -1;
                }
            } else if (!ownGap && ownGapChecks == 0 && profile != null && top > 0 && profile.isShown()
                    && profile.getHeight() > 0 && view.getTop() == top) {
                int bar = windowTop(profile), content = contentTop(profile);
                // Instagram's own gap is either above the bar or inside it, above its buttons:
                // either way the buttons sit about one more gap below ours.
                if (content - top >= top * 3 / 4) {
                    ownGap = true;
                    ownGapChecks = 5;
                    ModuleLog.line(TAG + "profile has its own gap (bar at " + bar + ", buttons at " + content + ", gap " + top + ")");
                } else if (!profileLogged) {
                    profileLogged = true;
                    ModuleLog.line(TAG + "profile bar at " + bar + ", buttons at " + content + ", gap " + top);
                }
            }
            return ownGap;
        }

        /** Window top of the highest visible button or text inside {@code bar}, or of the bar itself. */
        private static int contentTop(View bar) {
            int best = Integer.MAX_VALUE;
            java.util.ArrayDeque<View> q = new java.util.ArrayDeque<>();
            q.add(bar);
            int seen = 0;
            while (!q.isEmpty() && seen++ < 200) {
                View v = q.poll();
                if (v.getVisibility() != View.VISIBLE || v.getHeight() == 0) continue;
                if (v instanceof ViewGroup g && g.getChildCount() > 0) {
                    for (int i = 0; i < g.getChildCount(); i++) q.add(g.getChildAt(i));
                } else if (v != bar) {
                    best = Math.min(best, windowTop(v));
                }
            }
            return best == Integer.MAX_VALUE ? windowTop(bar) : best;
        }

        private static int windowTop(View v) {
            int[] at = new int[2];
            v.getLocationInWindow(at);
            return at[1] - Math.round(v.getTranslationY());
        }

        boolean layout(int top, int cutout, int nav, int color) {
            boolean full = bar != null;
            boolean moved = setTop(view, story || full || ownGap(top) || GlassChatHook.ownsContainer(view) ? 0 : top);
            moved |= story ? storyInsets.apply(view, cutout, nav) : storyInsets.restore(view);
            if (story && !storyLogged && view.isLaidOut()) {
                storyLogged = true;
                Integer mid = ids.get("reel_viewer_media_container");
                View media = mid == null || mid == 0 ? null : view.findViewById(mid);
                ModuleLog.line(TAG + "story page top " + windowTop(view) + ", cutout " + cutout + ", bar " + top + ", nav " + nav
                        + ", media " + (media == null ? "-" : windowTop(media) + ".." + (windowTop(media) + media.getHeight()))
                        + ", screen " + view.getRootView().getHeight());
            }
            if (full != scrimOn) {
                if (full) view.getOverlay().add(scrim); else view.getOverlay().remove(scrim);
                scrimOn = full;
            }
            if (!full) {
                if (under != null && !story) {
                    boolean fits = GlassTopBarHook.profileOn() && !ownGap && (under.on || view.getTop() == top && view.isLaidOut());
                    moved |= under.set(view, top, fits);
                }
                return moved;
            }
            moved |= setTop(bar, top);
            moved |= layers(top);
            scrim.set(view.getWidth(), top, reels ? Color.BLACK : color, reels);
            if (reels) scrim.above(bar.getBackground());
            if (list instanceof ViewGroup l && movedLists.contains(l)) {
                moved |= setTop(l, top);
            } else if (list instanceof ViewGroup l && listTop.get(l) != null
                    && l.getPaddingTop() == listTop.get(l) - top && top > 0
                    && l.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                // Instagram put its own padding back (Search on 459 and 460 does on every layout).
                // Adding the gap to it again fought Instagram on every frame: every frame was laid
                // out and drawn twice, on all pages, once Search had been opened. The list itself
                // starts the gap lower instead, and its padding is left to Instagram.
                listTop.remove(l);
                movedLists.add(l);
                ModuleLog.line(TAG + name(l) + " padding is set by Instagram (" + l.getPaddingTop() + "): the list starts " + top + " px lower instead");
                moved |= setTop(l, top);
            } else if (list instanceof ViewGroup l && !Integer.valueOf(l.getPaddingTop()).equals(listTop.get(l))
                    && may(l, "top padding", l.getPaddingTop(), l.getPaddingTop() + top)) {
                boolean atTop = !l.canScrollVertically(-1);
                int to = l.getPaddingTop() + top;
                listTop.put(l, to);
                l.setClipToPadding(false);
                l.setPadding(l.getPaddingLeft(), to, l.getPaddingRight(), l.getPaddingBottom());
                if (atTop) toTop = 10;
                moved = true;
            }
            return moved;
        }

        /** Small views lying over the list, such as "Add interests" on Search, move down with it. */
        boolean layers(int top) {
            if (list == null || !(bar.getParent() instanceof ViewGroup parent)) return false;
            boolean moved = false;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View v = parent.getChildAt(i);
                if (v == bar || v instanceof android.view.ViewStub || shifted.contains(v)
                        || !(v.getLayoutParams() instanceof android.widget.FrameLayout.LayoutParams lp)
                        || lp.height == ViewGroup.LayoutParams.MATCH_PARENT
                        || (lp.gravity != -1 && (lp.gravity & android.view.Gravity.VERTICAL_GRAVITY_MASK) != android.view.Gravity.TOP
                            && (lp.gravity & android.view.Gravity.VERTICAL_GRAVITY_MASK) != 0)
                        || !may(v, "layer top margin", lp.topMargin, lp.topMargin + top)) continue;
                shifted.add(v);
                lp.topMargin += top;
                v.setLayoutParams(lp);
                moved = true;
            }
            return moved;
        }

        /** The top bar slides or fades away while scrolling: hide it under the clock, fade the strip. */
        void follow(int top) {
            if (bar == null || bar.getHeight() == 0) return;
            if (reels) {
                float seen = 1;
                for (View v = bar; v != null && v != view; v = v.getParent() instanceof View q ? q : null)
                    seen *= v.getVisibility() == View.VISIBLE ? v.getAlpha() : 0;
                scrim.joined(bar.getTranslationY() == 0 ? seen : 0);
                return;
            }
            GlassTopBarHook.holdHome();
            if (toTop > 0 && list instanceof ViewGroup l && l.getChildCount() > 0 && !l.isLayoutRequested()) {
                if (l.canScrollVertically(-1)) l.scrollBy(0, -top);
                toTop--;
            }
            int h = bar.getHeight();
            int up = Math.min(h, Math.max(0, Math.round(-bar.getTranslationY())));
            Rect clip = bar.getClipBounds();
            if (up == 0) {
                if (clip != null) bar.setClipBounds(null);
            } else if (clip == null || clip.top != up) {
                bar.setClipBounds(new Rect(0, up, bar.getWidth(), h));
            }
            // Instagram moves or fades the bar itself or a view inside it, depending on the page.
            float shift = 0, alpha = 1;
            for (View v = title != null ? title : bar; v != null && v != view; v = v.getParent() instanceof View q ? q : null) {
                shift -= v.getTranslationY();
                alpha *= v.getVisibility() == View.VISIBLE ? v.getAlpha() : 0;
            }
            scrim.solid(Math.min(alpha, 1f - Math.min(1f, Math.max(0, shift) / h)));
        }
    }

    /**
     * A profile with the glass bar starts at the top of the screen, behind the clock: the page itself
     * gets that much taller, its bar and its header start as much lower inside it. The container it
     * lies in stays where it is, so other pages sliding in or out beside it don't jump.
     */
    private static final class ProfileTop {
        final View page, bar, content, appBar;
        final View[] spinners;
        final Map<View, Integer> placed = new WeakHashMap<>();
        final java.util.Set<ViewGroup> opened = java.util.Collections.newSetFromMap(new WeakHashMap<>());
        int padding, given;
        boolean on, refused;

        ProfileTop(View page, View bar, View content, View appBar, View... spinners) {
            this.page = page;
            this.bar = bar;
            this.content = content;
            this.appBar = appBar;
            this.spinners = spinners;
        }

        /** The same one for the same profile: a page is looked at again, and comes back from under others. */
        static ProfileTop of(View page, View bar, View content, View appBar, View... spinners) {
            if (page.getTag(ps.reso.instaeclipse.R.id.ie_profile_top) instanceof ProfileTop old && old.bar == bar && old.appBar == appBar
                    && old.content == content) return old;
            ProfileTop t = new ProfileTop(page, bar, content, appBar, spinners);
            page.setTag(ps.reso.instaeclipse.R.id.ie_profile_top, t);
            return t;
        }

        boolean set(ViewGroup container, int top, boolean want) {
            if (refused || top <= 0) return false;
            if (want && !on) {
                // Laid out as expected: bar and content both at the page's top, nothing pushed down already.
                if (content == null || appBar == null || !page.isLaidOut() || bar.getHeight() == 0) return false;
                Integer shift = marginOf(page), own = marginOf(bar);
                if (shift == null || own == null || shift != 0 || own != 0 || below(bar) != 0 || below(content) != 0) {
                    refused = true;
                    ModuleLog.line(TAG + "profile laid out another way, its bar stays below the clock: page " + shift + ", bar "
                            + own + "/" + below(bar) + ", content " + below(content));
                    return false;
                }
                on = true;
                padding = appBar.getPaddingTop();
            }
            if (!on) return false;
            int by = want ? top : 0;
            boolean moved = setTop(page, -by);
            moved |= setTop(bar, by);
            // Instagram may set its own padding again: then ours comes on top of that one.
            if (appBar.getPaddingTop() != padding + given) padding = appBar.getPaddingTop();
            int oldPad = appBar.getPaddingTop();
            if (oldPad != padding + by && may(appBar, "top padding", oldPad, padding + by)) {
                int added = (padding + by) - oldPad;
                if (added > 0) GlassPinnedBar.absorbHeaderPadding(appBar, bar, added);
                appBar.setPadding(appBar.getPaddingLeft(), padding + by, appBar.getPaddingRight(), appBar.getPaddingBottom());
                given = by;
                moved = true;
            }
            for (View s : spinners) {
                Integer now = s == null ? null : marginOf(s);
                if (now == null) continue;
                Integer base = placed.get(s);                        // what Instagram set, ours is that plus the clock
                if (base == null || now != base + top && now != base + 0) placed.put(s, base = now);
                moved |= setTop(s, base + by);
            }
            if (want) {
                GlassTopBarHook.open(opened, page, container.getRootView());
            } else {
                GlassTopBarHook.close(opened);
                placed.clear();
                on = false;
            }
            return moved;
        }

        private static Integer marginOf(View v) {
            return v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams m ? m.topMargin : null;
        }

        /** How far {@code v} is laid out below the page's top. */
        private int below(View v) {
            int y = 0;
            for (View p = v; p != null && p != page; p = p.getParent() instanceof View q ? q : null) y += p.getTop();
            return y;
        }
    }

    private static int fill(Drawable d) {
        int c = d instanceof android.graphics.drawable.ColorDrawable cd ? cd.getColor()
                : d instanceof GlassTabBarHook.GlassDrawable g ? g.color : Color.TRANSPARENT;
        return Color.alpha(c) == 0 ? Color.TRANSPARENT : c | 0xFF000000;
    }

    /** A drawable's single, opaque colour, or transparent when it has none. */
    private static int solid(Drawable d) {
        int c = Color.TRANSPARENT;
        if (d instanceof ColorDrawable cd) c = cd.getColor();
        else if (d instanceof android.graphics.drawable.GradientDrawable gd && gd.getColor() != null)
            c = gd.getColor().getDefaultColor();
        return Color.alpha(c) < 0xF0 ? Color.TRANSPARENT : c;
    }

    private static ViewGroup.MarginLayoutParams margin(View v) {
        return (ViewGroup.MarginLayoutParams) v.getLayoutParams();
    }

    /**
     * Instagram places the story picture as if its page started below the camera cutout and ended
     * above the navigation bar. Edge to edge keeps the page full screen but pads it by those two,
     * in the story's own dark colour, so the picture and reply bar sit where Instagram meant them
     * and no light page shows above or below.
     */
    static final class StoryInsets {
        /** The page's padding and background before a story used it; null while none does. */
        int[] saved;
        Drawable background;

        boolean apply(View page, int top, int bottom) {
            if (saved == null) {
                saved = new int[]{page.getPaddingTop(), page.getPaddingBottom()};
                background = page.getBackground();
            }
            boolean moved = false;
            if ((page.getPaddingTop() != top || page.getPaddingBottom() != bottom)
                    && may(page, "story padding", page.getPaddingTop() * 10000 + page.getPaddingBottom(), top * 10000 + bottom)) {
                page.setPadding(page.getPaddingLeft(), top, page.getPaddingRight(), bottom);
                moved = true;
            }
            int c = storyColor(page);
            if (!(page.getBackground() instanceof ColorDrawable d) || d.getColor() != c) page.setBackground(new ColorDrawable(c));
            return moved;
        }

        boolean restore(View page) {
            if (saved == null) return false;
            page.setPadding(page.getPaddingLeft(), saved[0], page.getPaddingRight(), saved[1]);
            page.setBackground(background);
            saved = null;
            background = null;
            return true;
        }

        private static int storyColor(View page) {
            return Color.BLACK;
        }
    }

    private static boolean setTop(View v, int top) {
        if (!(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp) || lp.topMargin == top
                || !may(v, "top margin", lp.topMargin, top)) return false;
        lp.topMargin = top;
        v.setLayoutParams(lp);
        return true;
    }

    /** R.attr.igds_color_primary_background, looked up once (a name lookup is slow); -1 = not yet. */
    private static int backgroundAttr = -1;

    /** Instagram's page colour in the current mode, after the custom theme. */
    @SuppressLint("DiscouragedApi")
    private static int color(Activity a) {
        int c = Color.BLACK;
        TypedValue tv = new TypedValue();
        if (backgroundAttr == -1)
            backgroundAttr = a.getResources().getIdentifier("igds_color_primary_background", "attr", a.getPackageName());
        int attr = backgroundAttr;
        if (attr != 0 && a.getTheme().resolveAttribute(attr, tv, true)) {
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) c = tv.data;
            else if (tv.resourceId != 0) c = a.getColor(tv.resourceId);
        }
        if (IgThemeEngine.isActive()) {
            try { c = IgColorRemapEngine.remap(c); } catch (Throwable ignored) {}
        }
        int resolved = c | 0xFF000000;
        if (FeatureFlags.themeOledSurfaces
                && ps.reso.instaeclipse.mods.ui.theme.IgThemeHook.darkCanvasBackground(resolved)) {
            return Color.BLACK;
        }
        return resolved;
    }

    /**
     * The strip behind the clock. Home and Search: always solid in the page colour, with a short
     * fade under it while the top bar is away, so posts never run under the clock and icons.
     * Reels: a soft shade only.
     */
    static final class Scrim extends Drawable {
        private final Paint fill = new Paint(), fade = new Paint();
        private int color, strip;
        private boolean light;
        private float solid = 1f;
        /** Reels: the colour Instagram's own shade starts with, at the top of its bar. */
        private int joint;
        private float joined;
        /** The page the strip lies over, for the glass top bar's strip. */
        java.lang.ref.WeakReference<View> host;

        void set(int width, int strip, int color, boolean shadeOnly) {
            if (width == getBounds().width() && strip == this.strip && color == this.color && light == shadeOnly) return;
            this.color = color;
            this.strip = strip;
            light = shadeOnly;
            if (shadeOnly) solid = 0f;
            int rgb = color & 0x00FFFFFF;
            if (shadeOnly) {
                int h = Math.round(strip * 1.4f);
                setBounds(0, 0, width, h);
                fade.setShader(new LinearGradient(0, 0, 0, h, 0x66000000 | rgb, rgb, Shader.TileMode.CLAMP));
            } else {
                int h = strip + Math.round(strip * 0.5f);
                setBounds(0, 0, width, h);
                fade.setShader(new LinearGradient(0, strip, 0, h, 0x99000000 | rgb, rgb, Shader.TileMode.CLAMP));
            }
            invalidateSelf();
        }

        /** The shade behind the navigation buttons, for bright pictures. */
        private int bottomMaxAlpha = -1;

        void bottom(int width, int height, int strip, int color, boolean subtleDark) {
            int h = Math.round(strip * 1.3f);
            int maxAlpha = subtleDark ? 0x44 : 0x99;
            if (width == getBounds().width() && height == getBounds().bottom
                    && strip == this.strip && color == this.color && maxAlpha == bottomMaxAlpha) return;
            this.color = color;
            this.strip = strip;
            this.bottomMaxAlpha = maxAlpha;
            light = true;
            solid = 0f;
            setBounds(0, height - h, width, height);
            int rgb = color & 0x00FFFFFF;
            fade.setShader(new LinearGradient(0, height - h, 0, height, rgb, (maxAlpha << 24) | rgb, Shader.TileMode.CLAMP));
            invalidateSelf();
        }

        /** Instagram's shade starts at its bar, below the clock: go on with the same colour above it. */
        void above(Drawable shade) {
            int c = 0;
            if (shade instanceof android.graphics.drawable.GradientDrawable g && g.getColors() != null && g.getColors().length > 0) {
                int[] colors = g.getColors();
                // Listed from the bottom or from the top, depending on its direction.
                c = colors[g.getOrientation() == android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP ? colors.length - 1 : 0];
                c = (c & 0x00FFFFFF) | (Color.alpha(c) * g.getAlpha() / 255 << 24);
            }
            if (c == joint) return;
            joint = c;
            invalidateSelf();
        }

        /** How much of that bar is there: without it, the soft shade is back. */
        void joined(float s) {
            if (Color.alpha(joint) == 0) s = 0;
            if (s == joined) return;
            joined = s;
            invalidateSelf();
        }

        void solid(float s) {
            if (light || Math.abs(s - solid) < 0.004f) return;
            solid = s;
            invalidateSelf();
        }

        @Override public void draw(@NonNull Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            if (!light) {
                // Home with the glass top bar: the strip is glass too, joined to the bar.
                View page = host == null ? null : host.get();
                if (page != null && GlassTopBarHook.strip(c, page, b, strip, solid)) return;
                fill.setColor(color | 0xFF000000);
                c.drawRect(b.left, b.top, b.right, b.top + strip, fill);
                if (solid < 1f) {
                    fade.setAlpha(Math.round(255 * (1f - solid)));
                    c.drawRect(b.left, b.top + strip, b.right, b.bottom, fade);
                }
                return;
            }
            if (solid < 1f) {
                fade.setAlpha(Math.round(255 * (1f - solid) * (1f - joined)));
                c.drawRect(b, fade);
            }
            if (joined > 0f) {
                fill.setColor((joint & 0x00FFFFFF) | (Math.round(Color.alpha(joint) * joined) << 24));
                c.drawRect(b.left, b.top, b.right, b.top + strip, fill);
            }
            if (solid > 0f) {
                fill.setColor((color & 0x00FFFFFF) | (Math.round(255 * solid) << 24));
                c.drawRect(b.left, b.top, b.right, b.top + strip, fill);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
