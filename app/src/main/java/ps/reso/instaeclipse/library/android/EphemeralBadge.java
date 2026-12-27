package ps.reso.instaeclipse.library.android;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/**
 * The mark on a kept photo that its sender meant to disappear: "1" in a half dashed ring when it
 * could be opened once, a replay arrow when it could be replayed. Photos kept in the chat have none.
 */
enum EphemeralBadge {
    ONCE, REPLAY;

    private static final float SIZE_DP = 26f, MARGIN_DP = 8f, STROKE_DP = 1.75f;

    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint digit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ring = new RectF();
    private final Path arrow = new Path();

    EphemeralBadge() {
        disc.setColor(0x99000000);
        line.setColor(0xFFFFFFFF);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        digit.setColor(0xFFFFFFFF);
        digit.setTextAlign(Paint.Align.CENTER);
        digit.setTypeface(Typeface.DEFAULT_BOLD);
    }

    /**
     * @param originalMode what the sender chose, when the running Instagram still knows it
     * @param viewOnce     whether the kept copy was stored as ephemeral
     */
    static EphemeralBadge of(String originalMode, boolean viewOnce) {
        if ("replayable".equals(originalMode) || "allow_replay".equals(originalMode)) return REPLAY;
        if ("permanent".equals(originalMode)) return null;
        return viewOnce || originalMode != null ? ONCE : null;
    }

    /** The mark alone, for a view that already shows the photo. */
    Drawable drawable(float dp) {
        EphemeralBadge badge = this;
        return new Drawable() {
            @Override public void draw(Canvas canvas) { badge.draw(canvas, new RectF(getBounds()), dp); }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    /** Top end corner of {@code photo}. Small previews get a smaller mark. */
    void draw(Canvas canvas, RectF photo, float dp) {
        float size = Math.min(SIZE_DP * dp, Math.min(photo.width(), photo.height()) * 0.45f);
        if (size < 8f) return;
        float margin = Math.min(MARGIN_DP * dp, size * 0.35f);
        float r = size / 2f, cx = photo.right - margin - r, cy = photo.top + margin + r;
        float scale = size / (SIZE_DP * dp);
        line.setStrokeWidth(STROKE_DP * dp * scale);
        canvas.drawCircle(cx, cy, r, disc);
        float in = r * (this == ONCE ? 0.68f : 0.52f);
        ring.set(cx - in, cy - in, cx + in, cy + in);
        if (this == ONCE) {
            line.setPathEffect(null);
            canvas.drawArc(ring, 90f, 180f, false, line);
            float dash = (float) (Math.PI * in / 9f);
            line.setPathEffect(new DashPathEffect(new float[]{dash, dash}, dash));
            canvas.drawArc(ring, -90f, 180f, false, line);
            line.setPathEffect(null);
            digit.setTextSize(size * 0.42f);
            canvas.drawText("1", cx, cy - (digit.ascent() + digit.descent()) / 2f, digit);
        } else {
            // Open circle ending in an arrow head, turning back.
            canvas.drawArc(ring, -60f, 300f, false, line);
            float tip = in * 0.55f;
            float x = cx + in * (float) Math.cos(Math.toRadians(-60)), y = cy + in * (float) Math.sin(Math.toRadians(-60));
            arrow.reset();
            arrow.moveTo(x - tip * 0.2f, y - tip);
            arrow.lineTo(x, y);
            arrow.lineTo(x + tip, y - tip * 0.1f);
            canvas.drawPath(arrow, line);
        }
    }
}
