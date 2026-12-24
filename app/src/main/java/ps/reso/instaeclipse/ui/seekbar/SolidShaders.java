package ps.reso.instaeclipse.ui.seekbar;

/**
 * The 3D story progress bar and typing dots as GPU shaders (AGSL, Android 13 and up). Both are
 * shaded analytically, no marching: the bar is a lit tube with rounded ends, the dots are lit balls
 * that squash. One key light from the top left, a sky that the glossy parts reflect, a specular
 * highlight and a soft drop shadow, in the same studio look as the seek bar characters.
 *
 * Materials ({@code uK.x} for the bar, {@code uS.w} for the dots): 0 enamel, 1 thread, 2 ink,
 * 3 polished steel, 4 flag fabric, 5 satin (music vibes). Colours are plain rgb in 0..1; a flag
 * uses all three, the others blend from the first to the second. Output is premultiplied.
 */
final class SolidShaders {

    private SolidShaders() {}

    private static final String LIB = """
        float sat(float x) { return clamp(x, 0.0, 1.0); }
        float4 over(float4 a, float4 b) { return a + b * (1.0 - a.a); }
        // n: the surface normal (y up, z to the viewer), alb: its colour, gloss 0..1, metal 0..1.
        float3 lit(float3 n, float3 alb, float gloss, float metal) {
            float3 key = normalize(float3(-0.45, 0.72, 0.53));
            float nl = dot(n, key);
            float dif = sat(nl * 0.75 + 0.25);
            float3 h = normalize(key + float3(0.0, 0.0, 1.0));
            float spec = pow(sat(dot(n, h)), mix(16.0, 110.0, gloss)) * mix(0.18, 1.5, gloss);
            float fr = pow(1.0 - sat(n.z), 3.0);
            float3 sky = float3(0.86, 0.90, 0.97);
            float3 env = mix(float3(0.12, 0.12, 0.14), sky, smoothstep(-0.35, 0.55, n.y));
            float3 col = mix(alb * (0.26 + 0.92 * dif), alb * env * 1.3 + 0.05, metal);
            col += spec * mix(float3(1.0), clamp(alb + 0.45, 0.0, 1.0), metal * 0.6);
            col += fr * gloss * 0.34 * sky * (1.0 - metal);
            return clamp(col, 0.0, 1.0);
        }
        // Wet ink: dark and glossy, with a coloured rim so it still shows on a dark story.
        float3 ink(float3 n, float3 a, float3 b) {
            return clamp(lit(n, mix(b, a, 0.6), 1.0, 0.15) + pow(1.0 - sat(n.z), 2.0) * 0.8 * (b + 0.25), 0.0, 1.0);
        }
        """;

    /** The played part of one story segment, and the bead and drip at the playing tip. */
    static final String TUBE = """
        uniform float4 uSeg;   // the part: left, right, centre y, half height (px)
        uniform float4 uBar;   // the whole bar left and right, the tip x, the tip bead radius (0 = none)
        uniform float4 uA;     // from colour, or the flag's first stripe
        uniform float4 uB;     // to colour, or the middle stripe
        uniform float4 uC;     // the last stripe
        uniform float4 uK;     // material, seconds, dp, stripes run along the bar (1)
        uniform float4 uD;     // the ink drip: x, y, radius, alpha
        """ + LIB + """
        float3 stripes(float k) { return k < 0.3333 ? uA.rgb : (k < 0.6667 ? uB.rgb : uC.rgb); }

        float3 skin(float3 n, float2 xy, float u, float across, float m, float t, float dp) {
            if (m < 0.5) return lit(n, mix(uA.rgb, uB.rgb, u), 0.8, 0.0);
            if (m < 1.5) {                                        // twisted thread: two strands round each other
                float s = sin(((xy.x - uBar.x) + across * 2.4 * dp) / (1.15 * dp) * 3.14159);
                n = normalize(n + float3(0.35 * s, 0.0, 0.0));
                return lit(n, mix(uA.rgb, uB.rgb, u) * (0.80 + 0.20 * s), 0.3, 0.0);
            }
            if (m < 2.5) {                                        // wet ink, its surface slowly moving
                n = normalize(n + float3(0.18 * sin(xy.x / (3.0 * dp) - t * 3.0), 0.0, 0.0));
                return ink(n, uA.rgb, uB.rgb);
            }
            if (m < 3.5) {                                        // polished steel and a glint sliding along it
                float3 c = lit(n, mix(uA.rgb, uB.rgb, 0.65), 1.0, 1.0);
                float span = uBar.y - uBar.x + 80.0 * dp;
                float gx = uBar.x - 40.0 * dp + fract(t * 0.28) * span;
                float g = exp(-pow((xy.x - gx - across * 2.0 * dp) / (5.0 * dp), 2.0));
                return clamp(c + g * 0.9 * sat(n.y + 0.7), 0.0, 1.0);
            }
            if (m < 4.5) {                                        // the flag as cloth: stripes and a slow wave
                n = normalize(n + float3(0.0, 0.22 * sin(xy.x / (5.0 * dp) - t * 2.2), 0.0));
                float k = uK.w > 0.5 ? u : 0.5 + 0.5 * across;
                return lit(n, stripes(k), 0.25, 0.0);
            }
            return lit(n, mix(uA.rgb, uB.rgb, u), 0.55, 0.0);    // satin in the mood's colours
        }

        half4 main(float2 xy) {
            float m = uK.x, t = uK.y, dp = uK.z, w = uSeg.w;
            float a = uSeg.x + w, b = max(uSeg.y - w, a);
            float2 so = float2(0.5, 1.4) * dp;                   // the light is up left, the shadow falls down right
            float2 d2 = float2(xy.x - clamp(xy.x, a, b), xy.y - uSeg.z);
            float d = length(d2) - w;
            float2 s2 = float2(xy.x - so.x - clamp(xy.x - so.x, a, b), xy.y - so.y - uSeg.z);
            float sh = 0.34 * (1.0 - smoothstep(-0.6 * dp, 2.4 * dp, length(s2) - w));
            float br = uBar.w;
            float2 q = xy - float2(uBar.z, uSeg.z);
            if (br > 0.0) sh = max(sh, 0.40 * (1.0 - smoothstep(-0.6 * dp, 2.8 * dp, length(q - so) - br)));
            float2 dq = xy - uD.xy;
            if (uD.z > 0.0) sh = max(sh, 0.30 * uD.w * (1.0 - smoothstep(-0.4 * dp, 1.6 * dp, length(dq - so) - uD.z)));
            float4 o = float4(0.0, 0.0, 0.0, sh);
            float u = sat((xy.x - uBar.x) / max(uBar.y - uBar.x, 1.0));
            float cov = sat(0.5 - d);
            if (cov > 0.0) {
                float2 nn = d2 / w;
                float3 n = normalize(float3(nn.x, -nn.y, sqrt(max(1.0 - dot(nn, nn), 0.0)) + 0.04));
                o = over(float4(skin(n, xy, u, clamp(nn.y, -1.0, 1.0), m, t, dp) * cov, cov), o);
            }
            if (br > 0.0) {                                        // the bead at the tip, over the tube
                float bc = sat(0.5 - (length(q) - br));
                if (bc > 0.0) {
                    float2 nb = q / br;
                    float3 n = normalize(float3(nb.x, -nb.y, sqrt(max(1.0 - dot(nb, nb), 0.0)) + 0.04));
                    float3 c = m > 2.5 && m < 3.5 ? lit(n, mix(uA.rgb, uB.rgb, 0.7), 1.0, 1.0)
                            : (m > 1.5 && m < 2.5 ? ink(n, uA.rgb, uB.rgb) : lit(n, uB.rgb, 0.85, 0.0));
                    o = over(float4(c * bc, bc), o);
                }
            }
            if (uD.z > 0.0) {                                      // a drop of ink letting go
                float dc = sat(0.5 - (length(dq) - uD.z)) * uD.w;
                if (dc > 0.0) {
                    float2 nd = dq / uD.z;
                    float3 n = normalize(float3(nd.x, -nd.y, sqrt(max(1.0 - dot(nd, nd), 0.0)) + 0.04));
                    o = over(float4(ink(n, uA.rgb, uB.rgb) * dc, dc), o);
                }
            }
            return half4(o);
        }
        """;

    /** The three typing dots: balls that bounce and squash over their own soft contact shadows. */
    static final String DOTS = """
        uniform float4 uP;     // first ball x, gap, radius, floor y (px)
        uniform float4 uY;     // each ball's centre y (px), dp
        uniform float4 uS;     // each ball's squash 0..0.3, material
        uniform float4 uA;
        uniform float4 uB;
        uniform float4 uC;
        uniform float4 uK;     // seconds, stripes run across (1)
        """ + LIB + """
        float shadow(float2 xy, float cx, float cy) {
            float r = uP.z, dp = uY.w;
            float k = sat(max(uP.w - (cy + r), 0.0) / (6.0 * dp));
            float2 e = (xy - float2(cx + 0.7 * dp, uP.w + 0.3 * dp)) / float2(r * (1.15 - 0.35 * k), 1.7 * dp);
            return (0.42 - 0.24 * k) * (1.0 - smoothstep(0.25, 1.0, length(e)));
        }

        float4 ball(float2 xy, float cx, float cy, float sq, float i) {
            float r = uP.z, m = uS.w, sx = 1.0 + sq * 0.6, sy = 1.0 - sq;
            float2 q = (xy - float2(cx, cy + r * sq)) / (r * float2(sx, sy));
            float l = length(q);
            float cov = sat((1.0 - l) * r * sy + 0.5);
            if (cov <= 0.0) return float4(0.0);
            float3 n = normalize(float3(q.x / sx, -q.y / sy, sqrt(max(1.0 - dot(q, q), 0.0)) + 0.04));
            float3 alb = mix(uA.rgb, uB.rgb, i * 0.5);
            float3 c;
            if (m < 0.5) c = lit(n, alb, 0.85, 0.0);
            else if (m < 1.5) {                                    // a little ball of yarn
                float s = sin((n.x * 0.8 + n.y * 1.1 + i) * 9.0);
                c = lit(normalize(n + float3(0.25 * s, 0.25 * s, 0.0)), alb * (0.80 + 0.20 * s), 0.3, 0.0);
            }
            else if (m < 2.5) c = ink(n, uA.rgb, uB.rgb);
            else if (m < 3.5) c = lit(n, mix(uA.rgb, uB.rgb, 0.65), 1.0, 1.0);
            else if (m < 4.5) {                                    // the flag wrapped round the ball
                float k = uK.y > 0.5 ? 0.5 + 0.5 * n.x : 0.5 - 0.5 * n.y;
                float3 st = k < 0.3333 ? uA.rgb : (k < 0.6667 ? uB.rgb : uC.rgb);
                c = lit(n, st, 0.35, 0.0);
            }
            else c = lit(n, alb, 0.6, 0.0);
            return float4(c * cov, cov);
        }

        half4 main(float2 xy) {
            float x0 = uP.x, g = uP.y;
            float sh = max(shadow(xy, x0, uY.x), max(shadow(xy, x0 + g, uY.y), shadow(xy, x0 + 2.0 * g, uY.z)));
            float4 o = float4(0.0, 0.0, 0.0, sh);
            o = over(ball(xy, x0, uY.x, uS.x, 0.0), o);
            o = over(ball(xy, x0 + g, uY.y, uS.y, 1.0), o);
            o = over(ball(xy, x0 + 2.0 * g, uY.z, uS.z, 2.0), o);
            return half4(o);
        }
        """;
}
