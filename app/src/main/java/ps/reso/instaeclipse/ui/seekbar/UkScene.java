package ps.reso.instaeclipse.ui.seekbar;

/**
 * United Kingdom: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/uk.md
 */
final class UkScene {

    private UkScene() {}

    // UK: the band is honey limestone carved with narrow pointed Gothic panels and a gilt fillet,
    // like the Elizabeth Tower's own skin. A raymarched red double-decker drives round it once a loop.
    static final String RING = """
            // The bus patrols the bottom arc so it is never upside down: it comes in from the lower
            // left, waits at 6 o'clock, drives off to the lower right, then fades round for the next one.
            // Shifted so a still frame (uT = 0) shows the bus waiting at 6 o'clock.
            float ukT() { return mod(uT + 11.0, 24.0); }
            float ukPos() { float t = ukT(); return 0.64 - 0.14 * smoothstep(0.0, 8.0, t) - 0.14 * smoothstep(14.0, 22.0, t); }
            float ukFade() { float t = ukT(); return smoothstep(0.0, 1.5, t) * (1.0 - smoothstep(20.5, 22.0, t)); }
            float ukMove() { float t = ukT(); return 1.0 - smoothstep(7.0, 8.0, t) * (1.0 - smoothstep(14.0, 15.0, t)); }
            float ukBox(float3 p, float3 b, float r) {
                float3 q = abs(p) - b + r;
                return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - r;
            }
            // The bus in strokes: x forward, y up from the road, z towards the viewer.
            float ukMap(float3 p) {
                float b = ukBox(p - float3(0.0, 1.34, 0.0), float3(2.3, 1.06, 0.62), 0.3);
                float3 f = float3(p.x - 1.5, p.y - 0.36, abs(p.z) - 0.5);
                float3 r = float3(p.x + 1.05, p.y - 0.36, abs(p.z) - 0.5);
                float arch = min(length(f.xy), length(r.xy)) - 0.44;
                b = max(b, -max(arch, -0.12 - f.z));
                float wh = max(min(length(f.xy), length(r.xy)) - 0.36, abs(f.z) - 0.12);
                return min(b, wh);
            }
            float3 ukGlass(float3 p) {
                float sh = step(fract((p.x + p.y * 1.3) * 0.7), 0.16);
                return mix(float3(0.14, 0.18, 0.25), float3(0.42, 0.52, 0.64), sh * 0.6 + 0.25 * smoothstep(0.8, 2.1, p.y));
            }
            float4 ukMat(float3 p) {
                float az = abs(p.z);
                float2 f = float2(p.x - 1.5, p.y - 0.36), r = float2(p.x + 1.05, p.y - 0.36);
                float2 w = length(f) < length(r) ? f : r;
                if (length(w) < 0.4 && az > 0.36) {
                    if (length(w) > 0.22) return float4(0.07, 0.07, 0.08, 0.15);
                    float a = atan(w.y, w.x) + ukPos() * 160.0;
                    return float4(float3(0.72, 0.73, 0.76) * (0.7 + 0.3 * step(0.5, fract(a * 0.95))), 0.9);
                }
                bool side = az > 0.5;
                bool front = p.x > 2.18;
                if (front && az > 0.28 && az < 0.5 && abs(p.y - 0.62) < 0.1) return float4(1.6, 1.45, 1.1, 0.0);
                if (p.y < 0.4) return float4(0.12, 0.05, 0.05, 0.3);
                if (front && az < 0.26 && p.y < 0.98) return float4(float3(0.5, 0.5, 0.52) * (0.6 + 0.4 * step(0.5, fract(p.z * 22.0))), 0.9);
                if (abs(p.y - 1.45) < 0.08 && (side || front)) return float4(0.93, 0.86, 0.68, 0.5);
                bool up = abs(p.y - 1.86) < 0.26, low = abs(p.y - 1.08) < 0.25;
                if (side && (up || low) && abs(p.x) < 2.05 && fract((p.x + 2.05) / 0.68) > 0.12) return float4(ukGlass(p), 1.0);
                if (front && az < 0.48 && (up || (low && p.z > -0.05))) return float4(ukGlass(p), 1.0);
                if (p.x < -2.18 && up && az < 0.48) return float4(0.16, 0.2, 0.27, 1.0);
                return float4(0.8, 0.07, 0.08, 0.6);
            }
            float3 ukView(float3 v) {
                v.yz = rot(v.yz, -0.22);
                v.xz = rot(v.xz, -0.85);
                return v;
            }
            float4 ukBus(float4 c, float2 s, float S) {
                if (abs(s.x) > 3.0 || s.y < -0.4 || s.y > 3.2) return c;
                float2 sv = rot(s - float2(0.0, 1.3), -0.2);
                float3 ro = ukView(float3(sv, 4.0)) + float3(0.0, 1.3, 0.0);
                float3 rd = ukView(float3(0.0, 0.0, -1.0));
                float t = 0.0, md = 1e3, mt = 0.0;
                for (int i = 0; i < 32; i++) {
                    float d = ukMap(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.005 || t > 8.0) break;
                    t += d * 0.9;
                }
                if (md > 0.3) return c;
                c = over(c, float3(0.05, 0.03, 0.04), fill(md * S - 0.16));
                float3 p = ro + rd * mt;
                float2 e = float2(0.03, -0.03);
                float3 n = normalize(e.xyy * ukMap(p + e.xyy) + e.yyx * ukMap(p + e.yyx) + e.yxy * ukMap(p + e.yxy) + e.xxx * ukMap(p + e.xxx));
                float4 m = ukMat(p);
                float3 alb = m.rgb * m.rgb;
                float3 L = normalize(float3(0.45, 0.8, 0.5));
                float3 V = -rd;
                float dif = clamp(dot(n, L), 0.0, 1.0);
                float ao = clamp(0.55 + 0.45 * n.y + 0.4 * (p.y - 0.4), 0.35, 1.0);
                float3 col = alb * (float3(2.3, 2.15, 1.95) * dif + float3(0.45, 0.52, 0.66) * (0.6 + 0.4 * n.y) * ao);
                float3 h = normalize(L + V);
                col += m.a * pow(clamp(dot(n, h), 0.0, 1.0), 40.0) * 1.6;
                float fr = pow(1.0 - clamp(dot(n, V), 0.0, 1.0), 3.0);
                col += m.a * fr * float3(0.55, 0.62, 0.75) * 0.6;
                if (m.r > 1.0) col = float3(1.0, 0.93, 0.7);
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                return over(c, sqrt(clamp(col, 0.0, 1.0)), fill(md * S - 0.01));
            }
            float ukArch(float2 q) {
                float hw = 0.26, h0 = 0.3;
                float a = max(max(length(q - float2(-0.6 * hw, h0)) - 1.6 * hw, length(q - float2(0.6 * hw, h0)) - 1.6 * hw), h0 - q.y);
                return min(sdBox(q - float2(0.0, h0 * 0.5), float2(hw, h0 * 0.5)), a);
            }
            float ukPanel(float2 p, float n) {
                float id;
                float2 g = cells(p, n, 0.0, id);
                float d = ukArch(float2(g.x, 0.3 - g.y));
                return max(d, -(abs(g.x) - 0.025));
            }
            float4 ring(float2 p) {
                float v = rv(p);
                float4 c = float4(0.0);
                if (v < -5.6 || v > 1.2) return c;
                float2 ur = normalize(p);
                float2 Lp = normalize(float2(-0.55, -0.83));
                float lr = dot(ur, Lp);
                c = over(c, float3(0.06, 0.05, 0.04), fill(abs(v) - 0.64) * 0.85);
                // Limestone with a rounded profile lit from the top left.
                float grain = hash2(floor(p * 0.7)) * 0.05;
                float3 st = float3(0.82, 0.7, 0.49) * (0.86 + 0.34 * lr * clamp(2.0 * v, -1.0, 1.0) + grain);
                float n = fit(1.05);
                float d = ukPanel(p, n), d2 = ukPanel(p - Lp * uW * 0.12, n);
                float ins = fill(d);
                // The recess: darker, its edge towards the light in shadow, the far edge caught.
                st = mix(st, st * float3(0.66, 0.6, 0.55) * (1.0 + 0.9 * clamp((d - d2) * 4.0, -0.6, 0.6)), ins * step(abs(v), 0.5));
                c = over(c, st, band(p));
                // Gilt fillet on the outer edge.
                float gf = fill(abs(v - 0.44) - 0.06);
                float3 gilt = float3(0.89, 0.69, 0.29) * (0.8 + 0.5 * max(lr, 0.0)) + float3(0.4, 0.3, 0.1) * pow(max(lr, 0.0), 8.0);
                c = over(c, gilt, gf);
                float2 q = at(p, ukPos());
                q.x = -q.x;
                float fa = ukFade();
                if (fa <= 0.0) return c;
                float4 c0 = c;
                c = over(c, float3(0.0), 0.3 * exp(-q.x * q.x * 0.08 - (q.y + 0.1) * (q.y + 0.1) * 2.5) * smoothstep(1.0, 0.5, v));
                float bob = 0.03 * sin(uT * TAU * 2.0) * ukMove();
                return mix(c0, ukBus(c, float2(q.x, 0.3 - q.y + bob) / 1.9, 1.9), fa);
            }
            """;

    // UK: dusk at Westminster across the Thames. The Elizabeth Tower (raymarched, low sun from the
    // left, opal dials in gilt and Prussian blue, the Ayrton Light on), the Palace facade with warm
    // windows, the river, the green arches of Westminster Bridge; a red bus crosses once a loop.
    static final String CHAT = """
            const float UT = 0.92;
            float ukSlab(float3 p, float y0, float y1, float w) {
                float3 q = float3(abs(p.x) - w, max(y0 - p.y, p.y - y1), abs(p.z) - w);
                return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0);
            }
            float ukPyr(float3 p, float y0, float y1, float w0, float w1) {
                float w = mix(w0, w1, clamp((p.y - y0) / (y1 - y0), 0.0, 1.0));
                return max((max(abs(p.x), abs(p.z)) - w) * 0.95, max(y0 - p.y, p.y - y1));
            }
            // The Elizabeth Tower, y up from its foot, in width units: about 8 times as tall as wide.
            float ukMap(float3 p) {
                float d = ukSlab(p, 0.0, 0.47 * UT, 0.052);
                d = min(d, ukSlab(p, 0.47 * UT, 0.5 * UT, 0.055));
                d = min(d, ukSlab(p, 0.5 * UT, 0.645 * UT, 0.058));
                d = min(d, ukSlab(p, 0.645 * UT, 0.745 * UT, 0.05));
                float2 cq = abs(p.xz) - float2(0.053);
                float ph = clamp((p.y - 0.645 * UT) / (0.1 * UT), 0.0, 1.0);
                d = min(d, max(length(cq) - 0.008 * (1.0 - ph), max(0.645 * UT - p.y, p.y - 0.745 * UT)));
                d = min(d, ukPyr(p, 0.745 * UT, 0.885 * UT, 0.054, 0.022));
                d = min(d, ukSlab(p, 0.885 * UT, 0.91 * UT, 0.02));
                d = min(d, ukPyr(p, 0.91 * UT, 0.985 * UT, 0.016, 0.0015));
                return min(d, length(p - float3(0.0, 0.99 * UT, 0.0)) - 0.0045);
            }
            // Albedo (rgb) and gloss (a); emissive parts come back with rgb above 1.
            float4 ukMat(float3 p, float3 n) {
                float u = abs(n.x) > abs(n.z) ? p.z : p.x;
                float y = p.y / UT;
                float3 stone = float3(0.8, 0.64, 0.42);
                float3 gold = float3(0.95, 0.74, 0.32);
                if (y > 0.975) return float4(gold, 1.0);
                if (y > 0.885 && y < 0.91) return float4(2.2, 1.9, 1.3, 0.0);
                if (y > 0.745) {
                    float rib = step(max(abs(p.x), abs(p.z)) - min(abs(p.x), abs(p.z)), 0.004);
                    float luc = step(abs(fract(u / 0.024 + 0.5) - 0.5), 0.12) * step(abs(y - 0.8), 0.015);
                    return mix(float4(0.2, 0.25, 0.33, 0.5), float4(gold, 1.0), max(rib, luc));
                }
                if (y > 0.645) {
                    if (abs(fract(u / 0.0333 + 0.5) - 0.5) < 0.26 && y > 0.66 && y < 0.73) return float4(0.08, 0.07, 0.08, 0.2);
                    return float4(stone, 0.04);
                }
                if (y > 0.5) {
                    float2 dq = float2(u, p.y - 0.572 * UT);
                    float r = length(dq);
                    if (r < 0.031) {
                        float a = atan(dq.x, dq.y);
                        float hands = min(abs(dot(dq, float2(cos(0.7), -sin(0.7)))) + step(dot(dq, float2(sin(0.7), cos(0.7))), 0.0) + step(0.016, r),
                                          abs(dot(dq, float2(cos(-1.9), -sin(-1.9)))) + step(dot(dq, float2(sin(-1.9), cos(-1.9))), 0.0) + step(0.025, r));
                        if (hands < 0.0016 || abs(r - 0.027) < 0.0012 && abs(fract(a / TAU * 12.0 + 0.5) - 0.5) < 0.2) return float4(0.1, 0.09, 0.08, 0.3);
                        return float4(2.0, 1.85, 1.45, 0.0);
                    }
                    if (r < 0.036) return float4(gold, 1.0);
                    if (abs(u) < 0.046 && abs(dq.y) < 0.046) return float4(mix(float3(0.13, 0.24, 0.4), gold, step(0.8, fract((u + dq.y) * 160.0))), 0.7);
                    if (y < 0.515) return float4(gold, 0.8);
                    return float4(stone, 0.04);
                }
                float g = step(abs(fract(u / 0.0173 + 0.5) - 0.5), 0.1) + step(fract(y * 26.0), 0.1);
                return float4(stone * (1.0 - 0.2 * min(g, 1.0)), 0.04);
            }
            float4 ukTower(float2 q) {
                if (abs(q.x) > 0.09 || q.y < -0.01 || q.y > UT + 0.01) return float4(0.0);
                float3 ro = float3(q.x, q.y, -0.4), rd = float3(0.0, 0.0, 1.0);
                ro.xz = rot(ro.xz, 0.62); rd.xz = rot(rd.xz, 0.62);
                float t = 0.0, md = 1e3, mt = 0.0;
                for (int i = 0; i < 40; i++) {
                    float d = ukMap(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.0004 || t > 0.8) break;
                    t += d * 0.9;
                }
                float a = fillp(md - 0.0004, 1.2);
                if (a <= 0.0) return float4(0.0);
                float3 p = ro + rd * mt;
                float2 e = float2(0.0012, -0.0012);
                float3 n = normalize(e.xyy * ukMap(p + e.xyy) + e.yyx * ukMap(p + e.yyx) + e.yxy * ukMap(p + e.yxy) + e.xxx * ukMap(p + e.xxx));
                float4 m = ukMat(p, n);
                if (m.r > 1.0) return float4(m.rgb * 0.5, a);
                float3 L = normalize(float3(-0.85, 0.45, 0.2));
                L.xz = rot(L.xz, 0.62);
                float3 alb = m.rgb * m.rgb;
                float dif = clamp(dot(n, L), 0.0, 1.0);
                float ao = 0.55 + 0.45 * clamp(p.y / 0.3, 0.0, 1.0);
                float3 col = alb * (float3(1.25, 0.9, 0.6) * dif + float3(0.36, 0.42, 0.6) * (0.55 + 0.45 * n.y) * ao);
                float3 h = normalize(L - rd);
                col += m.a * pow(clamp(dot(n, h), 0.0, 1.0), 30.0) * float3(1.4, 1.1, 0.7) * dif;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                return float4(sqrt(clamp(col, 0.0, 1.0)), a);
            }
            float3 ukSky(float y, float H) {
                return mix(float3(0.42, 0.52, 0.68), float3(0.96, 0.78, 0.6), smoothstep(0.1, H - 0.4, y));
            }
            float3 scene(float2 uv) {
                float H = uH(), t = uT, x = uv.x, y = uv.y;
                float yb = H - 0.42, yd = H - 0.14, yw = H - 0.035;
                float3 c = ukSky(y, H);
                // Sun low on the left, soft cloud streaks lit from below.
                c += float3(0.5, 0.32, 0.16) * exp(-length(float2(x + 0.05, (y - yb + 0.5) * 1.4)) * 4.0);
                float cl = fbm(float2(x * 2.5 + 0.2 * sin(TAU * t / 120.0), y * 9.0));
                c = mix(c, float3(1.0, 0.86, 0.72), smoothstep(0.55, 0.8, cl) * 0.35 * smoothstep(0.2, 0.5, y) * smoothstep(yb - 0.3, yb - 0.6, y));
                // The Palace: pinnacled roofline, the Central Tower and the Victoria Tower far right.
                float px = fract(x / 0.035) - 0.5;
                float roof = yb - 0.095 - max(0.026 * (1.0 - abs(px) * 5.0), 0.0);
                float pal = roof - y;
                float ct = max(abs(x - 0.6) - 0.018, (yb - 0.17) - y);
                ct = min(ct, max(abs(x - 0.6) * 4.0 + (yb - 0.26) - y, y - yb));
                float vt = max(abs(x - 0.92) - 0.042, (yb - 0.48) - y);
                vt = min(vt, max(abs(abs(x - 0.92) - 0.038) - 0.005, (yb - 0.51) - y));
                float dp = min(min(pal, ct), vt);
                float3 fac = mix(float3(0.7, 0.56, 0.42), float3(0.84, 0.69, 0.52), step(abs(fract(x / 0.012) - 0.5), 0.3));
                fac *= 1.0 - 0.22 * step(abs(px), 0.08);
                fac = mix(fac, ukSky(y, H), 0.18);
                float lit = step(0.4, hash(floor(x / 0.012) * 7.0 + floor(y / 0.018)));
                float win = step(abs(fract(x / 0.012) - 0.5), 0.18) * step(abs(fract(y / 0.018) - 0.5), 0.22) * step(y, yb - 0.008) * step(yb - 0.08, y);
                fac = mix(fac, mix(float3(0.42, 0.36, 0.34), float3(1.0, 0.8, 0.48), lit), win);
                c = mix(c, fac, fillp(-max(-dp, y - yb), 1.0) * step(0.2, x));
                // Embankment wall, then the river with a slow shimmer and the tower's warm reflection.
                c = mix(c, float3(0.6, 0.55, 0.5), step(yb, y) * step(y, yb + 0.018));
                if (y > yb + 0.018) {
                    float dy = y - yb;
                    float3 w = mix(float3(0.82, 0.62, 0.5), float3(0.2, 0.3, 0.36), smoothstep(0.0, 0.3, dy));
                    float rip = vnoise(float2(x * 26.0 + 1.5 * sin(TAU * t / 60.0), dy * 140.0 - t * TAU / 30.0 * 0.0));
                    float rx = x + (rip - 0.5) * 0.02;
                    w = mix(w, float3(0.5, 0.42, 0.32), step(abs(rx - 0.16), 0.05) * exp(-dy * 5.0) * 0.6);
                    w = mix(w, float3(1.0, 0.86, 0.6), smoothstep(0.62, 0.9, rip) * 0.35 * exp(-dy * 3.0));
                    c = w;
                }
                // The tower itself.
                float4 tw = ukTower(float2(x - 0.16, yb - y));
                c = c * (1.0 - tw.a) + tw.rgb;
                // Westminster Bridge: green parapet and deck on stone piers with low arches.
                float ax = (fract(x / 0.3 + 0.35) - 0.5) * 0.3;
                float arch = length(float2(ax / 0.125, (y - yw) / (yw - yd - 0.006))) - 1.0;
                bool br = y > yd - 0.012 && y < yw && (arch > 0.0 || y < yd + 0.006);
                if (br) {
                    float3 g = float3(0.16, 0.4, 0.31) * (1.2 - 0.6 * smoothstep(yd - 0.012, yw, y));
                    if (abs(ax) > 0.12 && y > yd + 0.01) g = float3(0.55, 0.52, 0.48) * (1.0 - 0.3 * smoothstep(yd, yw, y));
                    if (y < yd - 0.002 && step(abs(fract(x / 0.008) - 0.5), 0.2) < 0.5 && y > yd - 0.01) g *= 0.55;
                    c = g;
                }
                float lx = (fract(x / 0.3 + 0.5) - 0.5) * 0.3;
                c = mix(c, float3(0.1, 0.14, 0.12), fillp(sdBox(float2(lx, y - yd + 0.035), float2(0.002, 0.025)), 1.0));
                c += float3(1.0, 0.75, 0.4) * exp(-length(float2(lx, y - yd + 0.062)) * 90.0) * 0.8;
                // A red double-decker crosses the bridge once a loop.
                float k = (t - 64.0) / 26.0;
                float2 bq = float2(x - (-0.12 + 1.24 * k), yd - 0.012 - y);
                if (k > 0.0 && k < 1.0 && abs(bq.x) < 0.08) {
                    float body = sdBox(bq - float2(0.0, 0.036), float2(0.058, 0.028)) - 0.005;
                    float3 red = mix(float3(0.5, 0.04, 0.05), float3(0.92, 0.16, 0.14), clamp(bq.y / 0.07, 0.0, 1.0));
                    float row = min(abs(bq.y - 0.05) - 0.008, abs(bq.y - 0.024) - 0.007);
                    red = mix(red, float3(0.2, 0.24, 0.3), step(row, 0.0) * step(abs(bq.x), 0.052) * step(0.2, fract(bq.x / 0.013)));
                    red = mix(red, float3(0.95, 0.88, 0.7), step(abs(bq.y - 0.037), 0.002));
                    c = mix(c, float3(0.06), fillp(body - 0.0015, 1.0));
                    c = mix(c, red, fillp(body, 1.0));
                    float wh = min(length(bq - float2(0.036, 0.004)), length(bq - float2(-0.028, 0.004))) - 0.007;
                    c = mix(c, float3(0.06), fillp(wh, 1.0));
                }
                return c;
            }
            """;

    // UK small: two-tone limestone blocks, one bold red double-decker sticker driving round.
    static final String SMALL = """
            // The bus patrols the bottom arc so it is never upside down: it comes in from the lower
            // left, waits at 6 o'clock, drives off to the lower right, then fades round for the next one.
            // Shifted so a still frame (uT = 0) shows the bus waiting at 6 o'clock.
            float ukT() { return mod(uT + 11.0, 24.0); }
            float ukPos() { float t = ukT(); return 0.64 - 0.14 * smoothstep(0.0, 8.0, t) - 0.14 * smoothstep(14.0, 22.0, t); }
            float ukFade() { float t = ukT(); return smoothstep(0.0, 1.5, t) * (1.0 - smoothstep(20.5, 22.0, t)); }
            float ukMove() { float t = ukT(); return 1.0 - smoothstep(7.0, 8.0, t) * (1.0 - smoothstep(14.0, 15.0, t)); }
            float4 ring(float2 p) {
                float n = 2.0 * floor(fit(2.2) / 2.0);
                float4 c = sBand(p, float3(0.86, 0.74, 0.52), float3(0.72, 0.6, 0.42), n);
                float k = 3.2;
                float fa = ukFade();
                if (fa <= 0.0) return c;
                float4 c0 = c;
                float2 q = sAt(p, ukPos(), k);
                q.x = -q.x;
                q.y -= 0.86;
                q.y += 0.02 * sin(uT * TAU * 2.0) * ukMove();
                float2 b = q - float2(0.0, -0.18);
                float body = sdBox(b, float2(0.92, 0.38)) - 0.1;
                float2 f = q - float2(0.56, -0.66), r = q - float2(-0.42, -0.66);
                float wh = min(length(f), length(r)) - 0.17;
                c = sInk(c, min(body, wh), k);
                // Red body lit from above, darker skirt, one specular streak along the roof.
                float g = clamp(b.y / 0.48 * 0.5 + 0.5, 0.0, 1.0);
                float3 red = mix(float3(0.5, 0.03, 0.05), float3(0.92, 0.14, 0.13), g);
                c = sCol(c, body, k, red);
                c = sCol(c, max(body, abs(b.y - 0.34) - 0.05), k, float3(1.0, 0.62, 0.55));
                float rows = min(abs(b.y - 0.14) - 0.1, abs(b.y + 0.2) - 0.09);
                float win = max(max(rows, abs(b.x - 0.04) - 0.8), 0.035 - abs(fract(b.x / 0.3) - 0.5) * 0.3);
                c = sCol(c, win, k, mix(float3(0.12, 0.15, 0.22), float3(0.35, 0.45, 0.6), clamp(b.y + 0.4, 0.0, 1.0)));
                c = sCol(c, max(abs(b.y + 0.02) - 0.035, abs(b.x) - 0.95), k, float3(0.95, 0.88, 0.68));
                c = sCol(c, wh, k, float3(0.08));
                c = sCol(c, min(length(f), length(r)) - 0.07, k, float3(0.7, 0.72, 0.76));
                c = sCol(c, length(b - float2(0.98, -0.36)) - 0.06, k, float3(1.0, 0.92, 0.6));
                return mix(c0, c, fa);
            }
            """;
}
