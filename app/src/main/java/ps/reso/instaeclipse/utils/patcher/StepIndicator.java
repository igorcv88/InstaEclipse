package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import androidx.annotation.NonNull;

import com.google.android.material.color.MaterialColors;

/**
 * The numbered steps above the patcher pages: finished ones ticked, the current one filled with
 * the accent, the ones still to come outlined. It scales with the font size.
 */
final class StepIndicator extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tick = new Path();
    private final int primary, onPrimary, container, onContainer, outline, muted;
    private final float density;
    private int count = 5, current;

    StepIndicator(@NonNull Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        onPrimary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary);
        container = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimaryContainer);
        onContainer = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimaryContainer);
        outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant);
        muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant);
        line.setStrokeWidth(2 * density);
        line.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void set(int current, int count, @NonNull CharSequence description) {
        this.current = current;
        this.count = count;
        setContentDescription(description);
        invalidate();
    }

    /** Circle size grows with the font size, so the numbers always fit. */
    private float diameter(int width) {
        float scale = getResources().getConfiguration().fontScale;
        float d = 28 * density * Math.max(1f, Math.min(scale, 1.6f));
        // Leave room for the lines between them on narrow screens.
        int w = width - getPaddingLeft() - getPaddingRight();
        return w > 0 ? Math.max(24 * density, Math.min(d, w / (count * 1.6f))) : d;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int h = Math.round(diameter(MeasureSpec.getSize(widthSpec)) + 8 * density);
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), resolveSize(h, heightSpec));
    }

    @Override
    protected void onDraw(@NonNull Canvas c) {
        float d = diameter(getWidth()), r = d / 2f, cy = getHeight() / 2f;
        float start = getPaddingLeft() + r, end = getWidth() - getPaddingRight() - r;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        float gap = count > 1 ? (end - start) / (count - 1) : 0;
        text.setTextSize(13 * density * Math.max(1f, Math.min(getResources().getConfiguration().fontScale, 1.6f)));
        for (int i = 0; i < count - 1; i++) {
            float a = x(i, start, gap, rtl), b = x(i + 1, start, gap, rtl);
            line.setColor(i < current ? primary : outline);
            float from = Math.min(a, b) + r + 4 * density, to = Math.max(a, b) - r - 4 * density;
            if (to > from) c.drawLine(from, cy, to, cy, line);
        }
        for (int i = 0; i < count; i++) {
            float cx = x(i, start, gap, rtl);
            if (i < current) {
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(container);
                c.drawCircle(cx, cy, r, fill);
                drawTick(c, cx, cy, r, onContainer);
            } else if (i == current) {
                fill.setStyle(Paint.Style.FILL);
                fill.setColor(primary);
                c.drawCircle(cx, cy, r, fill);
                drawNumber(c, i + 1, cx, cy, onPrimary);
            } else {
                fill.setStyle(Paint.Style.STROKE);
                fill.setStrokeWidth(1.5f * density);
                fill.setColor(outline);
                c.drawCircle(cx, cy, r - density, fill);
                drawNumber(c, i + 1, cx, cy, muted);
            }
        }
    }

    private float x(int i, float start, float gap, boolean rtl) {
        return start + gap * (rtl ? count - 1 - i : i);
    }

    private void drawNumber(Canvas c, int n, float cx, float cy, int color) {
        text.setColor(color);
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(String.valueOf(n), cx, cy - (fm.ascent + fm.descent) / 2f, text);
    }

    private void drawTick(Canvas c, float cx, float cy, float r, int color) {
        Paint p = line;
        int old = p.getColor();
        float w = p.getStrokeWidth();
        p.setColor(color);
        p.setStrokeWidth(2.2f * density);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        float s = r * 0.42f;
        tick.reset();
        tick.moveTo(cx - s, cy);
        tick.lineTo(cx - s * 0.25f, cy + s * 0.7f);
        tick.lineTo(cx + s, cy - s * 0.6f);
        c.drawPath(tick, p);
        p.setColor(old);
        p.setStrokeWidth(w);
    }
}
