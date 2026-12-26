package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * The "someone is typing" dots in the Characters design: three glossy pearls in the design's
 * colours bounce in a wave (in the 3D look, lit balls in the design's material, a GPU program on
 * Android 13 and up, that squash on landing over soft contact shadows), and the design's own character hops from pearl to pearl (a country
 * design sends its symbol instead). Used by the DM typing bubble and by the live preview.
 */
public final class TypingArt {

    /** The size the art wants, in dp; the typing bubble grows to fit it. */
    public static final float WIDTH_DP = 52f, HEIGHT_DP = 36f;

    private static final long WAVE_MS = 1050, HOP_MS = 2600;

    private final int style;
    private final int[] pal;
    private final SeekBarArt walker;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RadialGradient[] shade = new RadialGradient[3];
    private float shadeR;
    private boolean walkerFailed;
    private int mode = StoryBarArt.LOOK_3D;
    /** The 3D look: the bar's material and colours, the balls' heights and squash, kept between frames. */
    private final float mat;
    private final float[] col;
    private final float[] y = new float[3], sq = new float[3], xs = new float[5];
    private final Paint gpu = new Paint();

    public TypingArt(int style) {
        this.style = style;
        pal = StoryBarArt.palette(style);
        walker = CountryArt.is(style) || !SeekBarArt.available(style) ? null : new SeekBarArt(style);
        StoryBarArt bar = new StoryBarArt(style);
        mat = bar.material();
        col = bar.rgb();
    }

    /** {@link StoryBarArt#LOOK_3D} or {@link StoryBarArt#LOOK_FLAT}. */
    public void look(int look) {
        mode = look;
    }

    public int style() {
        return style;
    }

    /**
     * Draws into a {@code w} x {@code h} box at the canvas origin; {@code now} in uptime ms, or 0 for
     * a still frame (animations off).
     */
    public void draw(Canvas c, float w, float h, float dp, long now) {
        if (ps.reso.instaeclipse.ui.cosmetics.Cosmetics.drawPlace(c, ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_TYPING,
                0f, 0f, w, h, (now % 3_600_000L) / 1000f, 1f)) return;
        float r = 4.2f * dp, gap = 12f * dp, base = h - 7f * dp, hop = 5f * dp;
        float x0 = w / 2f - gap;
        for (int i = 0; i < 3; i++) {
            float k = now == 0 ? 0f : ((now + WAVE_MS - i * 150L) % WAVE_MS) / (float) WAVE_MS;
            float up = k < 0.5f ? (float) Math.sin(k * 2f * Math.PI) : 0f;  // up and back, then a rest
            y[i] = base - up * hop;
            // Squash when landing, and a little stretch on the way up.
            sq[i] = k >= 0.5f && k < 0.62f ? (float) Math.sin((k - 0.5f) / 0.12f * Math.PI) * 0.22f
                    : mode == StoryBarArt.LOOK_FLAT ? 0f : -0.08f * (float) Math.sin(k * 2f * Math.PI) * (k < 0.25f ? 1f : 0f);
        }
        boolean done = false;
        if (Motifs.has(style)) {                       // the character's own things hop instead of plain dots
            for (int i = 0; i < 3; i++) {
                float lift = Math.max(0f, base - y[i]);
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(((int) (0x40 * (1f - Math.min(1f, lift / (6f * dp))) + 0x14) << 24));
                float sw = r * (1.1f - 0.3f * Math.min(1f, lift / (6f * dp)));
                c.drawOval(x0 + i * gap - sw, base + r - 1.2f * dp, x0 + i * gap + sw, base + r + 1.4f * dp, p);
                int n = c.save();
                c.translate(x0 + i * gap, y[i] + r * sq[i]);
                c.scale(1f + sq[i] * 0.6f, 1f - sq[i]);
                float tilt = (y[i] - base) / hop * -14f * (i == 1 ? -1f : 1f);
                Motifs.draw(c, p, style, i, 0f, 0f, r * 1.35f, tilt, 1f, mode == StoryBarArt.LOOK_FLAT);
                c.restoreToCount(n);
            }
            done = true;
        }
        if (!done && mode != StoryBarArt.LOOK_FLAT && android.os.Build.VERSION.SDK_INT >= 33) {
            android.graphics.RuntimeShader s = SolidGpu.dots();
            if (s != null) {
                try {
                    SolidGpu.dots(c, gpu, s, w, h, x0, gap, r, base + r, y, sq, col, mat, style == 23 ? 1f : 0f, dp);
                    done = true;
                } catch (Throwable e) {
                    SolidGpu.failed(false, e);
                }
            }
        }
        if (!done) for (int i = 0; i < 3; i++) pearl(c, x0 + i * gap, y[i], r, base + r, i, sq[i], dp);
        rider(c, x0, gap, y, r, w, dp, now);
    }

    /** One glossy 3D pearl: a soft shadow on the floor, a shaded body, a bright glint. */
    private void pearl(Canvas c, float cx, float cy, float r, float floor, int i, float squash, float dp) {
        float lift = Math.max(0f, floor - (cy + r));
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(((int) (0x48 * (1f - Math.min(1f, lift / (6f * dp))) + 0x18) << 24));
        float sw = r * (1.1f - 0.3f * Math.min(1f, lift / (6f * dp)));
        c.drawOval(cx - sw, floor - 1.2f * dp, cx + sw, floor + 1.4f * dp, p);

        int n = c.save();
        c.translate(cx, cy + r * squash);
        c.scale(1f + squash * 0.6f, 1f - squash);
        if (shadeR != r) {
            shadeR = r;
            for (int j = 0; j < 3; j++) shade[j] = null;
        }
        if (shade[i] == null) {
            int col = mix(pal[0], pal[1], i / 2f);
            shade[i] = new RadialGradient(-r * 0.35f, -r * 0.4f, r * 1.6f,
                    new int[]{lighten(col, 0.55f), col, darken(col, 0.45f)}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        p.setColor(0xFF000000);                        // the paint's alpha would fade the shader
        p.setShader(shade[i]);
        c.drawCircle(0f, 0f, r, p);
        p.setShader(null);
        if (mode == StoryBarArt.LOOK_FLAT) {
            p.setColor(0xCCFFFFFF);
            c.drawOval(-r * 0.62f, -r * 0.72f, -r * 0.05f, -r * 0.28f, p);
        } else {                                       // a sharp highlight and a thin light rim below
            p.setColor(0xF2FFFFFF);
            c.drawCircle(-r * 0.36f, -r * 0.42f, r * 0.2f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(0.6f, r * 0.12f));
            p.setColor(0x40FFFFFF);
            c.drawArc(-r * 0.9f, -r * 0.9f, r * 0.9f, r * 0.9f, 20f, 110f, false, p);
            p.setStyle(Paint.Style.FILL);
        }
        c.restoreToCount(n);
    }

    /** The character (or the country's symbol) hopping from pearl to pearl, left to right, then round again. */
    private void rider(Canvas c, float x0, float gap, float[] y, float r, float w, float dp, long now) {
        float k = now == 0 ? 0.5f : (now % HOP_MS) / (float) HOP_MS;
        // Four hops: in from the left edge, over each pearl, then out on the right.
        float seg = k * 4f;
        int s = Math.min(3, (int) seg);
        float f = seg - s;
        xs[0] = -6f * dp;
        xs[1] = x0;
        xs[2] = x0 + gap;
        xs[3] = x0 + 2f * gap;
        xs[4] = w + 6f * dp;
        float x = xs[s] + (xs[s + 1] - xs[s]) * f;
        float land = s == 3 ? y[2] : y[Math.min(2, s)];
        float top = Math.min(land, s < 3 ? y[s] : y[2]) - r;
        float arc = (float) Math.sin(f * Math.PI) * 4.5f * dp;
        float feet = top - arc;
        float edge = Math.min(1f, Math.min(x / (8f * dp), (w - x) / (8f * dp)));
        if (edge <= 0f) return;
        if (walker == null) {
            if (CountryArt.is(style)) {
                int n = edge < 1f ? c.saveLayerAlpha(0f, 0f, w, feet + 8f * dp, (int) (255 * edge)) : c.save();
                CountryArt.icon(c, style, x, feet - 5f * dp, 11f * dp, now / 1000f);
                c.restoreToCount(n);
            }
            return;
        }
        if (walkerFailed) return;
        // The character walks on a track we never show: only what is above the track is kept.
        float u = dp * 0.55f, half = 9f * dp;
        int n = edge < 1f ? c.saveLayerAlpha(x - half * 2f, feet - 40f * dp, x + half * 2f, feet, (int) (255 * edge)) : c.save();
        try {
            c.clipRect(x - half * 2f, feet - 40f * dp, x + half * 2f, feet - 0.6f * dp);
            if (!walker.draw(c, x - half, x + half, feet, 0.5f, false, u, now)) walkerFailed = true;
        } finally {
            c.restoreToCount(n);
        }
    }

    private static int mix(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
    }

    private static int lighten(int c, float t) {
        return mix(c, 0xFFFFFFFF, t);
    }

    private static int darken(int c, float t) {
        return mix(c, 0xFF000000, t);
    }
}
