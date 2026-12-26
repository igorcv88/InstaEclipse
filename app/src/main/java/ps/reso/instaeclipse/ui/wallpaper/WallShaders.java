package ps.reso.instaeclipse.ui.wallpaper;

/**
 * Live chat wallpapers: small procedural AGSL programs (RuntimeShader, Android 13+) drawn full
 * screen behind a DM chat.
 *
 * The program uses the cosmetics catalog's shader contract (docs/COSMETICS-CATALOG.md):
 * {@code iResolution} (canvas size in pixels), {@code iTime} (seconds, below an hour) and
 * {@code iDark} (1 dark mode, 0 light mode); tilt moves the drawn layer instead of a uniform.
 * Only Aurora ships in the APK (the offline default); the other live wallpapers are catalog
 * items now ({@link #MOVED}). Sizes are relative to the canvas
 * height so a half resolution canvas looks the same. Each program is {@link #LIB} + its own body
 * and stays small: Android 13 refuses programs that unroll too large.
 *
 * {@link #palette} and {@link #luma} were measured from renders of the programs and give the
 * gradient shown on older Android and while loading, and the brightness used for the scrim.
 */
public final class WallShaders {

    private WallShaders() {}

    /** Stable ids, saved in the prefs: only ever append. */
    public static final String[] KEYS = {"aurora"};

    public static final String[] EN_NAMES = {"Aurora"};

    /**
     * Live wallpapers that moved to the cosmetics catalog (2026-12-23): old saved key, catalog id =
     * the key with a capital first letter. A choice of one of them is rewritten on start-up
     * (Cosmetics.migrate) and Aurora shows until it is downloaded.
     */
    static final String[] MOVED = {
            "liquid", "starfield", "rain", "waves", "bokeh", "nebula", "lava", "coderain", "snow", "fireflies", "geodrift", "silk", "caustics", "sunset", "sakura", "ink", "topo", "dunes", "meteors", "bubbles", "embers", "horizon", "northern",
    };

    /** The catalog id a moved live wallpaper key now has, or null. */
    public static String movedId(String key) {
        if (key == null) return null;
        for (String k : MOVED) if (k.equals(key)) return Character.toUpperCase(k.charAt(0)) + k.substring(1);
        return null;
    }

    static final String LIB = """
        uniform float2 iResolution;
        uniform float iTime;
        uniform float iDark;
        float h21(float2 p) { float3 q = fract(float3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
        float2 h22(float2 p) { float3 q = fract(float3(p.xyx) * float3(0.1031, 0.1030, 0.0973)); q += dot(q, q.yzx + 33.33); return fract((q.xx + q.yz) * q.zy); }
        float vn(float2 p) {
            float2 i = floor(p); float2 f = fract(p); float2 u = f * f * (3.0 - 2.0 * f);
            return mix(mix(h21(i), h21(i + float2(1.0, 0.0)), u.x), mix(h21(i + float2(0.0, 1.0)), h21(i + float2(1.0, 1.0)), u.x), u.y);
        }
        float fbm(float2 p) {
            float s = 0.0; float a = 0.5;
            for (float i = 0.0; i < 4.0; i += 1.0) { s += a * vn(p); p = float2(1.6 * p.x - 1.2 * p.y, 1.2 * p.x + 1.6 * p.y) + 7.3; a *= 0.5; }
            return s / 0.9375;
        }
        float3 LD(float3 l, float3 d) { return mix(l, d, iDark); }
        // Up is +y, the centre is 0, the height runs -0.5..0.5.
        float2 uvOf(float2 p) { return float2(p.x - 0.5 * iResolution.x, 0.5 * iResolution.y - p.y) / iResolution.y; }
        half4 outc(float3 c, float2 p) { c += (h21(p) - 0.5) / 255.0; return half4(half3(clamp(c, 0.0, 1.0)), 1.0); }
        """;

    // Soft curtains of light over a night sky; a pale dawn with mint veils in light mode.
    static final String AURORA = """
        half4 main(float2 p) {
            float2 uv = uvOf(p); float t = iTime; float y = uv.y + 0.5;
            float3 col = mix(LD(float3(0.97, 0.93, 0.88), float3(0.03, 0.06, 0.08)), LD(float3(0.80, 0.87, 0.94), float3(0.015, 0.03, 0.06)), y);
            float2 sq = uv * 70.0; float2 sid = floor(sq);
            float2 sf = fract(sq) - 0.5 - (h22(sid) - 0.5) * 0.6;
            col += iDark * step(0.88, h21(sid)) * smoothstep(0.14, 0.0, length(sf)) * 0.3 * y;
            for (float k = 0.0; k < 3.0; k += 1.0) {
                float x = uv.x * (1.0 + 0.3 * k) + k * 4.7;
                float base = -0.06 + 0.11 * k + 0.16 * (vn(float2(x * 1.3 + t * 0.02, k * 3.1)) - 0.5);
                float h = uv.y - base;
                float rays = 0.5 + 0.5 * vn(float2(x * 18.0 + t * 0.04, k * 7.3 + 1.0));
                float body = vn(float2(x * 2.4 - t * 0.03, k * 5.1 + 2.0));
                float a = smoothstep(-0.015, 0.02, h) * exp(-max(h, 0.0) * (6.0 + 2.0 * k)) * rays * (0.3 + 0.7 * body);
                float3 cc = mix(LD(float3(0.62, 0.88, 0.80), float3(0.14, 0.52, 0.40)), LD(float3(0.74, 0.82, 0.93), float3(0.08, 0.24, 0.38)), clamp(h * 5.0, 0.0, 1.0));
                col = mix(col, cc, a * 0.75);
            }
            return outc(col, p);
        }
        """;

    private static final String[] SRC = {AURORA};

    // measured from renders: top, middle, bottom colour and the average brightness
    private static final int[] PAL_DARK = {0xFF091821, 0xFF0C2225, 0xFF070E14};
    private static final int[] PAL_LIGHT = {0xFFCCDEEB, 0xFFD5E3E4, 0xFFF0EBE3};
    private static final float[] LUMA_DARK = {0.08f};
    private static final float[] LUMA_LIGHT = {0.89f};

    public static int count() { return KEYS.length; }

    public static String source(int i) { return LIB + SRC[i]; }

    public static int indexOf(String key) {
        if (key == null) return -1;
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return i;
        return -1;
    }

    /** Three ARGB colours top to bottom: a soft gradient for Android below 13 and while loading. */
    public static int[] palette(int i, boolean dark) {
        int[] a = dark ? PAL_DARK : PAL_LIGHT;
        if (i < 0 || 3 * i + 2 >= a.length) return dark ? new int[]{0xFF101318, 0xFF0C0F14, 0xFF080A0E} : new int[]{0xFFF4F2EE, 0xFFF0EEEA, 0xFFECEAE6};
        return new int[]{a[3 * i], a[3 * i + 1], a[3 * i + 2]};
    }

    /** Rough average brightness 0..1 of the look, for the readability scrim. */
    public static float luma(int i, boolean dark) {
        float[] a = dark ? LUMA_DARK : LUMA_LIGHT;
        if (i < 0 || i >= a.length) return dark ? 0.06f : 0.94f;
        return a[i];
    }
}
