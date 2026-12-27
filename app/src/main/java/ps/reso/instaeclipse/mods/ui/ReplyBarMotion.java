package ps.reso.instaeclipse.mods.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.view.animation.PathInterpolator;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The reply bar growing or shrinking when the next story has other buttons.
 *
 * <p>Instagram lays the bar out for the new buttons in one frame. Layout stays its own and final; this
 * only draws the way there: the pill's end, the glass around the buttons and the buttons themselves
 * run from where they were seen last. A change in the middle of a run starts from what is on screen.</p>
 */
final class ReplyBarMotion {
    static final long DURATION_MS = 220;

    private List<View> shown;
    private int page;
    private float pillEnd;
    private int buttonsLeft;
    private final RectF glass = new RectF();
    private final Map<View, Float> lefts = new IdentityHashMap<>();

    private ValueAnimator run;
    private final Map<View, Float> shifts = new IdentityHashMap<>();
    private final Map<View, Float> entering = new IdentityHashMap<>();
    private final RectF glassFrom = new RectF();
    private float pillFrom, progress = 1f;

    /**
     * Call when the bar is laid out, before it is drawn.
     *
     * @param target the glass around the buttons at rest, in {@code buttons}, or null for no single shape
     */
    void update(View root, View pill, ViewGroup buttons, RectF target) {
        if (pill.isLayoutRequested() || buttons.isLayoutRequested()) return;
        List<View> now = visible(buttons);
        int left = left(buttons, root);
        float end = left(pill, root) + pill.getWidth();
        boolean sameBar = shown != null && page == root.getWidth() && !shown.isEmpty() && !now.isEmpty();
        if (sameBar && !same(shown, now) && ValueAnimator.areAnimatorsEnabled() && onScreen(root)) {
            start(root, pill, buttons, now, left, end, target);
        } else if (run != null && !same(shown, now)) {
            cancel();
        }
        shown = now;
        page = root.getWidth();
        pillEnd = end;
        buttonsLeft = left;
        if (target != null) glass.set(target); else glass.setEmpty();
        lefts.clear();
        for (View v : now) lefts.put(v, (float) left + v.getLeft());
    }

    private void start(View root, View pill, ViewGroup buttons, List<View> now, int left, float end, RectF target) {
        float seenEnd = pillEnd + pillShift();
        RectF seenGlass = new RectF(glass);
        glassAt(seenGlass);
        seenGlass.offset(buttonsLeft - left, 0f);
        Map<View, Float> seen = new IdentityHashMap<>();
        for (Map.Entry<View, Float> e : lefts.entrySet())
            seen.put(e.getKey(), e.getValue() + shifts.getOrDefault(e.getKey(), 0f) * (1f - progress));
        cancel();
        pillFrom = seenEnd - end;
        glassFrom.set(target == null || glass.isEmpty() ? new RectF() : seenGlass);
        for (View v : now) {
            Float was = seen.get(v);
            if (was != null) shifts.put(v, was - left - v.getLeft());
            else entering.put(v, v.getAlpha());
        }
        ValueAnimator next = ValueAnimator.ofFloat(0f, 1f);
        next.setDuration(DURATION_MS);
        next.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
        next.addUpdateListener(a -> {
            if (run != a) return;
            progress = (float) a.getAnimatedValue();
            place();
            pill.invalidate();
            buttons.invalidate();
        });
        next.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) { if (run == a) cancel(); }
        });
        run = next;
        progress = 0f;
        place();
        next.start();
    }

    private void place() {
        for (Map.Entry<View, Float> e : shifts.entrySet()) e.getKey().setTranslationX(e.getValue() * (1f - progress));
        for (Map.Entry<View, Float> e : entering.entrySet()) e.getKey().setAlpha(e.getValue() * progress);
    }

    /** Ends at rest, with nothing left on the buttons. */
    void cancel() {
        ValueAnimator old = run;
        run = null;
        progress = 1f;
        if (old != null) {
            place();
            old.cancel();
        }
        shifts.clear();
        entering.clear();
        glassFrom.setEmpty();
        pillFrom = 0f;
    }

    /** The bar is hidden or another one: the next change has nothing to start from. */
    void forget() {
        cancel();
        shown = null;
        lefts.clear();
        glass.setEmpty();
    }

    /** How far past its layout the pill's end is drawn now. */
    float pillShift() { return run == null ? 0f : pillFrom * (1f - progress); }

    /** Moves the resting glass to where it is now; false when it is at rest or not one shape. */
    boolean glassAt(RectF rest) {
        if (run == null || glassFrom.isEmpty() || rest.isEmpty()) return false;
        between(glassFrom, rest, progress, rest);
        return true;
    }

    static void between(RectF from, RectF to, float f, RectF out) {
        out.set(from.left + (to.left - from.left) * f, from.top + (to.top - from.top) * f,
                from.right + (to.right - from.right) * f, from.bottom + (to.bottom - from.bottom) * f);
    }

    static boolean same(List<View> a, List<View> b) {
        if (a == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    private static List<View> visible(ViewGroup buttons) {
        List<View> views = new ArrayList<>(buttons.getChildCount());
        for (int i = 0; i < buttons.getChildCount(); i++) {
            View v = buttons.getChildAt(i);
            if (!(v instanceof ViewStub) && v.getVisibility() == View.VISIBLE && v.getWidth() > 0 && v.getHeight() > 0)
                views.add(v);
        }
        return views;
    }

    /** By layout alone, so a swipe between people is no movement of the bar. */
    private static int left(View v, View root) {
        int x = 0;
        while (v != null && v != root) {
            x += v.getLeft();
            v = v.getParent() instanceof View p ? p : null;
        }
        return x;
    }

    private static boolean onScreen(View root) {
        int[] at = new int[2];
        root.getLocationInWindow(at);
        return root.isShown() && Math.abs(at[0]) < Math.max(2, root.getWidth() / 50);
    }
}
