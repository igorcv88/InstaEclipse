package ps.reso.instaeclipse.mods.ui;

import android.util.Log;
import android.view.View;

import java.util.WeakHashMap;

/** UI thread only. Never stringify views, text, content descriptions or model objects. */
public final class GlassProbe {
    private static final WeakHashMap<View, String> previous = new WeakHashMap<>();
    private static final int[] xy = new int[2];

    private GlassProbe() {}

    public static void record(String label, View first, View second) {
        if (first == null || !Log.isLoggable("IEDirectTrace", Log.DEBUG)) return;
        try {
            String value = label + " " + describe(first) + " / " + describe(second);
            if (!value.equals(previous.put(first, value))) {
                Log.d("IEGeometry", " IEgeo " + android.os.SystemClock.uptimeMillis() + " " + value);
            }
        } catch (RuntimeException ignored) {}
    }

    private static String describe(View v) {
        if (v == null) return "missing";
        v.getLocationInWindow(xy);
        android.graphics.drawable.Drawable bg = v.getBackground();
        String surface = "";
        if (v instanceof android.view.TextureView texture) {
            float[] values = new float[9];
            texture.getTransform(new android.graphics.Matrix()).getValues(values);
            surface = " textureY=" + values[5] + " textureScale=" + values[4];
        }
        if (v.getClipToOutline() && v.getOutlineProvider() != null) {
            android.graphics.Outline o = new android.graphics.Outline();
            v.getOutlineProvider().getOutline(v, o);
            android.graphics.Rect r = new android.graphics.Rect();
            surface += o.getRect(r) ? " outline=" + r.toShortString() + " r=" + o.getRadius() : " outline=path";
        }
        return GlassTopBarHook.name(v) + " xy=" + xy[0] + "," + xy[1]
                + " wh=" + v.getWidth() + "," + v.getHeight() + " top=" + v.getTop()
                + " ty=" + v.getTranslationY() + " sy=" + v.getScaleY() + " z=" + v.getZ()
                + " bg=" + (bg == null ? "-" : bg.getClass().getSimpleName())
                + " color=" + Integer.toHexString(GlassTopBarHook.fillColor(bg)) + surface;
    }
}
