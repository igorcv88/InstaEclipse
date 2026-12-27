package ps.reso.instaeclipse.mods.ghost;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;

import ps.reso.instaeclipse.utils.ghost.LocalReadState.Receipt;

/**
 * The receipt mark next to a received message: one eye that changes with what the other person
 * was told. Held, it is struck out and red. While the receipt is on its way a light runs around it. Once
 * Instagram's server has accepted it, the stroke draws back, the pupil fills and it turns green. A change shows
 * its name for a moment, then the mark closes to a small circle again.
 *
 * <p>State is told by the shape as well as by the colour, for those who can't tell red from green.
 */
final class SeenReceiptMark {
    static final float SIZE_DP = 22f;
    private static final float GLYPH_DP = 14f, TEXT_SP = 11f, PAD_DP = 9f, GAP_DP = 5f;
    private static final long MORPH_MS = 420, OPEN_MS = 260, LABEL_MS = 2200, TURN_MS = 1100, RIPPLE_MS = 620;

    /** Names of the states, in the user's language. */
    interface Labels { String of(Receipt receipt); }

    private final float dp;
    private final boolean dark;
    private final Labels labels;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF();
    private final Path eye = new Path();

    private Receipt state = Receipt.NONE, before = Receipt.NONE;
    private long since;
    private boolean announces;
    private String label = "";

    SeenReceiptMark(float dp, float sp, boolean dark, Labels labels) {
        this.dp = dp;
        this.dark = dark;
        this.labels = labels;
        text.setTextSize(TEXT_SP * sp);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        // In a 24 x 24 box, like the app's other glyphs.
        eye.moveTo(1.8f, 12f);
        eye.cubicTo(4.6f, 7.4f, 8.1f, 5f, 12f, 5f);
        eye.cubicTo(15.9f, 5f, 19.4f, 7.4f, 22.2f, 12f);
        eye.cubicTo(19.4f, 16.6f, 15.9f, 19f, 12f, 19f);
        eye.cubicTo(8.1f, 19f, 4.6f, 16.6f, 1.8f, 12f);
        eye.close();
    }

    Receipt state() { return state; }

    /**
     * @param quiet no name and no animation: the state was already so when the chat opened
     * @return true when it changed
     */
    boolean set(Receipt next, long now, boolean quiet) {
        if (next == state) return false;
        before = quiet ? next : state;
        state = next;
        since = now;
        announces = !quiet;
        label = next == Receipt.NONE ? "" : labels.of(next);
        return true;
    }

    static int colour(Receipt receipt, boolean dark) {
        return switch (receipt) {
            case SENT -> dark ? 0xFF4ADE9A : 0xFF0B7F4F;
            case SENDING -> dark ? 0xFFFFC65C : 0xFF9A5B00;
            default -> dark ? 0xFFFF7B7B : 0xFFC62836;
        };
    }

    static int surface(boolean dark) { return dark ? 0xF21C1F24 : 0xF7FFFFFF; }

    /** Draws at the end edge {@code x} (the start edge in right to left) with its foot at {@code bottom}. @return true while it moves */
    boolean draw(Canvas canvas, float x, float bottom, boolean rtl, long now) {
        if (state == Receipt.NONE) return false;
        boolean still = !ValueAnimator.areAnimatorsEnabled();
        float age = Math.max(0, now - since);
        float morph = still || before == state ? 1f : ease(age / MORPH_MS);
        float open = announces ? opened(age, still) : 0f;
        int from = before == Receipt.NONE || before == state ? colour(state, dark) : colour(before, dark);
        int colour = mix(from, colour(state, dark), morph);

        float size = SIZE_DP * dp, glyph = GLYPH_DP * dp, inset = (size - glyph) / 2f;
        float extra = open <= 0 ? 0 : (text.measureText(label) + (GAP_DP + PAD_DP) * dp - inset) * open;
        float width = size + extra, top = bottom - size;
        if (rtl) pill.set(x, top, x + width, bottom);
        else pill.set(x - width, top, x, bottom);
        float r = size / 2f;

        // The ring that leaves when the server says yes.
        if (state == Receipt.SENT && announces && !still && age < RIPPLE_MS) {
            float t = ease(age / RIPPLE_MS);
            line.setColor(alpha(colour, (1f - t) * 0.55f));
            line.setStrokeWidth(1.5f * dp * (1f - t * 0.6f));
            RectF ring = new RectF(pill);
            ring.inset(-6f * dp * t, -6f * dp * t);
            canvas.drawRoundRect(ring, ring.height() / 2f, ring.height() / 2f, line);
        }
        fill.setColor(surface(dark));
        canvas.drawRoundRect(pill, r, r, fill);
        float tint = dark ? 0.16f : 0.10f;
        fill.setColor(alpha(colour, tint));
        canvas.drawRoundRect(pill, r, r, fill);

        float half = 0.6f * dp;
        line.setStrokeWidth(2 * half);
        RectF edge = new RectF(pill);
        edge.inset(half, half);
        line.setColor(alpha(colour, 0.38f));
        canvas.drawRoundRect(edge, r - half, r - half, line);

        float gx = rtl ? pill.right - inset - glyph : pill.left + inset;
        if (state == Receipt.SENDING) {
            // A light on its way around the edge, whether the name is out or not.
            Path rim = new Path();
            rim.addRoundRect(edge, r - half, r - half, Path.Direction.CW);
            PathMeasure measure = new PathMeasure(rim, false);
            float whole = measure.getLength(), start = still ? 0f : whole * (now % TURN_MS) / TURN_MS;
            Path light = new Path();
            measure.getSegment(start, Math.min(whole, start + whole * 0.28f), light, true);
            if (start + whole * 0.28f > whole) measure.getSegment(0f, start + whole * 0.28f - whole, light, true);
            line.setColor(colour);
            line.setStrokeWidth(1.5f * dp);
            canvas.drawPath(light, line);
        }
        drawEye(canvas, gx, top + inset, glyph / 24f, colour, mix(surface(dark) | 0xFF000000, colour, tint), struck(before) + (struck(state) - struck(before)) * morph,
                full(before) + (full(state) - full(before)) * morph);

        if (open > 0.05f) {
            int saved = canvas.save();
            canvas.clipRect(pill);
            text.setColor(alpha(colour, Math.min(1f, open * open)));
            Paint.FontMetrics fm = text.getFontMetrics();
            float ty = (top + bottom - fm.ascent - fm.descent) / 2f;
            float tx = rtl ? gx - GAP_DP * dp - text.measureText(label) : gx + glyph + GAP_DP * dp;
            canvas.drawText(label, tx, ty, text);
            canvas.restoreToCount(saved);
        }
        if (still) return announces && age < LABEL_MS; // the label still has to go
        return state == Receipt.SENDING || age < MORPH_MS || announces && age < Math.max(RIPPLE_MS, OPEN_MS * 2 + LABEL_MS);
    }

    private void drawEye(Canvas canvas, float left, float top, float scale, int colour, int ground, float struck, float full) {
        int saved = canvas.save();
        canvas.translate(left, top);
        canvas.scale(scale, scale);
        line.setColor(colour);
        line.setStrokeWidth(2f);
        canvas.drawPath(eye, line);
        // The pupil: gone while struck out, a ring on the way, full once the receipt is in.
        fill.setColor(colour);
        float pupil = (2.9f + 0.9f * full) * (1f - struck);
        if (full >= 0.99f) {
            canvas.drawCircle(12f, 12f, pupil, fill);
            fill.setColor(ground);
            canvas.drawCircle(13.3f, 10.6f, 1.05f, fill);
        } else if (pupil > 0.6f) {
            float band = Math.min(pupil, 1.9f + (pupil - 1.9f) * full);
            line.setStrokeWidth(band);
            canvas.drawCircle(12f, 12f, pupil - band / 2f, line);
        }
        if (struck > 0.01f) {
            float a = 3.6f, b = a + 16.8f * struck;
            // A gap beside the stroke keeps it apart from the eye at this size.
            line.setColor(ground);
            line.setStrokeWidth(5.4f);
            canvas.drawLine(a + 0.9f, a - 0.4f, b + 0.9f, b - 0.4f, line);
            line.setColor(colour);
            line.setStrokeWidth(2f);
            canvas.drawLine(a, a, b, b, line);
        }
        canvas.restoreToCount(saved);
    }

    /** How far the name is out: opens, stays, closes. */
    private static float opened(float age, boolean still) {
        if (still) return age < LABEL_MS ? 1f : 0f;
        if (age < OPEN_MS) return ease(age / OPEN_MS);
        if (age < OPEN_MS + LABEL_MS) return 1f;
        return 1f - ease((age - OPEN_MS - LABEL_MS) / OPEN_MS);
    }

    private static float struck(Receipt receipt) { return receipt == Receipt.SENT || receipt == Receipt.SENDING ? 0f : 1f; }
    private static float full(Receipt receipt) { return receipt == Receipt.SENT ? 1f : 0f; }

    private static float ease(float t) {
        if (t >= 1f) return 1f;
        if (t <= 0f) return 0f;
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private static int alpha(int colour, float a) {
        return colour & 0x00FFFFFF | Math.round((colour >>> 24) * Math.max(0f, Math.min(1f, a))) << 24;
    }

    private static int mix(int a, int b, float t) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int x = a >>> shift & 0xFF, y = b >>> shift & 0xFF;
            out |= Math.round(x + (y - x) * t) << shift;
        }
        return out;
    }
}
