package ps.reso.instaeclipse.mods.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import ps.reso.instaeclipse.R;
import ps.reso.instaeclipse.utils.i18n.I18n;

/**
 * "Follows you" on a profile: a small outlined box with a glyph. The box is as wide as its text; this
 * view around it takes the bio's width, because the constraints copied from the bio would centre it.
 */
final class FollowBadge extends FrameLayout {
    /** Colours of the box. The fill is the solid grey of Instagram's own buttons, which is what
     * {@link GlassPageButtons} looks for and draws the profile's glass over; only the glyph says with its colour how you stand to each other. */
    record Look(int glyph, int tint, int text, int fill) {}

    private final TextView box;

    FollowBadge(Context ctx) {
        super(ctx);
        box = new TextView(ctx);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        box.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        box.setIncludeFontPadding(false);
        box.setSingleLine(true);
        box.setEllipsize(TextUtils.TruncateAt.END);
        box.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        box.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        box.setPaddingRelative(dp(10), dp(6), dp(12), dp(6));
        box.setCompoundDrawablePadding(dp(5));
        box.setMinHeight(dp(28)); // GlassPageButtons takes boxes from 24dp
        addView(box, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        setPadding(0, dp(8), 0, dp(4));
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    static Look look(boolean followsMe, boolean iFollow, boolean dark) {
        int glyph = followsMe ? R.drawable.m3_user_check : iFollow ? R.drawable.m3_user : R.drawable.m3_user_x;
        int tint = followsMe ? (dark ? 0xFF6DD58C : 0xFF146C2E)
                : iFollow ? (dark ? 0xFFA8A8A8 : 0xFF737373) : (dark ? 0xFFFFB4AB : 0xFFB3261E);
        return dark ? new Look(glyph, tint, 0xFFF5F5F5, 0xFF25282D)
                : new Look(glyph, tint, 0xFF0C1014, 0xFFEFEFEF);
    }

    void show(String text, boolean followsMe, boolean iFollow, boolean dark) {
        Look l = look(followsMe, iFollow, dark);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(8));
        shape.setColor(l.fill);
        box.setBackground(shape);
        box.setText(text);
        box.setTextColor(l.text);
        Drawable glyph = I18n.drawable(getContext(), l.glyph);
        if (glyph != null) {
            glyph.mutate().setTint(l.tint);
            glyph.setBounds(0, 0, dp(14), dp(14));
        }
        box.setCompoundDrawablesRelative(glyph, null, null, null);
    }

    TextView box() { return box; }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
