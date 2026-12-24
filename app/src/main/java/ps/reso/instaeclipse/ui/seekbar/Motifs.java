package ps.reso.instaeclipse.ui.seekbar;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.SparseArray;

/**
 * Each character's own little things (the duck's feathers, ducklings and quack bubble, the cat's paw
 * prints and yarn, the koi's bubbles, a flag for a country...), drawn as lit stickers: a soft shadow,
 * a dark outline, a body shaded from a key light top left and a sharp highlight. The like burst, the
 * typing dots, the story bar tip and pull to refresh use them so every effect is about its character.
 * Shapes are paths in unit space (radius about 1), built once.
 */
public final class Motifs {

    private Motifs() {}

    static final int FEATHER = 0, DUCKLING = 1, QUACK = 2, PAW = 3, YARN = 4, FISHBONE = 5, SAKURA = 6, SPARKLE = 7,
            STAR = 8, SHELL = 9, LEAF = 10, DROP = 11, HEART = 12, BUBBLE = 13, PIXEL = 14, COIN = 15, FLAME = 16,
            PLANET = 17, FISH = 18, SNOW = 19, PULSE = 20, COMET = 21, BUTTON = 22, STITCH = 23, SPIDER = 24, WEB = 25,
            GHOST = 26, TAG = 27, BOLT = 28, FLAG = 29, STAR7 = 30, MELON = 31, ROSE = 32, FLOWER = 33, SHURIKEN = 34,
            STARFISH = 35, NOTE = 36, PLANE = 37, WHEEL = 38, PICK = 39, MOON = 40, CROWN = 41, KINDS = 42;

    private static final int INK = 0xFF1A1418;

    // Per design: its motifs and the colour of each (index = design id). Countries add their flag.
    private static final int[][] SET = new int[SeekBarArt.COUNT + 1][];
    private static final int[][] COL = new int[SeekBarArt.COUNT + 1][];

    private static void set(int style, int[] m, int[] c) {
        SET[style] = m;
        COL[style] = c;
    }

    static {
        set(1, new int[]{FEATHER, DUCKLING, QUACK}, new int[]{0xFFFFE070, 0xFFFFC21A, 0xFFFFFFFF});
        set(2, new int[]{PAW, YARN, FISHBONE}, new int[]{0xFFFF8FB0, 0xFFFF6B8A, 0xFFDCE6EE});
        set(3, new int[]{SAKURA, SPARKLE, STAR}, new int[]{0xFFFFB7D5, 0xFFFFF2A0, 0xFFFFC23C});
        set(4, new int[]{SHELL, LEAF, DROP}, new int[]{0xFFD98A4A, 0xFF6CC36A, 0xFFA8E4F5});
        set(5, new int[]{HEART, STAR, SPARKLE}, new int[]{0xFFFF6B8A, 0xFFFFD36B, 0xFFFFE6F0});
        set(6, new int[]{BUBBLE, SPARKLE, DROP}, new int[]{0xFFB9E6FF, 0xFFFFFFFF, 0xFFD8F2FF});
        set(7, new int[]{PIXEL, COIN, STAR}, new int[]{0xFFFF4D6A, 0xFFFFD23A, 0xFF2FE0B0});
        set(8, new int[]{FLAME, STAR, PLANET}, new int[]{0xFFFF7A2E, 0xFFFFE070, 0xFF8FB8FF});
        set(9, new int[]{FISH, BUBBLE, SAKURA}, new int[]{0xFFFF7A3D, 0xFFCFEFFF, 0xFFFFC2D4});
        set(10, new int[]{SPARKLE, SNOW, STAR}, new int[]{0xFF3DDBB4, 0xFFB07CFF, 0xFF9AF0FF});
        set(11, new int[]{HEART, PULSE, HEART}, new int[]{0xFFE0303E, 0xFFFF5A6A, 0xFFFF8A9A});
        set(12, new int[]{COMET, STAR, SPARKLE}, new int[]{0xFF8FD3FF, 0xFFFFFFFF, 0xFFFFE9A8});
        set(13, new int[]{BUTTON, STITCH, HEART}, new int[]{0xFFE0303E, 0xFFFFE0B0, 0xFFFF6B7A});
        set(14, new int[]{SPIDER, WEB, DROP}, new int[]{0xFF2A2430, 0xFFE8E8EE, 0xFFBFE9FF});
        set(15, new int[]{DROP, BUBBLE, DROP}, new int[]{0xFF2A1840, 0xFF6A3BA8, 0xFF141018});
        set(16, new int[]{SAKURA, SPARKLE, SAKURA}, new int[]{0xFFFFB0C4, 0xFFE8F2F8, 0xFFE8283C});
        set(17, new int[]{GHOST, MOON, SPARKLE}, new int[]{0xFFE8E6F2, 0xFFFFE6A0, 0xFFC8102E});
        set(18, new int[]{TAG, STAR, TAG}, new int[]{0xFFFF4FA3, 0xFFFFE070, 0xFF6EC8FF});
        set(19, new int[]{BOLT, SPARKLE, BOLT}, new int[]{0xFF35E06A, 0xFFFFF23A, 0xFFB6FF6A});
        set(21, new int[]{FLAG, STAR7, HEART}, new int[]{0, 0xFFFAFAF8, 0xFFCE1126});
        set(22, new int[]{MELON, LEAF, FLAG}, new int[]{0, 0xFF6E8A4A, 0});
        set(23, new int[]{FLAG, STAR, HEART}, new int[]{0, 0xFFFFD86B, 0xFF003EA0});
        set(24, new int[]{FLAG, CROWN, HEART}, new int[]{0, 0xFFFFC83A, 0xFFC8102E});
        set(25, new int[]{FLAG, ROSE, CROWN}, new int[]{0, 0xFFE0262E, 0xFFFFC83A});
        set(26, new int[]{FLAG, SNOW, STAR}, new int[]{0, 0xFFDDEEFF, 0xFFFFD23A});
        set(27, new int[]{FLAG, FLOWER, FLAME}, new int[]{0, 0xFFFF9933, 0xFFFFC23A});
        set(28, new int[]{SHURIKEN, LEAF, SHURIKEN}, new int[]{0xFF9AA4AE, 0xFF8BC34A, 0xFF5E6872});
        set(29, new int[]{STARFISH, BUBBLE, SHELL}, new int[]{0xFFFF6B6B, 0xFFCFEFFF, 0xFFFFC2A0});
        set(38, new int[]{NOTE, STAR, NOTE}, new int[]{0xFFFF7A3C, 0xFFFFD23A, 0xFFFF4A3C});
        set(39, new int[]{DROP, BOLT, NOTE}, new int[]{0xFF9FC4FF, 0xFFFFE04A, 0xFFE8EAF0});
        set(40, new int[]{PLANET, STAR, COMET}, new int[]{0xFFB07CFF, 0xFFFFF2A0, 0xFF8FD3FF});
        set(41, new int[]{PLANE, HEART, BUBBLE}, new int[]{0xFFFAFAF8, 0xFFFF7A9A, 0xFFFFE9B0});
        set(42, new int[]{WHEEL, NOTE, STAR}, new int[]{0xFFE8C04A, 0xFFFF7A5C, 0xFFFFD23A});
        set(43, new int[]{PICK, PAW, NOTE}, new int[]{0xFFE0303A, 0xFFE8C27A, 0xFFFFD23A});
        set(44, new int[]{ROSE, SAKURA, MOON}, new int[]{0xFF8A0F24, 0xFFB0122E, 0xFFE8E6F2});
        set(45, new int[]{FEATHER, FLAME, SPARKLE}, new int[]{0xFFFF6A1F, 0xFFFFC43A, 0xFFFFE9A8});
    }

    /** Whether a design has its own motifs. */
    public static boolean has(int style) {
        return style > 0 && style < SET.length && SET[style] != null;
    }

    /** How many motifs a design has. */
    public static int count(int style) {
        return has(style) ? SET[style].length : 0;
    }

    public static int kind(int style, int i) {
        int[] s = SET[style];
        return s[Math.floorMod(i, s.length)];
    }

    public static int color(int style, int i) {
        int[] s = COL[style];
        return s[Math.floorMod(i, s.length)];
    }

    /** Draws motif i of a design. */
    public static void draw(Canvas c, Paint p, int style, int i, float x, float y, float r, float deg, float alpha, boolean flat) {
        if (!has(style)) return;
        drawKind(c, p, kind(style, i), color(style, i), style, x, y, r, deg, alpha, flat);
    }

    // ---- shapes --------------------------------------------------------------------------------

    private static final Path[] PATHS = new Path[KINDS];
    private static final RectF RF = new RectF();

    private static Path star(int n, float ro, float ri, float turn) {
        Path s = new Path();
        for (int i = 0; i < n * 2; i++) {
            double a = Math.PI * i / n - Math.PI / 2 + turn;
            float r = i % 2 == 0 ? ro : ri;
            float x = (float) Math.cos(a) * r, y = (float) Math.sin(a) * r;
            if (i == 0) s.moveTo(x, y); else s.lineTo(x, y);
        }
        s.close();
        return s;
    }

    private static Path heart() {
        Path h = new Path();
        h.moveTo(0f, 0.95f);
        h.cubicTo(-0.25f, 0.7f, -1.05f, 0.25f, -1.0f, -0.3f);
        h.cubicTo(-0.95f, -0.85f, -0.25f, -1.0f, 0f, -0.45f);
        h.cubicTo(0.25f, -1.0f, 0.95f, -0.85f, 1.0f, -0.3f);
        h.cubicTo(1.05f, 0.25f, 0.25f, 0.7f, 0f, 0.95f);
        h.close();
        return h;
    }

    private static Path circle(float x, float y, float r) {
        Path q = new Path();
        q.addCircle(x, y, r, Path.Direction.CW);
        return q;
    }

    private static Path oval(float l, float t, float r, float b) {
        Path q = new Path();
        q.addOval(new RectF(l, t, r, b), Path.Direction.CW);
        return q;
    }

    private static Path union(Path a, Path b) {
        Path u = new Path(a);
        u.op(b, Path.Op.UNION);
        return u;
    }

    static {
        Path q;
        // feather: a curved vane
        q = new Path();
        q.moveTo(0.1f, -1.0f);
        q.cubicTo(0.75f, -0.55f, 0.55f, 0.45f, -0.15f, 0.95f);
        q.cubicTo(-0.55f, 0.35f, -0.55f, -0.5f, 0.1f, -1.0f);
        q.close();
        PATHS[FEATHER] = q;
        // duckling: body, head, tail tip
        q = union(oval(-0.95f, -0.15f, 0.75f, 0.85f), circle(0.25f, -0.4f, 0.48f));
        Path tail = new Path();
        tail.moveTo(-0.7f, 0.15f);
        tail.lineTo(-1.05f, -0.2f);
        tail.lineTo(-0.55f, 0.0f);
        tail.close();
        PATHS[DUCKLING] = union(q, tail);
        // quack bubble: a round speech bubble with a tail
        q = oval(-1.0f, -0.8f, 1.0f, 0.55f);
        Path t2 = new Path();
        t2.moveTo(-0.45f, 0.35f);
        t2.lineTo(-0.7f, 0.95f);
        t2.lineTo(-0.05f, 0.45f);
        t2.close();
        PATHS[QUACK] = union(q, t2);
        // paw print
        q = oval(-0.55f, -0.05f, 0.55f, 0.85f);
        q.addCircle(-0.72f, -0.3f, 0.22f, Path.Direction.CW);
        q.addCircle(-0.28f, -0.68f, 0.24f, Path.Direction.CW);
        q.addCircle(0.28f, -0.68f, 0.24f, Path.Direction.CW);
        q.addCircle(0.72f, -0.3f, 0.22f, Path.Direction.CW);
        PATHS[PAW] = q;
        PATHS[YARN] = circle(0f, 0f, 0.9f);
        // fish bone: head, spine, tail
        q = oval(0.35f, -0.4f, 1.0f, 0.4f);
        q.addRect(-0.75f, -0.08f, 0.45f, 0.08f, Path.Direction.CW);
        for (int i = 0; i < 3; i++) q.addRect(-0.5f + i * 0.35f, -0.45f, -0.38f + i * 0.35f, 0.45f, Path.Direction.CW);
        Path ft = new Path();
        ft.moveTo(-0.65f, 0f);
        ft.lineTo(-1.05f, -0.45f);
        ft.lineTo(-1.05f, 0.45f);
        ft.close();
        q.addPath(ft);
        PATHS[FISHBONE] = q;
        // sakura petal: notched teardrop
        q = new Path();
        q.moveTo(0f, 1.0f);
        q.cubicTo(-0.9f, 0.4f, -0.75f, -0.8f, -0.25f, -0.95f);
        q.lineTo(0f, -0.7f);
        q.lineTo(0.25f, -0.95f);
        q.cubicTo(0.75f, -0.8f, 0.9f, 0.4f, 0f, 1.0f);
        q.close();
        PATHS[SAKURA] = q;
        // four point sparkle
        q = new Path();
        q.moveTo(0f, -1.0f);
        q.quadTo(0.12f, -0.12f, 1.0f, 0f);
        q.quadTo(0.12f, 0.12f, 0f, 1.0f);
        q.quadTo(-0.12f, 0.12f, -1.0f, 0f);
        q.quadTo(-0.12f, -0.12f, 0f, -1.0f);
        q.close();
        PATHS[SPARKLE] = q;
        PATHS[STAR] = star(5, 1.0f, 0.45f, 0f);
        PATHS[STAR7] = star(7, 1.0f, 0.5f, 0f);
        PATHS[SHELL] = union(circle(0.1f, -0.1f, 0.8f), oval(-1.0f, 0.35f, 1.0f, 0.85f));
        // leaf (olive)
        q = new Path();
        q.moveTo(-1.0f, 0.1f);
        q.cubicTo(-0.4f, -0.6f, 0.5f, -0.55f, 1.0f, -0.05f);
        q.cubicTo(0.45f, 0.5f, -0.4f, 0.55f, -1.0f, 0.1f);
        q.close();
        PATHS[LEAF] = q;
        // drop
        q = new Path();
        q.moveTo(0f, -1.0f);
        q.cubicTo(0.35f, -0.45f, 0.75f, 0.0f, 0.75f, 0.35f);
        q.cubicTo(0.75f, 0.8f, 0.4f, 1.0f, 0f, 1.0f);
        q.cubicTo(-0.4f, 1.0f, -0.75f, 0.8f, -0.75f, 0.35f);
        q.cubicTo(-0.75f, 0.0f, -0.35f, -0.45f, 0f, -1.0f);
        q.close();
        PATHS[DROP] = q;
        PATHS[HEART] = heart();
        PATHS[BUBBLE] = circle(0f, 0f, 0.9f);
        // pixel heart on a 7x6 grid
        q = new Path();
        String[] g = {".XX.XX.", "XXXXXXX", "XXXXXXX", ".XXXXX.", "..XXX..", "...X..."};
        for (int y = 0; y < g.length; y++)
            for (int x = 0; x < 7; x++)
                if (g[y].charAt(x) == 'X') q.addRect(-1f + x * 0.2857f, -0.86f + y * 0.2857f, -1f + (x + 1) * 0.2857f + 0.01f, -0.86f + (y + 1) * 0.2857f + 0.01f, Path.Direction.CW);
        q.op(new Path(), Path.Op.UNION);
        PATHS[PIXEL] = q;
        PATHS[COIN] = oval(-0.75f, -0.95f, 0.75f, 0.95f);
        // flame
        q = new Path();
        q.moveTo(0f, -1.0f);
        q.cubicTo(0.3f, -0.5f, 0.85f, -0.2f, 0.75f, 0.35f);
        q.cubicTo(0.7f, 0.8f, 0.35f, 1.0f, 0f, 1.0f);
        q.cubicTo(-0.35f, 1.0f, -0.75f, 0.8f, -0.75f, 0.35f);
        q.cubicTo(-0.75f, -0.05f, -0.4f, -0.2f, -0.3f, -0.55f);
        q.cubicTo(-0.15f, -0.35f, -0.05f, -0.45f, 0f, -1.0f);
        q.close();
        PATHS[FLAME] = q;
        PATHS[PLANET] = circle(0f, 0f, 0.62f);
        // little fish
        q = oval(-0.6f, -0.5f, 0.85f, 0.5f);
        Path tl = new Path();
        tl.moveTo(-0.45f, 0f);
        tl.lineTo(-1.05f, -0.5f);
        tl.lineTo(-0.9f, 0f);
        tl.lineTo(-1.05f, 0.5f);
        tl.close();
        PATHS[FISH] = union(q, tl);
        PATHS[SNOW] = star(6, 1.0f, 0.3f, 0f);
        PATHS[PULSE] = null;
        // comet: head with a tapering tail (tail to the upper left)
        q = new Path();
        q.addCircle(0.45f, 0.45f, 0.5f, Path.Direction.CW);
        Path ct = new Path();
        ct.moveTo(0.1f, 0.85f);
        ct.lineTo(-1.0f, -1.0f);
        ct.lineTo(0.85f, 0.1f);
        ct.close();
        PATHS[COMET] = union(q, ct);
        PATHS[BUTTON] = circle(0f, 0f, 0.9f);
        // stitch: a cross
        q = new Path();
        q.addRect(-0.9f, -0.2f, 0.9f, 0.2f, Path.Direction.CW);
        q.addRect(-0.2f, -0.9f, 0.2f, 0.9f, Path.Direction.CW);
        Path st = new Path(q);
        st.op(new Path(), Path.Op.UNION);
        android.graphics.Matrix mx = new android.graphics.Matrix();
        mx.setRotate(45f);
        st.transform(mx);
        PATHS[STITCH] = st;
        PATHS[SPIDER] = union(circle(0f, 0.2f, 0.5f), circle(0f, -0.45f, 0.3f));
        PATHS[WEB] = null;
        // ghost
        q = new Path();
        q.moveTo(-0.8f, 0.9f);
        q.lineTo(-0.8f, -0.1f);
        q.cubicTo(-0.8f, -1.15f, 0.8f, -1.15f, 0.8f, -0.1f);
        q.lineTo(0.8f, 0.9f);
        q.lineTo(0.4f, 0.65f);
        q.lineTo(0f, 0.9f);
        q.lineTo(-0.4f, 0.65f);
        q.close();
        PATHS[GHOST] = q;
        // tag label
        q = new Path();
        q.addRoundRect(new RectF(-1.0f, -0.55f, 1.0f, 0.55f), 0.35f, 0.35f, Path.Direction.CW);
        PATHS[TAG] = q;
        // lightning bolt
        q = new Path();
        q.moveTo(0.25f, -1.0f);
        q.lineTo(-0.55f, 0.15f);
        q.lineTo(-0.05f, 0.15f);
        q.lineTo(-0.3f, 1.0f);
        q.lineTo(0.6f, -0.25f);
        q.lineTo(0.08f, -0.25f);
        q.close();
        PATHS[BOLT] = q;
        // flag on a little wave
        q = new Path();
        q.moveTo(-1.0f, -0.65f);
        q.cubicTo(-0.4f, -0.9f, 0.3f, -0.45f, 1.0f, -0.65f);
        q.lineTo(1.0f, 0.55f);
        q.cubicTo(0.3f, 0.75f, -0.4f, 0.3f, -1.0f, 0.55f);
        q.close();
        PATHS[FLAG] = q;
        // watermelon slice: half disc, rind down
        q = new Path();
        q.addArc(new RectF(-1.0f, -1.2f, 1.0f, 0.8f), 0f, 180f);
        q.close();
        PATHS[MELON] = q;
        // rose: a round bloom of petals
        q = circle(0f, -0.1f, 0.7f);
        for (int i = 0; i < 5; i++) {
            double a = i * Math.PI * 2 / 5;
            q.addCircle((float) Math.cos(a) * 0.45f, -0.1f + (float) Math.sin(a) * 0.45f, 0.42f, Path.Direction.CW);
        }
        q.op(new Path(), Path.Op.UNION);
        PATHS[ROSE] = q;
        // flower (marigold): many round petals
        q = new Path();
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            q.addCircle((float) Math.cos(a) * 0.58f, (float) Math.sin(a) * 0.58f, 0.38f, Path.Direction.CW);
        }
        q.addCircle(0f, 0f, 0.55f, Path.Direction.CW);
        q.op(new Path(), Path.Op.UNION);
        PATHS[FLOWER] = q;
        q = star(4, 1.0f, 0.32f, (float) (Math.PI / 4));
        q.op(circle(0f, 0f, 0.18f), Path.Op.DIFFERENCE);
        PATHS[SHURIKEN] = q;
        // starfish: five round arms
        q = new Path();
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * i / 5 - Math.PI / 2;
            float r = i % 2 == 0 ? 1.0f : 0.45f;
            float x = (float) Math.cos(a) * r, y = (float) Math.sin(a) * r;
            if (i == 0) q.moveTo(x, y); else q.quadTo((float) Math.cos(a - Math.PI / 10) * 0.75f, (float) Math.sin(a - Math.PI / 10) * 0.75f, x, y);
        }
        q.close();
        PATHS[STARFISH] = q;
        // music note: head and stem with a flag
        q = oval(-0.85f, 0.3f, 0.1f, 1.0f);
        q.addRect(-0.05f, -1.0f, 0.12f, 0.65f, Path.Direction.CW);
        Path nf = new Path();
        nf.moveTo(0.05f, -1.0f);
        nf.cubicTo(0.5f, -0.75f, 0.95f, -0.55f, 0.6f, 0.05f);
        nf.cubicTo(0.7f, -0.4f, 0.4f, -0.55f, 0.05f, -0.55f);
        nf.close();
        q.addPath(nf);
        q.op(new Path(), Path.Op.UNION);
        PATHS[NOTE] = q;
        // paper plane
        q = new Path();
        q.moveTo(1.0f, -0.6f);
        q.lineTo(-1.0f, 0.0f);
        q.lineTo(-0.2f, 0.2f);
        q.lineTo(0.0f, 0.85f);
        q.lineTo(0.25f, 0.3f);
        q.close();
        PATHS[PLANE] = q;
        PATHS[WHEEL] = circle(0f, 0f, 0.92f);
        // guitar pick
        q = new Path();
        q.moveTo(0f, 1.0f);
        q.cubicTo(-0.5f, 0.55f, -1.0f, -0.2f, -0.8f, -0.65f);
        q.cubicTo(-0.55f, -1.05f, 0.55f, -1.05f, 0.8f, -0.65f);
        q.cubicTo(1.0f, -0.2f, 0.5f, 0.55f, 0f, 1.0f);
        q.close();
        PATHS[PICK] = q;
        q = circle(0f, 0f, 0.9f);
        q.op(circle(0.45f, -0.3f, 0.75f), Path.Op.DIFFERENCE);
        PATHS[MOON] = q;
        // crown
        q = new Path();
        q.moveTo(-0.9f, 0.6f);
        q.lineTo(-1.0f, -0.55f);
        q.lineTo(-0.45f, -0.05f);
        q.lineTo(0f, -0.8f);
        q.lineTo(0.45f, -0.05f);
        q.lineTo(1.0f, -0.55f);
        q.lineTo(0.9f, 0.6f);
        q.close();
        PATHS[CROWN] = q;
    }

    // ---- drawing -------------------------------------------------------------------------------

    private static final SparseArray<RadialGradient> SHADES = new SparseArray<>();

    private static RadialGradient shade(int col) {
        RadialGradient g = SHADES.get(col);
        if (g == null) {
            g = new RadialGradient(-0.35f, -0.45f, 1.7f, new int[]{lighten(col, 0.5f), col, darken(col, 0.42f)},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP);
            SHADES.put(col, g);
        }
        return g;
    }

    static void drawKind(Canvas c, Paint p, int kind, int col, int style, float x, float y, float r, float deg, float alpha, boolean flat) {
        if (alpha <= 0.01f || r <= 0.2f) return;
        int a = Math.round(255 * Math.min(1f, alpha));
        int n = c.save();
        c.translate(x, y);
        if (deg != 0f) c.rotate(deg);
        c.scale(r, r);
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        if (kind == PULSE || kind == WEB) {
            lines(c, p, kind, col, a, flat);
            c.restoreToCount(n);
            return;
        }
        Path path = PATHS[kind];
        if (kind == FLAG && style >= 21 && style <= 27) col = StoryBarArt.flagColor(style, 1);
        if (kind == MELON) col = 0xFF2E9A44;
        if (!flat) {                                             // soft contact shadow
            c.save();
            c.translate(0.12f, 0.2f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Math.round(a * 0.28f) << 24);
            c.drawPath(path, p);
            c.restore();
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(0.24f);
        boolean darkBody = (((col >> 16) & 255) * 3 + ((col >> 8) & 255) * 6 + (col & 255)) < 600;
        p.setColor((Math.round(a * 0.85f) << 24) | (darkBody ? 0xB4AEC4 : INK & 0xFFFFFF));   // dark bodies get a light rim
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        if (flat) {
            p.setColor((a << 24) | (col & 0xFFFFFF));
        } else {
            p.setColor(0xFF000000);
            p.setAlpha(a);
            p.setShader(shade(col));
        }
        c.drawPath(path, p);
        p.setShader(null);
        detail(c, p, kind, col, style, a, flat);
        if (!flat && kind != FLAG && kind != MELON) {            // the sharp highlight
            c.save();
            c.clipPath(path);
            p.setColor((Math.round(a * 0.8f) << 24) | 0xFFFFFF);
            RF.set(-0.62f, -0.72f, -0.18f, -0.42f);
            c.drawOval(RF, p);
            c.restore();
        }
        c.restoreToCount(n);
    }

    private static void lines(Canvas c, Paint p, int kind, int col, int a, boolean flat) {
        p.setStyle(Paint.Style.STROKE);
        Path q = kind == PULSE ? PULSE_P : WEB_P;
        p.setStrokeWidth(kind == PULSE ? 0.42f : 0.2f);
        p.setColor((Math.round(a * 0.8f) << 24) | (INK & 0xFFFFFF));
        c.drawPath(q, p);
        p.setStrokeWidth(kind == PULSE ? 0.22f : 0.09f);
        p.setColor((a << 24) | (col & 0xFFFFFF));
        c.drawPath(q, p);
        if (!flat && kind == PULSE) {
            p.setStrokeWidth(0.08f);
            p.setColor((Math.round(a * 0.7f) << 24) | 0xFFFFFF);
            c.drawPath(q, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private static final Path SPINE = new Path(), PULSE_P = new Path(), WEB_P = new Path(), HOIST = new Path();

    static {
        HOIST.moveTo(-1.05f, -1f);
        HOIST.lineTo(-0.15f, -0.05f);
        HOIST.lineTo(-1.05f, 0.9f);
        HOIST.close();
        SPINE.moveTo(0.1f, -0.95f);
        SPINE.quadTo(0.1f, 0.2f, -0.3f, 1.15f);
        for (int k = 0; k < 2; k++) {
            Path q = k == 0 ? PULSE_P : WEB_P;
            int kind = k == 0 ? PULSE : WEB;
            if (kind == PULSE) {
                q.moveTo(-1.0f, 0.1f);
                q.lineTo(-0.45f, 0.1f);
                q.lineTo(-0.25f, -0.8f);
                q.lineTo(0.1f, 0.85f);
                q.lineTo(0.3f, -0.2f);
                q.lineTo(0.45f, 0.1f);
                q.lineTo(1.0f, 0.1f);
            } else {
                for (int i = 0; i < 6; i++) {
                    double t = i * Math.PI / 3;
                    q.moveTo(0f, 0f);
                    q.lineTo((float) Math.cos(t), (float) Math.sin(t));
                }
                for (float rr = 0.35f; rr < 1f; rr += 0.3f)
                    for (int i = 0; i <= 6; i++) {
                        double t = i * Math.PI / 3;
                        float px = (float) Math.cos(t) * rr, py = (float) Math.sin(t) * rr;
                        if (i == 0) q.moveTo(px, py); else q.lineTo(px, py);
                    }
            }
        }
    }

    private static void detail(Canvas c, Paint p, int kind, int col, int style, int a, boolean flat) {
        int ink = (a << 24) | (INK & 0xFFFFFF);
        switch (kind) {
            case FEATHER:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.08f);
                p.setColor((Math.round(a * 0.6f) << 24) | (darken(col, 0.45f) & 0xFFFFFF));
                c.drawPath(SPINE, p);
                for (int i = 0; i < 3; i++) {
                    float yy = -0.45f + i * 0.4f;
                    c.drawLine(0.08f, yy, 0.42f, yy - 0.25f, p);
                    c.drawLine(0.05f, yy + 0.1f, -0.3f, yy - 0.12f, p);
                }
                p.setStyle(Paint.Style.FILL);
                break;
            case DUCKLING:
                p.setColor((a << 24) | 0xFF8A2E);                        // bill
                RF.set(0.62f, -0.42f, 1.05f, -0.2f);
                c.drawOval(RF, p);
                p.setColor(ink);
                c.drawCircle(0.38f, -0.52f, 0.09f, p);
                p.setColor((Math.round(a * 0.35f) << 24) | (darken(col, 0.3f) & 0xFFFFFF));
                RF.set(-0.55f, 0.1f, 0.15f, 0.5f);                       // wing
                c.drawOval(RF, p);
                break;
            case QUACK:
                p.setColor(ink);
                for (int i = 0; i < 3; i++) c.drawCircle(-0.42f + i * 0.42f, -0.12f, 0.11f, p);
                break;
            case YARN:
            case BUTTON:
            case WHEEL:
            case COIN:
            case BUBBLE: {
                p.setStyle(Paint.Style.STROKE);
                if (kind == YARN) {
                    p.setStrokeWidth(0.1f);
                    p.setColor((Math.round(a * 0.75f) << 24) | (lighten(col, 0.55f) & 0xFFFFFF));
                    for (int i = -1; i <= 1; i++) {
                        RF.set(-0.9f + i * 0.25f, -0.9f, 0.9f + i * 0.25f, 0.9f);
                        c.drawArc(RF, 200f + i * 30f, 140f, false, p);
                    }
                } else if (kind == BUTTON) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(ink);
                    for (int i = 0; i < 4; i++) c.drawCircle(i % 2 == 0 ? -0.25f : 0.25f, i < 2 ? -0.25f : 0.25f, 0.12f, p);
                } else if (kind == WHEEL) {
                    p.setStrokeWidth(0.1f);
                    p.setColor(ink);
                    c.drawCircle(0f, 0f, 0.55f, p);
                    for (int i = 0; i < 6; i++) {
                        double t = i * Math.PI / 3;
                        c.drawLine(0f, 0f, (float) Math.cos(t) * 0.55f, (float) Math.sin(t) * 0.55f, p);
                    }
                } else if (kind == COIN) {
                    p.setStrokeWidth(0.1f);
                    p.setColor((Math.round(a * 0.6f) << 24) | (darken(col, 0.35f) & 0xFFFFFF));
                    RF.set(-0.45f, -0.65f, 0.45f, 0.65f);
                    c.drawOval(RF, p);
                } else {
                    p.setStrokeWidth(0.1f);
                    p.setColor((Math.round(a * 0.7f) << 24) | 0xFFFFFF);
                    RF.set(-0.65f, -0.65f, 0.65f, 0.65f);
                    c.drawArc(RF, 190f, 70f, false, p);
                }
                p.setStyle(Paint.Style.FILL);
                break;
            }
            case PLANET:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.16f);
                p.setColor((a << 24) | (lighten(col, 0.4f) & 0xFFFFFF));
                c.save();
                c.rotate(-20f);
                RF.set(-1.05f, -0.28f, 1.05f, 0.28f);
                c.drawArc(RF, -10f, 200f, false, p);
                c.restore();
                p.setStyle(Paint.Style.FILL);
                break;
            case FISH:
                p.setColor(ink);
                c.drawCircle(0.5f, -0.1f, 0.09f, p);
                p.setColor((Math.round(a * 0.8f) << 24) | 0xFFFFFF);
                RF.set(-0.2f, -0.45f, 0.25f, 0.0f);
                c.drawOval(RF, p);
                break;
            case SPIDER:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.09f);
                p.setColor(ink);
                for (int i = 0; i < 4; i++) {
                    float yy = -0.05f + i * 0.2f;
                    c.drawLine(-0.4f, yy, -0.95f, yy - 0.35f + i * 0.2f, p);
                    c.drawLine(0.4f, yy, 0.95f, yy - 0.35f + i * 0.2f, p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor((a << 24) | 0xFFFFFF);
                c.drawCircle(-0.1f, -0.5f, 0.07f, p);
                c.drawCircle(0.1f, -0.5f, 0.07f, p);
                break;
            case GHOST:
                p.setColor(ink);
                c.drawCircle(-0.28f, -0.2f, 0.12f, p);
                c.drawCircle(0.28f, -0.2f, 0.12f, p);
                break;
            case TAG:
                p.setColor(ink);
                c.drawCircle(-0.65f, 0f, 0.12f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.1f);
                p.setColor((Math.round(a * 0.7f) << 24) | 0xFFFFFF);
                c.drawLine(-0.3f, -0.15f, 0.65f, -0.15f, p);
                c.drawLine(-0.3f, 0.15f, 0.35f, 0.15f, p);
                p.setStyle(Paint.Style.FILL);
                break;
            case FLAG:
                if (style >= 21 && style <= 27) flagStripes(c, p, style, a);
                break;
            case MELON:
                p.setColor((a << 24) | 0xF4F2DC);
                RF.set(-0.82f, -1.02f, 0.82f, 0.62f);
                c.drawArc(RF, 0f, 180f, true, p);
                p.setColor((a << 24) | 0xE8303A);
                RF.set(-0.7f, -0.9f, 0.7f, 0.5f);
                c.drawArc(RF, 0f, 180f, true, p);
                p.setColor(ink);
                for (int i = 0; i < 3; i++) c.drawCircle(-0.3f + i * 0.3f, 0f + (i == 1 ? 0.15f : 0f), 0.06f, p);
                if (!flat) {
                    p.setColor((Math.round(a * 0.5f) << 24) | 0xFFFFFF);
                    RF.set(-0.5f, -0.25f, -0.1f, -0.1f);
                    c.drawOval(RF, p);
                }
                break;
            case LEAF:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.07f);
                p.setColor((Math.round(a * 0.5f) << 24) | (darken(col, 0.45f) & 0xFFFFFF));
                c.drawLine(-0.95f, 0.1f, 0.9f, -0.05f, p);
                p.setStyle(Paint.Style.FILL);
                break;
            case FLOWER:
            case ROSE:
                p.setColor((Math.round(a * 0.6f) << 24) | (darken(col, 0.35f) & 0xFFFFFF));
                c.drawCircle(0f, kind == ROSE ? -0.1f : 0f, 0.28f, p);
                break;
            case SHELL:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.09f);
                p.setColor((Math.round(a * 0.6f) << 24) | (darken(col, 0.45f) & 0xFFFFFF));
                RF.set(-0.45f, -0.55f, 0.45f, 0.35f);
                c.drawArc(RF, 180f, 270f, false, p);
                RF.set(-0.15f, -0.3f, 0.25f, 0.1f);
                c.drawArc(RF, 90f, 270f, false, p);
                p.setStyle(Paint.Style.FILL);
                break;
            case STARFISH:
                p.setColor((Math.round(a * 0.7f) << 24) | (lighten(col, 0.5f) & 0xFFFFFF));
                for (int i = 0; i < 5; i++) {
                    double t = Math.PI * 2 * i / 5 - Math.PI / 2;
                    c.drawCircle((float) Math.cos(t) * 0.5f, (float) Math.sin(t) * 0.5f, 0.07f, p);
                }
                break;
            case PICK:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.08f);
                p.setColor((Math.round(a * 0.5f) << 24) | 0xFFFFFF);
                c.drawCircle(0f, -0.2f, 0.32f, p);
                p.setStyle(Paint.Style.FILL);
                break;
            case CROWN:
                p.setColor((a << 24) | 0xE0303A);
                c.drawCircle(0f, 0.25f, 0.13f, p);
                p.setColor((a << 24) | 0x3A7BE0);
                c.drawCircle(-0.5f, 0.3f, 0.1f, p);
                c.drawCircle(0.5f, 0.3f, 0.1f, p);
                break;
            default:
                break;
        }
    }

    /** The flag's colours as stripes inside the flag path (UK and England get their crosses). */
    private static void flagStripes(Canvas c, Paint p, int style, int a) {
        c.save();
        c.clipPath(PATHS[FLAG]);
        if (style == 24 || style == 25) {
            boolean uk = style == 24;
            p.setColor((a << 24) | (uk ? 0x012169 : 0xFAFAF8));
            c.drawRect(-1.1f, -1f, 1.1f, 1f, p);
            p.setColor((a << 24) | 0xFAFAF8);
            if (uk) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.34f);
                c.drawLine(-1f, -0.8f, 1f, 0.7f, p);
                c.drawLine(-1f, 0.7f, 1f, -0.8f, p);
                p.setStrokeWidth(0.12f);
                p.setColor((a << 24) | 0xC8102E);
                c.drawLine(-1f, -0.8f, 1f, 0.7f, p);
                c.drawLine(-1f, 0.7f, 1f, -0.8f, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor((a << 24) | 0xFAFAF8);
                c.drawRect(-1.1f, -0.28f, 1.1f, 0.18f, p);
                c.drawRect(-0.24f, -1f, 0.24f, 1f, p);
            }
            p.setColor((a << 24) | 0xC8102E);
            c.drawRect(-1.1f, -0.18f, 1.1f, 0.08f, p);
            c.drawRect(-0.14f, -1f, 0.14f, 1f, p);
        } else if (style == 23) {
            for (int i = 0; i < 3; i++) {
                p.setColor((a << 24) | (StoryBarArt.flagColor(style, i) & 0xFFFFFF));
                c.drawRect(-1f + i * 0.667f, -1f, -1f + (i + 1) * 0.667f + 0.01f, 1f, p);
            }
        } else {
            for (int i = 0; i < 3; i++) {
                p.setColor((a << 24) | (StoryBarArt.flagColor(style, i) & 0xFFFFFF));
                c.drawRect(-1.1f, -0.9f + i * 0.5f, 1.1f, -0.9f + (i + 1) * 0.5f + 0.01f, p);
            }
            if (style == 21 || style == 22) {                    // the red triangle at the hoist
                p.setColor((a << 24) | 0xCE1126);
                c.drawPath(HOIST, p);
                if (style == 21) {
                    p.setColor((a << 24) | 0xFFFFFF);
                    c.drawCircle(-0.7f, -0.05f, 0.1f, p);
                }
            } else if (style == 27) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.06f);
                p.setColor((a << 24) | 0x000080);
                c.drawCircle(0f, -0.15f, 0.17f, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
        // a fold shading so it reads as cloth
        p.setColor(Math.round(a * 0.22f) << 24);
        c.drawRect(0.2f, -1f, 0.55f, 1f, p);
        p.setColor((Math.round(a * 0.25f) << 24) | 0xFFFFFF);
        c.drawRect(-0.5f, -1f, -0.25f, 1f, p);
        c.restore();
    }

    static int lighten(int c, float t) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return 0xFF000000 | (Math.round(r + (255 - r) * t) << 16) | (Math.round(g + (255 - g) * t) << 8) | Math.round(b + (255 - b) * t);
    }

    static int darken(int c, float t) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return 0xFF000000 | (Math.round(r * (1 - t)) << 16) | (Math.round(g * (1 - t)) << 8) | Math.round(b * (1 - t));
    }
}
