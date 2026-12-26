package ps.reso.instaeclipse.mods.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.function.Consumer;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.i18n.I18n;

/**
 * The "Bar size" panel of the glass tab bar, shared by the app and the in-Instagram menu: a height
 * and a width slider in percent of Instagram's own bar (the icons keep their size either way), and the
 * size of the selected tab's bubble.
 */
public final class GlassNavSizePanel {

    public static final int MIN_HEIGHT = 70, MAX_HEIGHT = 140;
    public static final int MIN_WIDTH = 60, MAX_WIDTH = 100;
    public static final int MIN_LENS = 60, MAX_LENS = 130;

    public static int clampHeight(int v) { return Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, v)); }
    public static int clampWidth(int v) { return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, v)); }
    public static int clampLens(int v) { return Math.max(MIN_LENS, Math.min(MAX_LENS, v)); }

    /** The values the panel edits, in percent. */
    public static final class State {
        public int height;
        public int width;
        public int lens;

        public State(int height, int width, int lens) {
            this.height = clampHeight(height);
            this.width = clampWidth(width);
            this.lens = clampLens(lens);
        }
    }

    /** Short text for the menu row: "Height 100%  ·  Width 100%  ·  Selected tab 100%". */
    public static String summary(Context ctx, int height, int width, int lens) {
        return I18n.t(ctx, R.string.ig_glass_nav_height) + " " + clampHeight(height) + "%  \u00b7  "
                + I18n.t(ctx, R.string.ig_glass_nav_width) + " " + clampWidth(width) + "%  \u00b7  "
                + I18n.t(ctx, R.string.ig_glass_nav_lens) + " " + clampLens(lens) + "%";
    }

    public static LinearLayout build(Context ctx, State s, int text, int accent, Consumer<State> onChange) {
        float density = ctx.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addSlider(root, ctx, density, text, accent, R.string.ig_glass_nav_height, MIN_HEIGHT, MAX_HEIGHT, s.height,
                v -> { s.height = v; onChange.accept(s); });
        addSlider(root, ctx, density, text, accent, R.string.ig_glass_nav_width, MIN_WIDTH, MAX_WIDTH, s.width,
                v -> { s.width = v; onChange.accept(s); });
        addSlider(root, ctx, density, text, accent, R.string.ig_glass_nav_lens, MIN_LENS, MAX_LENS, s.lens,
                v -> { s.lens = v; onChange.accept(s); });
        return root;
    }

    private static void addSlider(LinearLayout root, Context ctx, float density, int text, int accent, int labelRes,
                                  int min, int max, int value, java.util.function.IntConsumer onValue) {
        String name = I18n.t(ctx, labelRes);
        TextView label = new TextView(ctx);
        label.setTextColor(text);
        label.setTextSize(14f);
        label.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD));
        label.setText(name + "  ·  " + value + "%");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = root.getChildCount() > 0 ? Math.round(12 * density) : 0;
        root.addView(label, lp);

        SeekBar bar = new SeekBar(ctx);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setMinimumHeight(Math.round(48 * density));
        bar.setContentDescription(name);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                int v = min + p;
                label.setText(name + "  ·  " + v + "%");
                onValue.accept(v);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private GlassNavSizePanel() {}
}
