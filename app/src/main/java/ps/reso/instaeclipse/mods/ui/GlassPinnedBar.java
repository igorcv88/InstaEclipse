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
            int keep = keep(end, b[1] + bar.getHeight(), bar.getHeight(), whole,
                    GlassTopBarHook.clockReach(b[1], bar.getResources().getDisplayMetrics().density));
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

    /** How much of the range to keep back; 0 when the tabs end clear of the bar or somewhere else entirely. */
    static int keep(int tabsEnd, int barEnd, int barHeight, int range) {
        return keep(tabsEnd, barEnd, barHeight, range, 0);
    }

    // A full-bleed page can collapse all the way into the status strip. Include
    // that measured strip in the sanity bound, never in the actual delta.
    static int keep(int tabsEnd, int barEnd, int barHeight, int range, int status) {
        int under = barEnd - tabsEnd;
        return under <= 0 || under > barHeight * 5 / 4 + status ? 0 : Math.min(under, range);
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
            Method total = c.getDeclaredMethod("getTotalScrollRange"), down = c.getDeclaredMethod("getDownNestedScrollRange");
            XC_MethodHook less = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (raw || kept.isEmpty() || !(p.thisObject instanceof View v) || !(p.getResult() instanceof Integer r)) return;
                    Integer k = kept.get(v);
                    if (k != null) p.setResult(Math.max(0, r - k));
                }
            };
            XposedBridge.hookMethod(total, less);
            XposedBridge.hookMethod(down, less);
            range = total;
        } catch (Throwable t) {
            ModuleLog.error(TAG + "app bar: " + t);
        }
        return range != null;
    }
}
