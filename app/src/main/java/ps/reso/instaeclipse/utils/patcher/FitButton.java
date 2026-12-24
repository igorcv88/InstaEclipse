package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;

import com.google.android.material.button.MaterialButton;

/**
 * A bar button whose label always shows whole: it wraps to two lines at most and, when a word is
 * still wider than the button (large fonts, long translations), the text shrinks just enough.
 */
final class FitButton extends MaterialButton {

    private static final int MAX_LINES = 2;
    private final float baseSize;
    private final float minSize;

    FitButton(@NonNull Context ctx, boolean primary) {
        super(ctx, null, primary
                ? com.google.android.material.R.attr.materialButtonStyle
                : com.google.android.material.R.attr.materialButtonOutlinedStyle);
        baseSize = getTextSize();
        minSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10, getResources().getDisplayMetrics());
        setMaxLines(MAX_LINES);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int mode = MeasureSpec.getMode(widthMeasureSpec);
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (mode != MeasureSpec.UNSPECIFIED && width > 0) {
            float size = fittingSize(width - getPaddingLeft() - getPaddingRight());
            if (Math.abs(size - getTextSize()) > 0.5f) {
                super.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private float fittingSize(int avail) {
        CharSequence text = getText();
        if (avail <= 0 || text == null || text.length() == 0) return baseSize;
        TextPaint paint = new TextPaint(getPaint());
        float size = baseSize;
        float step = Math.max(1f, baseSize / 28f);
        while (size > minSize && !fits(text, paint, size, avail)) size -= step;
        return Math.max(size, minSize);
    }

    /** Every word on one line and no more than two lines in all. */
    private boolean fits(CharSequence text, TextPaint paint, float size, int avail) {
        paint.setTextSize(size);
        for (String word : text.toString().split("\\s+")) {
            if (!word.isEmpty() && paint.measureText(word) > avail) return false;
        }
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, avail)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(getIncludeFontPadding())
                .build();
        return layout.getLineCount() <= MAX_LINES;
    }

    static FitButton of(@NonNull Context ctx, @NonNull CharSequence label, boolean primary,
                        @NonNull Runnable action) {
        FitButton b = new FitButton(ctx, primary);
        b.setText(label);
        b.setOnClickListener((View v) -> action.run());
        return b;
    }
}
