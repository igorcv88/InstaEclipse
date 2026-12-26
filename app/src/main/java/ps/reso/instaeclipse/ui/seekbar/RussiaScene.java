package ps.reso.instaeclipse.ui.seekbar;

/**
 * Russia: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/russia.md
 */
final class RussiaScene {

    private RussiaScene() {}

    // Russia: a turned wooden hoop in black Khokhloma lacquer (gold rims, gold travka curls, red
    // berries) and three nesting matryoshka dolls, modelled in 3D, rocking round it in a 24 s lap.
    static final String RING = """
            float ruEll(float3 p, float3 r) { float k = length(p / r); return k * (k - 1.0) / max(length(p / (r * r)), 1e-4); }
            // The doll, in its own units: flat base on y = 0, about 14 tall, front towards +z.
            float ruMap(float3 p) {
                float b = smin(ruEll(p - float3(0.0, 4.9, 0.0), float3(4.3, 4.9, 4.1)), ruEll(p - float3(0.0, 10.9, 0.0), float3(3.0, 3.2, 2.9)), 1.9);
                return max(b, -p.y);
            }
            // Lacquer paint: rgb and gloss. base = sarafan, sc = headscarf.
            float4 ruPaint(float3 p, float3 base, float3 sc) {
                float3 gold = float3(0.92, 0.68, 0.22);
                if (abs(p.y - 7.5) < 0.16) return float4(gold, 0.8);
                if (p.y > 7.6) {
                    float2 ef = float2(p.x, p.y - 10.9);
                    float fo = length(ef / float2(1.75, 1.95));
                    if (p.z > 0.5 && fo < 1.0) {
                        // hair parted in the middle under the scarf, dark eyes, rosy cheeks, a small closed smile
                        if (ef.y > 1.22 - 0.4 * ef.x * ef.x && abs(ef.x) > 0.07) return float4(0.3, 0.15, 0.07, 0.5);
                        if (length((float2(abs(ef.x) - 0.55, ef.y - 0.12)) / float2(0.15, 0.2)) < 1.0) return float4(0.1, 0.07, 0.09, 1.0);
                        if (length(float2(abs(ef.x) - 0.95, ef.y + 0.42)) < 0.34) return float4(0.97, 0.52, 0.5, 0.6);
                        if (abs(length(ef - float2(0.0, -0.5)) - 0.36) < 0.055 && ef.y < -0.74 && abs(ef.x) < 0.24) return float4(0.78, 0.16, 0.2, 0.8);
                        return float4(0.98, 0.87, 0.77, 0.6);
                    }
                    if (p.z > 0.3 && fo < 1.22) return float4(gold, 0.8);
                    return float4(sc, 0.9);
                }
                float2 ap = float2(p.x, p.y - 4.3);
                if (p.z > 1.2 && length(ap / float2(2.6, 3.1)) < 1.0) {
                    float r = length(ap), an = atan(ap.y, ap.x);
                    if (r < 0.42) return float4(0.98, 0.78, 0.2, 0.9);
                    if (r < 1.15 + 0.32 * cos(an * 5.0)) return float4(0.84, 0.1, 0.1, 0.9);
                    if (length(float2(abs(ap.x) - 1.05, ap.y + 1.65)) < 0.5) return float4(0.2, 0.52, 0.22, 0.9);
                    return float4(0.98, 0.94, 0.84, 0.8);
                }
                float2 dg = float2(atan(p.x, p.z) * 1.6 + 0.5, p.y * 0.42 + 0.2);
                float2 fd = fract(dg) - 0.5;
                if (length(fd) < 0.12 + 0.05 * cos(atan(fd.y, fd.x) * 5.0)) return float4(gold, 0.8);
                return float4(base, 0.9);
            }
            // Marches one doll. q: strokes from the base centre, y up. s: doll units per stroke.
            // L: the key light in the doll's picture frame (x, y up, z to the viewer).
            float4 ruDoll(float2 q, float s, float3 L, float3 base, float3 sc) {
                float2 m = q * s;
                if (abs(m.x) > 5.3 || m.y < -0.6 || m.y > 14.8) return float4(0.0);
                float yw = 0.42, cy = cos(yw), sy = sin(yw), pt = 0.12, cp = cos(pt), sp = sin(pt);
                float3x3 R = float3x3(cy, 0.0, -sy, 0.0, 1.0, 0.0, sy, 0.0, cy) * float3x3(1.0, 0.0, 0.0, 0.0, cp, sp, 0.0, -sp, cp);
                float3 ro = R * float3(m.x, m.y - 7.0, 9.0) + float3(0.0, 7.0, 0.0);
                float3 rd = R * float3(0.0, 0.0, -1.0);
                float t = 0.0, md = 1e3, mt = 0.0;
                for (int i = 0; i < 32; i++) {
                    float d = ruMap(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.02 || t > 18.0) break;
                    t += d;
                }
                float px = s / uW;
                float ol = 1.0 - smoothstep(0.0, px, md - 0.02 - 1.3 * px);
                float a = 1.0 - smoothstep(0.0, px, md - 0.02);
                if (ol <= 0.0) return float4(0.0);
                float3 p = ro + rd * mt;
                float2 e = float2(0.05, -0.05);
                float3 n = normalize(e.xyy * ruMap(p + e.xyy) + e.yyx * ruMap(p + e.yyx) + e.yxy * ruMap(p + e.yxy) + e.xxx * ruMap(p + e.xxx));
                float3 w = n * R;
                float4 mt4 = ruPaint(p, base, sc);
                float3 alb = mt4.rgb * mt4.rgb;
                float ao = clamp(0.4 + 0.6 * ruMap(p + n * 1.4) / 1.4, 0.0, 1.0);
                float sh = clamp(0.55 + 0.45 * ruMap(p + (R * L) * 2.5) / 2.5, 0.35, 1.0);
                float nl = dot(w, L);
                float3 col = alb * (float3(2.3, 2.15, 1.95) * clamp(nl, 0.0, 1.0) * sh + float3(0.45, 0.48, 0.6) * (0.55 + 0.45 * w.y) * ao);
                col += alb * float3(0.9, 0.4, 0.3) * clamp(0.5 - 0.5 * nl, 0.0, 1.0) * 0.25;
                float3 hv = normalize(L + float3(0.0, 0.0, 1.0));
                col += mt4.a * pow(clamp(dot(w, hv), 0.0, 1.0), 60.0) * 2.2 * sh;
                float fr = pow(1.0 - clamp(w.z, 0.0, 1.0), 3.0);
                col += mt4.a * fr * float3(0.55, 0.62, 0.8) * 0.5 * ao;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                col = sqrt(clamp(col, 0.0, 1.0));
                return over(float4(float3(0.07, 0.03, 0.03) * ol, ol), col, a);
            }
            float4 ring(float2 p) {
                float v = rv(p);
                float4 c = over(float4(0.0), float3(0.0), fill(abs(v) - 0.66) * 0.55);
                // The hoop: a rounded tube of lacquered wood, lit from the top left of the screen.
                float3 L3 = normalize(float3(-0.45, -0.75, 0.75));
                float2 od = p / max(length(p), 1e-3);
                float nv = clamp(v * 1.9, -0.95, 0.95);
                float3 N = normalize(float3(od * nv, sqrt(1.0 - nv * nv)));
                float id;
                float2 g = cells(p, fit(2.4), 0.0, id);
                float L = ringLen() / fit(2.4);
                float wave = 0.13 * sin(g.x / L * TAU);
                float3 gold = float3(0.92, 0.66, 0.2);
                float3 bc = float3(0.085, 0.06, 0.055);
                float gm = smoothstep(0.36, 0.41, abs(v)) * 0.85;
                float st = smoothstep(0.075, 0.035, abs(v - wave));
                float2 cu = float2(g.x - L * 0.25, v + 0.05);
                float curl = max(abs(length(cu) - 0.13) - 0.035, -cu.x);
                float2 lf = rot(float2(g.x + L * 0.05, v - 0.02), 0.7);
                float leaf = length(lf / float2(0.2, 0.07)) - 1.0;
                gm = max(gm, max(st, max(smoothstep(0.02, -0.02, curl), smoothstep(0.1, -0.1, leaf))));
                float3 bq = float3(0.0);
                float ber = 1e3;
                for (int i = 0; i < 3; i++) {
                    float2 bp = float2(g.x + L * 0.25, v + 0.12) - float2(0.13 * float(i) - 0.13, 0.08 * float(i == 1));
                    float bd = length(bp) - 0.1;
                    if (bd < ber) { ber = bd; bq = float3(bp / 0.1, 0.0); }
                }
                float3 alb = mix(bc, gold, gm);
                float gl = mix(0.7, 0.9, gm);
                float bm = smoothstep(0.02, -0.02, ber);
                if (bm > 0.0) {
                    float2 bb = clamp(bq.xy, -0.95, 0.95);
                    float3 bn = normalize(float3(bb, sqrt(max(1.0 - dot(bb, bb), 0.05))));
                    N = normalize(mix(N, bn, bm * 0.8));
                    alb = mix(alb, float3(0.8, 0.08, 0.07), bm);
                }
                float dif = clamp(dot(N, L3), 0.0, 1.0);
                float3 h = normalize(L3 + float3(0.0, 0.0, 1.0));
                float sp = pow(clamp(dot(N, h), 0.0, 1.0), 45.0);
                float3 col = alb * (0.35 + 1.05 * dif) + gl * sp * mix(float3(1.0), float3(1.0, 0.85, 0.55), gm) * 0.9;
                col += alb * 0.25 * clamp(-nv, 0.0, 1.0) * gm;
                c = over(c, col, band(p));
                // The dolls: big, middle, small, one behind the other.
                float a0 = 0.5 + 0.012 * sin(uT * TAU / 12.0);   // they stay at the bottom, heads up, swaying a little
                float2 L2 = float2(-0.45, -0.75);
                float hit = -1.0;
                float2 hq = float2(0.0);
                float hk = 1.0;
                for (int i = 0; i < 3; i++) {
                    float fi = float(i);
                    float k = fi == 0.0 ? 1.0 : (fi == 1.0 ? 0.72 : 0.52);
                    float a = a0 - ((fi == 0.0 ? 0.0 : (fi == 1.0 ? 2.85 : 4.9)) - 2.2) / ringLen();
                    float2 q = at(p, a);
                    q = float2(q.x, 0.4 - q.y);
                    q = rot(q, 0.1 * sin(uT * TAU / 1.5 - fi * 0.35));
                    // soft contact shadow on the band
                    c = over(c, float3(0.0), 0.35 * exp(-pow(q.x / (1.7 * k), 2.0) - pow((q.y - 0.15) / 0.35, 2.0)) * band(p));
                    if (hit < 0.0 && abs(q.x) < 1.8 * k && q.y > -0.3 && q.y < 5.6 * k) { hit = fi; hq = q; hk = k; }
                }
                if (hit >= 0.0) {
                    float a = a0 - ((hit == 0.0 ? 0.0 : (hit == 1.0 ? 2.85 : 4.9)) - 2.2) / ringLen();
                    float gg = a * TAU;
                    float2 tt = float2(cos(gg), sin(gg)), nn = float2(sin(gg), -cos(gg));
                    float3 L = normalize(float3(dot(L2, tt), dot(L2, -nn), 0.75));
                    float3 base = hit == 0.0 ? float3(0.8, 0.1, 0.1) : (hit == 1.0 ? float3(0.14, 0.5, 0.3) : float3(0.18, 0.36, 0.78));
                    float3 sc = hit == 0.0 ? float3(0.95, 0.72, 0.18) : float3(0.82, 0.1, 0.12);
                    float4 d = ruDoll(hq, 2.56 / hk, L, base, sc);
                    c = d + c * (1.0 - d.a);
                }
                return c;
            }
            """;

    // Russia: a snowy winter evening on Red Square. St Basil's, modelled in 3D low in the frame:
    // brick base, the tall tented spire with its small gold onion, and painted onion domes, each
    // with its own pattern. Snow on the ledges and the square; slow snow falls in two depths.
    static final String CHAT = """
            float ruOct(float2 p) { p = abs(p); return max(max(p.x, p.y), (p.x + p.y) * 0.70711); }
            float ruBox(float3 p, float3 b) { float3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0); }
            // An onion dome of radius r whose bulb sits on the origin; tip at about 2.6 r.
            float ruOnion(float3 p, float r) {
                float2 q = float2(length(p.xz), p.y - r);
                float b = length(q) - r;
                float t = max(dot(float2(q.x, q.y - 1.95 * r), float2(0.9417, 0.3363)), -q.y);
                return smin(b, t, 0.42 * r);
            }
            // A tower: an eight-sided drum from y = 0.1 up to h, a neck and an onion of radius r.
            float ruTower(float3 p, float h, float r) {
                float d = max(ruOct(p.xz) - r * 0.78, abs(p.y - (h + 0.1) * 0.5) - (h - 0.1) * 0.5);
                d = min(d, max(ruOct(p.xz) - r * 0.88, abs(p.y - h + 0.008) - 0.008));
                d = min(d, max(length(p.xz) - r * 0.45, abs(p.y - h - 0.012) - 0.014));
                return min(d, ruOnion(p - float3(0.0, h + 0.02, 0.0), r));
            }
            float ruMap(float3 p) {
                float3 s = float3(abs(p.x), p.y, p.z);
                float d = ruBox(p - float3(0.0, 0.05, 0.0), float3(0.34, 0.05, 0.19)) - 0.006;
                // the central chapel: drum, tent roof, small gold onion
                float o = ruOct(p.xz);
                d = min(d, max(o - 0.085, abs(p.y - 0.27) - 0.17));
                d = min(d, max(o - 0.098, abs(p.y - 0.445) - 0.012));
                float ty = clamp((p.y - 0.457) / 0.22, 0.0, 1.0);
                d = min(d, max((o - mix(0.08, 0.012, ty)) * 0.92, abs(p.y - 0.567) - 0.11));
                d = min(d, ruOnion(p - float3(0.0, 0.675, 0.0), 0.024));
                // the big side chapels, the front one, the small diagonal ones
                d = min(d, ruTower(s - float3(0.21, 0.0, -0.02), 0.35, 0.07));
                d = min(d, ruTower(p - float3(0.0, 0.0, 0.17), 0.27, 0.072));
                d = min(d, ruTower(s - float3(0.125, 0.0, 0.125), 0.22, 0.052));
                return d;
            }
            // Paint: rgb, gloss.
            float4 ruMat(float3 p, float3 n) {
                float3 s = float3(abs(p.x), p.y, p.z);
                float3 brick = float3(0.62, 0.24, 0.17), stone = float3(0.93, 0.88, 0.8);
                if (n.y > 0.72 && p.y < 0.46) return float4(0.93, 0.95, 1.0, 0.25);
                float sd = ruOnion(s - float3(0.21, 0.37, -0.02), 0.07);
                float fd = ruOnion(p - float3(0.0, 0.29, 0.17), 0.072);
                float dd = ruOnion(s - float3(0.125, 0.24, 0.125), 0.052);
                float gd = ruOnion(p - float3(0.0, 0.675, 0.0), 0.024);
                float m = min(min(sd, fd), min(dd, gd));
                if (m < 0.004) {
                    float3 c0, c1;
                    float3 q;
                    float pat;
                    if (gd == m) return float4(0.95, 0.72, 0.28, 1.0);
                    if (sd == m) {
                        q = s - float3(0.21, 0.37, -0.02);
                        pat = step(0.5, fract(atan(q.z, q.x) / TAU * 7.0 * sign(p.x) + q.y * 22.0));
                        c0 = p.x < 0.0 ? float3(0.2, 0.55, 0.32) : float3(0.2, 0.36, 0.75);
                        c1 = p.x < 0.0 ? float3(0.96, 0.8, 0.3) : float3(0.95, 0.95, 0.92);
                    } else if (fd == m) {
                        q = p - float3(0.0, 0.29, 0.17);
                        float a = fract(atan(q.z, q.x) / TAU * 12.0);
                        pat = step(0.5, fract(q.y * 24.0 + abs(a - 0.5) * 1.4));
                        c0 = float3(0.78, 0.14, 0.12); c1 = float3(0.2, 0.56, 0.36);
                    } else {
                        q = s - float3(0.125, 0.24, 0.125);
                        float a = atan(q.z, q.x) / TAU * 8.0;
                        float2 f = fract(float2(a + q.y * 18.0, a - q.y * 18.0)) - 0.5;
                        pat = p.x < 0.0 ? step(abs(f.x) + abs(f.y), 0.35) : step(0.5, fract(a * 0.7 - q.y * 24.0));
                        c0 = p.x < 0.0 ? float3(0.2, 0.5, 0.3) : float3(0.8, 0.16, 0.14);
                        c1 = p.x < 0.0 ? float3(0.95, 0.76, 0.3) : float3(0.96, 0.93, 0.88);
                    }
                    return float4(mix(c0, c1, pat), 0.9);
                }
                // tent roof: brick with pale lozenges
                if (p.y > 0.458 && p.y < 0.68) {
                    float a = atan(p.z, p.x) / TAU * 8.0;
                    float2 f = fract(float2(a + p.y * 22.0, a - p.y * 22.0)) - 0.5;
                    return float4(mix(brick, stone, step(0.32, abs(f.x) + abs(f.y)) * 0.85), 0.3);
                }
                // brick walls with white stone bands and dark arched windows
                float band = step(0.86, fract(p.y * 18.0 + 0.3));
                float wd = step(0.72, fract((p.x + p.z) * 22.0)) * step(0.3, fract(p.y * 9.0 + 0.1)) * step(fract(p.y * 9.0 + 0.1), 0.7);
                float3 c = mix(brick, stone, band);
                // the gallery round the base: a row of dark arches
                float2 ga = float2((fract((abs(n.z) > 0.5 ? p.x : p.z) * 16.0) - 0.5) / 16.0, p.y - 0.05);
                if (p.y < 0.1 && n.y < 0.5 && (abs(ga.x) < 0.017 && ga.y < 0.0 && ga.y > -0.036 || length(ga) < 0.017)) return float4(0.2, 0.12, 0.12, 0.1);
                c = mix(c, float3(0.18, 0.12, 0.12), wd * (1.0 - band) * step(0.12, p.y) * 0.8);
                return float4(c, 0.15);
            }
            float3 scene(float2 uv) {
                float H = uH(), t = uT, x = uv.x;
                float y = uv.y / H;
                float gy = H * 0.9;
                // Twilight sky: deep blue above, warm towards the horizon.
                float3 c = mix(float3(0.13, 0.18, 0.34), float3(0.42, 0.44, 0.6), smoothstep(0.0, 0.6, y));
                c = mix(c, float3(0.93, 0.68, 0.52), smoothstep(0.55, 0.9, y));
                c += float3(0.08, 0.04, 0.0) * exp(-length(float2(x - 0.85, uv.y - gy * 0.86) * float2(2.0, 4.0)));
                // Distant snowy town in the haze, left and right.
                float hz = gy - 0.03 - 0.025 * step(0.5, fract(x * 9.0)) - 0.03 * vnoise(float2(x * 14.0, 1.0));
                c = mix(c, float3(0.6, 0.55, 0.65), smoothstep(0.0, 0.002, uv.y - hz) * 0.7);
                // Snow on the square.
                float sg = gy + 0.008 * sin(x * 7.0);
                float g = smoothstep(0.0, 0.002, uv.y - sg);
                float3 snow = mix(float3(0.86, 0.88, 0.96), float3(0.72, 0.76, 0.9), smoothstep(sg, H, uv.y));
                snow += 0.05 * vnoise(float2(x * 60.0, uv.y * 120.0)) - 0.025;
                snow += float3(0.1, 0.05, 0.0) * exp(-abs(x - 0.6) * 4.0) * (1.0 - smoothstep(sg, sg + 0.15, uv.y));
                // soft shadow of the cathedral on the snow
                snow *= 1.0 - 0.28 * exp(-pow((x - 0.45) / 0.36, 2.0) - pow((uv.y - sg - 0.04) / 0.05, 2.0));
                c = mix(c, snow, g);
                // St Basil's, raymarched only inside its box.
                float2 w = float2(x - 0.5, gy + 0.01 - uv.y);
                if (abs(w.x) < 0.42 && w.y > -0.08 && w.y < 0.76) {
                    float yw = 0.32, cy = cos(yw), sy = sin(yw), pt = -0.1, cp = cos(pt), sp = sin(pt);
                    float3x3 R = float3x3(cy, 0.0, -sy, 0.0, 1.0, 0.0, sy, 0.0, cy) * float3x3(1.0, 0.0, 0.0, 0.0, cp, sp, 0.0, -sp, cp);
                    float3 ro = R * float3(w.x, w.y - 0.3, 1.0) + float3(0.0, 0.3, 0.0);
                    float3 rd = R * float3(0.0, 0.0, -1.0);
                    float tt = 0.0, md = 1e3, mt = 0.0;
                    for (int i = 0; i < 40; i++) {
                        float3 pp = ro + rd * tt;
                        float d = pp.y < -0.004 ? 1.0 : ruMap(pp);
                        if (d < md) { md = d; mt = tt; }
                        if (d < 0.0012 || tt > 2.0) break;
                        tt += d * 0.9;
                    }
                    float a = 1.0 - smoothstep(0.0, 0.0028, md - 0.0012);
                    if (a > 0.0) {
                        float3 p = ro + rd * mt;
                        float2 e = float2(0.0015, -0.0015);
                        float3 n = normalize(e.xyy * ruMap(p + e.xyy) + e.yyx * ruMap(p + e.yyx) + e.yxy * ruMap(p + e.yxy) + e.xxx * ruMap(p + e.xxx));
                        float4 m = ruMat(p, n);
                        float3 alb = m.rgb * m.rgb;
                        float3 L = normalize(float3(0.75, 0.35, 0.55));
                        float ao = clamp(0.45 + 0.55 * ruMap(p + n * 0.03) / 0.03, 0.0, 1.0);
                        float sh = clamp(0.4 + 0.6 * ruMap(p + L * 0.05) / 0.05, 0.25, 1.0);
                        float dif = clamp(dot(n, L), 0.0, 1.0) * sh;
                        float3 col = alb * (float3(1.9, 1.35, 0.95) * dif + float3(0.42, 0.5, 0.78) * (0.6 + 0.4 * n.y) * ao);
                        float3 hv = normalize(L - rd);
                        col += m.a * pow(clamp(dot(n, hv), 0.0, 1.0), 40.0) * float3(1.0, 0.8, 0.6) * 0.9 * sh;
                        col += m.a * pow(1.0 - clamp(dot(n, -rd), 0.0, 1.0), 3.0) * float3(0.4, 0.45, 0.7) * 0.4;
                        col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                        col = sqrt(clamp(col, 0.0, 1.0));
                        col = mix(col, float3(0.62, 0.6, 0.72), 0.12);
                        c = mix(c, col, a);
                    }
                }
                // Slow snow, two depths; each falls a whole number of cells per 120 s.
                for (int i = 0; i < 2; i++) {
                    float fi = float(i);
                    float sc = 11.0 + fi * 9.0;
                    float n = 30.0 + fi * 30.0;
                    float2 sp = float2(x * sc + fi * 3.7, uv.y * sc - t / 120.0 * n);
                    float2 si = floor(sp);
                    float2 sf = fract(sp) - 0.5;
                    float hs = hash2(float2(si.x, mod(si.y, n)) + fi * 17.0);
                    sf.x += 0.22 * sin(t * TAU / 15.0 + hs * 6.28) + (hs - 0.5) * 0.4;
                    sf.y += (fract(hs * 7.3) - 0.5) * 0.5;
                    float r = (0.09 - fi * 0.03);
                    c = mix(c, float3(1.0), smoothstep(r, r * 0.4, length(sf)) * step(0.62, hs) * (0.7 - fi * 0.25));
                }
                return c;
            }
            """;

    // Russia: black and gold lacquer band, one red matryoshka sticker, lit from the top left,
    // rocking round it.
    static final String SMALL = """
            // A part lit like a ball: n2 is the point relative to the part's centre over its radius.
            float3 ruLit(float3 col, float2 n2) {
                float l = dot(clamp(n2, -1.0, 1.0), float2(-0.55, 0.65));
                return col * (0.78 + 0.42 * l - 0.18 * dot(n2, n2));
            }
            float4 ring(float2 p) {
                float4 c = sBand(p, float3(0.08, 0.06, 0.05), float3(0.88, 0.62, 0.2), fit(3.0));
                float k = 2.4;
                // The doll rocks along the bottom arc, 5 to 7 o'clock and back, always upright on screen.
                float g = (0.5 + sin(uT * TAU / 24.0) / 12.0) * TAU;
                float2 d0 = (p - float2(sin(g), -cos(g)) * uR) / uW;
                float2 q = float2(d0.x, -d0.y) / k - float2(0.0, 0.22);
                float r = 0.2 * sin(uT * TAU / 2.0), cr = cos(r), sr = sin(r);
                q = float2(cr * q.x + sr * q.y, -sr * q.x + cr * q.y);
                float bd = sdEllipse(q - float2(0.0, 0.38), float2(0.42, 0.4));
                float hd = sdCircle(q - float2(0.0, 0.88), 0.28);
                float d = smin(bd, hd, 0.1);
                c = sInk(c, d, k);
                float2 nb = (q - float2(0.0, 0.38)) / float2(0.42, 0.4);
                float2 nh = (q - float2(0.0, 0.88)) / 0.28;
                c = sCol(c, d, k, ruLit(float3(0.86, 0.12, 0.1), nb));
                c = sCol(c, hd, k, ruLit(float3(0.98, 0.74, 0.2), nh));
                c = sCol(c, sdEllipse(q - float2(0.0, 0.33), float2(0.24, 0.24)), k, ruLit(float3(0.98, 0.92, 0.8), nb));
                c = sCol(c, sdCircle(q - float2(0.0, 0.33), 0.09), k, float3(0.85, 0.12, 0.1));
                c = sCol(c, sdCircle(q - float2(0.0, 0.86), 0.17), k, ruLit(float3(0.99, 0.88, 0.77), nh * 0.6));
                // one gloss highlight on the lacquer
                c = over(c, float3(1.0), 0.85 * smoothstep(0.1, 0.02, length((q - float2(-0.2, 0.5)) / float2(1.0, 1.6))));
                return c;
            }
            """;
}
