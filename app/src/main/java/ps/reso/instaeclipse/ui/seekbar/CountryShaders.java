package ps.reso.instaeclipse.ui.seekbar;

/**
 * The country designs, all our own art: each country rides the bar with something it is known for,
 * modelled in 3D like the other characters, over a ribbon woven in its own pattern. The like plays
 * a small scene ({@code uScene} = 1, {@code uHold} = 0..1 through the like): Petra behind a steaming
 * mansaf, an olive wreath and a shining golden dome, a King's Guard marching while a Household
 * Cavalry rider trots past, a bus pulling up by Big Ben and a phone box, the Eiffel Tower sparkling
 * as a beret lands on it, a matryoshka opening in front of onion domes, a tiger before the Taj Mahal
 * with a lotus opening.
 *
 * One program per country: {@link SeekBarShaders#LIB} + {@link ExtraShaders#FLAG_LIB} + the flag +
 * {@link #LIB} + the country (its {@code //@studio} replaced by {@link SeekBarShaders#STUDIO}) +
 * {@link #MAIN}.
 */
final class CountryShaders {

    private CountryShaders() {}

    static final String LIB = """
        uniform float uScene;   // 1 while the like plays its scene
        float span(float t, float a, float b) { return sat((t - a) / (b - a)); }
        float easeOut(float x) { return 1.0 - (1.0 - x) * (1.0 - x) * (1.0 - x); }
        float box3(float3 p, float3 b, float r) { float3 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - r; }
        float cyl3(float3 p, float r, float h) { float2 d = float2(length(p.xz) - r, abs(p.y) - h); return min(max(d.x, d.y), 0.0) + length(max(d, 0.0)); }
        float box2(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r; }
        float seg2(float2 p, float2 a, float2 b, float r) { float2 pa = p - a, ba = b - a; float h = sat(dot(pa, ba) / dot(ba, ba)); return length(pa - ba * h) - r; }
        float tri2(float2 p, float hw, float h) { float2 q = float2(abs(p.x), p.y); return max(dot(q - float2(0.0, h), normalize(float2(h, hw))), -q.y); }
        // An onion dome on the origin: a ball drawn up into a point.
        float onion2(float2 p, float r) {
            float b = length(p) - r;
            float t = max(dot(float2(abs(p.x), p.y - 1.95 * r), normalize(float2(2.8, 1.0))), -p.y);
            return smin(b, t, 0.42 * r);
        }
        // A pointed arch hw wide each side, straight up to h0, then to a point.
        float arch2(float2 p, float hw, float h0) {
            float a = max(max(length(p - float2(-0.6 * hw, h0)) - 1.6 * hw, length(p - float2(0.6 * hw, h0)) - 1.6 * hw), h0 - p.y);
            return min(box2(p - float2(0.0, h0 * 0.5), float2(hw, h0 * 0.5), 0.0), a);
        }
        // Flat shapes lit like carving: d at p and d2 a step towards the light (top left).
        float3 emb(float3 c, float d, float d2) { return c * (1.0 + 0.34 * clamp((d2 - d) * 1.8, -1.0, 1.0) * smoothstep(-1.6, -0.1, d)); }
        float4 layer(float4 col, float d, float d2, float3 c, float a) { return over(ink(sat3(emb(c, d, d2)), cov(d) * a), col); }
        float4 ground(float2 p, float x, float w) { return ink(float3(0.0), 0.40 * exp(-sq((p.x - x) / w) - sq((p.y - 0.3) / 0.85))); }
        // A soft four-point twinkle.
        float4 twinkle(float2 p, float2 c, float s, float a) {
            float2 q = abs(p - c) / s;
            float g = exp(-q.x * 3.2 - q.y * 0.45) + exp(-q.y * 3.2 - q.x * 0.45) + 0.8 * exp(-dot(q, q) * 4.0);
            return light(float3(1.0, 0.93, 0.70) * g * a);
        }
        """;

    static final String MAIN = """
        half4 main(float2 fc) {
            float2 p = float2(fc.x - uO.x, uO.y - fc.y) / uU;
            float l = xl(), k = sat(uHold);
            float4 col = rail(p, 1.4);
            // the played part: a ribbon in the country's own pattern, lit from above
            float d = bar(p, l, 0.0, 1.8), v = sat(0.5 - p.y / 3.6);
            float3 bc = ribbon(p.x - l, v) * (0.80 + 0.28 * smoothstep(1.0, 0.0, v)) + 0.18 * smoothstep(0.16, 0.0, abs(v - 0.18));
            col = over(ink(float3(0.0), 0.30 * exp(-max(bar(p + float2(0.0, 0.9), l, 0.0, 1.8), 0.0) * 0.9)), col);
            col = over(ink(sat3(bc), cov(d)), col);
            if (uScene > 0.5) col = over(back(p, k), col);
            col = over(hero(p, k), col);
            col = over(front(p, k), col);
            return half4(col);
        }
        """;

    // ---- Jordan: a steaming mansaf, Petra's Treasury, the red shemagh ------------------------------

    static final String JORDAN = """
        float3 ribbon(float x, float v) {                     // the red and white shemagh weave
            float2 f = fract(float2(x * 0.62, v * 2.2)) - 0.5;
            float m = max(abs(f.x), abs(f.y));
            float r = step(m, 0.20) + 0.85 * step(0.43, m) + step(abs(abs(f.x) - abs(f.y)), 0.06) * step(0.2, m) * step(m, 0.43);
            r = max(r, step(v, 0.08) + step(0.92, v));
            return mix(float3(0.97, 0.96, 0.93), float3(0.80, 0.07, 0.13), sat(r));
        }
        float meat(float3 p) {
            float m = ell(p - float3(0.3, 5.5, 0.2), float3(2.0, 1.4, 1.8));
            m = smin(m, ell(p - float3(-2.6, 4.7, 1.5), float3(1.7, 1.15, 1.5)), 0.6);
            m = smin(m, ell(p - float3(2.6, 4.6, -1.4), float3(1.6, 1.2, 1.5)), 0.6);
            return smin(m, ell(p - float3(-0.9, 4.8, -2.5), float3(1.4, 1.05, 1.3)), 0.6);
        }
        float map(float3 p, float id) {
            float r = length(p.xz);
            float tray = min(max(abs(p.y - 0.9) - 0.4, r - 8.0), length(float2(r - 8.0, p.y - 1.3)) - 0.5);
            float rice = max(ell(p - float3(0.0, 1.0, 0.0), float3(6.9, 3.8, 6.9)), 1.0 - p.y);
            return min(tray, smin(rice, meat(p), 0.45));
        }
        float4 mat(float3 p, float id) {
            float r = length(p.xz);
            if (meat(p) < 0.15) return float4(mix(float3(0.50, 0.28, 0.15), float3(0.74, 0.47, 0.27), noise(p.xz * 2.2 + p.y)), 0.45);
            if (p.y < 1.25 || r > 7.2) return float4(float3(0.88, 0.70, 0.38) * (0.88 + 0.12 * sin(r * 5.0)), 1.0);   // the brass tray
            float h = h2(floor(p.xz * 1.5 + float2(p.y * 0.7, 0.0)) + 3.0);
            float3 c = mix(float3(0.98, 0.89, 0.60), float3(0.95, 0.73, 0.33), 0.7 * noise(p.xz * 3.0));            // saffron rice
            if (h > 0.90) c = float3(0.97, 0.91, 0.78);                                                              // almonds
            else if (h > 0.85) c = float3(0.30, 0.56, 0.20);                                                         // parsley
            return float4(c, 0.25);
        }
        //@studio
        float4 hero(float2 p, float k) {
            float2 q = p / uPop - float2(0.0, 0.2);
            float3x3 R = pose(-0.5, 0.42, uLean * 0.4);
            return over(model(q - float2(0.0, 3.6), R, float3(0.0, 3.6, 0.0), 10.5, 0.0, float3(0.6, 0.45, 0.25)), ground(p, 0.0, 8.5));
        }
        float4 front(float2 p, float k) {                     // steam rising off the rice, more when held or liked
            float4 col = float4(0.0);
            if (p.y < 5.0 || p.y > 24.0 || abs(p.x) > 8.0) return col;
            float amt = 0.30 + 0.45 * uTouch + 0.55 * uScene * (1.0 - 0.5 * k);
            for (int i = 0; i < 3; i++) {
                float f = float(i), y = p.y - 5.5;
                float cx = -2.6 + 2.6 * f + (0.45 + 0.05 * y) * sin(y * 0.42 - uT * 2.3 + f * 2.1) + 0.03 * y * (f - 1.0) * y * 0.3;
                float a = exp(-sq((p.x - cx) / (0.55 + 0.11 * y))) * smoothstep(0.0, 2.0, y) * smoothstep(16.0, 6.0, y);
                a *= 0.55 + 0.45 * noise(float2(p.x * 0.7, y * 0.5 - uT * 1.8 + f * 5.0));
                col = over(ink(float3(1.0), a * amt), col);
            }
            return col;
        }
        float petra(float2 p) {                               // the Treasury's carved front
            float d = box2(p - float2(0.0, 6.0), float2(9.4, 6.0), 0.0);
            d = min(d, tri2(p - float2(0.0, 12.0), 6.6, 3.0));
            d = min(d, box2(p - float2(0.0, 19.6), float2(2.5, 4.4), 0.0));
            d = min(d, tri2(p - float2(0.0, 24.0), 3.0, 2.4));
            d = min(d, length(p - float2(0.0, 27.2)) - 0.85);
            float2 s = float2(abs(p.x) - 6.9, p.y);
            d = min(d, box2(s - float2(0.0, 18.6), float2(2.4, 3.6), 0.0));
            d = min(d, max(tri2(s - float2(0.0, 22.2), 2.6, 1.8), -s.x - 0.6));                // broken pediments
            return d;
        }
        float4 back(float2 p, float k) {
            float a = smoothstep(0.0, 0.3, k) * (1.0 - span(k, 0.85, 1.0));
            p.y += 4.0 * (1.0 - easeOut(span(k, 0.0, 0.5)));
            p /= 0.9;
            float rock = box2(p - float2(0.0, 13.5), float2(11.6, 13.5), 3.5) + 2.4 * (fbm(p * 0.3) - 0.5);
            float3 rc = float3(0.66, 0.38, 0.32) * (0.86 + 0.14 * sin(p.y * 1.1 + 4.0 * fbm(p * 0.15)));
            float4 col = ink(rc, cov(rock) * a * 0.9);
            float d = petra(p), d2 = petra(p + float2(-0.5, 0.5));
            float3 fc = float3(0.94, 0.67, 0.56);
            float colm = abs(fract((p.x + 9.4) / 3.13) - 0.5);                                     // columns and their shadows
            if (p.y < 11.6 || abs(p.x) > 4.4 && p.y < 22.0 || abs(p.x) < 2.5 && p.y < 24.0) fc *= 0.82 + 0.22 * smoothstep(0.30, 0.18, colm);
            col = layer(col, d, d2, fc, a);
            float door = box2(p - float2(0.0, 3.4), float2(1.4, 3.4), 0.2);
            col = over(ink(float3(0.28, 0.13, 0.11), cov(door) * a), col);
            return col;
        }
        """;

    // ---- Palestine: the Dome of the Rock, olive branches, the keffiyeh, a watermelon -------------

    static final String PALESTINE = """
        float3 ribbon(float x, float v) {                     // the black and white keffiyeh net
            float y = v * 3.6;
            float a = abs(fract((x + y) * 0.45) - 0.5), b = abs(fract((x - y) * 0.45) - 0.5);
            float3 c = mix(float3(0.97, 0.96, 0.93), float3(0.08, 0.08, 0.09), step(min(a, b), 0.10));
            if (v < 0.16) c = float3(0.08, 0.08, 0.09);
            if (v > 0.84) c = v > 0.93 ? float3(0.0, 0.59, 0.22) : float3(0.89, 0.19, 0.17);
            return c;
        }
        float oct2(float2 p, float r) {
            float2 a = float2(-0.9238795, 0.3826834), b = float2(0.9238795, 0.3826834);
            p = abs(p);
            p -= 2.0 * min(dot(a, p), 0.0) * a;
            p -= 2.0 * min(dot(b * float2(-1.0, 1.0), p), 0.0) * (b * float2(-1.0, 1.0));
            p -= float2(clamp(p.x, -0.4142136 * r, 0.4142136 * r), r);
            return length(p) * sign(p.y);
        }
        float prism(float3 p, float r, float y0, float h) { float2 w = float2(oct2(p.xz, r), abs(p.y - y0) - h); return min(max(w.x, w.y), 0.0) + length(max(w, 0.0)); }
        float map(float3 p, float id) {
            float d = min(prism(p, 6.0, 2.8, 2.8), prism(p, 6.25, 5.75, 0.22));
            d = min(d, cyl3(p - float3(0.0, 6.9, 0.0), 3.7, 1.1));
            d = min(d, max(ell(p - float3(0.0, 8.0, 0.0), float3(4.05, 4.5, 4.05)), 7.8 - p.y));
            d = min(d, cap(p, float3(0.0, 12.3, 0.0), float3(0.0, 14.3, 0.0), 0.24, 0.12));
            d = min(d, length(p - float3(0.0, 13.0, 0.0)) - 0.42);
            float3 c = p - float3(0.0, 14.85, 0.0);
            float cr = max(length(c.xy) - 0.72, 0.6 - length(c.xy - float2(0.32, 0.18)));
            return min(d, max(cr, abs(c.z) - 0.12));
        }
        float sweep() { return uScene > 0.5 ? mix(-8.0, 8.0, span(uHold, 0.2, 0.75)) : mix(40.0, 7.0 * sin(uT * 1.3), uTouch); }
        float4 mat(float3 p, float id) {
            if (p.y > 7.75) {                                  // gold, with a shine that sweeps over it
                float3 g = float3(1.0, 0.80, 0.33);
                g = mix(g, float3(1.0, 0.98, 0.84), 0.75 * smoothstep(1.3, 0.0, abs(p.x * 0.8 + p.z * 0.3 + (p.y - 10.0) * 0.6 - sweep())));
                return float4(g, 1.0);
            }
            float a = atan(p.z, p.x);
            if (p.y > 5.98) {                                  // the drum: tiles and a band of ornament
                float3 c = float3(0.12, 0.34, 0.70);
                if (abs(p.y - 7.15) < 0.38) c = step(0.62, noise(float2(a * 16.0, p.y * 5.0))) > 0.5 ? float3(0.92, 0.92, 0.95) : float3(0.05, 0.10, 0.34);
                if (abs(fract(a * 2.546) - 0.5) < 0.2 && p.y < 6.55) c = float3(0.04, 0.07, 0.15);
                return float4(c, 0.6);
            }
            if (p.y > 5.5) return float4(0.78, 0.90, 0.93, 0.5);                                    // the parapet
            float sec = 0.7853982, n = floor(a / sec + 0.5);
            float2 f = rot(p.xz, -n * sec);                                                         // f.y runs along a face
            if (p.y > 2.6) {
                float3 c = mix(float3(0.10, 0.36, 0.72), float3(0.20, 0.62, 0.78), step(0.7, h2(floor(float2(f.y * 2.0, p.y * 2.0)))));
                float w = abs(fract(f.y / 0.99 + 0.5) - 0.5);
                if (w < 0.2 && p.y > 3.2 && p.y < 4.9 - 2.0 * w && abs(f.y) < 2.1) return float4(0.04, 0.07, 0.15, 1.0);
                if (abs(f.y) > 2.2) c = float3(0.78, 0.90, 0.93);
                return float4(c, 0.6);
            }
            float3 c = float3(0.93, 0.91, 0.87);                                                    // marble below
            if (abs(fract(f.y / 0.83 + 0.5) - 0.5) < 0.24 && p.y > 0.6 && p.y < 2.1) c = float3(0.76, 0.77, 0.80);
            return float4(c, 0.4);
        }
        //@studio
        float4 hero(float2 p, float k) {
            float2 q = p / uPop;
            float3x3 R = pose(-0.30 - (1.0 - uYaw) * 0.6 + 0.1 * sin(uT * 0.5), 0.20, uLean * 0.4);
            return over(model(q - float2(0.0, 7.6), R, float3(0.0, 7.6, 0.0), 10.5, 0.0, float3(0.55, 0.5, 0.35)), ground(p, 0.0, 7.5));
        }
        float4 front(float2 p, float k) {
            float a = uScene * exp(-sq((uHold - 0.5) / 0.12)) + 0.7 * uTouch * (0.5 + 0.5 * sin(uT * 5.0));
            if (a < 0.01) return float4(0.0);
            return twinkle(p, float2(-1.6, 11.3) * uPop, 1.2, a);
        }
        float4 back(float2 p, float k) {                       // an olive wreath that grows round the dome
            float4 col = float4(0.0);
            float2 q = float2(abs(p.x), p.y), c = float2(0.0, 7.0);
            float g = 1.5 * k;
            float th = atan(q.y - c.y, q.x - c.x);
            float st = max(abs(length(q - c) - 8.6) - 0.26, max(-1.9 - th, th - mix(-1.9, 0.5, sat(g))));
            col = over(ink(float3(0.40, 0.33, 0.20), cov(st)), col);
            for (int i = 0; i < 7; i++) {
                float f = float(i), a = mix(-1.75, 0.45, f / 6.0), sc = sat((g - f / 7.0) * 3.0);
                if (sc <= 0.0) continue;
                float side = mod(f, 2.0) * 2.0 - 1.0;
                float2 n = float2(cos(a), sin(a)), lc = c + n * (8.6 + side * 1.1);
                float2 lp = rot(q - lc, -(a + 1.5708 + side * 0.6)) / sc;
                float ld = (length(lp / float2(2.1, 0.7)) - 1.0) * 0.7 * sc;
                float3 lcol = lp.y > 0.0 ? float3(0.34, 0.47, 0.21) : float3(0.60, 0.67, 0.48);
                col = over(ink(lcol * (0.85 + 0.3 * sat(1.0 - abs(lp.y) / 0.7)), cov(ld)), col);
                if (i == 2 || i == 5) {
                    float2 o = c + n * (8.6 - side * 1.2);
                    float od = length(q - o) - 0.75 * sc;
                    float3 oc = float3(0.24, 0.16, 0.22) + 0.5 * smoothstep(0.35, 0.0, length(q - o - float2(-0.25, 0.25)) - 0.1);
                    col = over(ink(oc, cov(od)), col);
                }
            }
            return col;
        }
        """;

    // ---- England: a King's Guard, a Household Cavalry rider, the St George cross ------------------

    static final String ENGLAND = """
        float3 ribbon(float x, float v) { return abs(v - 0.5) < 0.17 ? rgb(206, 17, 36) : rgb(250, 250, 248); }
        float horse(float3 p) {
            float ph = uHold * 19.0, side = p.z > 0.0 ? 1.0 : -1.0, s = sin(ph) * side;
            float3 q = float3(p.xy, abs(p.z));
            float b = ell(p - float3(0.0, 9.0, 0.0), float3(5.2, 2.6, 2.1));
            b = smin(b, cap(p, float3(4.0, 10.2, 0.0), float3(6.2, 13.8, 0.0), 1.55, 1.05), 1.0);
            b = smin(b, cap(p, float3(6.3, 14.2, 0.0), float3(8.6, 12.4, 0.0), 1.05, 0.62), 0.6);
            b = smin(b, cap(p, float3(-5.0, 10.0, 0.0), float3(-6.4, 5.8, 0.0), 0.6, 0.35), 0.6);
            for (int i = 0; i < 2; i++) {                                    // a trot: diagonal pairs together
                float fr = float(i), ls = fr > 0.5 ? s : -s, hx = fr > 0.5 ? 3.6 : -3.6;
                float3 hip = float3(hx, 8.2, 1.1), kn = float3(hx + 0.6 * ls + 0.5, 4.4 + max(0.0, ls) * 1.0, 1.15);
                float3 ft = float3(hx + 1.5 * ls, 0.5 + max(0.0, ls) * 1.8, 1.2);
                b = smin(b, min(cap(q, hip, kn, 0.85, 0.45), cap(q, kn, ft, 0.42, 0.38)), 0.5);
            }
            float3 r = p - float3(-0.4, 11.4, 0.0);                          // the rider
            b = min(b, cap(q, float3(-0.4, 11.6, 1.3), float3(0.6, 8.2, 2.0), 0.6, 0.5));
            b = min(b, smin(ell(r - float3(0.0, 2.6, 0.0), float3(1.3, 2.3, 1.2)), length(r - float3(0.2, 5.5, 0.0)) - 0.95, 0.3));
            b = min(b, cap(q, float3(-0.2, 13.8, 1.1), float3(2.0, 12.2, 0.9), 0.42, 0.36));
            b = min(b, ell(r - float3(0.05, 6.0, 0.0), float3(1.05, 0.95, 1.0)));
            return min(b, cap(p, float3(0.0, 18.0, 0.0), float3(-1.4, 15.8, 0.0), 0.38, 0.22));
        }
        float guard(float3 p) {
            float side = p.z > 0.0 ? 1.0 : -1.0, sw = sin(uScene > 0.5 ? uHold * 24.0 : uStep * 0.9) * uPlay * side;
            float3 q = float3(p.xy, abs(p.z));
            float3 hip = float3(0.0, 6.2, 0.75), ft = float3(1.8 * sw, 0.7 + max(0.0, sw) * 1.4, 0.8);
            float b = min(cap(q, hip, ft, 0.85, 0.72), ell(q - ft - float3(0.5, -0.2, 0.0), float3(1.1, 0.5, 0.6)));
            b = smin(b, ell(p - float3(0.0, 8.7, 0.0), float3(1.9, 3.0, 1.7)), 0.8);
            float3 sh = float3(0.0, 10.4, 1.95), hd = float3(-1.6 * sw + 0.2, 6.8, 2.15);
            b = smin(b, cap(q, sh, hd, 0.62, 0.55), 0.4);
            b = min(b, length(q - hd + float3(0.0, 0.4, 0.0)) - 0.6);
            b = smin(b, length(p - float3(0.2, 12.4, 0.0)) - 1.25, 0.4);
            return min(b, ell(p - float3(-0.1, 15.7, 0.0), float3(1.75, 3.2, 1.7)) - 0.08 * sin(p.y * 7.0 + p.z * 5.0) * sin(p.x * 6.0));
        }
        float3 gH = float3(0.0, -99.0, 0.0);                  // the horse in the guard's space (the like only)
        float3 hq(float3 p) { float3 d = (p - gH) / 0.72; return float3(-d.x, d.y, -d.z); }
        float map(float3 p, float id) {
            float g = guard(p);
            return uScene > 0.5 ? min(g, horse(hq(p)) * 0.72) : g;
        }
        float4 horseMat(float3 p) {
            float3 r = p - float3(-0.4, 11.4, 0.0);
            if (p.y > 16.9 || length(r - float3(0.05, 6.0, 0.0)) < 1.15) {
                if (p.y > 17.0 && p.x < -0.2) return float4(0.97, 0.97, 0.96, 0.2);           // the white plume
                return float4(0.86, 0.88, 0.92, 1.0);                                           // silver helmet
            }
            if (length(r - float3(0.2, 5.5, 0.0)) < 1.05) return float4(0.98, 0.79, 0.64, 0.25);
            if (ell(r - float3(0.0, 2.6, 0.0), float3(1.3, 2.3, 1.2)) < 0.12 || length(p - float3(1.0, 13.0, 0.0)) < 1.6 && p.y > 12.0) {
                return p.y > 13.4 ? float4(0.86, 0.88, 0.92, 1.0) : float4(0.80, 0.07, 0.10, 0.35);   // cuirass over a red tunic
            }
            float3 q = float3(p.xy, abs(p.z));
            if (q.z > 1.4 && p.y > 7.6 && p.y < 11.8 && p.x > -1.4 && p.x < 1.6) return p.y > 9.4 ? float4(0.96, 0.96, 0.94, 0.3) : float4(0.05, 0.05, 0.06, 0.9);
            if (p.y > 10.2 && p.x > -3.0 && p.x < 2.0 && p.y < 11.8) return float4(0.10, 0.14, 0.36, 0.3);  // saddle cloth
            return float4(0.10, 0.08, 0.08, 0.6);                                                   // a black horse
        }
        float4 mat(float3 p, float id) {
            if (uScene > 0.5 && horse(hq(p)) * 0.72 < guard(p)) return horseMat(hq(p));
            if (p.y > 12.8 && length((p - float3(-0.1, 15.7, 0.0)) / float3(1.75, 3.2, 1.7)) < 1.15)
                return float4(float3(0.05, 0.045, 0.05) * (0.7 + 0.6 * noise(float2(p.x * 3.0 + p.z * 2.0, p.y * 1.4))), 0.15);
            float3 e = p - float3(0.2, 12.4, 0.0);
            if (length(e) < 1.4) {
                if (abs(length(e.xy - float2(0.0, 0.6)) - 1.2) < 0.12 && e.y < 0.0) return float4(0.95, 0.76, 0.30, 1.0);  // chin strap
                if (e.x > 0.9 && abs(e.y - 0.1) < 0.18 && abs(abs(e.z) - 0.45) < 0.16) return float4(0.08, 0.07, 0.09, 1.0);
                return float4(0.98, 0.79, 0.64, 0.25);
            }
            float3 q = float3(p.xy, abs(p.z));
            if (p.y < 7.6 && q.z > 1.6 && p.y > 5.4) return float4(0.96, 0.96, 0.94, 0.3);          // white gloves
            if (p.y < 6.3) {
                if (p.y < 1.3) return float4(0.04, 0.04, 0.05, 1.0);                                // polished boots
                if (abs(q.z - 1.5) < 0.22) return float4(0.80, 0.07, 0.10, 0.3);                  // the red stripe
                return float4(0.06, 0.06, 0.08, 0.3);
            }
            if (abs(p.y - 7.1) < 0.36) return p.x > 1.5 && q.z < 0.45 ? float4(0.95, 0.76, 0.30, 1.0) : float4(0.96, 0.96, 0.94, 0.4);
            if (p.x > 1.45 && q.z < 0.3 && fract((p.y - 7.6) / 0.85) < 0.35 && p.y < 11.0) return float4(0.95, 0.76, 0.30, 1.0);
            if (abs(p.y - 11.25) < 0.35) return float4(0.05, 0.08, 0.26, 0.4);                     // the collar
            return float4(0.80, 0.07, 0.10, 0.35);                                                  // the red tunic
        }
        //@studio
        float4 hero(float2 p, float k) {
            float x = uScene > 0.5 ? mix(-5.0, 3.0, k) : 0.0;
            float2 q = (p - float2(x, 0.0)) / uPop;
            float bob = abs(sin(uScene > 0.5 ? k * 24.0 : uStep * 0.9)) * 0.35 * uPlay;
            float3x3 R = pose(-0.42 - (1.0 - uYaw) * 1.1, 0.12, uLean * 0.5);
            float rad = 10.5;
            if (uScene > 0.5) {                                 // the Household Cavalry trots past behind, in the same scene
                gH = R * float3((mix(16.0, -30.0, k) - x) / uPop, -9.4 - bob, -8.0) + float3(0.0, 9.4, 0.0);
                rad = 24.0;
            }
            return over(model(q - float2(0.0, 9.4 + bob), R, float3(0.0, 9.4, 0.0), rad, 0.0, float3(0.45, 0.35, 0.35)), ground(p, x, 3.2));
        }
        float4 back(float2 p, float k) { return ground(p, mix(16.0, -30.0, k), 4.3); }
        float4 front(float2 p, float k) { return float4(0.0); }
        """;

    // ---- UK: a red double-decker, Big Ben, a red phone box ---------------------------------------

    static final String UK = """
        float3 ribbon(float x, float v) { return band(x, v); }
        float map(float3 p, float id) {
            float3 w = float3(abs(p.x - 0.4) - 4.6, p.y - 1.8, abs(p.z) - 2.2);
            float b = box3(p - float3(0.0, 7.0, 0.0), float3(7.8, 5.2, 2.5), 0.9);
            b = max(b, -max(length(w.xy) - 2.05, -w.z - 0.9));                                     // wheel arches
            return min(b, max(length(w.xy) - 1.75, abs(w.z + 0.2) - 0.5));
        }
        float4 mat(float3 p, float id) {
            float3 w = float3(abs(p.x - 0.4) - 4.6, p.y - 1.8, abs(p.z) - 2.2);
            float wr = length(w.xy);
            if (wr < 1.85 && w.z > -0.8) {
                if (wr > 1.0) return float4(0.05, 0.05, 0.06, 0.2);                                 // tyres
                float a = atan(w.y, w.x) + uWalk * 0.57;
                return float4(float3(0.75, 0.76, 0.80) * (0.75 + 0.25 * step(0.5, fract(a * 0.955))), 1.0);
            }
            float az = abs(p.z);
            if (p.x > 7.3) {                                                                         // the front
                if (az < 2.0 && (p.y > 4.6 && p.y < 7.6 || p.y > 9.0 && p.y < 11.4)) return float4(0.10, 0.13, 0.18, 1.0);
                if (az < 1.6 && p.y > 7.9 && p.y < 8.7) return float4(0.04, 0.04, 0.04, 0.5);
                if (abs(az - 1.7) < 0.42 && abs(p.y - 2.9) < 0.42) return float4(1.0, 0.97, 0.82, 1.0);
            }
            if (az > 2.15) {
                float wx = fract((p.x + 7.0) / 2.6);
                bool row = p.y > 4.9 && p.y < 7.3 || p.y > 9.0 && p.y < 11.3;
                if (row && wx > 0.10 && p.x > -6.9 && p.x < 6.7) return float4(0.10, 0.13, 0.18, 1.0);
                if (p.y > 7.7 && p.y < 8.6) return float4(0.93, 0.89, 0.76, 0.4);                  // the cream band
            }
            if (p.y < 2.6) return float4(0.30, 0.04, 0.05, 0.4);
            return float4(0.84, 0.08, 0.09, 0.7);
        }
        //@studio
        float4 hero(float2 p, float k) {
            float x = uScene > 0.5 ? -24.0 * (1.0 - easeOut(span(k, 0.0, 0.42))) : 0.0;
            float brake = uScene > 0.5 ? 0.10 * sin(span(k, 0.36, 0.7) * 9.4) * (1.0 - span(k, 0.36, 0.7)) : 0.0;
            float2 q = (p - float2(x, 0.0)) / uPop;
            q.y -= 0.12 * sin(uT * 9.0) * uPlay + 0.5 * uTouch * abs(sin(uT * 8.0));
            float3x3 R = pose(-0.55 - (1.0 - uYaw) * 1.3, 0.14, uLean * 0.3 + brake);
            return over(model(q - float2(0.4, 6.6), R, float3(0.4, 6.6, 0.0), 11.0, 0.0, float3(0.5, 0.35, 0.3)), ground(p, x, 8.5));
        }
        float bigBen(float2 p) {
            float d = box2(p - float2(0.0, 10.5), float2(2.1, 10.5), 0.0);
            d = min(d, box2(p - float2(0.0, 23.3), float2(2.6, 2.3), 0.2));
            d = min(d, box2(p - float2(0.0, 26.6), float2(2.2, 1.0), 0.0));
            return min(d, tri2(p - float2(0.0, 27.6), 2.4, 5.6));
        }
        float phoneBox(float2 p) { return min(box2(p - float2(0.0, 3.5), float2(1.7, 3.5), 0.2), box2(p - float2(0.0, 7.3), float2(1.9, 0.5), 0.4)); }
        float4 back(float2 p, float k) {
            float a = smoothstep(0.0, 0.3, k) * (1.0 - span(k, 0.85, 1.0));
            float2 b = p - float2(9.5, -6.0 * (1.0 - easeOut(span(k, 0.0, 0.55))));
            float4 col = float4(0.0);
            float d = bigBen(b), d2 = bigBen(b + float2(-0.5, 0.5));
            float3 c = b.y > 27.5 ? float3(0.24, 0.32, 0.31) : float3(0.82, 0.68, 0.46) * (0.88 + 0.12 * step(0.5, fract(b.x * 1.1)));
            col = layer(col, d, d2, c, a);
            float2 cc = b - float2(0.0, 23.3);
            col = over(ink(float3(0.97, 0.94, 0.82), cov(length(cc) - 1.75) * a), col);       // the clock face
            float ha = 1.0 - k * 3.0, ma = 1.0 - k * 36.0;
            float hd = min(seg2(cc, float2(0.0), 0.9 * float2(sin(ha), cos(ha)), 0.13), seg2(cc, float2(0.0), 1.4 * float2(sin(ma), cos(ma)), 0.09));
            col = over(ink(float3(0.08, 0.08, 0.10), cov(min(hd, abs(length(cc) - 1.75) - 0.12)) * a), col);
            float2 f = p - float2(-10.0, -5.0 * (1.0 - easeOut(span(k, 0.1, 0.6))));
            float pd = phoneBox(f), pd2 = phoneBox(f + float2(-0.5, 0.5));
            col = layer(col, pd, pd2, float3(0.82, 0.06, 0.08), a);
            float2 g = float2(fract((f.x + 1.25) / 0.83), fract((f.y - 1.0) / 0.9));
            if (abs(f.x) < 1.25 && f.y > 1.0 && f.y < 6.4 && g.x > 0.18 && g.y > 0.16)
                col = over(ink(float3(0.72, 0.82, 0.86), cov(box2(f - float2(0.0, 3.7), float2(1.25, 2.7), 0.0)) * a), col);
            col = over(ink(float3(0.05, 0.05, 0.06), cov(box2(f - float2(0.0, 6.75), float2(1.3, 0.28), 0.0)) * a), col);
            return col;
        }
        float4 front(float2 p, float k) { return float4(0.0); }
        """;

    // ---- France: the Eiffel Tower, a beret, a croissant and a baguette --------------------------

    static final String FRANCE = """
        float3 ribbon(float x, float v) { return band(x, v); }
        float wy(float y) { return 0.35 + 5.0 * pow(1.0 - sat(y / 17.5), 2.3); }
        float beretY() { return uScene > 0.5 ? 15.0 * (1.0 - easeOut(span(uHold, 0.12, 0.45))) : 60.0; }
        float tower(float3 p) {
            float y = clamp(p.y, 0.0, 17.5), w = wy(y);
            float leg = length(float2(abs(p.x), abs(p.z)) - w) - mix(1.15, 0.32, sat(p.y / 17.5));
            leg = max(leg, max(-p.y, p.y - 17.8)) * 0.6;
            float w1 = wy(5.2), w2 = wy(10.6);
            float d = min(leg, box3(p - float3(0.0, 5.2, 0.0), float3(w1 + 0.5, 0.42, w1 + 0.5), 0.1));
            d = min(d, box3(p - float3(0.0, 10.6, 0.0), float3(w2 + 0.35, 0.32, w2 + 0.35), 0.1));
            d = min(d, box3(p - float3(0.0, 15.8, 0.0), float3(wy(15.8) + 0.25, 0.26, wy(15.8) + 0.25), 0.1));
            float az = max(abs(p.x), abs(p.z)), ax = min(abs(p.x), abs(p.z));                         // the arches under the first floor
            float ay = 1.4 + 3.4 * sqrt(sat(1.0 - sq(ax / (wy(1.4) - 0.2))));
            d = min(d, max(length(float2(p.y - ay, az - wy(p.y) + 0.1)) - 0.32, p.y - 4.9) * 0.8);
            return min(d, cap(p, float3(0.0, 17.5, 0.0), float3(0.0, 20.2, 0.0), 0.34, 0.08));
        }
        float beret(float3 p) {
            float3 b = p - float3(0.25, 18.6 + beretY(), 0.0);
            b.xy = rot(b.xy, -0.25);
            return min(ell(b, float3(1.9, 0.55, 1.9)), cap(b, float3(0.0, 0.4, 0.0), float3(0.15, 0.95, 0.0), 0.14, 0.1));
        }
        float map(float3 p, float id) { return uScene > 0.5 ? min(tower(p), beret(p)) : tower(p); }
        float4 mat(float3 p, float id) {
            if (uScene > 0.5 && beret(p) < 0.1) return float4(0.10, 0.11, 0.17, 0.2);
            float s = max(abs(p.x), abs(p.z)) > min(abs(p.x), abs(p.z)) ? p.z : p.x;
            float lat = min(abs(fract((p.y + s) * 1.1) - 0.5), abs(fract((p.y - s) * 1.1) - 0.5));   // the iron lattice
            float3 c = float3(0.50, 0.36, 0.25) * (0.72 + 0.4 * smoothstep(0.16, 0.06, lat));
            if (abs(p.y - 5.2) < 0.45 || abs(p.y - 10.6) < 0.35 || abs(p.y - 15.8) < 0.3) c = float3(0.60, 0.45, 0.31);
            return float4(c, 0.55);
        }
        //@studio
        float4 hero(float2 p, float k) {
            float2 q = p / uPop;
            float3x3 R = pose(-0.62 - (1.0 - uYaw) * 0.4, 0.10, uLean * 0.4);
            return over(model(q - float2(0.0, 9.6), R, float3(0.0, 9.6, 0.0), 10.6, 0.0, float3(0.5, 0.4, 0.3)), ground(p, 0.0, 7.0));
        }
        float4 front(float2 p, float k) {                     // the tower sparkles when held and when liked
            float a = max(uTouch, uScene * smoothstep(0.3, 0.5, k) * (1.0 - span(k, 0.8, 1.0)));
            if (a < 0.01 || p.y < 0.0 || p.y > 18.0) return float4(0.0);
            float2 g = floor(p / 1.7), c = (g + 0.5) * 1.7;
            if (abs(c.x) > wy(c.y) + 0.6) return float4(0.0);
            float h = h2(g + 11.0);
            float tw = sat(sin(uT * 9.0 + h * 40.0)) * step(0.55, h);
            return twinkle(p, c, 0.5, tw * a);
        }
        float croissant(float2 p) { return max((length(p / float2(1.25, 1.0)) - 2.2) * 0.85, -(length(p - float2(0.0, 2.0)) - 1.5)); }
        float baguette(float2 p) { return seg2(rot(p, -0.18), float2(-4.2, 0.0), float2(4.2, 0.0), 0.95); }
        float4 back(float2 p, float k) {
            float a = smoothstep(0.15, 0.45, k) * (1.0 - span(k, 0.85, 1.0));
            float4 col = float4(0.0);
            float2 c = p - float2(-8.4, 2.3 + 2.0 * (1.0 - easeOut(span(k, 0.15, 0.5))));
            float d = croissant(c), d2 = croissant(c + float2(-0.4, 0.4));
            float ang = atan(c.y - 2.0, c.x);
            float3 cc = float3(0.88, 0.57, 0.22) * (0.78 + 0.3 * smoothstep(0.1, 0.4, abs(fract(ang * 1.4) - 0.5)));
            col = layer(col, d, d2, cc, a);
            float2 b = p - float2(8.8, 1.0 + 2.0 * (1.0 - easeOut(span(k, 0.2, 0.55))));
            float bd = baguette(b), bd2 = baguette(b + float2(-0.4, 0.4));
            float2 r = rot(b, -0.18);
            float3 bc = float3(0.86, 0.60, 0.28);
            if (abs(fract((r.x + r.y * 0.8) / 1.9) - 0.5) < 0.12 && abs(r.x) < 3.4 && r.y > -0.1) bc = float3(0.96, 0.85, 0.60);
            return layer(col, bd, bd2, bc, a);
        }
        """;

    // ---- Russia: a matryoshka that opens, St Basil's onion domes --------------------------------

    static final String RUSSIA = """
        float3 ribbon(float x, float v) {
            float3 c = band(x, v);
            if (v > 0.38 && v < 0.62 && length(float2(fract(x / 6.0) - 0.5, (v - 0.5) * 0.65)) < 0.07) c = float3(0.98, 0.78, 0.22);
            return c;
        }
        float doll(float3 p) {
            float b = smin(ell(p - float3(0.0, 5.0, 0.0), float3(4.3, 5.0, 4.1)), ell(p - float3(0.0, 11.0, 0.0), float3(3.1, 3.2, 3.0)), 1.8);
            return max(b, -p.y);
        }
        float lift() { return uScene > 0.5 ? 5.0 * span(uHold, 0.2, 0.45) * (1.0 - span(uHold, 0.75, 0.95)) : 4.0 * uTouch; }
        float inner(float3 p) { return doll((p - float3(0.0, 0.9 + 0.35 * lift(), 0.0)) / 0.62) * 0.62; }
        float map(float3 p, float id) {
            float o = lift();
            float d = min(max(doll(p), p.y - 7.6), max(doll(p - float3(0.0, o, 0.0)), 7.6 + o - p.y));
            return o > 0.05 ? min(d, inner(p)) : d;
        }
        float4 paint(float3 p, float3 base) {
            if (abs(p.y - 7.6) < 0.13) return float4(0.98, 0.78, 0.22, 1.0);
            if (p.y > 8.4) {
                float2 ef = float2(p.z, p.y - 11.2);
                float fo = length(ef / float2(1.7, 1.6));
                if (p.x > 1.0 && fo < 1.0) {
                    if (ef.y > 0.75) return float4(0.30, 0.16, 0.08, 0.6);                              // hair
                    if (length(float2(abs(ef.x) - 0.6, ef.y - 0.05)) < 0.2 * (1.0 - uBlink * 0.8)) return float4(0.08, 0.06, 0.08, 1.0);
                    if (length(float2(abs(ef.x) - 0.95, ef.y + 0.55)) < 0.36) return float4(1.0, 0.55, 0.55, 0.6);
                    if (length((ef - float2(0.0, -0.95)) / float2(0.34, 0.16)) < 1.0) return float4(0.86, 0.12, 0.18, 1.0);
                    return float4(0.99, 0.87, 0.75, 0.6);
                }
                if (p.x > 0.8 && fo < 1.18) return float4(0.98, 0.78, 0.22, 1.0);
                return float4(base, 0.9);
            }
            float2 ap = float2(p.z, p.y - 4.2);
            if (p.x > 1.8 && length(ap / float2(2.7, 3.2)) < 1.0) {                                // the apron and its flower
                float r = length(ap), an = atan(ap.y, ap.x);
                if (r < 0.45) return float4(0.98, 0.80, 0.20, 1.0);
                if (r < 1.25 + 0.25 * cos(an * 5.0)) return float4(base * 1.05, 1.0);
                if (abs(ap.y + 1.6) < 0.6 && abs(abs(ap.x) - 0.9) < 0.6) return float4(0.22, 0.55, 0.22, 1.0);
                return float4(0.99, 0.95, 0.85, 0.9);
            }
            float2 dg = float2(atan(p.z, p.x) * 4.0, p.y * 1.6);
            if (h2(floor(dg)) > 0.55 && length(fract(dg) - 0.5) < 0.2) return float4(0.98, 0.78, 0.22, 1.0);
            return float4(base, 0.9);
        }
        float4 mat(float3 p, float id) {
            float o = lift();
            if (o > 0.05 && inner(p) < 0.12) return paint((p - float3(0.0, 0.9 + 0.35 * o, 0.0)) / 0.62, float3(0.16, 0.36, 0.80));
            if (p.y > 7.6 + o * 0.5) return paint(p - float3(0.0, o, 0.0), float3(0.84, 0.10, 0.12));
            return paint(p, float3(0.84, 0.10, 0.12));
        }
        //@studio
        float4 hero(float2 p, float k) {
            float2 q = p / uPop;
            float roll = uLean * 0.6 + 0.10 * sin(uStep * 0.8) * uPlay + (uScene > 0.5 ? 0.08 * sin(k * 18.0) * (1.0 - k) : 0.0);
            q = rot(q, roll);
            float3x3 R = pose(-0.45 - (1.0 - uYaw) * 1.0, 0.12, 0.0);
            return over(model(q - float2(0.0, 9.6), R, float3(0.0, 9.6, 0.0), 10.6, 0.0, float3(0.6, 0.35, 0.3)), ground(p, 0.0, 4.2));
        }
        float4 front(float2 p, float k) { return float4(0.0); }
        float4 dome(float4 col, float2 p, float2 c, float r, float tw, float3 a, float3 b, float al) {
            float2 q = p - c;
            col = layer(col, box2(q + float2(0.0, r + (c.y - r) * 0.5), float2(tw, (c.y - r) * 0.5), 0.0),
                        box2(q + float2(-0.4, r + (c.y - r) * 0.5 + 0.4), float2(tw, (c.y - r) * 0.5), 0.0),
                        float3(0.74, 0.28, 0.22) * (0.9 + 0.12 * step(0.82, fract(q.y * 0.7))), al);
            float d = onion2(q, r), d2 = onion2(q + float2(-0.4, 0.4), r);
            float sw = step(0.5, fract((q.x / r * 1.2 + q.y / r * 0.9) * 2.0));
            col = layer(col, d, d2, mix(a, b, sw), al);
            return over(ink(float3(0.98, 0.80, 0.30), cov(seg2(q, float2(0.0, 2.0 * r), float2(0.0, 2.6 * r), 0.16)) * al), col);
        }
        float4 back(float2 p, float k) {                       // St Basil's, rising behind
            float a = smoothstep(0.0, 0.3, k) * (1.0 - span(k, 0.85, 1.0));
            p.y += 5.0 * (1.0 - easeOut(span(k, 0.0, 0.5)));
            float4 col = float4(0.0);
            col = dome(col, p, float2(-14.0, 14.0), 1.8, 1.3, float3(0.98, 0.78, 0.25), float3(0.86, 0.55, 0.14), a);
            col = dome(col, p, float2(14.0, 15.0), 1.8, 1.3, float3(0.16, 0.56, 0.32), float3(0.95, 0.92, 0.85), a);
            col = dome(col, p, float2(-8.6, 19.0), 2.6, 1.8, float3(0.84, 0.12, 0.14), float3(0.97, 0.95, 0.90), a);
            col = dome(col, p, float2(8.6, 20.0), 2.6, 1.8, float3(0.12, 0.34, 0.78), float3(0.97, 0.95, 0.90), a);
            return dome(col, p, float2(0.0, 25.0), 3.3, 2.4, float3(0.16, 0.56, 0.32), float3(0.98, 0.78, 0.25), a);
        }
        """;

    // ---- India: a Bengal tiger, the Taj Mahal, a lotus --------------------------------------------

    static final String INDIA = """
        float3 ribbon(float x, float v) {
            float3 c = band(x, v);
            float2 w = float2((fract(x / 9.0) - 0.5) * 9.0, (v - 0.5) * 3.6);
            if (abs(length(w) - 0.42) < 0.11 || length(w) < 0.12) c = rgb(0, 0, 128);
            return c;
        }
        float3 headC() { return float3(7.4, 10.4 - 0.6 * uTouch, 0.0); }
        float map(float3 p, float id) {
            float side = p.z > 0.0 ? 1.0 : -1.0, s = sin(uScene > 0.5 ? uHold * 16.0 : uStep * 0.75) * uPlay * side;
            float3 q = float3(p.xy, abs(p.z));
            float b = smin(ell(p - float3(-0.4, 8.0, 0.0), float3(6.0, 2.7, 2.5)), ell(p - float3(3.8, 8.6, 0.0), float3(2.6, 2.9, 2.6)), 1.4);
            float3 h = p - headC();
            h.xy = rot(h.xy, -0.35 * uTouch);
            float hd = smin(ell(h, float3(2.6, 2.4, 2.5)), ell(h - float3(1.9, -0.8, 0.0), float3(1.5, 1.1, 1.5)), 0.8);
            hd = smin(hd, ell(float3(h.x + 0.6, h.y - 2.1, abs(h.z) - 1.6), float3(0.55, 0.75, 0.55)), 0.4);
            b = smin(b, hd, 0.9);
            float3 ff = float3(4.0 + 1.6 * s, 0.8 + max(0.0, s) * 1.2, 1.7), bf = float3(-4.2 - 1.6 * s, 0.8 + max(0.0, -s) * 1.2, 1.6);
            b = smin(b, cap(q, float3(4.0, 7.0, 1.6), ff, 1.15, 0.85), 0.8);
            b = smin(b, cap(q, float3(-4.2, 7.4, 1.5), bf, 1.35, 0.8), 0.8);
            b = smin(b, ell(q - ff - float3(0.35, -0.2, 0.0), float3(1.0, 0.6, 0.8)), 0.4);
            b = smin(b, ell(q - bf - float3(0.35, -0.2, 0.0), float3(1.0, 0.6, 0.8)), 0.4);
            float tw = sin(uT * 2.2) * 0.8;
            float3 t1 = float3(-8.6, 7.4 + tw * 0.5, tw * 0.6), t2 = float3(-10.2, 9.4 + tw, tw);
            return min(b, min(cap(p, float3(-6.0, 9.0, 0.0), t1, 0.62, 0.5), cap(p, t1, t2, 0.5, 0.42)));
        }
        float4 mat(float3 p, float id) {
            float3 h = p - headC();
            h.xy = rot(h.xy, -0.35 * uTouch);
            float n = noise(p.xy * 0.8 + p.z * 0.3);
            float3 orange = float3(0.97, 0.53, 0.13), white = float3(0.98, 0.96, 0.92), black = float3(0.06, 0.05, 0.05);
            if (length(h) < 3.2 || h.x > 1.0 && length(h - float3(1.9, -0.8, 0.0)) < 1.8) {
                float3 e = float3(h.x - 1.7, h.y - 0.55, abs(h.z) - 1.05);
                if (length(e) < 0.55 && h.x > 1.4) {
                    if (uBlink > 0.5) return float4(black, 0.3);
                    return abs(e.z) < 0.12 ? float4(black, 1.0) : float4(0.98, 0.78, 0.25, 1.0);
                }
                if (h.x > 3.0 && abs(h.y + 0.35) < 0.45 && abs(h.z) < 0.6) return float4(0.80, 0.42, 0.42, 0.8);   // nose
                if (uTouch > 0.3 && h.x > 2.2 && h.y < -1.3 && abs(h.z) < 0.9) return float4(0.45, 0.08, 0.10, 0.6); // a roar
                if (h.y > 1.9 && abs(h.z) > 1.2) return float4(abs(h.z) > 1.6 && h.x > -0.7 ? white : black, 0.3);   // ears
                if (h.x > 1.0 && h.y < -0.2 || abs(h.y - 1.3) < 0.35 && abs(abs(h.z) - 1.0) < 0.5 && h.x > 1.4) return float4(white, 0.3);
                if (h.y > 0.9 && abs(fract(h.z * 1.2 + 0.5) - 0.5) < 0.12 && h.x < 1.6) return float4(black, 0.3);
                if (abs(sin(h.y * 3.0 + n)) < 0.18 && abs(h.z) > 1.6) return float4(black, 0.3);
                return float4(orange, 0.3);
            }
            if (p.x < -5.6 && p.y > 6.0) {                                                           // the tail, black rings
                float along = length(p - float3(-6.0, 9.0, 0.0));
                return float4(abs(sin(along * 2.4)) < 0.35 || along > 5.4 ? black : orange, 0.3);
            }
            if (p.y < 6.7 && p.y > 5.0 && p.x > -5.0 || p.x > 5.4 && p.y < 9.6 && p.y > 4.0) return float4(white, 0.3);
            if (p.y < 1.4) return float4(white, 0.3);
            float st = abs(sin(p.x * 1.5 + 0.9 * sin(p.y * 0.8) + n * 1.4));
            if (p.y < 7.0) st = abs(sin(p.y * 2.0 + n * 1.5));
            if (st < 0.22) return float4(black, 0.3);
            return float4(orange, 0.3);
        }
        //@studio
        float4 hero(float2 p, float k) {
            float x = uScene > 0.5 ? mix(-4.0, 1.0, easeOut(k)) : 0.0;
            float2 q = (p - float2(x, 0.0)) / uPop;
            q.y -= abs(sin(uStep * 0.75)) * 0.3 * uPlay;
            float3x3 R = pose(-0.40 - (1.0 - uYaw) * 1.1, 0.14, uLean * 0.5);
            return over(model(q - float2(-0.3, 7.0), R, float3(-0.3, 7.0, 0.0), 11.4, 0.0, float3(0.55, 0.4, 0.25)), ground(p, x, 8.0));
        }
        float taj(float2 p) {
            float d = box2(p - float2(0.0, 1.0), float2(15.0, 1.0), 0.0);
            d = min(d, box2(p - float2(0.0, 7.5), float2(7.8, 5.5), 0.3));
            d = min(d, box2(p - float2(0.0, 14.0), float2(3.6, 1.1), 0.0));
            d = min(d, onion2(p - float2(0.0, 16.6), 4.4));
            float2 s = float2(abs(p.x) - 5.4, p.y);
            d = min(d, min(box2(s - float2(0.0, 13.8), float2(1.1, 0.9), 0.0), onion2(s - float2(0.0, 15.0), 1.2)));
            float2 m = float2(abs(p.x) - 13.0, p.y);
            d = min(d, box2(m - float2(0.0, 10.0), float2(0.9 - 0.012 * m.y, 8.0), 0.0));
            return min(d, onion2(m - float2(0.0, 18.4), 0.95));
        }
        float4 back(float2 p, float k) {
            float a = smoothstep(0.0, 0.3, k) * (1.0 - span(k, 0.85, 1.0));
            p.y += 4.0 * (1.0 - easeOut(span(k, 0.0, 0.5)));
            float d = taj(p), d2 = taj(p + float2(-0.45, 0.45));
            float3 c = float3(0.95, 0.94, 0.91);
            if (abs(p.x) > 12.0 && fract(p.y / 5.0) < 0.08) c *= 0.85;                               // balconies
            float4 col = layer(float4(0.0), d, d2, c, a);
            float ad = min(arch2(p - float2(0.0, 2.6), 2.6, 6.0), min(arch2(float2(abs(p.x) - 5.2, p.y - 2.6), 1.1, 2.6), arch2(float2(abs(p.x) - 5.2, p.y - 7.8), 1.1, 2.6)));
            col = over(ink(float3(0.70, 0.72, 0.78), cov(ad) * a), col);
            return over(ink(float3(0.98, 0.80, 0.30), cov(seg2(p, float2(0.0, 25.4), float2(0.0, 27.6), 0.16)) * a), col);
        }
        float4 front(float2 p, float k) {                     // a lotus opens at the tiger's feet
            if (uScene < 0.5) return float4(0.0);
            float2 c = p - float2(-10.0, 0.6);
            if (dot(c, c) > 40.0) return float4(0.0);
            float op = easeOut(span(k, 0.25, 0.6)), a = 1.0 - span(k, 0.85, 1.0);
            float4 col = float4(0.0);
            for (int i = 0; i < 5; i++) {
                float f = float(i) - 2.0, ang = f * 0.42 * op;
                float2 q = rot(c, ang) - float2(0.0, 1.9);
                float d = (length(q / float2(0.85, 1.9)) - 1.0) * 0.85;
                float3 pc = mix(float3(0.99, 0.80, 0.86), float3(0.92, 0.36, 0.56), sat(q.y / 1.9 + 0.3));
                col = over(ink(pc * (0.85 + 0.25 * sat(1.0 - abs(q.x))), cov(d) * a), col);
            }
            return over(ink(float3(0.98, 0.82, 0.25), cov(length(c - float2(0.0, 0.6)) - 0.5 * op) * a), col);
        }
        """;

    // ---- the like's heart -----------------------------------------------------------------------

    /** A watermelon heart for Palestine: red with seeds, a pale and a striped green rind. */
    static final String MELON_PAT = """
        float hd2(float2 p) {
            p.x = abs(p.x); p.y += 0.5;
            if (p.y + p.x > 1.0) return length(p - float2(0.25, 0.75)) - 0.3536;
            float2 a = p - float2(0, 1); float m = max(p.x + p.y, 0.0) * 0.5; float2 b = p - m;
            return sqrt(min(dot(a, a), dot(b, b))) * sign(p.x - p.y);
        }
        float hh(float2 p) { p = fract(p * float2(0.1031, 0.1130)); p += dot(p, p.yx + 33.33); return fract((p.x + p.y) * p.x * 17.0); }
        float3 pat(float2 uv, float3 b) {
            float2 p = float2((uv.x - 0.5) * 1.25, 0.62 - uv.y);
            float dep = -hd2(p);
            if (dep < 0.07) return mix(float3(0.10, 0.42, 0.16), float3(0.20, 0.62, 0.24), step(0.5, fract(atan(p.y, p.x) * 3.0)));
            if (dep < 0.11) return float3(0.86, 0.95, 0.76);
            float2 g = floor(p * 7.0), f = fract(p * 7.0) - 0.5;
            if (dep > 0.17 && hh(g) > 0.72 && length(f * float2(1.6, 1.0)) < 0.22) return float3(0.10, 0.08, 0.08);
            return float3(0.96, 0.24, 0.30);
        }
        """;

    private static final String[] ALL = {JORDAN, PALESTINE, FRANCE, UK, ENGLAND, RUSSIA, INDIA};

    /** The bar program for country {@code i} (0 = Jordan, in design order). */
    static String source(int i, String flag) {
        return SeekBarShaders.LIB + ExtraShaders.FLAG_LIB + flag + LIB + ALL[i].replace("//@studio", SeekBarShaders.STUDIO) + MAIN;
    }

    /** The surface of country {@code i}'s like heart. */
    static String heartPattern(int i) {
        return i == 1 ? MELON_PAT : ExtraShaders.FLAG_PAT;
    }
}
