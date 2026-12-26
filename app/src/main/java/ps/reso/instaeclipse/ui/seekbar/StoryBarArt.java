package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The Characters design on the story progress bar. The bar is only a couple of pixels tall, so every
 * design becomes one of a few simple looks in its own colours: a sewn thread pulled by a needle, dark
 * ink with a drip, a steel blade with a glint, a flag, a music mood, or a line with a bright tip.
 *
 * Two ways to draw them ({@link #look(int)}): {@link #LOOK_3D}, the played parts as lit tubes with a
 * highlight and a soft shadow and the tip as a lit bead (a GPU program on Android 13 and up, lit
 * gradients below), or {@link #LOOK_FLAT}, the flat colours. {@link #LOOK_PLAIN} is Instagram's own
 * bar, which the callers draw themselves.
 */
public final class StoryBarArt {

    /** The "storyBarLook" and "typingLook" values: lit 3D, flat colours, Instagram's own. */
    public static final int LOOK_3D = 0, LOOK_FLAT = 1, LOOK_PLAIN = 2;

    private static final int GLOW = 0, THREAD = 1, INK = 2, BLADE = 3, PICTURE = 4, FLAG = 5, MUSIC = 6;
    /** The flags' colours, top to bottom (France runs left to right). */
    private static final int[][] FLAGS = {
            {0xFF141416, 0xFFFAFAF8, 0xFF007A3D}, {0xFF141416, 0xFFFAFAF8, 0xFF009639}, {0xFF003EA0, 0xFFFAFAF8, 0xFFE82E34},
            {0xFF012169, 0xFFC8102E, 0xFF012169}, {0xFFFAFAF8, 0xFFCE1124, 0xFFFAFAF8}, {0xFFFAFAF8, 0xFF0039A6, 0xFFD52B1E},
            {0xFFFF9933, 0xFFFAFAF8, 0xFF138808}};
    private float fillT = Float.NaN, fillB;

    /** Stripe i (0..2) of a country's flag, for the designs 21..27. */
    static int flagColor(int style, int i) {
        return FLAGS[style - 21][i];
    }

    private final int style, look;
    private final int from, to;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private LinearGradient fill;
    private float fillL = Float.NaN, fillR;
    private RadialGradient halo;
    private float haloR;
    private int mode = LOOK_3D;
    /** The 3D look: material for the program, its three colours as rgb, the ink drop, cached gradients. */
    private final float mat;
    private final float[] col = new float[9], drip = new float[4];
    private final Paint gpu = new Paint();
    private final Paint mp = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Little copies of the character's things drift up from behind the tip and fade, one every 0.7 s (t in seconds). */
    private void trail(Canvas c, float hx, float hy, int dir, float dp, float t) {
        int cnt = Motifs.count(style);
        for (int j = 0; j < 3; j++) {
            float k = ((t + j * 0.7f) % 2.1f) / 2.1f;
            int seq = (int) ((t + j * 0.7f) / 2.1f) * 3 + j;
            float x = hx - dir * (5f + 16f * k) * dp, y = hy - (1f + 5.5f * k) * dp;
            float a = (k < 0.15f ? k / 0.15f : 1f) * (1f - k) * 0.85f;
            Motifs.draw(c, mp, style, 1 + seq % Math.max(1, cnt - 1), x, y, 2.4f * dp * (1f - 0.3f * k), 40f * k * (seq % 2 == 0 ? 1 : -1), a, mode == LOOK_FLAT);
        }
    }
    private LinearGradient shine;
    private float shineT = Float.NaN, shineB;
    private RadialGradient bead, iconLight;
    private float beadR, iconR;

    public StoryBarArt(int style) {
        this.style = style;
        switch (style) {
            case 13: case 14: case 4: look = THREAD; from = 0xFFE53950; to = 0xFFFF8A80; break;  // thread, web, snail
            case 15: case 9: look = INK; from = 0xFF101014; to = 0xFF3A1458; break;             // ooze, fish
            case 16: case 3: case 17: look = BLADE; from = 0xFF5E7480; to = 0xFFCFDCE3; break;  // katana, anime, chase
            case CustomCharacter.STYLE: look = PICTURE; from = 0xFFFFFFFF; to = 0xFFFFFFFF; break;  // your picture
            case 21: case 22: case 23: case 24: case 25: case 26: case 27:                         // the flags
                look = FLAG; from = FLAGS[style - 21][0]; to = FLAGS[style - 21][2]; break;
            default: {
                look = MusicArt.is(style) ? MUSIC : GLOW;                    // the music vibes: the mood's colours and the vibe's head
                int[] c = colours(style);
                from = c[0];
                to = c[1];
            }
        }
        switch (look) {
            case THREAD: mat = 1f; break;
            case INK: mat = 2f; break;
            case BLADE: mat = 3f; break;
            case FLAG: mat = 4f; break;
            case MUSIC: mat = 5f; break;
            default: mat = 0f;
        }
        int[] f = look == FLAG ? FLAGS[style - 21] : new int[]{from, to, to};
        for (int i = 0; i < 3; i++) SolidGpu.rgb(f[i], col, i * 3);
    }

    /** The 3D material for the programs in {@link SolidShaders}. */
    float material() {
        return mat;
    }

    /** The three 3D colours as rgb (a flag's stripes, or from, to, to). */
    float[] rgb() {
        return col;
    }

    /** {@link #LOOK_3D} or {@link #LOOK_FLAT} (anything else draws 3D). */
    public void look(int look) {
        mode = look;
    }

    public int style() {
        return style;
    }

    /** Two colours that stand for a design, used by places that only tint (chat background). */
    public static int[] palette(int style) {
        switch (style) {
            case 13: case 14: case 4: return new int[]{0xFFE53950, 0xFFFF8A80};
            case 15: case 9: return new int[]{0xFF3A1458, 0xFF101014};
            case 16: case 3: case 17: return new int[]{0xFF5E7480, 0xFFCFDCE3};
            case CustomCharacter.STYLE: {
                int[] own = CustomCharacter.colours();
                return own != null ? own : new int[]{0xFF7C4DFF, 0xFF00E5A0};
            }
            case 21: case 22: case 23: case 24: case 25: case 26: case 27: {
                int[] f = FLAGS[style - 21];
                return new int[]{f[0] == 0xFFFAFAF8 || f[0] == 0xFF141416 ? f[1] : f[0], f[2]};
            }
            default: return colours(style);
        }
    }

    private static int[] colours(int style) {
        if (MusicArt.is(style)) return MusicArt.barColours(style);
        switch (style) {
            case 1: return new int[]{0xFFFFD54F, 0xFFFF9800};   // duck
            case 2: return new int[]{0xFFFFB3C7, 0xFFFF6F91};   // cat
            case 5: return new int[]{0xFFFF9BD2, 0xFFC77DFF};   // cute
            case 6: return new int[]{0xFFE0F7FF, 0xFF9AD8FF};   // liquid glass
            case 7: return new int[]{0xFF39FF14, 0xFF00E5FF};   // arcade
            case 8: return new int[]{0xFFFF6D00, 0xFFFFD600};   // rocket
            case 10: return new int[]{0xFF00E5A0, 0xFF7C4DFF};  // aurora
            case 11: return new int[]{0xFFFF1744, 0xFFFF8A80};  // heartbeat
            case 12: return new int[]{0xFF80D8FF, 0xFFFFFFFF};  // comet
            case 18: return new int[]{0xFFFFEB3B, 0xFFFF4081};  // stretchy label
            case 28: return new int[]{0xFF283250, 0xFFDC2430};  // ninja
            case 29: return new int[]{0xFFFF6B5E, 0xFF1AA0B4};  // sea friend
            default: return new int[]{0xFF00E676, 0xFFB2FF59}; // charge
        }
    }

    /**
     * Draws the played parts. {@code filled} are the played rectangles Instagram would paint white,
     * {@code barL..barR} the whole bar (so colours run across segments), {@code headX} the playing
     * point or NaN, {@code dir} 1 for left to right and -1 for right to left.
     */
    public void draw(Canvas c, java.util.List<RectF> filled, float radius, float barL, float barR,
                     float headX, float headY, int dir, float dp, float tSec) {
        if (!filled.isEmpty() && barR > barL && ps.reso.instaeclipse.ui.cosmetics.Cosmetics.on(ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_STORYBAR)) {
            // A downloaded story bar: the program covers the whole bar, painted where it is filled.
            float top = filled.get(0).top, bottom = filled.get(0).bottom;
            float prog = Math.max(0f, Math.min(1f, (headX - barL) / (barR - barL)));
            if (dir < 0) prog = 1f - prog;
            int save = c.save();
            android.graphics.Path clip = new android.graphics.Path();
            for (RectF r : filled) if (r.width() > 0f) clip.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            boolean drawn = ps.reso.instaeclipse.ui.cosmetics.Cosmetics.drawPlace(c, ps.reso.instaeclipse.ui.cosmetics.Cosmetics.P_STORYBAR,
                    barL, top, barR, bottom, tSec % 3600f, prog);
            c.restoreToCount(save);
            if (drawn) return;
        }
        if (mode != LOOK_FLAT) {
            solid(c, filled, barL, barR, headX, headY, dir, dp, tSec);
            return;
        }
        float top = filled.isEmpty() ? 0f : filled.get(0).top, bottom = filled.isEmpty() ? 1f : filled.get(0).bottom;
        fill(barL, barR, top, bottom);
        p.setStyle(Paint.Style.FILL);

        p.setShader(fill);
        p.setAlpha(255);
        for (RectF r : filled) {
            if (r.width() <= 0f) continue;
            c.drawRoundRect(r, radius, radius, p);
        }
        p.setShader(null);
        float h = filled.isEmpty() ? 2f * dp : Math.max(1f, filled.get(0).height());
        switch (look) {
            case THREAD: thread(c, filled, headX, headY, dir, h, dp, tSec); break;
            case INK: ink(c, filled, headX, headY, dir, h, dp, tSec); break;
            case BLADE: blade(c, filled, headX, headY, dir, h, dp, tSec); break;
            case PICTURE: picture(c, headX, headY, h, dp, tSec); break;
            case FLAG:                                         // the country's own little icon rides the bar
            case MUSIC:
                if (!Float.isNaN(headX)) CountryArt.icon(c, style, headX, headY - 4f * dp, 11f * dp, tSec);
                break;
            default: glow(c, headX, headY, h, dp, tSec); break;
        }
        if (!Float.isNaN(headX) && look != PICTURE && Motifs.has(style)) {
            trail(c, headX, headY, dir, dp, tSec);
            if (look == GLOW || look == INK || look == BLADE)
                Motifs.draw(c, mp, style, 0, headX, headY - 3.2f * dp, 4.2f * dp, 0f, 1f, true);
        }
    }

    /** The colours across the bar (a flag's stripes), made again only when the bar moves. */
    private void fill(float barL, float barR, float top, float bottom) {
        if (fill != null && fillL == barL && fillR == barR && (look != FLAG || fillT == top && fillB == bottom)) return;
        fillL = barL;
        fillR = barR;
        fillT = top;
        fillB = bottom;
        if (look == FLAG) {                                // hard stripes in the flag's colours
            int[] f = FLAGS[style - 21];
            int[] cs = {f[0], f[0], f[1], f[1], f[2], f[2]};
            float[] at = style == 24 || style == 25 ? new float[]{0f, 0.32f, 0.32f, 0.68f, 0.68f, 1f}
                    : new float[]{0f, 0.3333f, 0.3333f, 0.6667f, 0.6667f, 1f};
            fill = style == 23 ? new LinearGradient(barL, 0f, barR, 0f, cs, at, Shader.TileMode.CLAMP)
                    : new LinearGradient(0f, top, 0f, bottom, cs, at, Shader.TileMode.CLAMP);
        } else {
            fill = new LinearGradient(barL, 0f, barR, 0f, from, to, Shader.TileMode.CLAMP);
        }
    }

    // ---- the 3D look -----------------------------------------------------------------------------

    /**
     * The played parts as lit tubes (a little thicker than Instagram's line so the light reads), the
     * tip as a lit bead, the needle or the country's icon shaded like an object.
     */
    private void solid(Canvas c, java.util.List<RectF> filled, float barL, float barR,
                       float hx, float hy, int dir, float dp, float t) {
        float h = filled.isEmpty() ? 2f * dp : Math.max(1f, filled.get(0).height());
        float half = Math.max(h / 2f, 1.6f * dp);
        boolean tip = !Float.isNaN(hx);
        boolean pic = look == PICTURE && CustomCharacter.drawable() != null;
        float beadR = !tip || pic ? 0f : look == GLOW || look == PICTURE ? 3.1f * dp : look == INK ? Math.max(h * 1.1f, 2.4f * dp)
                : look == BLADE ? half * 1.25f : 0f;
        drip[2] = 0f;
        if (tip && look == INK) {                          // the drop grows under the blob, lets go and falls
            float k = (t % 1.8f) / 1.8f;
            float grow = Math.min(1f, k / 0.6f), fall = Math.max(0f, (k - 0.6f) / 0.4f);
            float r = 1.3f * dp * grow;
            drip[0] = hx - dir * 0.6f * dp;
            drip[1] = hy + beadR + r + fall * 7f * dp;
            drip[2] = r > 0.2f ? r : 0f;
            drip[3] = 1f - fall * 0.8f;
        }
        boolean done = false;
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.graphics.RuntimeShader s = SolidGpu.tube();
            if (s != null) {
                try {
                    float along = style == 23 ? 1f : 0f;
                    for (int i = 0, n = filled.size(); i < n; i++) {
                        RectF r = filled.get(i);
                        if (r.width() <= 0f) continue;
                        boolean head = tip && Math.abs((dir > 0 ? r.right : r.left) - hx) < 0.5f;
                        float d2 = drip[2];
                        if (!head) drip[2] = 0f;
                        SolidGpu.bar(c, gpu, s, r.left, r.right, r.centerY(), half, barL, barR,
                                head ? hx : -1e5f, head ? beadR : 0f, col, mat, along, t, dp, drip);
                        drip[2] = d2;
                    }
                    done = true;
                } catch (Throwable e) {
                    SolidGpu.failed(true, e);
                }
            }
        }
        if (!done) {
            litTubes(c, filled, half, barL, barR, dp);
            if (beadR > 0f) litBead(c, hx, hy, beadR, look == INK ? from : to, dp);
            if (drip[2] > 0f) {
                p.setColor((from & 0x00FFFFFF) | (Math.round(255 * drip[3]) << 24));
                c.drawCircle(drip[0], drip[1], drip[2], p);
            }
        }
        if (!tip) return;
        if (!pic && Motifs.has(style) && mode != LOOK_PLAIN) trail(c, hx, hy, dir, dp, t);
        if (look == THREAD) needle(c, hx, hy, dir, dp, t);
        else if (look == FLAG || look == MUSIC) litIcon(c, hx, hy - 4f * dp, 11f * dp, t);
        else if (pic) picture(c, hx, hy, h, dp, t);
        else if (Motifs.has(style) && mode != LOOK_PLAIN) {         // the character's own thing rides the tip
            float bob = (float) Math.sin(t * 6f) * 0.8f * dp;
            Motifs.draw(c, mp, style, 0, hx, hy - 3.2f * dp + bob, 4.2f * dp, 8f * (float) Math.sin(t * 4f), 1f, mode == LOOK_FLAT);
        }
    }

    /** Below Android 13: the same tubes with lit gradients, all cached. */
    private void litTubes(Canvas c, java.util.List<RectF> filled, float half, float barL, float barR, float dp) {
        float cy = filled.isEmpty() ? 0f : filled.get(0).centerY();
        fill(barL, barR, cy - half, cy + half);
        if (shine == null || shineT != cy - half || shineB != cy + half) {
            shineT = cy - half;
            shineB = cy + half;
            shine = new LinearGradient(0f, shineT, 0f, shineB, new int[]{0x80FFFFFF, 0x00FFFFFF, 0x00000000, 0x66000000},
                    new float[]{0f, 0.42f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        }
        p.setStyle(Paint.Style.FILL);
        for (int i = 0, n = filled.size(); i < n; i++) {
            RectF r = filled.get(i);
            if (r.width() <= 0f) continue;
            p.setShader(null);
            p.setColor(0x48000000);                        // the soft shadow, down right
            rf.set(r.left + 0.5f * dp - 0.4f * dp, cy - half + 1.4f * dp - 0.4f * dp, r.right + 0.9f * dp, cy + half + 1.8f * dp);
            c.drawRoundRect(rf, half + 0.4f * dp, half + 0.4f * dp, p);
            rf.set(r.left, cy - half, r.right, cy + half);
            p.setColor(0xFF000000);
            p.setShader(fill);
            c.drawRoundRect(rf, half, half, p);
            p.setShader(shine);
            c.drawRoundRect(rf, half, half, p);
            p.setShader(null);
            if (rf.width() > 2f * half) {                  // the highlight line along the top
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(Math.max(0.6f, half * 0.38f));
                p.setColor(look == FLAG || look == THREAD ? 0x66FFFFFF : 0xCCFFFFFF);
                float y = cy - half * 0.45f;
                c.drawLine(rf.left + half, y, rf.right - half, y, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    /** A lit bead: shadow, shaded body, a sharp highlight. */
    private void litBead(Canvas c, float x, float y, float r, int colour, float dp) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x50000000);
        c.drawCircle(x + 0.5f * dp, y + 1.4f * dp, r, p);
        if (bead == null || beadR != r) {
            beadR = r;
            bead = new RadialGradient(-r * 0.35f, -r * 0.4f, r * 1.55f,
                    new int[]{mix(colour, 0xFFFFFFFF, 0.55f), colour, mix(colour, 0xFF000000, 0.5f)},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        int n = c.save();
        c.translate(x, y);
        p.setColor(0xFF000000);
        p.setShader(bead);
        c.drawCircle(0f, 0f, r, p);
        p.setShader(null);
        p.setColor(0xD9FFFFFF);
        c.drawCircle(-r * 0.35f, -r * 0.4f, Math.max(0.5f * dp, r * 0.24f), p);
        c.restoreToCount(n);
    }

    /** The needle as a little steel rod: its shadow, the dark body, a light line along its top. */
    private void needle(Canvas c, float hx, float hy, int dir, float dp, float t) {
        float bob = (float) Math.sin(t * 6f) * 0.8f * dp;
        float tipX = hx + dir * 9f * dp, tipY = hy - 1.2f * dp + bob;
        float eyeX = hx - dir * 1.5f * dp, eyeY = hy + 0.6f * dp;
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(1.4f, 1.5f * dp));
        p.setColor(0x50000000);
        c.drawLine(eyeX + 0.5f * dp, eyeY + 1.4f * dp, tipX + 0.5f * dp, tipY + 1.4f * dp, p);
        p.setColor(0xFF6F7F88);
        c.drawLine(eyeX, eyeY, tipX, tipY, p);
        p.setStrokeWidth(Math.max(0.6f, 0.5f * dp));
        p.setColor(0xFFF4F7F9);
        c.drawLine(eyeX, eyeY - 0.4f * dp, tipX - dir * 1.5f * dp, tipY - 0.35f * dp, p);
        p.setColor(0xFF90A4AE);
        p.setStrokeWidth(0.7f * dp);
        rf.set(eyeX - 1.3f * dp, eyeY - 0.9f * dp, eyeX + 1.3f * dp, eyeY + 0.9f * dp);
        c.drawOval(rf, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** The country's or the vibe's icon, shaded like a small object: light from the top left, dark below. */
    private void litIcon(Canvas c, float x, float y, float s, float t) {
        float r = s * 0.62f;
        if (iconLight == null || iconR != r) {
            iconR = r;
            iconLight = new RadialGradient(-r * 0.45f, -r * 0.55f, r * 1.9f,
                    new int[]{0x66FFFFFF, 0x00FFFFFF, 0x00000000, 0x59000000}, new float[]{0f, 0.35f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            if (atop == null) atop = new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP);
        }
        int n = c.saveLayer(x - s, y - s, x + s, y + s, null);
        CountryArt.icon(c, style, x, y, s, t);
        c.translate(x, y);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(iconLight);
        p.setXfermode(atop);
        c.drawRect(-s, -s, s, s * 0.38f, p);              // not over the icon's own shadow on the floor
        p.setXfermode(null);
        p.setShader(null);
        c.restoreToCount(n);
    }

    private static android.graphics.PorterDuffXfermode atop;

    private static int mix(int a, int b, float t) {
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
    }

    /** Light stitches along the thread, and a needle pulling it. */
    private void thread(Canvas c, java.util.List<RectF> filled, float hx, float hy, int dir, float h, float dp, float t) {
        p.setColor(0xCCFFFFFF);
        p.setStrokeWidth(Math.max(1f, h * 0.45f));
        p.setStrokeCap(Paint.Cap.ROUND);
        float step = 6f * dp, len = 2.6f * dp;
        for (RectF r : filled) {
            float cy = r.centerY();
            for (float x = r.left + 1.5f * dp; x + len <= r.right - 1f * dp; x += step) c.drawLine(x, cy, x + len, cy, p);
        }
        if (Float.isNaN(hx)) return;
        float bob = (float) Math.sin(t * 6f) * 0.8f * dp;
        float tipX = hx + dir * 9f * dp, tipY = hy - 1.2f * dp + bob;
        float eyeX = hx - dir * 1.5f * dp, eyeY = hy + 0.6f * dp;
        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xFFE8ECEF);
        p.setStrokeWidth(Math.max(1.2f, 1.3f * dp));
        c.drawLine(eyeX, eyeY, tipX, tipY, p);
        p.setColor(0xFF90A4AE);
        p.setStrokeWidth(0.7f * dp);
        rf.set(eyeX - 1.3f * dp, eyeY - 0.9f * dp, eyeX + 1.3f * dp, eyeY + 0.9f * dp);
        c.drawOval(rf, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** A blob of ink at the tip that keeps dropping a drip, with a light rim so it shows on dark stories. */
    private void ink(Canvas c, java.util.List<RectF> filled, float hx, float hy, int dir, float h, float dp, float t) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(0.8f, 0.6f * dp));
        p.setColor(0x66FFFFFF);
        for (RectF r : filled) if (r.width() > 0f) c.drawRoundRect(r, r.height() / 2f, r.height() / 2f, p);
        p.setStyle(Paint.Style.FILL);
        if (Float.isNaN(hx)) return;
        float blob = Math.max(h * 1.1f, 2.2f * dp);
        p.setColor(0x66FFFFFF);
        c.drawCircle(hx, hy, blob + 0.6f * dp, p);
        p.setColor(to);
        c.drawCircle(hx, hy, blob, p);
        p.setColor(from);
        c.drawCircle(hx - dir * 0.4f * dp, hy + 0.3f * dp, blob * 0.75f, p);
        // The drip grows under the blob, lets go and falls.
        float k = (t % 1.8f) / 1.8f;
        float grow = Math.min(1f, k / 0.6f), fall = Math.max(0f, (k - 0.6f) / 0.4f);
        float r = 1.3f * dp * grow;
        float dy = blob + r + fall * 7f * dp;
        if (r > 0.2f) {
            path.reset();
            float x = hx - dir * 0.6f * dp, y = hy + dy;
            path.moveTo(x, y - r * 2.2f);
            path.quadTo(x + r, y - r * 0.4f, x + r, y);
            path.arcTo(x - r, y - r, x + r, y + r, 0f, 180f, false);
            path.quadTo(x - r, y - r * 0.4f, x, y - r * 2.2f);
            p.setColor((from & 0x00FFFFFF) | (Math.round(255 * (1f - fall * 0.8f)) << 24));
            c.drawPath(path, p);
        }
    }

    /** A shine that runs along the blade, and a turning glint on its edge. */
    private void blade(Canvas c, java.util.List<RectF> filled, float hx, float hy, int dir, float h, float dp, float t) {
        p.setColor(0xB3FFFFFF);
        float band = 14f * dp;
        for (RectF r : filled) {
            if (r.width() <= 0f) continue;
            float x = r.left + ((t * 70f * dp) % (r.width() + band)) - band;
            int n = c.save();
            c.clipRect(r);
            path.reset();
            path.moveTo(x, r.bottom);
            path.lineTo(x + band * 0.4f, r.top);
            path.lineTo(x + band * 0.7f, r.top);
            path.lineTo(x + band * 0.3f, r.bottom);
            path.close();
            c.drawPath(path, p);
            c.restoreToCount(n);
        }
        if (Float.isNaN(hx)) return;
        float s = 3.2f * dp * (0.85f + 0.15f * (float) Math.sin(t * 5f));
        int n = c.save();
        c.rotate(t * 60f, hx, hy);
        path.reset();
        path.moveTo(hx, hy - s);
        path.quadTo(hx, hy, hx + s, hy);
        path.quadTo(hx, hy, hx, hy + s);
        path.quadTo(hx, hy, hx - s, hy);
        path.quadTo(hx, hy, hx, hy - s);
        path.close();
        p.setColor(0xFFFFFFFF);
        c.drawPath(path, p);
        c.restoreToCount(n);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(hx, hy, Math.max(h * 0.7f, 0.9f * dp), p);
    }

    /** "Your picture" rides the tip with a gentle bob; a bright tip until it has loaded. */
    private void picture(Canvas c, float hx, float hy, float h, float dp, float t) {
        if (Float.isNaN(hx)) return;
        if (CustomCharacter.drawable() == null) {
            glow(c, hx, hy, h, dp, t);
            return;
        }
        float bob = (float) Math.sin(t * 5f) * 0.8f * dp;
        CustomCharacter.draw(c, hx, hy + bob, 16f * dp, p);
    }

    /** A soft halo and a bright tip. */
    private void glow(Canvas c, float hx, float hy, float h, float dp, float t) {
        if (Float.isNaN(hx)) return;
        float r = 5f * dp * (0.9f + 0.1f * (float) Math.sin(t * 4f));
        if (halo == null || haloR != r) {
            haloR = r;
            halo = new RadialGradient(0f, 0f, r, new int[]{(to & 0x00FFFFFF) | 0xAA000000, to & 0x00FFFFFF},
                    null, Shader.TileMode.CLAMP);
        }
        int n = c.save();
        c.translate(hx, hy);
        p.setShader(halo);
        c.drawCircle(0f, 0f, r, p);
        p.setShader(null);
        c.restoreToCount(n);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(hx, hy, Math.max(h * 0.8f, 1.2f * dp), p);
    }
}
