package ps.reso.instaeclipse.ui.wallpaper;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.LongSparseArray;

import java.util.ArrayList;

import ps.reso.instaeclipse.mods.ui.theme.IgColorRemapEngine;

/**
 * Layered parallax scenes drawn with paths and gradients (every Android version). Each scene is a sky
 * plus 3-5 depth layers; near layers shift more with the phone's tilt (about 4% of the width at most)
 * and everything drifts very slowly. Paths are built once per size and kept in a small cache.
 * Draw on the main thread only.
 */
public final class MovingScenes {
    public static final String[] KEYS = {"dusk_peaks", "dunes", "city_night", "deep_space", "ocean_cliffs", "misty_forest"};
    public static final String[] EN_NAMES = {"Mountains at dusk", "Desert dunes", "City at night", "Deep space", "Ocean cliffs", "Misty forest"};

    private static final float TWO_PI = (float) (Math.PI * 2);
    private static final float TILT_X = 0.04f, TILT_Y = 0.02f;   // of width / height, for the nearest layer
    private static final float MARGIN = 0.07f;                    // paths reach this far past each side

    private static final int PATH = 0, POINTS = 1, CIRCLE = 2;

    private static final class Op {
        int type = PATH;
        Path path;
        float[] pts;
        float cx, cy, r;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        float depth;           // 0 = sky, 1 = nearest
        float drift;           // extra sway, fraction of the width
        float period = 60f;    // seconds per sway
        float phase;
        float twinkle;         // > 0: alpha breathes at this rate
        int baseAlpha = 255;
    }

    private static final class Built {
        final Paint sky = new Paint(Paint.DITHER_FLAG);
        Op[] ops;
    }

    private static final LongSparseArray<Built> CACHE = new LongSparseArray<>();
    private static float[] lumaCache;

    private MovingScenes() {}

    public static int count() { return KEYS.length; }

    public static int indexOf(String key) {
        if (key == null) return -1;
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return i;
        return -1;
    }

    /** Estimated average brightness 0..1 of the scene. */
    public static float luma(int idx, boolean dark) {
        if (lumaCache == null) {
            float[] l = new float[KEYS.length * 2];
            for (int i = 0; i < KEYS.length; i++) {
                for (int d = 0; d < 2; d++) {
                    Pal p = pal(i, d == 1);
                    float s = 0f;
                    for (int c : p.sky) s += lum(c);
                    s /= p.sky.length;
                    float g = 0f;
                    for (int c : p.layers) g += lum(c);
                    g /= p.layers.length;
                    l[i * 2 + d] = s * 0.55f + g * 0.45f;
                }
            }
            lumaCache = l;
        }
        if (idx < 0 || idx >= KEYS.length) return dark ? 0.15f : 0.8f;
        return lumaCache[idx * 2 + (dark ? 1 : 0)];
    }

    public static void draw(Canvas c, int idx, int w, int h, float tiltX, float tiltY, float t, boolean dark) {
        if (w <= 0 || h <= 0) return;
        if (idx < 0 || idx >= KEYS.length) idx = 0;
        Built b = get(idx, w, h, dark);
        c.drawRect(0, 0, w, h, b.sky);
        float mx = TILT_X * w, my = TILT_Y * h;
        for (Op o : b.ops) {
            float dx = -tiltX * mx * o.depth, dy = -tiltY * my * o.depth;
            if (o.drift != 0f) dx += (float) Math.sin(t * TWO_PI / o.period + o.phase) * o.drift * w;
            int save = c.save();
            c.translate(dx, dy);
            switch (o.type) {
                case POINTS:
                    if (o.twinkle > 0f) {
                        float k = 0.65f + 0.35f * (float) Math.sin(t * o.twinkle + o.phase);
                        o.paint.setAlpha((int) (o.baseAlpha * k));
                    }
                    c.drawPoints(o.pts, o.paint);
                    break;
                case CIRCLE:
                    c.drawCircle(o.cx, o.cy, o.r, o.paint);
                    break;
                default:
                    c.drawPath(o.path, o.paint);
                    break;
            }
            c.restoreToCount(save);
        }
    }

    private static Built get(int idx, int w, int h, boolean dark) {
        long key = ((long) idx << 56) | (dark ? 1L << 55 : 0L) | ((long) (w & 0xFFFFFF) << 24) | (h & 0xFFFFFF);
        Built b = CACHE.get(key);
        if (b != null) return b;
        if (CACHE.size() >= 12) CACHE.clear();
        Built nb = new Built();
        final int fi = idx;
        IgColorRemapEngine.withBypass(() -> build(nb, fi, w, h, dark));
        CACHE.put(key, nb);
        return nb;
    }

    // ---- palettes ----

    private static final class Pal {
        int[] sky;          // top, middle, horizon
        int[] layers;       // far -> near
        int accent;         // sun / moon / planet light
        int extra;          // windows, mist, nebula, sea ...
        int extra2;
    }

    private static Pal pal(int i, boolean dark) {
        Pal p = new Pal();
        switch (i) {
            case 1: // dunes
                if (dark) {
                    p.sky = new int[]{0xFF0A1530, 0xFF1F3358, 0xFF5B5577};
                    p.layers = new int[]{0xFF5A4560, 0xFF6E4A4E, 0xFF55363A, 0xFF3A2428};
                    p.accent = 0xFFF4EBD3;
                } else {
                    p.sky = new int[]{0xFF79BDEB, 0xFFBDE0F3, 0xFFF6E2C4};
                    p.layers = new int[]{0xFFF0CDA2, 0xFFE8B27E, 0xFFD8945E, 0xFFBE774A};
                    p.accent = 0xFFFFF5DC;
                }
                break;
            case 2: // city
                if (dark) {
                    p.sky = new int[]{0xFF060A1C, 0xFF171C42, 0xFF3B2959};
                    p.layers = new int[]{0xFF2A2B4D, 0xFF1B1C37, 0xFF0F1024};
                    p.accent = 0xFFEDE6D2;
                    p.extra = 0xFFFFCF73;
                    p.extra2 = 0xFFB0558A;
                } else {
                    p.sky = new int[]{0xFFA6C8EE, 0xFFE5D8EC, 0xFFFFDFC6};
                    p.layers = new int[]{0xFFB3B9D2, 0xFF9198B8, 0xFF707799};
                    p.accent = 0xFFFFF3DA;
                    p.extra = 0xFFFFF0CC;
                    p.extra2 = 0xFFFFC9A8;
                }
                break;
            case 3: // space
                if (dark) {
                    p.sky = new int[]{0xFF02030A, 0xFF090D25, 0xFF160E30};
                    p.layers = new int[]{0xFFDB8456, 0xFF7B3B6B, 0xFF97AAD6};
                    p.accent = 0xFFFFFFFF;
                    p.extra = 0xFF6A2C8E;
                    p.extra2 = 0xFF1B6C8C;
                } else {
                    p.sky = new int[]{0xFFB4C1F0, 0xFFD5C9F3, 0xFFF3D7EA};
                    p.layers = new int[]{0xFFFFB998, 0xFFE59AC0, 0xFF9FB4EA};
                    p.accent = 0xFFFFFFFF;
                    p.extra = 0xFFF2B5E0;
                    p.extra2 = 0xFFA9E0F0;
                }
                break;
            case 4: // ocean
                if (dark) {
                    p.sky = new int[]{0xFF09172E, 0xFF1C3858, 0xFF4C6782};
                    p.layers = new int[]{0xFF213349, 0xFF102338, 0xFF07131F, 0xFF050A12};
                    p.accent = 0xFFEFF0E6;
                    p.extra = 0xFF0E2237;
                    p.extra2 = 0xFF060F1B;
                } else {
                    p.sky = new int[]{0xFF6DB3E6, 0xFFACD6F1, 0xFFE9F4F7};
                    p.layers = new int[]{0xFF8EA8B6, 0xFF4E9BC3, 0xFF2E78A4, 0xFF4B5C55};
                    p.accent = 0xFFFFFBEA;
                    p.extra = 0xFF56A3C9;
                    p.extra2 = 0xFF2D73A0;
                }
                break;
            case 5: // forest
                if (dark) {
                    p.sky = new int[]{0xFF0B1818, 0xFF1C3230, 0xFF38524D};
                    p.layers = new int[]{0xFF2E4B46, 0xFF203B36, 0xFF142924, 0xFF0A1714};
                    p.accent = 0xFFDCE8DF;
                    p.extra = 0x5592B4AA;
                } else {
                    p.sky = new int[]{0xFFCDE2DF, 0xFFE2EEE9, 0xFFF4F7F1};
                    p.layers = new int[]{0xFFA6C4B7, 0xFF82A998, 0xFF5E8B78, 0xFF3F6C59};
                    p.accent = 0xFFFFFCEB;
                    p.extra = 0x99FFFFFF;
                }
                break;
            default: // dusk peaks
                if (dark) {
                    p.sky = new int[]{0xFF180F31, 0xFF48224F, 0xFFDC7658};
                    p.layers = new int[]{0xFF6A395D, 0xFF4A2848, 0xFF2F1A37, 0xFF1B0F25, 0xFF0D0815};
                    p.accent = 0xFFFFB37B;
                    p.extra = 0x40E07A60;
                } else {
                    p.sky = new int[]{0xFF8DB6E7, 0xFFF1C5D0, 0xFFFFE2C1};
                    p.layers = new int[]{0xFFBBA6CB, 0xFF9C89B6, 0xFF7D6C9E, 0xFF605384, 0xFF453C68};
                    p.accent = 0xFFFFF2D8;
                    p.extra = 0x66FFFFFF;
                }
                break;
        }
        return p;
    }

    // ---- building ----

    private static void build(Built b, int idx, int w, int h, boolean dark) {
        Pal p = pal(idx, dark);
        ArrayList<Op> ops = new ArrayList<>();
        float horizon;
        switch (idx) {
            case 1: horizon = 0.62f; buildDunes(ops, p, w, h, dark); break;
            case 2: horizon = 0.72f; buildCity(ops, p, w, h, dark); break;
            case 3: horizon = 1f; buildSpace(ops, p, w, h, dark); break;
            case 4: horizon = 0.58f; buildOcean(ops, p, w, h, dark); break;
            case 5: horizon = 0.62f; buildForest(ops, p, w, h, dark); break;
            default: horizon = 0.62f; buildDusk(ops, p, w, h, dark); break;
        }
        b.sky.setShader(new LinearGradient(0, 0, 0, h * horizon, p.sky, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        b.ops = ops.toArray(new Op[0]);
    }

    private static void buildDusk(ArrayList<Op> ops, Pal p, int w, int h, boolean dark) {
        sun(ops, p.accent, w * 0.68f, h * 0.50f, w * 0.075f, w * 0.42f, dark ? 0x90 : 0xB0, 0.05f);
        if (!dark) clouds(ops, 0x88FFFFFF, w, h, 0.24f, 11, 0.12f);
        clouds(ops, dark ? 0x30F0A0A0 : 0x66FFFFFF, w, h, 0.36f, 12, 0.2f);
        float[] base = {0.53f, 0.61f, 0.69f, 0.78f, 0.89f};
        float[] amp = {0.13f, 0.12f, 0.10f, 0.09f, 0.07f};
        float[] depth = {0.15f, 0.3f, 0.5f, 0.75f, 1f};
        for (int i = 0; i < 5; i++) {
            Op o = pathOp(ops, ridge(w, h, base[i] * h, amp[i] * h, 2.2f + i * 0.5f, 7 + i * 13, true), p.layers[i], depth[i]);
            o.paint.setShader(new LinearGradient(0, (base[i] - amp[i]) * h, 0, base[i] * h + h * 0.12f,
                    lighten(p.layers[i], dark ? 0.10f : 0.12f), p.layers[i], Shader.TileMode.CLAMP));
            if (i == 1 || i == 2) mist(ops, p.extra, w, h, base[i] + 0.01f, 0.07f, depth[i] + 0.1f);
        }
    }

    private static void buildDunes(ArrayList<Op> ops, Pal p, int w, int h, boolean dark) {
        if (dark) stars(ops, w, h, 0.55f, 90, 1.2f, 0xD0FFFFFF, 0.03f, 1.3f, 3);
        sun(ops, p.accent, w * 0.30f, h * 0.27f, w * 0.06f, w * 0.30f, dark ? 0x50 : 0x90, 0.06f);
        if (!dark) clouds(ops, 0x77FFFFFF, w, h, 0.18f, 21, 0.1f);
        float[] base = {0.60f, 0.68f, 0.78f, 0.90f};
        float[] amp = {0.05f, 0.07f, 0.08f, 0.09f};
        float[] depth = {0.2f, 0.45f, 0.7f, 1f};
        for (int i = 0; i < 4; i++) {
            Path d = dune(w, h, base[i] * h, amp[i] * h, 1.1f + i * 0.35f, i * 1.7f + 0.4f);
            Op o = pathOp(ops, d, p.layers[i], depth[i]);
            o.paint.setShader(new LinearGradient(w * 0.2f, (base[i] - amp[i]) * h, w * 0.6f, base[i] * h + h * 0.1f,
                    lighten(p.layers[i], dark ? 0.12f : 0.15f), shade(p.layers[i], 0.85f), Shader.TileMode.CLAMP));
        }
    }

    private static void buildCity(ArrayList<Op> ops, Pal p, int w, int h, boolean dark) {
        if (dark) stars(ops, w, h, 0.5f, 70, 1.1f, 0xB0FFFFFF, 0.03f, 1.1f, 5);
        sun(ops, p.accent, w * 0.76f, h * 0.17f, w * 0.055f, w * 0.25f, dark ? 0x60 : 0x80, 0.06f);
        // A warm haze over the horizon, the city's own light.
        Op haze = new Op();
        haze.path = rect(w, h, 0.50f, 0.80f);
        haze.paint.setShader(new LinearGradient(0, h * 0.50f, 0, h * 0.80f,
                new int[]{withAlpha(p.extra2, 0), withAlpha(p.extra2, dark ? 0x60 : 0x70), withAlpha(p.extra2, 0)},
                new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        haze.depth = 0.1f;
        ops.add(haze);
        float[] base = {0.70f, 0.79f, 0.92f};
        float[] lo = {0.05f, 0.08f, 0.10f}, hi = {0.15f, 0.22f, 0.30f};
        float[] bw = {0.035f, 0.06f, 0.09f};
        float[] depth = {0.25f, 0.55f, 1f};
        for (int i = 0; i < 3; i++) {
            float[][] win = new float[1][];
            Path sky = skyline(w, h, base[i] * h, lo[i] * h, hi[i] * h, bw[i] * w, 31 + i * 17,
                    i == 0 ? null : win, dark ? 0.32f : 0.14f);
            pathOp(ops, sky, p.layers[i], depth[i]);
            if (i > 0 && win[0] != null && win[0].length > 0) {
                // Lit windows as square points: one batched draw instead of hundreds of path rects.
                Op o = new Op();
                o.type = POINTS;
                o.pts = win[0];
                o.paint.setColor(withAlpha(p.extra, dark ? (i == 1 ? 0x90 : 0xD0) : (i == 1 ? 0x70 : 0x90)));
                o.paint.setAntiAlias(false);
                o.paint.setStrokeCap(Paint.Cap.SQUARE);
                o.paint.setStrokeWidth(Math.max(2f, bw[i] * w * 0.12f));
                o.depth = depth[i];
                ops.add(o);
            }
        }
    }

    private static void buildSpace(ArrayList<Op> ops, Pal p, int w, int h, boolean dark) {
        Op n1 = circleOp(ops, w * 0.25f, h * 0.3f, w * 0.9f, 0.04f);
        n1.paint.setShader(new RadialGradient(n1.cx, n1.cy, n1.r,
                new int[]{withAlpha(p.extra, dark ? 0x70 : 0x90), withAlpha(p.extra, 0)}, null, Shader.TileMode.CLAMP));
        Op n2 = circleOp(ops, w * 0.85f, h * 0.68f, w * 0.8f, 0.06f);
        n2.paint.setShader(new RadialGradient(n2.cx, n2.cy, n2.r,
                new int[]{withAlpha(p.extra2, dark ? 0x60 : 0x90), withAlpha(p.extra2, 0)}, null, Shader.TileMode.CLAMP));
        int starC = dark ? 0xE0FFFFFF : 0xD0FFFFFF;
        stars(ops, w, h, 1f, 160, 1.0f, starC, 0.08f, 0.9f, 41);
        stars(ops, w, h, 1f, 45, 2.0f, starC, 0.2f, 1.7f, 43);
        planet(ops, p.layers[1], w * 0.84f, h * 0.80f, w * 0.045f, 0.25f, dark);
        // Ringed planet.
        float cx = w * 0.32f, cy = h * 0.60f, r = w * 0.30f;
        RectF ov = new RectF(cx - r * 1.75f, cy - r * 0.42f, cx + r * 1.75f, cy + r * 0.42f);
        Matrix rot = new Matrix();
        rot.setRotate(-16f, cx, cy);
        Path back = new Path();
        back.addArc(ov, 180f, 180f);
        back.transform(rot);
        Path front = new Path();
        front.addArc(ov, 0f, 180f);
        front.transform(rot);
        int ringC = withAlpha(lighten(p.layers[0], 0.25f), dark ? 0xB0 : 0xC0);
        strokeOp(ops, back, ringC, w * 0.022f, 0.45f);
        planet(ops, p.layers[0], cx, cy, r, 0.45f, dark);
        strokeOp(ops, front, ringC, w * 0.022f, 0.45f);
        planet(ops, p.layers[2], w * 0.78f, h * 0.27f, w * 0.07f, 0.85f, dark);
    }

    private static void buildOcean(ArrayList<Op> ops, Pal p, int w, int h, boolean dark) {
        float hz = h * 0.58f;
        if (dark) stars(ops, w, h, 0.45f, 60, 1.1f, 0xA0FFFFFF, 0.03f, 1.2f, 51);
        sun(ops, p.accent, w * 0.48f, h * 0.46f, w * 0.06f, w * 0.35f, dark ? 0x60 : 0xA0, 0.05f);
        if (!dark) clouds(ops, 0x80FFFFFF, w, h, 0.22f, 53, 0.1f);
        // Far headland on the right.
        Path far = ridge(w, h, hz, h * 0.10f, 2.5f, 57, true);
        Path cut = new Path();
        cut.addRect(-w, -h, w * 0.58f, h * 2, Path.Direction.CW);
        far.op(cut, Path.Op.DIFFERENCE);
        pathOp(ops, far, p.layers[0], 0.2f);
        // Sea.
        Op sea = pathOp(ops, rect(w, h, 0.58f, 1.2f), p.extra, 0f);
        sea.paint.setShader(new LinearGradient(0, hz, 0, h, p.extra, p.extra2, Shader.TileMode.CLAMP));
        // Glitter under the sun and rolling wave lines.
        Path glit = new Path();
        Rnd rnd = new Rnd(59);
        for (int i = 0; i < 26; i++) {
            float y = hz + h * 0.01f + (h * 0.30f) * (i / 26f) * (i / 26f);
            float half = w * (0.02f + 0.05f * (i / 26f)) * (0.6f + 0.6f * rnd.next());
            float x = w * 0.48f + (rnd.next() - 0.5f) * w * 0.08f * (1f + i / 13f);
            glit.addRect(x - half, y, x + half, y + Math.max(1.5f, h * 0.0016f), Path.Direction.CW);
        }
        Op g = pathOp(ops, glit, withAlpha(p.accent, dark ? 0x70 : 0xB0), 0.3f);
        g.drift = 0.004f;
        g.period = 9f;
        for (int k = 0; k < 2; k++) {
            Path wv = new Path();
            Rnd r = new Rnd(61 + k);
            float y0 = hz + h * (k == 0 ? 0.04f : 0.12f), y1 = h * 1.02f;
            for (float y = y0; y < y1; y += h * (0.025f + 0.02f * k)) {
                float len = w * (0.06f + 0.10f * r.next()) * (0.6f + (y - hz) / h);
                float x = -w * MARGIN + r.next() * w * (1f + 2 * MARGIN);
                wv.moveTo(x, y);
                wv.quadTo(x + len / 2, y - h * 0.004f, x + len, y);
            }
            Op o = strokeOp(ops, wv, withAlpha(0xFFFFFFFF, dark ? 0x30 : 0x55), Math.max(1.5f, w * 0.003f), 0.4f + 0.35f * k);
            o.drift = 0.01f;
            o.period = 14f + 5f * k;
            o.phase = k * 1.7f;
        }
        // Near cliff on the left.
        Path cliff = new Path();
        float m = w * MARGIN;
        cliff.moveTo(-m, h * 1.1f);
        cliff.lineTo(-m, h * 0.43f);
        cliff.lineTo(w * 0.05f, h * 0.44f);
        cliff.lineTo(w * 0.13f, h * 0.47f);
        cliff.lineTo(w * 0.17f, h * 0.53f);
        cliff.lineTo(w * 0.20f, h * 0.60f);
        cliff.lineTo(w * 0.25f, h * 0.66f);
        cliff.lineTo(w * 0.24f, h * 0.73f);
        cliff.lineTo(w * 0.31f, h * 0.80f);
        cliff.lineTo(w * 0.36f, h * 0.90f);
        cliff.lineTo(w * 0.45f, h * 0.97f);
        cliff.lineTo(w * 0.52f, h * 1.1f);
        cliff.close();
        Op c = pathOp(ops, cliff, p.layers[3], 1f);
        c.paint.setShader(new LinearGradient(w * 0.3f, h * 0.45f, 0, h, lighten(p.layers[3], dark ? 0.06f : 0.1f), shade(p.layers[3], 0.8f), Shader.TileMode.CLAMP));
        // Foam where the cliff meets the sea.
        Path foam = new Path();
        foam.moveTo(w * 0.21f, h * 0.61f);
        foam.quadTo(w * 0.27f, h * 0.70f, w * 0.27f, h * 0.73f);
        foam.quadTo(w * 0.35f, h * 0.84f, w * 0.40f, h * 0.91f);
        foam.quadTo(w * 0.48f, h * 0.97f, w * 0.55f, h * 1.05f);
        strokeOp(ops, foam, withAlpha(0xFFFFFFFF, dark ? 0x40 : 0x80), w * 0.012f, 1f);
    }

    private static void buildForest(ArrayList<Op> ops, Pal p, int w, int h, boolean dark) {
        sun(ops, p.accent, w * 0.66f, h * 0.24f, w * 0.05f, w * 0.35f, dark ? 0x50 : 0x90, 0.05f);
        float[] base = {0.57f, 0.67f, 0.78f, 0.92f};
        float[] th = {0.08f, 0.11f, 0.15f, 0.22f};
        float[] depth = {0.15f, 0.4f, 0.7f, 1f};
        for (int i = 0; i < 4; i++) {
            pathOp(ops, forest(w, h, base[i] * h, th[i] * h, 71 + i * 7), p.layers[i], depth[i]);
            if (i < 3) {
                Op m = mist(ops, p.extra, w, h, base[i] - 0.03f, 0.10f, depth[i] + 0.12f);
                m.drift = 0.025f;
                m.period = 45f + i * 12f;
                m.phase = i * 2.1f;
            }
        }
    }

    // ---- shape helpers ----

    private static Op pathOp(ArrayList<Op> ops, Path path, int colour, float depth) {
        Op o = new Op();
        o.path = path;
        o.paint.setColor(colour);
        o.depth = depth;
        ops.add(o);
        return o;
    }

    private static Op strokeOp(ArrayList<Op> ops, Path path, int colour, float width, float depth) {
        Op o = pathOp(ops, path, colour, depth);
        o.paint.setStyle(Paint.Style.STROKE);
        o.paint.setStrokeWidth(width);
        o.paint.setStrokeCap(Paint.Cap.ROUND);
        return o;
    }

    private static Op circleOp(ArrayList<Op> ops, float cx, float cy, float r, float depth) {
        Op o = new Op();
        o.type = CIRCLE;
        o.cx = cx;
        o.cy = cy;
        o.r = r;
        o.depth = depth;
        ops.add(o);
        return o;
    }

    private static void sun(ArrayList<Op> ops, int colour, float cx, float cy, float r, float glowR, int glowA, float depth) {
        Op g = circleOp(ops, cx, cy, glowR, depth);
        g.paint.setShader(new RadialGradient(cx, cy, glowR,
                new int[]{withAlpha(colour, glowA), withAlpha(colour, glowA / 3), withAlpha(colour, 0)},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        Op d = circleOp(ops, cx, cy, r, depth);
        d.paint.setColor(colour);
    }

    private static void planet(ArrayList<Op> ops, int colour, float cx, float cy, float r, float depth, boolean dark) {
        Op o = circleOp(ops, cx, cy, r, depth);
        o.paint.setShader(new RadialGradient(cx + r * 0.45f, cy - r * 0.45f, r * 1.7f,
                new int[]{lighten(colour, 0.35f), colour, shade(colour, dark ? 0.25f : 0.6f)},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
    }

    private static void stars(ArrayList<Op> ops, int w, int h, float maxY, int n, float sizeDp, int colour,
                              float depth, float twinkle, int seed) {
        Rnd r = new Rnd(seed);
        float m = w * MARGIN;
        float[] pts = new float[n * 2];
        for (int i = 0; i < n; i++) {
            pts[i * 2] = -m + r.next() * (w + 2 * m);
            float y = r.next();
            pts[i * 2 + 1] = y * y * maxY * h;     // more stars high up
        }
        Op o = new Op();
        o.type = POINTS;
        o.pts = pts;
        o.paint.setColor(colour);
        o.paint.setStrokeCap(Paint.Cap.ROUND);
        o.paint.setStrokeWidth(Math.max(1.5f, sizeDp * w / 400f));
        o.baseAlpha = Color.alpha(colour);
        o.depth = depth;
        o.twinkle = twinkle;
        o.phase = seed;
        ops.add(o);
    }

    private static void clouds(ArrayList<Op> ops, int colour, int w, int h, float y, int seed, float depth) {
        Rnd r = new Rnd(seed);
        Path p = new Path();
        RectF ov = new RectF();
        for (int k = 0; k < 3; k++) {
            float cx = -w * 0.1f + r.next() * w * 1.2f, cy = h * (y + (r.next() - 0.5f) * 0.06f);
            float len = w * (0.25f + 0.25f * r.next());
            for (int j = 0; j < 4; j++) {
                float ox = cx + (r.next() - 0.5f) * len * 0.6f, oy = cy + (r.next() - 0.5f) * h * 0.012f;
                float hw = len * (0.3f + 0.25f * r.next()), hh = h * (0.006f + 0.008f * r.next());
                ov.set(ox - hw, oy - hh, ox + hw, oy + hh);
                p.addOval(ov, Path.Direction.CW);
            }
        }
        Op o = pathOp(ops, p, colour, depth);
        o.drift = 0.03f;
        o.period = 90f;
        o.phase = seed;
    }

    private static Op mist(ArrayList<Op> ops, int colour, int w, int h, float y, float band, float depth) {
        Op o = new Op();
        o.path = rect(w, h, y - band, y + band);
        o.paint.setShader(new LinearGradient(0, h * (y - band), 0, h * (y + band),
                new int[]{withAlpha(colour, 0), colour, withAlpha(colour, 0)}, null, Shader.TileMode.CLAMP));
        o.depth = Math.min(1f, depth);
        o.drift = 0.015f;
        o.period = 70f;
        ops.add(o);
        return o;
    }

    private static Path rect(int w, int h, float y0, float y1) {
        Path p = new Path();
        float m = w * MARGIN * 1.5f;
        p.addRect(-m, h * y0, w + m, h * y1, Path.Direction.CW);
        return p;
    }

    /** A mountain ridge: fractal noise, folded for sharp peaks. */
    private static Path ridge(int w, int h, float baseY, float amp, float freq, int seed, boolean sharp) {
        Path p = new Path();
        float m = w * MARGIN, bottom = h * 1.1f;
        int steps = 110;
        p.moveTo(-m, bottom);
        for (int i = 0; i <= steps; i++) {
            float x = -m + (w + 2 * m) * i / steps;
            float n = fbm(x / w * freq, seed, 4);
            if (sharp) n = 1f - Math.abs(2f * n - 1f);
            p.lineTo(x, baseY - amp * n);
        }
        p.lineTo(w + m, bottom);
        p.close();
        return p;
    }

    private static Path dune(int w, int h, float baseY, float amp, float freq, float ph) {
        Path p = new Path();
        float m = w * MARGIN, bottom = h * 1.1f;
        int steps = 90;
        p.moveTo(-m, bottom);
        for (int i = 0; i <= steps; i++) {
            float x = -m + (w + 2 * m) * i / steps;
            float u = x / w * freq * TWO_PI + ph;
            // A slow swell with a steeper lee side.
            float s = (float) Math.sin(u) + 0.35f * (float) Math.sin(2 * u + 0.8f) + 0.12f * (float) Math.sin(5 * u + ph);
            p.lineTo(x, baseY - amp * (0.5f + 0.35f * s));
        }
        p.lineTo(w + m, bottom);
        p.close();
        return p;
    }

    private static Path skyline(int w, int h, float baseY, float lo, float hi, float bw, int seed, float[][] windows, float lit) {
        Rnd r = new Rnd(seed);
        Path p = new Path();
        float m = w * MARGIN, bottom = h * 1.1f;
        p.addRect(-m, baseY, w + m, bottom, Path.Direction.CW);
        float x = -m;
        float win = Math.max(2f, bw * 0.12f);
        float[] pts = new float[64];
        int n = 0;
        while (x < w + m) {
            float bwi = bw * (0.6f + 0.8f * r.next());
            float bh = lo + (hi - lo) * r.next() * r.next();
            float top = baseY - bh;
            p.addRect(x, top, x + bwi, baseY + 1, Path.Direction.CW);
            if (r.next() < 0.25f) {   // a spire or a roof box
                float sw = bwi * 0.18f;
                p.addRect(x + bwi / 2 - sw / 2, top - bh * 0.18f, x + bwi / 2 + sw / 2, top + 1, Path.Direction.CW);
            }
            if (windows != null) {
                for (float wy = top + win * 1.5f; wy < baseY + (bottom - baseY) * 0.4f; wy += win * 2.4f) {
                    for (float wx = x + win; wx < x + bwi - win * 1.5f; wx += win * 2.2f) {
                        if (r.next() < lit) {
                            if (n + 2 > pts.length) pts = java.util.Arrays.copyOf(pts, pts.length * 2);
                            pts[n++] = wx + win / 2;
                            pts[n++] = wy + win / 2;
                        }
                    }
                }
            }
            x += bwi + bw * 0.08f * r.next();
        }
        if (windows != null) windows[0] = java.util.Arrays.copyOf(pts, n);
        return p;
    }

    private static Path forest(int w, int h, float baseY, float th, int seed) {
        Rnd r = new Rnd(seed);
        Path p = new Path();
        float m = w * MARGIN, bottom = h * 1.1f;
        // Gentle hill under the trees.
        int steps = 60;
        p.moveTo(-m, bottom);
        for (int i = 0; i <= steps; i++) {
            float x = -m + (w + 2 * m) * i / steps;
            p.lineTo(x, baseY - th * 0.25f * fbm(x / w * 1.5f, seed, 2));
        }
        p.lineTo(w + m, bottom);
        p.close();
        float x = -m;
        while (x < w + m) {
            float t = th * (0.6f + 0.6f * r.next());
            float tw = t * (0.28f + 0.1f * r.next());
            float gy = baseY - th * 0.25f * fbm(x / w * 1.5f, seed, 2) + th * 0.05f;
            // Three stacked tiers make a fir.
            for (int k = 0; k < 3; k++) {
                float tierTop = gy - t + t * 0.28f * k;
                float tierBot = gy - t * 0.42f + t * 0.21f * k;
                float half = tw * (0.45f + 0.2f * k);
                p.moveTo(x, tierTop);
                p.lineTo(x + half, tierBot);
                p.lineTo(x - half, tierBot);
                p.close();
            }
            p.addRect(x - tw * 0.06f, gy - t * 0.2f, x + tw * 0.06f, gy + 2, Path.Direction.CW);
            x += tw * (0.45f + 0.5f * r.next());
        }
        p.setFillType(Path.FillType.WINDING);
        return p;
    }

    // ---- noise / colour ----

    private static final class Rnd {
        private int s;
        Rnd(int seed) { s = seed * 0x9E3779B9 + 0x7F4A7C15; }
        float next() {
            s ^= s << 13;
            s ^= s >>> 17;
            s ^= s << 5;
            return (s >>> 8) / 16777216f;
        }
    }

    private static float hash(int n, int seed) {
        int x = n * 374761393 + seed * 668265263;
        x = (x ^ (x >>> 13)) * 1274126177;
        return ((x ^ (x >>> 16)) & 0xFFFFFF) / 16777216f;
    }

    private static float noise(float x, int seed) {
        int i = (int) Math.floor(x);
        float f = x - i;
        f = f * f * (3f - 2f * f);
        float a = hash(i, seed), b = hash(i + 1, seed);
        return a + (b - a) * f;
    }

    private static float fbm(float x, int seed, int oct) {
        float sum = 0f, amp = 0.5f, norm = 0f;
        for (int o = 0; o < oct; o++) {
            sum += amp * noise(x, seed + o * 101);
            norm += amp;
            x *= 2.03f;
            amp *= 0.5f;
        }
        return sum / norm;
    }

    private static float lum(int c) {
        return (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f;
    }

    private static int withAlpha(int c, int a) {
        return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static int shade(int c, float k) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) * k), (int) (Color.green(c) * k), (int) (Color.blue(c) * k));
    }

    private static int lighten(int c, float k) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) + (255 - Color.red(c)) * k),
                (int) (Color.green(c) + (255 - Color.green(c)) * k), (int) (Color.blue(c) + (255 - Color.blue(c)) * k));
    }
}
