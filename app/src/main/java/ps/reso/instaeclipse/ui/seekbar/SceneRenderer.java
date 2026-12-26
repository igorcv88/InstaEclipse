package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

/**
 * Draws a full-screen scene shader at a third of the screen's size on the GPU, off the UI thread,
 * and hands back the latest frame as a bitmap to stretch over the view. A chat scene is soft and
 * calm, so this looks the same while costing about a ninth of a full-size draw.
 */
@RequiresApi(33)
public final class SceneRenderer {

    public static final int SCALE = 3;

    private final View owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint();
    private ImageReader reader;
    private HardwareRenderer renderer;
    private RenderNode node;
    private Image held;
    private Bitmap frame;
    private int sw, sh;

    public SceneRenderer(View owner) {
        this.owner = owner;
    }

    /** The latest finished frame, or null before the first one. */
    @Nullable
    public Bitmap frame() {
        return frame;
    }

    /** Small size used for a view of w x h. */
    public int width(int w) {
        return Math.max(1, (w + SCALE - 1) / SCALE);
    }

    public int height(int h) {
        return Math.max(1, (h + SCALE - 1) / SCALE);
    }

    /** Renders one frame with the shader (its uniforms already set for width(w) x height(h)). */
    public void render(RuntimeShader shader, int w, int h) {
        int nw = width(w), nh = height(h);
        if (reader == null || nw != sw || nh != sh) open(nw, nh);
        RecordingCanvas c = node.beginRecording(sw, sh);
        try {
            paint.setShader(shader);
            c.drawRect(0, 0, sw, sh, paint);
        } finally {
            node.endRecording();
        }
        renderer.createRenderRequest().syncAndDraw();
    }

    private void open(int w, int h) {
        release();
        sw = w;
        sh = h;
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
        final ImageReader r = reader;
        reader.setOnImageAvailableListener(ir -> {
            if (ir != reader) return;
            Image img;
            try {
                img = ir.acquireLatestImage();
            } catch (Throwable t) {
                return;
            }
            if (img == null) return;
            HardwareBuffer hb = img.getHardwareBuffer();
            Bitmap b = hb == null ? null : Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB));
            if (hb != null) hb.close();
            if (b == null) {
                img.close();
                return;
            }
            if (held != null) held.close();
            held = img;
            frame = b;
            owner.invalidate();
        }, main);
        node = new RenderNode("ie-scene");
        node.setPosition(0, 0, w, h);
        renderer = new HardwareRenderer();
        renderer.setSurface(r.getSurface());
        renderer.setContentRoot(node);
    }

    /** Frees the GPU side; the next render() opens it again. */
    public void release() {
        if (renderer != null) renderer.destroy();
        renderer = null;
        if (node != null) node.discardDisplayList();
        node = null;
        if (reader != null) reader.close();
        reader = null;
        if (held != null) held.close();
        held = null;
        frame = null;
    }
}
