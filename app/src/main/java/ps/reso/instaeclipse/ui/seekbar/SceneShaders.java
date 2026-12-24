package ps.reso.instaeclipse.ui.seekbar;

import androidx.annotation.Nullable;

/**
 * Each character's own story ring and chat background, as AGSL programs (Android 13 and up).
 * The art lives in ScenesA..ScenesD, one function per character; this file holds the shared
 * helpers and the main() around them.
 *
 * Ring: {@code float4 ring(float2 p)} gets the pixel relative to the ring centre in px and returns
 * a premultiplied colour. It is drawn on top of the avatar, so it may lean a little over the
 * avatar's edge (uA) and a little past the outer edge, but the photo must stay visible.
 * Every motion loops in 24 seconds.
 *
 * Chat: {@code float3 scene(float2 uv)} gets the pixel in width units (x 0..1, y 0..uH from the
 * top) and returns the scene colour. main() then calms it down behind the messages (auto scrim).
 * Every motion loops in 120 seconds.
 */
public final class SceneShaders {

    private SceneShaders() {}

    /** Ring loop and chat loop, in ms. */
    public static final long RING_LOOP = 24000, CHAT_LOOP = 120000;

    static final String COMMON = """
            const float PI = 3.14159265;
            const float TAU = 6.2831853;
            float hash(float n) { return fract(sin(n) * 43758.5453); }
            float hash2(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
            float2 rot(float2 p, float a) { float c = cos(a), s = sin(a); return float2(c * p.x - s * p.y, s * p.x + c * p.y); }
            float vnoise(float2 p) {
                float2 i = floor(p), f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float a = hash2(i), b = hash2(i + float2(1.0, 0.0)), c = hash2(i + float2(0.0, 1.0)), d = hash2(i + float2(1.0, 1.0));
                return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
            }
            float sdCircle(float2 p, float r) { return length(p) - r; }
            float sdBox(float2 p, float2 b) { float2 d = abs(p) - b; return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0); }
            float sdSeg(float2 p, float2 a, float2 b) {
                float2 pa = p - a, ba = b - a;
                float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
                return length(pa - ba * h);
            }
            float sdEllipse(float2 p, float2 r) { float k = length(p / r); return (k - 1.0) * min(r.x, r.y); }
            float smin(float a, float b, float k) { float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0); return mix(b, a, h) - k * h * (1.0 - h); }
            float4 over(float4 d, float3 c, float a) { return float4(c * a, a) + d * (1.0 - a); }
            """;

    /** Ring helpers. Units: s = stroke widths. */
    static final String RING_LIB = """
            uniform float2 uC;
            uniform float uR;
            uniform float uW;
            uniform float uA;
            uniform float uT;
            uniform float uDark;
            // Coverage of a shape whose distance d is in stroke units, with a one pixel soft edge.
            float fill(float d) { return clamp(0.5 - d * uW, 0.0, 1.0); }
            // Turns clockwise from 12 o'clock, 0..1.
            float turns(float2 p) { return fract(atan(p.x, -p.y) / TAU + 1.0); }
            // Distance from the ring's centre line in strokes, + outwards.
            float rv(float2 p) { return (length(p) - uR) / uW; }
            // Length of the ring in strokes.
            float ringLen() { return TAU * uR / uW; }
            // The pixel in the frame of something sitting on the ring at turn a:
            // x along the way it travels (clockwise), y outwards, in strokes.
            float2 at(float2 p, float a) {
                float g = a * TAU;
                float2 n = float2(sin(g), -cos(g)), t = float2(cos(g), sin(g));
                float2 d = (p - n * uR) / uW;
                return float2(dot(d, t), dot(d, n));
            }
            // n equal cells round the ring, turned by spin turns: x inside the cell (strokes, 0 = cell
            // centre), y = rv. id gets the cell number.
            float2 cells(float2 p, float n, float spin, out float id) {
                float a = fract(turns(p) - spin) * n;
                id = floor(a);
                return float2((fract(a) - 0.5) * ringLen() / n, rv(p));
            }
            // How many cells of about len strokes fit, so the pattern meets itself.
            float fit(float len) { return max(3.0, floor(ringLen() / len + 0.5)); }
            // The plain band where Instagram's ring is.
            float band(float2 p) { return fill(abs(rv(p)) - 0.5); }
            """;

    static final String RING_MAIN = """
            half4 main(float2 xy) {
                float2 p = xy - uC;
                float4 c = ring(p);
                // Shared life for every ring: the band is shaded like a rounded tube (darker at its
                // edges) and a soft light runs round it three times a loop, brightest on the lit rim.
                float v = rv(p), s = clamp(v / 0.62, -1.0, 1.0);
                float inB = clamp((0.78 - abs(v)) / 0.2, 0.0, 1.0);
                float gp = fract(turns(p) - uT / 8.0 + 0.5) - 0.5;
                float sweep = exp(-gp * gp * 60.0);
                float lit = pow(clamp(1.0 - abs(s + 0.35) * 1.5, 0.0, 1.0), 2.0);
                c.rgb *= 1.0 - 0.2 * pow(abs(s), 4.0) * inB;
                c.rgb += float3(1.0, 0.96, 0.88) * c.a * sweep * (0.08 + 0.22 * lit) * mix(0.45, 1.0, inB);
                return half4(clamp(c, 0.0, 1.0));
            }
            """;

    /** Chat helpers. */
    static final String CHAT_LIB = """
            uniform float2 uRes;
            uniform float uT;
            uniform float uDark;
            // Height of the screen in width units.
            float uH() { return uRes.y / uRes.x; }
            // Coverage of a shape whose distance d is in width units, with a soft edge of e pixels.
            float fillp(float d, float e) { return clamp(0.5 - d * uRes.x / e, 0.0, 1.0); }
            float fbm(float2 p) { return vnoise(p) * 0.65 + vnoise(p * 2.03 + 7.1) * 0.35; }
            """;

    static final String CHAT_MAIN = """
            half4 main(float2 xy) {
                float2 uv = xy / uRes.x;
                float3 c = clamp(scene(uv), 0.0, 1.0);
                // Auto scrim: the scene steps back so messages and dates stay easy to read.
                float l = dot(c, float3(0.299, 0.587, 0.114));
                if (uDark > 0.5) {
                    c = mix(mix(float3(l), c, 0.8), float3(0.035, 0.035, 0.045), 0.36);
                } else {
                    // Light pages: lift the brightness into a pale range but keep the scene's own colour, more
                    // of it the darker the scene, so a night sky becomes a soft dusk blue instead of grey.
                    float k = 1.0 - l;
                    c = float3(0.55 + 0.4 * l) + (c - l) * (0.42 + 1.4 * k * k * k * k);
                }
                c += (hash2(xy) - 0.5) / 255.0;
                return half4(c, 1.0);
            }
            """;

    @Nullable
    private static String ringBody(int style) {
        String s = ScenesA.ring(style);
        if (s == null) s = ScenesB.ring(style);
        if (s == null) s = ScenesC.ring(style);
        if (s == null) s = ScenesD.ring(style);
        return s;
    }

    @Nullable
    private static String chatBody(int style) {
        String s = ScenesA.chat(style);
        if (s == null) s = ScenesB.chat(style);
        if (s == null) s = ScenesC.chat(style);
        if (s == null) s = ScenesD.chat(style);
        return s;
    }

    /** The whole ring program for a design, or null when it has none (it keeps the shared ring). */
    @Nullable
    public static String ring(int style) {
        String b = ringBody(style);
        return b == null ? null : COMMON + RING_LIB + b + RING_MAIN;
    }

    /** The small-size ring program for a design (see {@link ScenesSmall}), or null. */
    @Nullable
    public static String ringSmall(int style) {
        String b = ScenesSmall.ring(style);
        return b == null ? null : COMMON + RING_LIB + ScenesSmall.LIB + b + RING_MAIN;
    }

    /** The whole chat program for a design, or null when it has none. */
    @Nullable
    public static String chat(int style) {
        String b = chatBody(style);
        return b == null ? null : COMMON + CHAT_LIB + b + CHAT_MAIN;
    }
}
