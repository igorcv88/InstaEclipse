package ps.reso.instaeclipse.mods.ui;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import ps.reso.instaeclipse.compat.XC_MethodHook;
import ps.reso.instaeclipse.compat.XposedBridge;
import ps.reso.instaeclipse.utils.log.ModuleLog;

/**
 * Keeps a glass top bar in place while the page scrolls. Instagram slides the bar up and fades its
 * icons on every scrolled pixel; both are taken back before the frame is drawn, so nothing of
 * Instagram's own scrolling code is touched and it takes over again once the glass is off.
 */
final class GlassPinnedBar {
    private static final String TAG = "(InstaEclipse | GlassPinned) ";
    /** How the views of the bar looked the last time it was in place: {alpha, visibility}. */
    private final Map<View, float[]> rest = new WeakHashMap<>();

    /**
     * True when {@code bar} (or a view around it, below {@code frame}) had been moved away.
     * {@code faded}: Instagram fades its contents too. Only Home's bar; a profile's fades its small
     * title in and out by itself, which has to stay so.
     */
    boolean hold(View bar, View frame, boolean faded) {
        boolean moved = false;
        for (View v = bar; v != null && v != frame; v = v.getParent() instanceof View p ? p : null) {
            if (v.getTranslationY() < -0.5f) {
                v.setTranslationY(0f);
                moved = true;
            }
        }
        if (moved) held++;
        if (!faded) return moved;
        for (View v = bar.getParent() instanceof View p ? p : null; v != null && v != frame; v = v.getParent() instanceof View p ? p : null) {
            look(v, moved);
        }
        walk(bar, moved, 0);
        return moved;
    }

    private void walk(View v, boolean moved, int depth) {
        look(v, moved);
        if (depth < 8 && v instanceof ViewGroup g) {
            for (int i = 0, n = g.getChildCount(); i < n; i++) walk(g.getChildAt(i), moved, depth + 1);
        }
    }

    private void look(View v, boolean moved) {
        float[] was = rest.get(v);
        if (!moved) {
            if (was == null) rest.put(v, was = new float[2]);
            was[0] = v.getAlpha();
            was[1] = v.getVisibility();
            return;
        }
        float alpha = was == null ? 1f : was[0];
        if (v.getAlpha() < alpha) v.setAlpha(alpha);
        if (was != null && was[1] == View.VISIBLE && v.getVisibility() == View.INVISIBLE) v.setVisibility(View.VISIBLE);
    }

    private static int held;

    static String status() {
        return "put back " + held + " times, tabs lowered on " + kept.size() + " profiles " + kept.values()
                + (tried && range == null ? ", app bar not found" : "");
    }

    // ------------------------------------------------------------------ the profile's tabs

    /** App bar of a profile: how much less it collapses, so its tabs stop under the bar. */
    private static final Map<View, Integer> kept = new WeakHashMap<>();
    private static final Map<View, Integer> changes = new WeakHashMap<>();
    private static Method range;
    private static boolean tried, raw;

    /**
     * Instagram collapses the header until the tabs take the place of the bar that slid away. With
     * the bar staying, they would end up behind it.
     */
    static void keepTabs(View appBar, View tabs, View bar, boolean on) {
        if (!on) {
            if (kept.remove(appBar) != null) appBar.requestLayout();
            return;
        }
        if (!install(appBar) || !(appBar.getParent() instanceof ViewGroup parent) || !appBar.isLaidOut()
                || appBar.isLayoutRequested() || !(appBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) return;
        try {
            int whole = range(appBar);
            if (whole <= 0) return;
            Rect at = new Rect(0, 0, tabs.getWidth(), tabs.getHeight());
            ((ViewGroup) appBar).offsetDescendantRectToMyCoords(tabs, at);
            int[] a = new int[2], b = new int[2];
            parent.getLocationInWindow(a);
            bar.getLocationInWindow(b);
            int end = a[1] + parent.getPaddingTop() + lp.topMargin + at.top - whole;
            int keep = keep(end, b[1] + bar.getHeight(), bar.getHeight(), tabs.getHeight(), whole);
            Integer was = kept.get(appBar);
            if (keep == (was == null ? 0 : was)) return;
            int n = changes.merge(appBar, 1, Integer::sum);
            if (n > 40) return; // never a layout loop
            if (keep == 0) kept.remove(appBar); else kept.put(appBar, keep);
            if (n == 1) ModuleLog.line(TAG + "tabs end at " + end + ", bar at " + b[1] + "+" + bar.getHeight() + ", range " + whole + " less " + keep);
            appBar.requestLayout();
        } catch (Throwable t) {
            ModuleLog.errorOnce(TAG + "tabs: " + t);
        }
    }

    /**
     * How much of the range to keep back; 0 when the tabs end clear of the bar or somewhere else entirely.
     * On your own profile Instagram can scroll the tabs away with the header: they then end their own
     * height above the bar.
     */
    static int keep(int tabsEnd, int barEnd, int barHeight, int tabsHeight, int range) {
        int under = barEnd - tabsEnd;
        return under <= 0 || under > barHeight * 5 / 4 + tabsHeight ? 0 : Math.min(under, range);
    }

    // ------------------------------------------------------------------ a header that grows

    /**
     * Something of ours is about to make the header of a scrolled profile taller. Instagram keeps the
     * header's offset, so the tabs would drop by that much and the end of the header would show again.
     * Once laid out, the header is scrolled on by as much. Not when the change is in view.
     */
    static void holdTabs(View inHeader) {
        if (!inHeader.isLaidOut() || !inHeader.isAttachedToWindow()) return;
        View bar = appBarOf(inHeader);
        if (bar == null || !(bar.getParent() instanceof ViewGroup page) || bar.getHeight() == 0) return;
        int[] at = new int[2];
        inHeader.getLocationInWindow(at);
        int foot = at[1] + inHeader.getHeight();
        page.getLocationInWindow(at);
        if (scrolled(bar, page) <= 0 || foot > at[1] + page.getPaddingTop() + bar.getPaddingTop()) return;
        int before = bar.getBottom();
        android.view.ViewTreeObserver.OnGlobalLayoutListener[] once = new android.view.ViewTreeObserver.OnGlobalLayoutListener[1];
        once[0] = () -> {
            bar.getViewTreeObserver().removeOnGlobalLayoutListener(once[0]);
            int dropped = bar.getBottom() - before;
            if (dropped > 0 && bar.isAttachedToWindow() && bar.getParent() == page) scrollOn(page, dropped);
        };
        bar.getViewTreeObserver().addOnGlobalLayoutListener(once[0]);
    }

    /**
     * When status-bar top padding is added to an already-scrolled profile {@code AppBarLayout}
     * (e.g. returning from a post on your own profile), the tabs drop by that padding and expose
     * the highlights above them. Advance the nested scroll by the added height once laid out, and
     * re-check one frame later in case Instagram's own state restore overwrote the offset.
     */
    static void absorbHeaderPadding(View appBar, View bar, int delta) {
        if (delta <= 0 || appBar == null || !appBar.isAttachedToWindow()
                || !(appBar.getParent() instanceof ViewGroup page)) return;
        if (scrolled(appBar, page) <= 0) return;
        int before = appBar.getBottom();
        android.view.ViewTreeObserver.OnGlobalLayoutListener[] once =
                new android.view.ViewTreeObserver.OnGlobalLayoutListener[1];
        once[0] = () -> {
            if (appBar.getViewTreeObserver().isAlive())
                appBar.getViewTreeObserver().removeOnGlobalLayoutListener(once[0]);
            if (!appBar.isAttachedToWindow() || appBar.getParent() != page) return;
            int dropped = appBar.getBottom() - before;
            if (dropped > 0 && scrolled(appBar, page) > 0) {
                scrollOn(page, Math.min(delta, dropped));
            }
            appBar.post(() -> settleRestoredTabs(appBar, page, bar, delta));
            appBar.postOnAnimationDelayed(() -> settleRestoredTabs(appBar, page, bar, delta), 32);
        };
        appBar.getViewTreeObserver().addOnGlobalLayoutListener(once[0]);
    }

    /**
     * One-shot post-restore check: if Instagram restored {@code appBar} to its unpadded offset
     * after our layout pass, the tabs sit exactly {@code delta} px below {@code bar}. Close that
     * gap when the user is not touching the page and {@code appBar} still has collapse range left.
     */
    static void settleRestoredTabs(View appBar, ViewGroup page, View bar, int delta) {
        if (delta <= 0 || bar == null || !appBar.isAttachedToWindow() || appBar.getParent() != page
                || !bar.isAttachedToWindow() || page.getNestedScrollAxes() != View.SCROLL_AXIS_NONE) return;
        if (scrolled(appBar, page) <= 0 || !(appBar instanceof ViewGroup g)) return;
        int tabsId = appBar.getResources().getIdentifier("profile_tabs_container", "id",
                appBar.getContext().getPackageName());
        View tabs = tabsId != 0 ? g.findViewById(tabsId) : null;
        if (tabs == null || !tabs.isShown() || tabs.getHeight() <= 0) return;
        int[] at = new int[2];
        bar.getLocationInWindow(at);
        int barEnd = at[1] + bar.getHeight();
        tabs.getLocationInWindow(at);
        int gap = restoredPaddingGap(at[1], barEnd, delta);
        if (gap > 0) scrollOn(page, gap);
    }

    /** True-to-pixel check: only close a gap up to the padding just added (plus small rounding slack). */
    static int restoredPaddingGap(int tabsY, int barEnd, int addedPadding) {
        int gap = tabsY - barEnd;
        return addedPadding > 0 && gap > 0 && gap <= addedPadding + 8 ? gap : 0;
    }

    private static View appBarOf(View v) {
        for (Object p = v.getParent(); p instanceof View q; p = q.getParent()) if (isAppBar(q)) return q;
        return null;
    }

    /** How far the header is scrolled up from where it rests. */
    static int scrolled(View appBar, ViewGroup page) {
        int rest = page.getPaddingTop() + (appBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp ? lp.topMargin : 0);
        return rest - appBar.getTop();
    }

    /** Through the page's own nested scrolling, so the grid and Instagram's listeners follow. */
    private static void scrollOn(ViewGroup page, int by) {
        try {
            View target = null;
            for (int i = page.getChildCount() - 1; i >= 0 && target == null; i--) {
                View c = page.getChildAt(i);
                if (c.getVisibility() == View.VISIBLE && c.getHeight() > page.getHeight() / 3 && !isAppBar(c)) target = c;
            }
            if (target == null) return;
            // A finger on the page has already started one: leave its start and end alone.
            boolean own = page.getNestedScrollAxes() == View.SCROLL_AXIS_NONE;
            if (own && !page.onStartNestedScroll(target, target, View.SCROLL_AXIS_VERTICAL)) return;
            page.onNestedPreScroll(target, 0, by, new int[2]);
            if (own) page.onStopNestedScroll(target);
        } catch (Throwable t) {
            ModuleLog.errorOnce(TAG + "header grew: " + t);
        }
    }

    private static boolean isAppBar(View v) {
        for (Class<?> c = v.getClass(); c != null; c = c.getSuperclass())
            if (c.getName().equals("com.google.android.material.appbar.AppBarLayout")) return true;
        return false;
    }

    /** Instagram's own range, without what is kept back here. */
    private static int range(View appBar) throws ReflectiveOperationException {
        raw = true;
        try {
            return (Integer) range.invoke(appBar);
        } finally {
            raw = false;
        }
    }

    private static boolean install(View appBar) {
        if (tried) return range != null;
        tried = true;
        try {
            Class<?> c = appBar.getClass();
            while (c != null && !c.getName().equals("com.google.android.material.appbar.AppBarLayout")) c = c.getSuperclass();
            if (c == null) throw new ClassNotFoundException("AppBarLayout");
            Method total = c.getDeclaredMethod("getTotalScrollRange"), down = c.getDeclaredMethod("getDownNestedScrollRange"),
                    // What comes back at once on scrolling down anywhere in the grid: the tabs, which now never left.
                    enter = c.getDeclaredMethod("getDownNestedPreScrollRange");
            XC_MethodHook less = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (raw || kept.isEmpty() || !(p.thisObject instanceof View v) || !(p.getResult() instanceof Integer r)) return;
                    Integer k = kept.get(v);
                    if (k != null) p.setResult(Math.max(0, r - k));
                }
            };
            XposedBridge.hookMethod(total, less);
            XposedBridge.hookMethod(down, less);
            XposedBridge.hookMethod(enter, less);
            range = total;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "app bar: " + t);
        }
        return range != null;
    }
}
