package ps.reso.instaeclipse.ui.seekbar;

/**
 * France: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/france.md
 */
final class FranceScene {

    private FranceScene() {}

    // France: the band is a ring of Paris zinc mansard roofs (standing seams, dormers, clay
    // chimney pots, a cream stone cornice). The Eiffel Tower, modelled in 3D with real proportions
    // (base 0.42 of the height, floors at 0.19 and 0.38, top at 0.92), stands on the roofs at the
    // bottom and turns a quarter turn every 24 s; a glint climbs it every 6 s, the tip blinks.
    static final String RING = """
            float frW(float s) { return 0.014 + 0.2 * pow(max(1.0 - s, 0.0), 2.6); }
            float frBox(float3 p, float3 b) { float3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0); }
            // The tower in units of its height (300 m), y up, the foot at y = 0.
            float frMap(float3 p) {
                float s = clamp(p.y, 0.0, 1.0), w = frW(s);
                float2 a = abs(p.xz);
                float th = mix(0.055, 0.016, sqrt(s));
                float leg = max(max(abs(a.x - w), abs(a.y - w)) - th, max(-p.y, p.y - 0.92)) * 0.7;
                float d = leg;
                float w1 = frW(0.19), w2 = frW(0.38);
                d = min(d, frBox(p - float3(0.0, 0.19, 0.0), float3(w1 + 0.025, 0.02, w1 + 0.025)));
                d = min(d, frBox(p - float3(0.0, 0.38, 0.0), float3(w2 + 0.02, 0.016, w2 + 0.02)));
                d = min(d, frBox(p - float3(0.0, 0.915, 0.0), float3(0.03, 0.025, 0.03)));
                float az = max(a.x, a.y), ax = min(a.x, a.y);
                float wa = frW(0.04);
                float ya = 0.05 + 0.11 * sqrt(clamp(1.0 - ax * ax / (wa * wa), 0.0, 1.0));
                d = min(d, max(length(float2(p.y - ya, az - frW(p.y))) - 0.016, p.y - 0.18));
                float2 ty = float2(length(p.xz) - mix(0.012, 0.005, clamp((p.y - 0.94) / 0.16, 0.0, 1.0)), abs(p.y - 1.02) - 0.08);
                return min(d, min(max(ty.x, ty.y), 0.0) + length(max(ty, 0.0)));
            }
            float4 frTower(float2 q, float px) {
                // q: H units, x right, y up from the foot. Quick reject outside the tower's box.
                if (abs(q.x) > 0.34 || q.y < -0.06 || q.y > 1.14) return float4(0.0);
                float yaw = 0.38 + 0.14 * sin(uT * TAU / 12.0), pit = -0.08;
                float3 ro = float3(q.x, q.y - 0.5, 1.2), rd = float3(0.0, 0.0, -1.0), L = normalize(float3(-0.5, 0.55, 0.68));
                ro.yz = rot(ro.yz, pit); rd.yz = rot(rd.yz, pit); L.yz = rot(L.yz, pit);
                ro.xz = rot(ro.xz, yaw); rd.xz = rot(rd.xz, yaw); L.xz = rot(L.xz, yaw);
                ro.y += 0.5;
                float t = 0.0, md = 1e3, mt = 0.0;
                for (int i = 0; i < 32; i++) {
                    float d = frMap(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.002 || t > 2.4) break;
                    t += max(d * 0.9, 0.004);
                }
                float ol = clamp(0.5 - (md - 0.002 - 1.1 * px) / px, 0.0, 1.0);
                if (ol <= 0.0) return float4(0.0);
                float a = clamp(0.5 - (md - 0.002) / px, 0.0, 1.0);
                float3 p = ro + rd * mt;
                float2 e = float2(0.004, -0.004);
                float3 n = normalize(e.xyy * frMap(p + e.xyy) + e.yyx * frMap(p + e.yyx) + e.yxy * frMap(p + e.yxy) + e.xxx * frMap(p + e.xxx));
                float sh = 1.0, st = 0.02;
                for (int i = 0; i < 6; i++) { float d = frMap(p + n * 0.006 + L * st); sh = min(sh, 6.0 * d / st); st += max(d, 0.03); }
                sh = clamp(sh, 0.0, 1.0);
                float ao = clamp(0.4 + 0.6 * frMap(p + n * 0.04) / 0.04, 0.0, 1.0);
                // Eiffel Tower brown: darker at the foot, lighter towards the top.
                float3 alb = mix(float3(0.33, 0.22, 0.14), float3(0.58, 0.42, 0.28), clamp(p.y * 1.3, 0.0, 1.0));
                float s2 = max(abs(p.x), abs(p.z)) > min(abs(p.x), abs(p.z)) ? p.z + p.x : p.x - p.z;
                float lat = min(abs(fract((p.y + s2) * 11.0) - 0.5), abs(fract((p.y - s2) * 11.0) - 0.5));
                alb *= 0.86 + 0.22 * smoothstep(0.16, 0.04, lat);
                if (abs(p.y - 0.19) < 0.022 || abs(p.y - 0.38) < 0.018) alb = float3(0.62, 0.47, 0.32);
                float3 V = -rd;
                float dif = clamp(dot(n, L), 0.0, 1.0) * sh, wrap = clamp(dot(n, L) * 0.5 + 0.5, 0.0, 1.0);
                float3 col = alb * (float3(1.7, 1.5, 1.25) * dif + float3(0.3, 0.34, 0.44) * (0.55 + 0.45 * n.y) * ao + float3(0.2, 0.12, 0.07) * wrap);
                col += 0.35 * pow(clamp(dot(n, normalize(L + V)), 0.0, 1.0), 24.0) * sh;
                col += float3(0.5, 0.6, 0.75) * pow(1.0 - clamp(dot(n, V), 0.0, 1.0), 3.0) * 0.35 * ao;
                float g = fract(uT / 6.0) * 1.3 - 0.1;
                col += float3(1.0, 0.78, 0.4) * smoothstep(0.05, 0.0, abs(p.y - g)) * 0.7;
                col = col / (col + 0.75) * 1.6;
                float4 c = float4(float3(0.08, 0.05, 0.03) * ol, ol);
                return over(c, col, a);
            }
            float4 ring(float2 p) {
                float v = rv(p);
                if (v > 1.3) return float4(0.0);
                // The tower's own sector at the bottom: it may reach over the photo to rv -5.5.
                float S = 5.7;
                float2 tq = float2(p.x / uW, (uR + 0.85 * uW - p.y) / uW);
                float bl = smoothstep(0.85, 1.0, sin(uT * TAU / 2.0));
                float tipd = length(tq - float2(0.0, 1.1 * S));
                if (v < -2.4) {
                    if (p.y < 0.0) return float4(0.0);
                    float4 t0 = frTower(tq / S, 1.0 / (uW * S));
                    return over(t0, float3(1.0, 0.85, 0.55), bl * clamp(1.0 - tipd / 0.45, 0.0, 1.0) * 0.9);
                }
                float4 c = float4(0.0);
                float sm = clamp((uW - 8.0) / 6.0, 0.0, 1.0);
                float2 r = p / max(length(p), 1e-3);
                // Dark rim and the cream stone cornice on the outer edge.
                c = over(c, float3(0.07, 0.07, 0.09), fill(abs(v) - 0.72) * 0.9);
                c = over(c, float3(0.86, 0.8, 0.69) * (0.85 + 0.2 * clamp(-r.x - r.y, -1.0, 1.0)), fill(abs(v - 0.56) - 0.1));
                // Zinc mansard: steep sides, a flatter top, seen from above and lit from the top left.
                float slope = v < -0.22 ? -2.2 : (v > 0.22 ? 2.6 : 0.35 * v / 0.22);
                float id, id2;
                float2 g = cells(p, fit(mix(1.4, 0.62, sm)), 0.0, id);
                float sw = mix(1.8, 1.0, sm);
                float seam = smoothstep(0.07 * sw, 0.0, abs(g.x));
                float side = smoothstep(0.12 * sw, 0.02, abs(g.x - 0.07 * sw)) - smoothstep(0.12 * sw, 0.02, abs(g.x + 0.07 * sw));
                float2 tg = float2(-r.y, r.x);
                float3 n = normalize(float3(r * slope * 0.55 + tg * side * 0.35, 1.0));
                float3 L = normalize(float3(-0.45, -0.6, 0.65));
                float dif = clamp(dot(n, L), 0.0, 1.0);
                float3 zinc = float3(0.36, 0.41, 0.48) * (0.88 + 0.12 * hash(id * 3.1));
                float3 zc = zinc * (0.42 + 0.85 * dif) + float3(0.9, 0.95, 1.0) * pow(clamp(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0, 1.0), 30.0) * 0.3;
                zc += float3(0.08) * seam * dif;
                c = over(c, zc, band(p));
                // Dormers on the outer slope and clay chimney pots on the inner side.
                float2 h = cells(p, fit(mix(9.0, 4.0, sm)), 0.0, id2);
                float ds = mix(1.45, 1.0, sm);
                h.x /= ds;
                float2 dq = float2(h.x, v - 0.28);
                float dor = sdBox(dq, float2(0.15, 0.13));
                c = over(c, float3(0.1, 0.1, 0.12), fill(dor - 0.07) * 0.8);
                float lit = step(0.55, hash(id2 * 1.7 + 0.3));
                c = over(c, float3(0.9, 0.86, 0.77), fill(dor));
                c = over(c, mix(float3(0.16, 0.2, 0.27), float3(1.0, 0.8, 0.45), lit), fill(sdBox(dq + float2(0.0, -0.02), float2(0.08, 0.08))));
                c = over(c, zinc * 1.25, fill(sdBox(dq + float2(0.0, 0.17), float2(0.25, 0.05))));
                float2 cq = float2(h.x - 1.0, v + 0.3);
                float pots = sdBox(cq, float2(0.24, 0.1));
                c = over(c, float3(0.1, 0.08, 0.08), fill(pots - 0.06) * 0.8 * step(0.4, hash(id2 * 5.3)));
                float3 clay = float3(0.72, 0.42, 0.3) * (0.85 + 0.3 * clamp(-cq.y * 4.0, -1.0, 1.0));
                c = over(c, clay, fill(pots) * step(0.4, hash(id2 * 5.3)));
                // The tower stands on the roofs at the bottom, with a soft contact shadow.
                c = over(c, float3(0.0), 0.5 * exp(-tq.x * tq.x * 0.5 - (tq.y - 0.35) * (tq.y - 0.35) * 2.5) * band(p));
                float4 tw = frTower(tq / S, 1.0 / (uW * S));
                c = tw + c * (1.0 - tw.a);
                // Tip light: a warm blink every 2 s.
                c = over(c, float3(1.0, 0.85, 0.55), bl * clamp(1.0 - tipd / 0.45, 0.0, 1.0) * 0.9);
                return c;
            }
            """;

    // France: Paris at dusk from the Seine. A violet-to-amber sky, the Eiffel Tower in 3D on the
    // right lit gold from inside and by the last light, Haussmann blocks (cream stone, zinc
    // mansards, lit windows) along the quay and the river below with lamp reflections. Once a
    // minute the tower sparkles for a few seconds.
    static final String CHAT = """
            float frW(float s) { return 0.014 + 0.2 * pow(max(1.0 - s, 0.0), 2.6); }
            float frBox(float3 p, float3 b) { float3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0); }
            // The tower in units of its height (300 m), y up, the foot at y = 0.
            float frMap(float3 p) {
                float s = clamp(p.y, 0.0, 1.0), w = frW(s);
                float2 a = abs(p.xz);
                float th = mix(0.045, 0.012, sqrt(s));
                float d = max(max(abs(a.x - w), abs(a.y - w)) - th, max(-p.y, p.y - 0.92)) * 0.7;
                float w1 = frW(0.19), w2 = frW(0.38);
                d = min(d, frBox(p - float3(0.0, 0.19, 0.0), float3(w1 + 0.02, 0.016, w1 + 0.02)));
                d = min(d, frBox(p - float3(0.0, 0.38, 0.0), float3(w2 + 0.015, 0.012, w2 + 0.015)));
                d = min(d, frBox(p - float3(0.0, 0.915, 0.0), float3(0.026, 0.022, 0.026)));
                float az = max(a.x, a.y), ax = min(a.x, a.y);
                float wa = frW(0.04);
                float ya = 0.05 + 0.11 * sqrt(clamp(1.0 - ax * ax / (wa * wa), 0.0, 1.0));
                d = min(d, max(length(float2(p.y - ya, az - frW(p.y))) - 0.012, p.y - 0.18));
                float2 ty = float2(length(p.xz) - mix(0.01, 0.004, clamp((p.y - 0.94) / 0.16, 0.0, 1.0)), abs(p.y - 1.02) - 0.08);
                return min(d, min(max(ty.x, ty.y), 0.0) + length(max(ty, 0.0)));
            }
            // The tower lit by the last light from the left and gold from inside. q in H units.
            float4 frTower(float2 q, float px, float spark) {
                if (abs(q.x) > 0.3 || q.y < 0.0 || q.y > 1.12) return float4(0.0);
                float yaw = 0.42, pit = -0.06;
                float3 ro = float3(q.x, q.y - 0.5, 1.2), rd = float3(0.0, 0.0, -1.0), L = normalize(float3(-0.75, 0.3, 0.55));
                ro.yz = rot(ro.yz, pit); rd.yz = rot(rd.yz, pit); L.yz = rot(L.yz, pit);
                ro.xz = rot(ro.xz, yaw); rd.xz = rot(rd.xz, yaw); L.xz = rot(L.xz, yaw);
                ro.y += 0.5;
                float t = 0.0, md = 1e3, mt = 0.0;
                for (int i = 0; i < 40; i++) {
                    float d = frMap(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.0015 || t > 2.4) break;
                    t += max(d * 0.9, 0.003);
                }
                float a = clamp(0.5 - (md - 0.0015) / px, 0.0, 1.0);
                if (a <= 0.0) return float4(0.0);
                float3 p = ro + rd * mt;
                float2 e = float2(0.003, -0.003);
                float3 n = normalize(e.xyy * frMap(p + e.xyy) + e.yyx * frMap(p + e.yyx) + e.yxy * frMap(p + e.yxy) + e.xxx * frMap(p + e.xxx));
                float sh = 1.0, st = 0.02;
                for (int i = 0; i < 6; i++) { float d = frMap(p + n * 0.005 + L * st); sh = min(sh, 6.0 * d / st); st += max(d, 0.03); }
                sh = clamp(sh, 0.0, 1.0);
                float ao = clamp(0.35 + 0.65 * frMap(p + n * 0.03) / 0.03, 0.0, 1.0);
                float3 alb = mix(float3(0.33, 0.22, 0.14), float3(0.58, 0.42, 0.28), clamp(p.y * 1.3, 0.0, 1.0));
                float s2 = max(abs(p.x), abs(p.z)) > min(abs(p.x), abs(p.z)) ? p.z + p.x : p.x - p.z;
                float lat = min(abs(fract((p.y + s2) * 20.0) - 0.5), abs(fract((p.y - s2) * 20.0) - 0.5));
                float3 V = -rd;
                float web = smoothstep(0.2, 0.04, lat) * smoothstep(0.15, 0.45, abs(dot(n, V)));
                float dif = clamp(dot(n, L), 0.0, 1.0) * sh;
                float3 col = alb * (float3(1.3, 0.85, 0.6) * dif + float3(0.28, 0.25, 0.42) * (0.5 + 0.5 * n.y) * ao);
                col += alb * float3(1.0, 0.55, 0.18) * (0.3 + 0.75 * web) * (0.45 + 0.55 * ao);
                col += 0.3 * pow(clamp(dot(n, normalize(L + V)), 0.0, 1.0), 20.0) * sh * float3(1.0, 0.8, 0.6);
                col += float3(0.5, 0.45, 0.7) * pow(1.0 - clamp(dot(n, V), 0.0, 1.0), 3.0) * 0.25;
                float2 sc = floor(q * 140.0);
                float tw = step(0.9, hash2(sc + floor(uT * 5.0) * 3.1)) * spark;
                col += float3(1.0, 0.97, 0.88) * tw * 1.5;
                return float4(col / (col + 0.55) * 1.25, a);
            }
            float3 scene(float2 uv) {
                float H = uH(), t = uT, x = uv.x, y = uv.y;
                float yq = H - 0.24;
                // Dusk sky: indigo above, violet, rose and amber at the horizon.
                float k = clamp(y / (yq - 0.1), 0.0, 1.0);
                float3 c = mix(float3(0.1, 0.1, 0.22), float3(0.3, 0.24, 0.42), smoothstep(0.0, 0.55, k));
                c = mix(c, float3(0.72, 0.42, 0.42), smoothstep(0.55, 0.85, k));
                c = mix(c, float3(0.96, 0.66, 0.4), smoothstep(0.82, 1.0, k));
                c += float3(0.25, 0.14, 0.05) * exp(-length((uv - float2(0.08, yq - 0.18)) * float2(1.2, 3.0)) * 3.0);
                float cl = fbm(float2(x * 3.0 + 1.3, y * 9.0));
                c = mix(c, mix(float3(0.42, 0.3, 0.45), float3(0.95, 0.62, 0.5), k * k), smoothstep(0.55, 0.8, cl) * 0.35 * smoothstep(0.35, 0.7, k));
                float st = step(0.996, hash2(floor(uv * 260.0))) * (1.0 - smoothstep(0.1, 0.4, k));
                c += float3(0.5) * st * (0.6 + 0.4 * sin(t * TAU / 10.0 + hash2(floor(uv * 260.0)) * 30.0));
                // The tower, a little behind the quay, with its sparkle once a minute.
                float S = 0.7, tx = 0.72, ty = yq - 0.08;
                float2 tq = float2(x - tx, ty - y) / S;
                float spark = smoothstep(0.0, 0.01, fract(t / 60.0)) * smoothstep(0.09, 0.07, fract(t / 60.0));
                c += float3(0.35, 0.2, 0.06) * exp(-length(tq - float2(0.0, 0.25)) * 5.0) * 0.5;
                // Beacon: a soft beam sweeping round from the top every 24 s.
                float ba = t * TAU / 24.0;
                float2 bq = float2(x - tx, y - (ty - 1.0 * S));
                float bl = cos(ba) * 0.9;
                float beam = exp(-abs(bq.y + bq.x * 0.03) * 160.0) * step(0.0, bq.x * bl) * clamp(1.0 - abs(bq.x) / max(abs(bl), 0.01), 0.0, 1.0);
                c += float3(1.0, 0.9, 0.7) * beam * 0.35;
                float3 sky = c;
                float4 tw = frTower(tq, 1.0 / (uRes.x * S), spark);
                c = mix(c, tw.rgb / max(tw.a, 0.001), tw.a);
                // Haussmann blocks: a hazy far row, then the near row along the quay.
                for (int r = 0; r < 2; r++) {
                    float fr = float(r);
                    float cw = 0.2 - 0.06 * fr;
                    float bx = x + 0.37 * fr;
                    float ci = floor(bx / cw), lx = fract(bx / cw) * cw;
                    float top = yq - 0.2 + 0.08 * fr - 0.035 * hash(ci * 2.3 + fr * 9.0);
                    float rh = 0.05 - 0.015 * fr;
                    float sl = clamp((y - top) / rh, 0.0, 1.0);
                    float roof = max(abs(lx - cw * 0.5) - cw * 0.5 + (1.0 - sl) * rh * 0.7, max(top - y, y - top - rh));
                    float wall = max(abs(lx - cw * 0.5) - cw * 0.5, top + rh - y);
                    float haze = fr == 0.0 ? 0.55 : 0.0;
                    float3 stone = mix(float3(0.78, 0.66, 0.55), float3(0.5, 0.4, 0.42), clamp((y - top) / 0.25, 0.0, 1.0));
                    stone *= 0.85 + 0.15 * smoothstep(0.0, cw, lx);
                    float2 wq = float2(fract(lx / (cw / 5.0)) - 0.5, fract((y - top - rh) / 0.032) - 0.5);
                    float win = step(abs(wq.x), 0.2) * step(abs(wq.y), 0.28) * step(top + rh + 0.01, y) * step(0.04, abs(lx - cw * 0.5) - cw * 0.0);
                    float wid = hash(floor(bx / (cw / 5.0)) * 1.3 + floor((y - top - rh) / 0.032) * 7.0 + fr);
                    float lit = step(fract(wid + t / 120.0), 0.3);
                    stone = mix(stone, mix(float3(0.25, 0.22, 0.3), float3(1.0, 0.75, 0.42), lit), win * (1.0 - fr * 0.5));
                    float bal = step(abs(y - top - rh - 0.069), 0.004) + step(abs(y - top - rh - 0.165), 0.004);
                    stone = mix(stone, float3(0.15, 0.13, 0.16), bal * 0.7);
                    float3 zinc = mix(float3(0.42, 0.45, 0.55), float3(0.28, 0.3, 0.38), sl);
                    float dx = abs(fract(lx / 0.04) - 0.5) * 0.04;
                    float dorm = max(max(dx - 0.006, top + rh * 0.35 - y), y - top - rh * 0.85);
                    zinc = mix(zinc, mix(float3(0.2, 0.2, 0.26), float3(1.0, 0.8, 0.5), step(0.6, hash(floor(bx / 0.04) + fr * 5.0))), fillp(dorm, 1.0));
                    float2 ch = float2(lx - cw * (0.2 + 0.6 * hash(ci * 5.1 + fr)), y - top);
                    float stack = sdBox(ch + float2(0.0, 0.012), float2(0.014 - 0.004 * fr, 0.014));
                    // Haze from the sky, not from what is behind, so the tower never shows through the roofs.
                    float3 fog = mix(sky, float3(0.6, 0.45, 0.5), 0.4);
                    float3 bcol = mix(stone, fog, haze);
                    c = mix(c, mix(zinc, fog, haze), fillp(roof, 1.0));
                    c = mix(c, mix(float3(0.55, 0.36, 0.3), fog, haze), fillp(stack, 1.0));
                    c = mix(c, bcol, fillp(wall, 1.0));
                }
                // Quay wall with lamps, then the Seine mirroring the sky and the lights.
                float qw = step(yq, y) * step(y, yq + 0.035);
                c = mix(c, float3(0.42, 0.34, 0.33) * (0.8 + 0.2 * step(0.5, fract(x * 30.0))), qw);
                float lx2 = abs(fract(x / 0.11) - 0.5) * 0.11;
                float lamp = length(float2(lx2, y - (yq - 0.012)));
                c += float3(1.0, 0.75, 0.4) * exp(-lamp * 260.0) * 0.9;
                if (y > yq + 0.035) {
                    float wy = y - yq - 0.035;
                    float rip = vnoise(float2(x * 40.0, wy * 140.0 + sin(t * TAU / 20.0) * 1.5));
                    float3 w = mix(float3(0.62, 0.4, 0.38), float3(0.12, 0.12, 0.22), clamp(wy / 0.2, 0.0, 1.0));
                    w += float3(1.0, 0.72, 0.38) * exp(-lx2 * 140.0) * smoothstep(0.45, 0.75, rip) * 0.7;
                    w += float3(1.0, 0.7, 0.3) * exp(-abs(x - tx) * 40.0) * smoothstep(0.4, 0.8, rip) * 0.6 * (1.0 + spark);
                    float lin = smoothstep(0.0, 0.5, abs(fract(wy * 90.0 + t / 12.0) - 0.5) - 0.3);
                    c = w * (0.9 + 0.15 * lin);
                }
                return c;
            }
            """;


    // France: two-tone zinc band, the Eiffel Tower as a bold sticker standing on it at the bottom,
    // lit from the left with one gold highlight; a glint climbs it every 4 s.
    static final String SMALL = """
            float frSW(float y) { return 0.05 + 0.42 * pow(clamp(1.0 - (y + 0.2) / 1.2, 0.0, 1.0), 2.4); }
            float4 ring(float2 p) {
                float4 c = sBand(p, float3(0.44, 0.5, 0.58), float3(0.32, 0.36, 0.43), fit(2.4));
                float k = 2.9;
                float2 q = sAt(p, 0.5, k) + float2(0.0, 0.05);
                q.x = -q.x;
                // The A: legs curving in to the needle, the arch cut under the first floor.
                float y = q.y;
                float d = max(abs(q.x) - frSW(y), max(-0.2 - y, y - 1.0));
                d = max(d, -sdEllipse(q - float2(0.0, -0.2), float2(frSW(-0.2) - 0.16, 0.24)));
                d = min(d, sdBox(q - float2(0.0, 0.1), float2(frSW(0.1) + 0.06, 0.045)));
                d = min(d, sdBox(q - float2(0.0, 0.36), float2(frSW(0.36) + 0.05, 0.035)));
                d = min(d, sdBox(q - float2(0.0, 1.07), float2(0.025, 0.12)));
                c = sInk(c, d, k);
                float3 br = mix(float3(0.42, 0.28, 0.17), float3(0.7, 0.52, 0.34), clamp(y + 0.3, 0.0, 1.0));
                br *= 0.72 + 0.5 * clamp(0.5 - q.x / (frSW(y) * 2.0 + 0.01), 0.0, 1.0);
                float hl = smoothstep(0.06, 0.0, abs(q.x + frSW(y) * 0.45)) * 0.5;
                float gl = smoothstep(0.08, 0.0, abs(y - (fract(uT / 4.0) * 1.5 - 0.25)));
                br = mix(br, float3(1.0, 0.86, 0.55), max(hl * 0.6, gl * 0.8));
                c = sCol(c, d, k, br);
                return c;
            }
            """;
}
