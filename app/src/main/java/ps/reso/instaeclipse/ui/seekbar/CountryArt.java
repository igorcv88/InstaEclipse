package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * The country designs on the places drawn with a Canvas (story bar, story rings, voice wave, chat
 * background), all our own drawings: a small icon of what each country is known for (a steaming
 * mansaf, a watermelon slice, the Eiffel Tower, a double-decker, a King's Guard, a matryoshka, a
 * lotus), a landmark skyline for the chat (Petra, the Dome of the Rock, the Eiffel Tower, Big Ben,
 * the guards at their sentry boxes, St Basil's, the Taj Mahal) and a pattern for the rings.
 */
public final class CountryArt {

    public static final int FIRST = ExtraShaders.JORDAN_ID, LAST = ExtraShaders.NINJA_ID - 1;
    private static final int JORDAN = 0, PALESTINE = 1, FRANCE = 2, UK = 3, ENGLAND = 4, RUSSIA = 5, INDIA = 6;

    private CountryArt() {}

    /** A country, or a music vibe (drawn by {@link MusicArt}, the same places). */
    public static boolean is(int style) {
        return style >= FIRST && style <= LAST || MusicArt.is(style);
    }

    // ---- rings: the tube in the country's colours with its own pattern on top ------------------

    /** Three colours for the ring tube. */
    static int[] ringColours(int style) {
        if (MusicArt.is(style)) return MusicArt.ringColours(style);
        switch (style - FIRST) {
            case JORDAN: return new int[]{0xFFF7F5F0, 0xFFFFFFFF, 0xFFEDE8E0};   // a white shemagh
            case PALESTINE: return new int[]{0xFFF7F5F0, 0xFFFFFFFF, 0xFFE8E6E0}; // a white keffiyeh
            case FRANCE: return new int[]{0xFF1A55C8, 0xFFFFFFFF, 0xFFF0353C};
            case UK: return new int[]{0xFFE0161C, 0xFFF02A2A, 0xFFC80F16};      // bus red
            case ENGLAND: return new int[]{0xFFD0141E, 0xFFE8262C, 0xFFB80E18};  // the guard's tunic
            case RUSSIA: return new int[]{0xFFE01A1E, 0xFFF03030, 0xFFC81218};   // lacquered doll red
            default: return new int[]{0xFFF5901E, 0xFFFFA733, 0xFFE47A10};       // tiger orange
        }
    }

    private static DashPathEffect dash;
    private static float dashW = -1f;
    private static int dashKind = -1;

    /** The pattern on a country's ring, turning with {@code deg}. Leaves the paint stroking without a shader. */
    static void ringMotif(Canvas c, int style, float cx, float cy, float r, float w, float deg, Paint p) {
        if (MusicArt.is(style)) {
            MusicArt.ringMotif(c, style, cx, cy, r, w, deg, p);
            return;
        }
        int k = style - FIRST;
        if (k == FRANCE) return;                                     // the tricolour is pattern enough
        float circ = (float) (Math.PI * 2 * r);
        if (dash == null || dashW != w || dashKind != k) {
            float[] iv;
            switch (k) {
                case JORDAN: case PALESTINE: iv = new float[]{w * 0.55f, w * 0.55f}; break;  // a woven check
                case UK: iv = new float[]{w * 1.3f, w * 0.45f}; break;                       // bus windows
                case INDIA: iv = new float[]{w * 0.35f, w * 0.9f, w * 0.22f, w * 1.4f}; break;  // tiger stripes
                default: iv = new float[]{0.01f, w * 1.3f}; break;                          // gold buttons and dots
            }
            float sum = 0f;
            for (float v : iv) sum += v;
            float n = Math.max(1f, Math.round(circ / sum));              // whole repeats, so the seam doesn't show
            for (int i = 0; i < iv.length; i++) iv[i] *= circ / (n * sum);
            dash = new DashPathEffect(iv, 0f);
            dashW = w;
            dashKind = k;
        }
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(dash);
        c.save();
        c.rotate(deg, cx, cy);
        switch (k) {
            case JORDAN:
                p.setColor(0xFFC8102E);
                p.setStrokeWidth(w * 0.5f);
                c.drawCircle(cx, cy, r, p);
                p.setStrokeWidth(w * 0.14f);
                c.drawCircle(cx, cy, r - w * 0.36f, p);
                c.drawCircle(cx, cy, r + w * 0.36f, p);
                break;
            case PALESTINE:
                p.setColor(0xFF141416);
                p.setStrokeWidth(w * 0.16f);
                c.drawCircle(cx, cy, r - w * 0.2f, p);
                c.rotate(360f * w * 0.55f / circ, cx, cy);
                c.drawCircle(cx, cy, r + w * 0.2f, p);
                p.setPathEffect(null);
                p.setStrokeWidth(w * 0.09f);
                p.setColor(0xFF009639);
                c.drawCircle(cx, cy, r + w * 0.42f, p);
                break;
            case UK:
                p.setColor(0xFF1C2430);
                p.setStrokeWidth(w * 0.42f);
                c.drawCircle(cx, cy, r, p);
                break;
            case INDIA:
                p.setColor(0xFF15100C);
                p.setStrokeWidth(w * 0.95f);
                c.drawCircle(cx, cy, r, p);
                break;
            default:                                                   // England's buttons, Russia's gold dots
                p.setColor(0xFFF2C24A);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(w * (k == RUSSIA ? 0.42f : 0.34f));
                c.drawCircle(cx, cy, r, p);
                p.setStrokeCap(Paint.Cap.BUTT);
        }
        c.restore();
        p.setPathEffect(null);
    }

    // ---- the little icon that rides the story bar and the voice wave -----------------------------

    static final Paint ip = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Path path = new Path();
    private static final RectF rf = new RectF();

    /** Draws the country's icon {@code s} px tall centred on (cx, cy), {@code t} seconds for its motion. */
    public static void icon(Canvas c, int style, float cx, float cy, float s, float t) {
        int n = c.save();
        c.translate(cx, cy);
        c.scale(s / 10f, s / 10f);                                   // a 10 x 10 box round the centre
        ip.setStyle(Paint.Style.FILL);
        ip.setShader(null);
        ip.setColor(0x40000000);                                     // a soft drop shadow under every icon
        c.drawOval(-4.2f, 4.0f, 4.2f, 5.2f, ip);
        if (MusicArt.is(style)) MusicArt.icon(c, style, t);
        else switch (style - FIRST) {
            case JORDAN: mansaf(c, t); break;
            case PALESTINE: melon(c, t); break;
            case FRANCE: eiffel(c); break;
            case UK: bus(c, t); break;
            case ENGLAND: guard(c, t); break;
            case RUSSIA: doll(c, t); break;
            default: lotus(c, t); break;
        }
        c.restoreToCount(n);
    }

    static void fill(Canvas c, int colour) {
        ip.setStyle(Paint.Style.FILL);
        ip.setColor(colour);
    }

    private static void mansaf(Canvas c, float t) {
        ip.setStyle(Paint.Style.STROKE);                             // steam
        ip.setStrokeCap(Paint.Cap.ROUND);
        ip.setStrokeWidth(0.7f);
        for (int i = 0; i < 2; i++) {
            float ph = (t * 0.9f + i * 0.5f) % 1f, x = -1.2f + i * 2.4f;
            ip.setColor(((int) (200 * Math.sin(Math.PI * ph)) << 24) | 0xFFFFFF);
            path.reset();
            path.moveTo(x, -1.5f - ph * 2f);
            path.cubicTo(x - 1f, -2.5f - ph * 2f, x + 1f, -3.5f - ph * 2f, x, -4.6f - ph * 2f);
            c.drawPath(path, ip);
        }
        fill(c, 0xFFF4D27A);                                         // saffron rice
        c.drawArc(-4.0f, -1.6f, 4.0f, 6.0f, 180f, 180f, true, ip);
        fill(c, 0xFF8A4F2B);                                         // lamb
        c.drawCircle(-1.5f, -0.9f, 1.1f, ip);
        c.drawCircle(1.4f, -1.0f, 1.0f, ip);
        c.drawCircle(0f, -1.6f, 1.2f, ip);
        fill(c, 0xFFD9AA52);                                         // the brass tray
        c.drawOval(-5f, 1.6f, 5f, 3.8f, ip);
        fill(c, 0x66FFFFFF);
        c.drawOval(-3.6f, 1.9f, 1.5f, 2.6f, ip);
    }

    private static void melon(Canvas c, float t) {
        c.rotate(8f * (float) Math.sin(t * 2.4f));
        fill(c, 0xFF1E7A35);
        c.drawArc(-5f, -4.2f, 5f, 5.8f, 0f, 180f, true, ip);
        fill(c, 0xFFD8F0C0);
        c.drawArc(-4.3f, -3.5f, 4.3f, 5.1f, 0f, 180f, true, ip);
        fill(c, 0xFFE8323C);
        c.drawArc(-3.8f, -3.0f, 3.8f, 4.6f, 0f, 180f, true, ip);
        fill(c, 0xFF1A1414);
        c.drawOval(-2.2f, 1.6f, -1.5f, 2.6f, ip);
        c.drawOval(-0.35f, 2.4f, 0.35f, 3.4f, ip);
        c.drawOval(1.5f, 1.6f, 2.2f, 2.6f, ip);
        c.drawOval(-0.9f, 0.6f, -0.3f, 1.4f, ip);
        c.drawOval(0.5f, 0.6f, 1.1f, 1.4f, ip);
        fill(c, 0x55FFFFFF);
        c.drawRect(-3.6f, 0.8f, 3.6f, 1.1f, ip);
    }

    private static void eiffel(Canvas c) {
        path.reset();
        path.moveTo(-0.4f, -5f);
        path.lineTo(0.4f, -5f);
        path.quadTo(0.9f, 1.0f, 4.0f, 4.6f);
        path.lineTo(2.2f, 4.6f);
        path.quadTo(0f, 1.4f, -2.2f, 4.6f);
        path.lineTo(-4.0f, 4.6f);
        path.quadTo(-0.9f, 1.0f, -0.4f, -5f);
        path.close();
        fill(c, 0xFF8A6244);
        c.drawPath(path, ip);
        fill(c, 0xFFB08460);
        c.drawRect(-2.0f, 0.4f, 2.0f, 1.0f, ip);
        c.drawRect(-1.1f, -2.0f, 1.1f, -1.6f, ip);
        fill(c, 0x55FFFFFF);
        c.drawRect(-0.25f, -4.6f, 0.05f, 0.4f, ip);
    }

    private static void bus(Canvas c, float t) {
        c.translate(0f, -0.3f * Math.abs((float) Math.sin(t * 6f)));
        fill(c, 0xFFD81E22);
        rf.set(-5f, -4.4f, 5f, 3.4f);
        c.drawRoundRect(rf, 1.1f, 1.1f, ip);
        fill(c, 0xFF1C2430);
        for (int row = 0; row < 2; row++)
            for (int i = 0; i < 4; i++) {
                float x = -4.2f + i * 2.2f, y = row == 0 ? -3.6f : -0.6f;
                rf.set(x, y, x + 1.7f, y + 1.8f);
                c.drawRoundRect(rf, 0.3f, 0.3f, ip);
            }
        fill(c, 0xFFF0E6C8);
        c.drawRect(-5f, -1.5f, 5f, -1.0f, ip);
        fill(c, 0xFF141416);
        c.drawCircle(-2.8f, 3.6f, 1.3f, ip);
        c.drawCircle(2.8f, 3.6f, 1.3f, ip);
        fill(c, 0xFFB8BCC4);
        c.drawCircle(-2.8f, 3.6f, 0.5f, ip);
        c.drawCircle(2.8f, 3.6f, 0.5f, ip);
    }

    private static void guard(Canvas c, float t) {
        fill(c, 0xFFC8141E);                                         // tunic
        rf.set(-2.6f, 1.2f, 2.6f, 5.2f);
        c.drawRoundRect(rf, 1.2f, 1.2f, ip);
        fill(c, 0xFFF2C24A);
        c.drawCircle(0f, 2.4f, 0.32f, ip);
        c.drawCircle(0f, 3.6f, 0.32f, ip);
        fill(c, 0xFFF8D2B4);                                         // face
        c.drawCircle(0f, 0.2f, 1.7f, ip);
        fill(c, 0xFF141416);
        c.drawCircle(-0.6f, 0.4f, 0.22f, ip);
        c.drawCircle(0.6f, 0.4f, 0.22f, ip);
        fill(c, 0xFF0E0D10);                                         // the tall bearskin
        c.drawOval(-2.2f, -5.4f, 2.2f, 0.0f, ip);
        fill(c, 0x30FFFFFF);
        c.drawOval(-1.4f, -4.8f, -0.4f, -2.2f, ip);
        fill(c, 0xFFF2C24A);                                         // chin strap
        ip.setStyle(Paint.Style.STROKE);
        ip.setStrokeWidth(0.35f);
        c.drawArc(-1.7f, -1.4f, 1.7f, 1.9f, 20f, 140f, false, ip);
    }

    private static void doll(Canvas c, float t) {
        c.rotate(7f * (float) Math.sin(t * 3f), 0f, 4.5f);
        fill(c, 0xFFD81A20);
        c.drawOval(-3.8f, -1.2f, 3.8f, 5.0f, ip);
        c.drawCircle(0f, -2.4f, 2.7f, ip);
        fill(c, 0xFFF2C24A);
        c.drawCircle(0f, -2.2f, 2.0f, ip);
        fill(c, 0xFFFCE0C8);
        c.drawCircle(0f, -2.2f, 1.7f, ip);
        fill(c, 0xFF1A1414);
        c.drawCircle(-0.6f, -2.4f, 0.22f, ip);
        c.drawCircle(0.6f, -2.4f, 0.22f, ip);
        fill(c, 0xFFFF8A8A);
        c.drawCircle(-1.0f, -1.7f, 0.35f, ip);
        c.drawCircle(1.0f, -1.7f, 0.35f, ip);
        fill(c, 0xFFFFF4E0);                                         // apron and its flower
        c.drawOval(-2.2f, 0.6f, 2.2f, 4.6f, ip);
        fill(c, 0xFFE0303A);
        c.drawCircle(0f, 2.5f, 1.0f, ip);
        fill(c, 0xFFF2C24A);
        c.drawCircle(0f, 2.5f, 0.4f, ip);
    }

    private static void lotus(Canvas c, float t) {
        float open = 0.85f + 0.15f * (float) Math.sin(t * 2f);
        int[] cols = {0xFFF7A9C2, 0xFFEE7FA4, 0xFFF7A9C2, 0xFFEE7FA4, 0xFFF9C6D6};
        float[] ang = {-62f, 62f, -32f, 32f, 0f};
        for (int i = 0; i < 5; i++) {
            c.save();
            c.rotate(ang[i] * open, 0f, 3.6f);
            fill(c, cols[i]);
            path.reset();
            path.moveTo(0f, 3.6f);
            path.cubicTo(-2.4f, 1.6f, -1.4f, -2.6f, 0f, -4.4f);
            path.cubicTo(1.4f, -2.6f, 2.4f, 1.6f, 0f, 3.6f);
            c.drawPath(path, ip);
            fill(c, 0x40FFFFFF);
            c.drawOval(-0.4f, -2.8f, 0.3f, 1.2f, ip);
            c.restore();
        }
        fill(c, 0xFF2E8B45);
        c.drawOval(-4.6f, 3.4f, 4.6f, 4.8f, ip);
    }

    /** Top and bottom colours for the chat skyline, mid tones that read on dark and light chats. */
    public static int[] skyColours(int style) {
        if (MusicArt.is(style)) return MusicArt.skyColours(style);
        switch (style - FIRST) {
            case JORDAN: return new int[]{0xFFD08A72, 0xFFA8503E};      // rose sandstone
            case PALESTINE: return new int[]{0xFFE2B23C, 0xFF2F6FD0};   // a gold dome over blue tiles
            case FRANCE: return new int[]{0xFF9A7050, 0xFF1A55C8};
            case UK: return new int[]{0xFFC9A46A, 0xFFD81E22};
            case ENGLAND: return new int[]{0xFF2A2A30, 0xFFD0141E};
            case RUSSIA: return new int[]{0xFF2E9A5E, 0xFFE01A1E};
            default: return new int[]{0xFFC8C4D8, 0xFFF5901E};           // marble, then saffron
        }
    }

    // ---- the chat background's skyline ----------------------------------------------------------

    /**
     * The country's landmark as one filled outline, {@code w} wide and {@code h} tall with its base at
     * y = 0 (it goes up into negative y), centred on x = 0.
     */
    public static Path landmark(int style, float w, float h) {
        if (MusicArt.is(style)) return MusicArt.landmark(style, w, h);
        Path out = new Path();
        float u = Math.min(w / 40f, h / 30f);                         // a 40 x 30 box
        switch (style - FIRST) {
            case JORDAN: {                                            // Petra's Treasury
                rect(out, u, -9.4f, 0f, 9.4f, 12f);
                tri(out, u, 0f, 12f, 6.6f, 3f);
                rect(out, u, -2.5f, 15.2f, 2.5f, 24f);
                tri(out, u, 0f, 24f, 3f, 2.4f);
                circle(out, u, 0f, 27.2f, 0.9f);
                for (int s = -1; s <= 1; s += 2) {
                    rect(out, u, s * 6.9f - 2.4f, 15f, s * 6.9f + 2.4f, 22.2f);
                    tri(out, u, s * 6.9f, 22.2f, 2.6f, 1.8f);
                }
                break;
            }
            case PALESTINE: {                                         // the Dome of the Rock
                rect(out, u, -11f, 0f, 11f, 9f);
                rect(out, u, -11.6f, 9f, 11.6f, 10f);
                rect(out, u, -6.2f, 10f, 6.2f, 13f);
                half(out, u, 0f, 13f, 6.6f, 8.0f);
                rect(out, u, -0.35f, 20.5f, 0.35f, 24.5f);
                circle(out, u, 0f, 22f, 0.8f);
                break;
            }
            case FRANCE: {                                            // the Eiffel Tower
                Path p = new Path();
                p.moveTo(-0.5f * u, -29f * u);
                p.lineTo(0.5f * u, -29f * u);
                p.quadTo(1.6f * u, -8f * u, 9f * u, 0f);
                p.lineTo(5f * u, 0f);
                p.quadTo(0f, -7f * u, -5f * u, 0f);
                p.lineTo(-9f * u, 0f);
                p.quadTo(-1.6f * u, -8f * u, -0.5f * u, -29f * u);
                p.close();
                out.op(p, Path.Op.UNION);
                rect(out, u, -4.6f, 7.4f, 4.6f, 8.6f);
                rect(out, u, -2.4f, 15.4f, 2.4f, 16.2f);
                break;
            }
            case UK: {                                                // Big Ben, with a bus going by
                rect(out, u, 8f, 0f, 12f, 20f);
                rect(out, u, 7.4f, 20f, 12.6f, 25f);
                tri(out, u, 10f, 25f, 2.6f, 5.5f);
                rect(out, u, -16f, 0.8f, 0f, 10f);
                circle(out, u, -12.5f, 0.9f, 1.6f);
                circle(out, u, -3.5f, 0.9f, 1.6f);
                rect(out, u, -19.5f, 0f, -16.8f, 7.2f);
                break;
            }
            case ENGLAND: {                                           // guards at their sentry boxes
                for (int s = -1; s <= 1; s += 2) {
                    float x = s * 9f;
                    rect(out, u, x - 3.2f, 0f, x + 3.2f, 14f);
                    tri(out, u, x, 14f, 3.8f, 3f);
                    rect(out, u, x + s * 5.6f - 1.1f, 0f, x + s * 5.6f + 1.1f, 9.5f);
                    oval(out, u, x + s * 5.6f, 12.4f, 1.3f, 2.6f);
                }
                rect(out, u, -1.4f, 0f, 1.4f, 9.5f);
                oval(out, u, 0f, 12.4f, 1.6f, 2.9f);
                break;
            }
            case RUSSIA: {                                            // St Basil's
                float[] x = {-14f, -8.5f, 0f, 8.5f, 14f}, top = {10f, 14f, 18f, 15f, 11f}, r = {1.8f, 2.5f, 3.3f, 2.5f, 1.8f};
                for (int i = 0; i < 5; i++) {
                    rect(out, u, x[i] - r[i] * 0.75f, 0f, x[i] + r[i] * 0.75f, top[i]);
                    onion(out, u, x[i], top[i] + r[i] * 0.8f, r[i]);
                }
                break;
            }
            default: {                                                // the Taj Mahal
                rect(out, u, -15f, 0f, 15f, 2f);
                rect(out, u, -7.8f, 2f, 7.8f, 13f);
                rect(out, u, -3.6f, 13f, 3.6f, 15f);
                onion(out, u, 0f, 17f, 4.4f);
                for (int s = -1; s <= 1; s += 2) {
                    onion(out, u, s * 5.4f, 15f, 1.2f);
                    rect(out, u, s * 13f - 0.9f, 2f, s * 13f + 0.9f, 18f);
                    onion(out, u, s * 13f, 18.5f, 0.95f);
                }
            }
        }
        return out;
    }

    private static final Path tmp = new Path();

    static void rect(Path out, float u, float l, float b, float r, float t) {
        tmp.reset();
        tmp.addRect(l * u, -t * u, r * u, -b * u, Path.Direction.CW);
        out.op(tmp, Path.Op.UNION);
    }

    static void circle(Path out, float u, float x, float y, float r) {
        tmp.reset();
        tmp.addCircle(x * u, -y * u, r * u, Path.Direction.CW);
        out.op(tmp, Path.Op.UNION);
    }

    static void oval(Path out, float u, float x, float y, float rx, float ry) {
        tmp.reset();
        tmp.addOval(new RectF((x - rx) * u, -(y + ry) * u, (x + rx) * u, -(y - ry) * u), Path.Direction.CW);
        out.op(tmp, Path.Op.UNION);
    }

    /** A triangle with its base centred on (x, y), half width hw, height h. */
    static void tri(Path out, float u, float x, float y, float hw, float h) {
        tmp.reset();
        tmp.moveTo((x - hw) * u, -y * u);
        tmp.lineTo(x * u, -(y + h) * u);
        tmp.lineTo((x + hw) * u, -y * u);
        tmp.close();
        out.op(tmp, Path.Op.UNION);
    }

    /** The top half of an ellipse sitting on (x, y). */
    static void half(Path out, float u, float x, float y, float rx, float ry) {
        tmp.reset();
        tmp.addArc(new RectF((x - rx) * u, -(y + ry) * u, (x + rx) * u, -(y - ry) * u), 180f, 180f);
        tmp.close();
        out.op(tmp, Path.Op.UNION);
    }

    /** An onion dome with its widest point at (x, y). */
    private static void onion(Path out, float u, float x, float y, float r) {
        tmp.reset();
        tmp.moveTo((x - r * 0.7f) * u, -(y - r * 0.7f) * u);
        tmp.cubicTo((x - r * 1.45f) * u, -(y + r * 0.3f) * u, (x - r * 0.2f) * u, -(y + r * 1.1f) * u, x * u, -(y + r * 2.0f) * u);
        tmp.cubicTo((x + r * 0.2f) * u, -(y + r * 1.1f) * u, (x + r * 1.45f) * u, -(y + r * 0.3f) * u, (x + r * 0.7f) * u, -(y - r * 0.7f) * u);
        tmp.close();
        out.op(tmp, Path.Op.UNION);
    }
}
