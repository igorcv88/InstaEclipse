package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;

import static ps.reso.instaeclipse.ui.seekbar.CountryArt.circle;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.fill;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.half;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.ip;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.oval;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.path;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.rect;
import static ps.reso.instaeclipse.ui.seekbar.CountryArt.tri;

/**
 * The music vibes (38..45) on the places drawn with a Canvas (story bar, story rings, voice wave,
 * typing dots, chat background), all our own drawings: each vibe's little head for the bar and the
 * wave, its mood's scene outline for the chat and a pattern for the rings. Reached through
 * {@link CountryArt}, which hands these styles over to this class.
 */
public final class MusicArt {

    public static final int FIRST = ExtraShaders.VIBE_ID, LAST = ExtraShaders.VIBE_ID + 7;
    private static final int MIC = 0, KEYS = 1, SPACE = 2, SUN = 3, SUNSET = 4, NILE = 5, ROSE = 6, FIRE = 7;

    private MusicArt() {}

    /** A music vibe (38..45). */
    public static boolean is(int style) {
        return style >= FIRST && style <= LAST;
    }

    /** The mood a vibe is set in: its colours, ring pattern and chat scene. */
    private static int mood(int style) {
        return (style - FIRST) & 7;
    }

    /** Two colours for the story bar and the chat's soft background. */
    public static int[] barColours(int style) {
        switch (mood(style)) {
            case MIC: return new int[]{0xFFF2EFE6, 0xFF8FA6D8};     // notebook paper, ruled blue
            case KEYS: return new int[]{0xFFEDEDED, 0xFF2A2A2E};         // piano white to black
            case SPACE: return new int[]{0xFF3B4FD8, 0xFF7A35B8};      // deep space
            case SUN: return new int[]{0xFFFFD54A, 0xFFFF8A2E};     // sunshine
            case SUNSET: return new int[]{0xFFFFB347, 0xFF9A4FB8};      // sunset
            case NILE: return new int[]{0xFFF2A33A, 0xFF2E4A8C};   // dusk over the Nile
            case ROSE: return new int[]{0xFF7A0E22, 0xFF151317};      // a black rose
            default: return new int[]{0xFFFFB238, 0xFFE0321E};         // phoenix fire
        }
    }

    // ---- rings ------------------------------------------------------------------------------------

    static int[] ringColours(int style) {
        int[] b = barColours(style);
        return new int[]{b[0], b[1], b[0]};
    }

    private static DashPathEffect dash;
    private static float dashW = -1f;
    private static int dashKind = -1;

    /** A vibe's own things riding round its ring (drawn over the shaded tube), turning with {@code deg}. */
    static void vibeMotifs(Canvas c, int style, float cx, float cy, float r, float w, float deg, Paint p) {
        float circ = (float) (Math.PI * 2 * r);
        int n = Math.max(6, Math.round(circ / (w * 3.2f)));
        boolean flat = true;                              // every frame on every ring: the cheap sticker look
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(deg + i * 360f / n);
            float x = cx + (float) Math.sin(a) * r, y = cy - (float) Math.cos(a) * r;
            float bob = 1f + 0.12f * (float) Math.sin(a * 3 + deg * 0.05f);
            Motifs.draw(c, p, style, i, x, y, w * 0.62f * bob, (float) Math.toDegrees(a), 1f, flat);
        }
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeJoin(Paint.Join.MITER);
    }

    /** The pattern on a vibe's ring, turning with {@code deg}. Leaves the paint stroking without a shader. */
    static void ringMotif(Canvas c, int style, float cx, float cy, float r, float w, float deg, Paint p) {
        int k = mood(style);
        float circ = (float) (Math.PI * 2 * r);
        if (style >= 38 && Motifs.has(style)) return;   // a vibe draws its own things on top, see vibeMotifs
        if (dash == null || dashW != w || dashKind != k) {
            float[] iv;
            switch (k) {
                case KEYS: iv = new float[]{w * 0.5f, w * 0.75f, w * 0.5f, w * 1.6f}; break;    // black keys in twos
                case ROSE: iv = new float[]{w * 0.25f, w * 1.4f}; break;                     // thorns
                case FIRE: iv = new float[]{w * 2.4f, w * 1.2f}; break;                     // a pulse line
                default: iv = new float[]{0.01f, w * 1.2f}; break;                            // dots: stars, sparks, glints
            }
            float sum = 0f;
            for (float v : iv) sum += v;
            float n = Math.max(1f, Math.round(circ / sum));
            for (int i = 0; i < iv.length; i++) iv[i] *= circ / (n * sum);
            dash = new DashPathEffect(iv, 0f);
            dashW = w;
            dashKind = k;
        }
        int[] col = {0xFF5577CC, 0xFF141416, 0xFFFFF2C0, 0xFFFFFFFF, 0xFFFFE08A, 0xFFFFD27A, 0xFF1A1A1C, 0xFFFFF0B0};
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(dash);
        p.setColor(col[k]);
        boolean dots = k != KEYS && k != ROSE && k != FIRE;
        p.setStrokeCap(dots ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        p.setStrokeWidth(w * (dots ? 0.36f : k == KEYS ? 0.55f : 0.3f));
        c.save();
        c.rotate(deg, cx, cy);
        c.drawCircle(cx, cy, r, p);
        c.restore();
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setPathEffect(null);
    }

    // ---- the little head that rides the story bar, the voice wave and the typing dots ------------

    /** Draws the vibe's head in a 10 x 10 box round the origin (the caller scaled and placed it). */
    static void icon(Canvas c, int style, float t) {
        float bob = 0.25f * (float) Math.sin(t * 5f);
        c.translate(0f, bob);
        vibeIcon(c, mood(style), t);
    }

    /** The vibes' heads: a fox, a panda, an astronaut, a bunny, a dog in shades, a sand cat, a wolf, a firebird. */
    private static void vibeIcon(Canvas c, int k, float t) {
        int[] top = {0xFFDA2C38, 0xFF38383C, 0xFFF2F2F4, 0xFFFFD23A, 0xFFFA7A66, 0xFF1A1A1C, 0xFF19191B, 0xFFF0661C};
        int[] head = {0xFFF5861E, 0xFFF6F6F4, 0xFFF4F4F6, 0xFFFBF6EC, 0xFFDDA05A, 0xFFE4C48C, 0xFF2A2A30, 0xFFF05A1E};
        fill(c, top[k]);                                                // shoulders
        c.drawArc(-4.2f, 1.8f, 4.2f, 8.2f, 180f, 180f, true, ip);
        switch (k) {                                                    // what sits behind the head
            case 0: case 5: case 6: {                                   // pointed ears
                int[] in = {0xFFFFD6CC, 0xFFFFC6BE, 0xFF6A4A5E};
                int ix = k == 0 ? 0 : k == 5 ? 1 : 2;
                for (int s = -1; s <= 1; s += 2) {
                    fill(c, head[k]);
                    path.reset();
                    path.moveTo(s * 0.8f, -3.4f);
                    path.lineTo(s * 3.0f, -6.6f);
                    path.lineTo(s * 3.2f, -2.2f);
                    path.close();
                    c.drawPath(path, ip);
                    fill(c, in[ix]);
                    path.reset();
                    path.moveTo(s * 1.5f, -3.4f);
                    path.lineTo(s * 2.8f, -5.6f);
                    path.lineTo(s * 2.9f, -3.0f);
                    path.close();
                    c.drawPath(path, ip);
                    if (k == 0) {
                        fill(c, 0xFF3A2014);
                        c.drawCircle(s * 2.9f, -6.1f, 0.5f, ip);
                    }
                }
                break;
            }
            case 1:                                                     // round black ears
                fill(c, 0xFF141416);
                c.drawCircle(-2.5f, -3.6f, 1.3f, ip);
                c.drawCircle(2.5f, -3.6f, 1.3f, ip);
                break;
            case 3: {                                                   // long ears, pink inside, swaying
                float sw = 0.4f * (float) Math.sin(t * 2.2f);
                for (int s = -1; s <= 1; s += 2) {
                    fill(c, head[k]);
                    c.drawRoundRect(s * 1.4f - 0.9f + sw, -9.6f, s * 1.4f + 0.9f + sw, -2.6f, 0.9f, 0.9f, ip);
                    fill(c, 0xFFFFB3BE);
                    c.drawRoundRect(s * 1.4f - 0.4f + sw, -8.9f, s * 1.4f + 0.4f + sw, -3.4f, 0.4f, 0.4f, ip);
                }
                break;
            }
            case 7: {                                                   // a crest of flames
                fill(c, 0xFFFFC23A);
                for (int i = 0; i < 3; i++) {
                    float x = -1.4f + i * 1.4f, h = 2.2f + 0.5f * (float) Math.sin(t * 9f + i * 2f) - 0.4f * Math.abs(i - 1);
                    path.reset();
                    path.moveTo(x - 0.8f, -3.4f);
                    path.lineTo(x - 0.2f, -3.9f - h);
                    path.lineTo(x + 0.8f, -3.4f);
                    path.close();
                    c.drawPath(path, ip);
                }
                break;
            }
            default: break;
        }
        fill(c, head[k]);
        c.drawCircle(0f, -0.9f, k == 2 ? 3.7f : 3.3f, ip);
        switch (k) {
            case 0:                                                     // white cheeks and a muzzle
                fill(c, 0xFFFCF6EC);
                c.drawArc(-3.2f, -3.6f, 3.2f, 2.3f, 20f, 140f, false, ip);
                break;
            case 1:                                                     // eye patches
                fill(c, 0xFF141416);
                c.drawOval(-2.3f, -1.9f, -0.5f, 0.1f, ip);
                c.drawOval(0.5f, -1.9f, 2.3f, 0.1f, ip);
                break;
            case 2: {                                                   // the visor and the antenna
                fill(c, 0xFFF2B630);
                c.drawOval(-3.0f, -3.4f, 3.0f, 1.4f, ip);
                fill(c, 0xFF7A4ED0);
                c.drawOval(-2.6f, -3.0f, 2.6f, 1.0f, ip);
                fill(c, 0xFFE8A8F0);
                c.drawOval(-2.0f, -2.6f, 0.2f, -1.4f, ip);
                fill(c, 0xFFB0B0B8);
                c.drawRect(1.6f, -6.4f, 1.9f, -4.3f, ip);
                fill(c, 0xFFFF6A3A);
                c.drawCircle(1.75f, -6.5f, 0.5f, ip);
                break;
            }
            case 4:                                                     // floppy ears, a muzzle, a bucket hat
                fill(c, 0xFF7A4A26);
                c.drawOval(-4.4f, -2.6f, -2.4f, 2.4f, ip);
                c.drawOval(2.4f, -2.6f, 4.4f, 2.4f, ip);
                fill(c, 0xFFFAECD4);
                c.drawOval(-1.6f, -0.4f, 1.6f, 1.8f, ip);
                fill(c, 0xFF66C6B8);
                c.drawArc(-3.3f, -5.4f, 3.3f, -0.6f, 180f, 180f, true, ip);
                c.drawRoundRect(-4.6f, -3.4f, 4.6f, -2.7f, 0.35f, 0.35f, ip);
                break;
            case 5:                                                     // forehead stripes, a muzzle
                fill(c, 0xFF9A7A4E);
                for (int i = -1; i <= 1; i++) c.drawRoundRect(i * 0.9f - 0.25f, -4.0f, i * 0.9f + 0.25f, -2.5f, 0.25f, 0.25f, ip);
                fill(c, 0xFFFCF4E4);
                c.drawOval(-1.4f, -0.2f, 1.4f, 1.6f, ip);
                break;
            case 6:                                                     // a pale muzzle
                fill(c, 0xFFB8B8C0);
                c.drawOval(-1.7f, -0.4f, 1.7f, 2.0f, ip);
                break;
            case 7:                                                     // a golden face
                fill(c, 0xFFFFCB5A);
                c.drawOval(-2.4f, -2.2f, 2.4f, 1.6f, ip);
                break;
            default:                                                    // a little muzzle
                fill(c, 0xFFFFFFFF);
                c.drawOval(-1.0f, -0.2f, 1.0f, 1.0f, ip);
                break;
        }
        if (k == 4) {                                                   // square shades
            fill(c, 0xFF101014);
            c.drawRoundRect(-2.5f, -1.5f, -0.3f, 0.0f, 0.3f, 0.3f, ip);
            c.drawRoundRect(0.3f, -1.5f, 2.5f, 0.0f, 0.3f, 0.3f, ip);
            c.drawRect(-0.3f, -1.2f, 0.3f, -0.9f, ip);
        } else if (k != 2) {                                            // eyes
            boolean light = k == 1;
            fill(c, light ? 0xFFFFFFFF : k == 6 ? 0xFFA070F0 : 0xFF141214);
            c.drawCircle(-1.3f, -0.9f, light ? 0.35f : 0.5f, ip);
            c.drawCircle(1.3f, -0.9f, light ? 0.35f : 0.5f, ip);
        }
        if (k == 7) {                                                   // a beak
            fill(c, 0xFFFFA820);
            path.reset();
            path.moveTo(-0.7f, 0.0f);
            path.lineTo(0.7f, 0.0f);
            path.lineTo(0.0f, 1.4f);
            path.close();
            c.drawPath(path, ip);
        } else if (k != 2) {                                            // a nose
            fill(c, k == 3 ? 0xFFF27A8A : k == 5 ? 0xFFE08A8A : 0xFF141416);
            c.drawOval(-0.45f, 0.1f, 0.45f, 0.7f, ip);
        }
        if (k == 0) {                                                   // a mic at the side
            fill(c, 0xFF1C1C1E);
            c.drawRoundRect(3.0f, 0.0f, 3.8f, 3.4f, 0.35f, 0.35f, ip);
            fill(c, 0xFFB8BCC2);
            c.drawCircle(3.4f, -0.4f, 1.0f, ip);
        } else if (k == 6) {                                            // a black rose
            fill(c, 0xFF2E4A2E);
            c.drawRect(3.25f, 0.2f, 3.55f, 4.0f, ip);
            fill(c, 0xFF4A0A16);
            c.drawCircle(3.4f, -0.2f, 1.1f, ip);
        } else if (k == 5) {                                            // a red guitar
            fill(c, 0xFF2A1A10);
            c.save();
            c.rotate(-35f, 3.2f, 2.6f);
            c.drawRect(2.9f, -2.0f, 3.5f, 2.6f, ip);
            c.restore();
            fill(c, 0xFFD81E28);
            c.drawOval(1.6f, 1.6f, 4.8f, 4.6f, ip);
        }
        ip.setStyle(Paint.Style.FILL);
    }

    // ---- the chat background --------------------------------------------------------------------

    /** Top and bottom colours for the chat outline. */
    public static int[] skyColours(int style) {
        switch (mood(style)) {
            case MIC: return new int[]{0xFF8A8E96, 0xFF4A5A86};
            case KEYS: return new int[]{0xFF6C6E74, 0xFF26262A};
            case SPACE: return new int[]{0xFF8A70E0, 0xFF2E3C9A};
            case SUN: return new int[]{0xFFFFC94A, 0xFFE07A2A};
            case SUNSET: return new int[]{0xFFFF9A5A, 0xFF6A2E86};
            case NILE: return new int[]{0xFFE29A4A, 0xFF4A2A5A};
            case ROSE: return new int[]{0xFFC8CADC, 0xFF5A0E1E};
            default: return new int[]{0xFFFFB238, 0xFFC81E14};
        }
    }

    /** The mood's scene as one filled outline, {@code w} wide and {@code h} tall, base at y = 0, centred on x = 0. */
    public static Path landmark(int style, float w, float h) {
        Path out = new Path();
        float u = Math.min(w / 40f, h / 30f);                         // a 40 x 30 box
        switch (mood(style)) {
            case MIC: {                                            // a mic on a stand, a stack of notebooks
                oval(out, u, 0f, 0.4f, 5f, 0.8f);
                rect(out, u, -0.5f, 0f, 0.5f, 18f);
                rect(out, u, -0.9f, 18f, 0.9f, 22f);
                circle(out, u, 0f, 23.5f, 2.4f);
                rect(out, u, -16f, 0f, -6f, 2.2f);
                rect(out, u, -15f, 2.6f, -7f, 4.6f);
                rect(out, u, -15.6f, 5.0f, -6.4f, 7.0f);
                rect(out, u, 8f, 0f, 15f, 1.2f);
                break;
            }
            case KEYS: {                                                // a grand piano under a rain cloud
                rect(out, u, -14f, 6f, 6f, 9f);
                half(out, u, 6f, 6f, 6f, 3f);
                tri(out, u, -10f, 9f, 3.5f, 6f);
                rect(out, u, -13f, 0f, -12f, 6f);
                rect(out, u, 3f, 0f, 4f, 6f);
                rect(out, u, 9f, 0f, 10f, 6f);
                circle(out, u, 8f, 22f, 4f);
                circle(out, u, 13f, 21f, 3.2f);
                circle(out, u, 3.5f, 21f, 3f);
                rect(out, u, 3.5f, 18f, 13f, 21f);
                for (int i = 0; i < 4; i++) rect(out, u, 4.5f + i * 2.6f, 11f + (i % 2) * 2f, 5.0f + i * 2.6f, 15f + (i % 2) * 2f);
                break;
            }
            case SPACE: {                                             // a rocket, a ringed planet, a moon
                rect(out, u, -1.6f, 4f, 1.6f, 15f);
                tri(out, u, 0f, 15f, 1.6f, 4f);
                tri(out, u, -1.6f, 4f, 1.8f, 3.5f);
                tri(out, u, 1.6f, 4f, 1.8f, 3.5f);
                tri(out, u, 0f, 4f, 1.0f, -3f);
                circle(out, u, -12f, 20f, 4.5f);
                oval(out, u, -12f, 20f, 8.5f, 1.2f);
                circle(out, u, 12f, 24f, 2.2f);
                break;
            }
            case SUN: {                                            // the sun on the horizon, a paper plane
                half(out, u, 0f, 0f, 8f, 8f);
                for (int i = 0; i < 7; i++) {
                    double a = Math.PI * (0.1 + i * 0.133);
                    float x = (float) Math.cos(a) * 11f, y = (float) Math.sin(a) * 11f;
                    circle(out, u, x, y, 1.1f);
                }
                Path pl = new Path();
                pl.moveTo(9f * u, -20f * u);
                pl.lineTo(17f * u, -24f * u);
                pl.lineTo(12f * u, -17f * u);
                pl.close();
                out.op(pl, Path.Op.UNION);
                break;
            }
            case SUNSET: {                                             // two palms and a lowrider
                for (int s = -1; s <= 1; s += 2) {
                    rect(out, u, s * 14f - 0.6f, 0f, s * 14f + 0.6f, 16f);
                    oval(out, u, s * 14f - 3f, 16.5f, 4f, 1.0f);
                    oval(out, u, s * 14f + 3f, 16.5f, 4f, 1.0f);
                    oval(out, u, s * 14f, 17.5f, 1.2f, 3.0f);
                }
                rect(out, u, -8f, 1.4f, 8f, 4f);
                half(out, u, -1f, 4f, 5f, 3f);
                circle(out, u, -5f, 1.4f, 1.4f);
                circle(out, u, 5f, 1.4f, 1.4f);
                break;
            }
            case NILE: {                                          // the pyramids, the tower, a minaret and a dome
                tri(out, u, -14f, 0f, 6f, 7f);
                tri(out, u, -6f, 0f, 4f, 4.5f);
                rect(out, u, 3.2f, 0f, 4.8f, 20f);
                oval(out, u, 4f, 20.5f, 2.2f, 1.2f);
                tri(out, u, 4f, 21.5f, 0.6f, 3.5f);
                rect(out, u, 13.5f, 0f, 14.5f, 12f);
                tri(out, u, 14f, 12f, 0.6f, 2.5f);
                half(out, u, 9.5f, 3f, 2.8f, 2.8f);
                rect(out, u, 6.5f, 0f, 12.5f, 3f);
                rect(out, u, -20f, 0f, 20f, 0.6f);
                break;
            }
            case ROSE: {                                             // the full moon and a rose
                circle(out, u, 8f, 19f, 7f);
                rect(out, u, -9.3f, 0f, -8.7f, 12f);
                oval(out, u, -7f, 6f, 2f, 0.8f);
                oval(out, u, -11f, 8f, 2f, 0.8f);
                circle(out, u, -9f, 13.5f, 2.6f);
                break;
            }
            default: {                                                // a phoenix over a heartbeat line
                for (int s = -1; s <= 1; s += 2) {
                    Path wg = new Path();
                    wg.moveTo(0f, -12f * u);
                    wg.cubicTo(s * 8f * u, -24f * u, s * 16f * u, -26f * u, s * 19f * u, -24f * u);
                    wg.cubicTo(s * 14f * u, -20f * u, s * 12f * u, -15f * u, 0f, -9f * u);
                    wg.close();
                    out.op(wg, Path.Op.UNION);
                }
                oval(out, u, 0f, 13f, 1.6f, 4f);
                circle(out, u, 0f, 18f, 1.4f);
                tri(out, u, 0f, 3f, 2.5f, 6f);
                rect(out, u, -18f, 0.8f, -4f, 1.4f);
                rect(out, u, 4f, 0.8f, 18f, 1.4f);
                tri(out, u, -2.5f, 1.0f, 1.5f, 5f);
                tri(out, u, 2.5f, 1.0f, 1.5f, -3f);
                break;
            }
        }
        return out;
    }
}
