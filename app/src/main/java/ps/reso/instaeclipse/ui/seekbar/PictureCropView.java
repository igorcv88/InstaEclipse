package ps.reso.instaeclipse.ui.seekbar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * The crop screen for "Your picture": the picture under a square window; drag to move it, pinch
 * to zoom in. What shows in the window is the part that is used ({@link #crop()}). At the start
 * the whole picture fits in the window, which means "use all of it".
 */
public final class PictureCropView extends View {

    private static final float MAX_ZOOM = 6f;

    private final Drawable picture;
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hole = new Path();
    private final RectF window = new RectF();
    private final ScaleGestureDetector pinch;
    /** Picture centre in window units (0..1 = across the window) and its zoom (1 = fits). */
    private float cx = 0.5f, cy = 0.5f, zoom = 1f;
    private float lastX, lastY;
    private boolean dragging;

    public PictureCropView(Context c, Drawable picture, int crop, int frameColor, int shadeColor) {
        super(c);
        this.picture = picture;
        shade.setColor(shadeColor);
        frame.setStyle(Paint.Style.STROKE);
        frame.setColor(frameColor);
        frame.setStrokeWidth(2f * getResources().getDisplayMetrics().density);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoom = Math.max(1f, Math.min(MAX_ZOOM, zoom * d.getScaleFactor()));
                keepInside();
                invalidate();
                return true;
            }
        });
        from(crop);
        setContentDescription(c.getString(ps.reso.instaeclipse.R.string.sb_pic_position_hint));
    }

    /** Width and height of the picture at zoom 1, in window units (the longer side is 1). */
    private float baseW() {
        float w = Math.max(1, picture.getIntrinsicWidth()), h = Math.max(1, picture.getIntrinsicHeight());
        return w >= h ? 1f : w / h;
    }

    private float baseH() {
        float w = Math.max(1, picture.getIntrinsicWidth()), h = Math.max(1, picture.getIntrinsicHeight());
        return h >= w ? 1f : h / w;
    }

    /** Starts from a saved crop: the cropped part fills the window as far as it can. */
    private void from(int packed) {
        float[] b = CustomCharacter.unpackCrop(packed);
        if (b == null) return;
        float bw = baseW(), bh = baseH();
        float partW = (b[2] - b[0]) * bw, partH = (b[3] - b[1]) * bh;
        zoom = Math.max(1f, Math.min(MAX_ZOOM, 1f / Math.max(partW, partH)));
        // the part's centre goes to the window's centre
        float px = (b[0] + b[2]) / 2f, py = (b[1] + b[3]) / 2f;
        cx = 0.5f - (px - 0.5f) * bw * zoom;
        cy = 0.5f - (py - 0.5f) * bh * zoom;
        keepInside();
    }

    /** The picture can't leave the window empty on a side where it is big enough to cover it. */
    private void keepInside() {
        float hw = baseW() * zoom / 2f, hh = baseH() * zoom / 2f;
        cx = hw >= 0.5f ? Math.max(1f - hw, Math.min(hw, cx)) : 0.5f;
        cy = hh >= 0.5f ? Math.max(1f - hh, Math.min(hh, cy)) : 0.5f;
    }

    /** The part of the picture in the window, packed ({@link CustomCharacter#packCrop}); 0 = all of it. */
    public int crop() {
        float pw = baseW() * zoom, ph = baseH() * zoom;
        float left = cx - pw / 2f, top = cy - ph / 2f;
        return CustomCharacter.packCrop((0f - left) / pw, (0f - top) / ph, (1f - left) / pw, (1f - top) / ph);
    }

    /** Back to the whole picture. */
    public void reset() {
        zoom = 1f;
        cx = cy = 0.5f;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, Math.min(width, (int) (320 * getResources().getDisplayMetrics().density)));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (picture instanceof Animatable a) a.start();
        picture.setCallback(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        picture.setCallback(null);
        super.onDetachedFromWindow();
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return who == picture || super.verifyDrawable(who);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float side = Math.min(w, h) * 0.86f;
        window.set((w - side) / 2f, (h - side) / 2f, (w + side) / 2f, (h + side) / 2f);
        float pw = baseW() * zoom * side, ph = baseH() * zoom * side;
        float x = window.left + cx * side, y = window.top + cy * side;
        picture.setBounds(Math.round(x - pw / 2f), Math.round(y - ph / 2f), Math.round(x + pw / 2f), Math.round(y + ph / 2f));
        picture.draw(c);
        hole.reset();
        hole.setFillType(Path.FillType.EVEN_ODD);
        hole.addRect(0, 0, w, h, Path.Direction.CW);
        float r = side * 0.08f;
        hole.addRoundRect(window, r, r, Path.Direction.CW);
        c.drawPath(hole, shade);
        c.drawRoundRect(window, r, r, frame);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        float side = Math.max(1f, window.width());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                lastX = e.getX();
                lastY = e.getY();
                dragging = true;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !pinch.isInProgress() && e.getPointerCount() == 1) {
                    cx += (e.getX() - lastX) / side;
                    cy += (e.getY() - lastY) / side;
                    keepInside();
                    invalidate();
                }
                lastX = e.getX();
                lastY = e.getY();
                if (e.getPointerCount() == 1) dragging = true;
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return true;
        }
    }
}
