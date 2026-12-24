package ps.reso.instaeclipse.ui.seekbar;

/**
 * Jordan: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/jordan.md
 */
final class JordanScene {

    private JordanScene() {}

    // Jordan: Al-Khazneh, Petra's Treasury, carved into a cliff where the rose sandstone band swells at
    // 6 o'clock and rises over the photo's edge (raymarched, real shadows); the band a rounded
    // moulding with swirling strata and a glint of sun running round it.
    static final String RING = """
            float jorBox(float3 p, float3 b) { float3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0); }
            float jorTri(float2 p, float hw, float h) { float2 q = float2(abs(p.x), p.y); return max(dot(q - float2(0.0, h), normalize(float2(h, hw))), -q.y); }
            // The facade, 10 units tall, base at y = 0, cliff face at z = 0, recess back wall at z = -1.4.
            float jorMap(float3 p) {
                float ax = abs(p.x);
                float rock = max(p.z, -max(sdBox(p.xy - float2(0.0, 5.3), float2(3.45, 5.6)), -p.z - 1.4));
                float d = jorBox(p - float3(0.0, 0.18, -1.0), float3(3.35, 0.18, 0.45));
                // Lower storey: six columns with blocked capitals, entablature, the central pediment.
                float cx = 0.55 + 1.1 * clamp(floor(ax / 1.1), 0.0, 2.0);
                float3 c = float3(ax - cx, p.y, p.z + 0.62);
                d = min(d, max(length(c.xz) - 0.21, abs(p.y - 2.0) - 1.65));
                d = min(d, jorBox(c - float3(0.0, 3.72, 0.0), float3(0.28, 0.14, 0.28)));
                d = min(d, jorBox(p - float3(0.0, 4.12, -0.9), float3(3.35, 0.26, 0.55)));
                d = min(d, max(jorTri(p.xy - float2(0.0, 4.38), 2.25, 0.95), abs(p.z + 0.95) - 0.5));
                d = min(d, jorBox(p - float3(0.0, 5.1, -1.15), float3(3.35, 0.3, 0.27)));
                // Upper storey: tholos with cone and urn, side pavilions with half pediments.
                float r = length(float2(p.x, p.z + 0.8));
                d = min(d, max(r - 0.78, abs(p.y - 6.65) - 1.25));
                d = min(d, max(r - 0.92, abs(p.y - 8.0) - 0.13));
                d = min(d, max(r - 0.92 * clamp((9.05 - p.y) / 0.92, 0.0, 1.0), abs(p.y - 8.6) - 0.46) * 0.7);
                d = min(d, sdEllipse(float2(r, p.y - 9.48), float2(0.3, 0.38)));
                float px = ax < 2.4 ? 1.78 : 3.02;
                d = min(d, max(length(float2(ax - px, p.z + 0.85)) - 0.16, abs(p.y - 6.65) - 1.25));
                d = min(d, jorBox(p - float3(0.0, 8.05, -0.95), float3(3.35, 0.16, 0.42)) + step(ax, 1.45) * 9.0);
                d = min(d, max(max(jorTri(p.xy - float2(0.0, 8.2), 3.4, 1.45), abs(p.z + 1.0) - 0.42), 1.5 - ax));
                return min(rock, d);
            }
            float4 jorHero(float2 q) {
                // q: strokes, x right, y up on screen; the hero stands at 6 o'clock with its base on
                // the band's outer edge and rises over the photo: a cliff block with the facade in it.
                float top = 5.3 - 0.22 * q.x * q.x + 0.3 * (vnoise(float2(q.x * 2.0, 2.0)) - 0.5);
                float blk = max(sdBox(float2(q.x * (1.0 + 0.07 * (q.y - 1.0)), q.y - 2.1), float2(2.3, 3.2)) - 0.25 + 0.15 * vnoise(q * 2.5), q.y - top);
                float R = uR / uW;
                float bd = abs(length(q - float2(0.0, R)) - R) - 0.5;
                float sm = smin(blk, bd, 0.45);
                if (sm > 0.4 || abs(q.x) > 3.4) return float4(0.0);
                float keep = 1.0 - smoothstep(-0.05, 0.2, blk) * fill(bd);
                float4 c = over(float4(0.0), float3(0.09, 0.03, 0.03), fill(sm - 0.12) * 0.92 * keep);
                float a = fill(sm) * keep;
                if (a <= 0.0) return c;
                float S = 0.5;
                float2 u = (q - float2(0.0, -0.75)) / S;
                float yaw = 0.32;
                float3 ro = float3(u, 4.0), rd = float3(0.0, 0.0, -1.0);
                ro.xz = rot(ro.xz, yaw); rd.xz = rot(rd.xz, yaw);
                float t = 0.0;
                for (int i = 0; i < 32; i++) {
                    float d = jorMap(ro + rd * t);
                    if (d < 0.01 || t > 8.0) break;
                    t += d;
                }
                float3 pp = ro + rd * t;
                float2 e = float2(0.03, -0.03);
                float3 n = normalize(e.xyy * jorMap(pp + e.xyy) + e.yyx * jorMap(pp + e.yyx) + e.yxy * jorMap(pp + e.yxy) + e.xxx * jorMap(pp + e.xxx));
                float sw = sin(uT * TAU / 24.0);
                float3 L = normalize(float3(-0.55 + 0.3 * sw, 0.7, 0.55));
                L.xz = rot(L.xz, yaw);
                float sh = 1.0, st = 0.08;
                for (int i = 0; i < 7; i++) { float h = jorMap(pp + n * 0.02 + L * st); sh = min(sh, 6.0 * h / st); st += clamp(h, 0.15, 0.8); }
                sh = clamp(sh, 0.0, 1.0);
                float ao = clamp(0.45 + 0.55 * jorMap(pp + n * 0.5) / 0.5, 0.0, 1.0);
                ao *= smoothstep(-1.5, -0.3, pp.z) * 0.7 + 0.3;
                // Rose sandstone with its strata; the facade itself a smoother, paler cut.
                float sb = sin(pp.y * 2.3 + 1.6 * vnoise(pp.xy * 0.7 + 3.0));
                float3 alb = mix(float3(0.7, 0.34, 0.29), float3(0.84, 0.52, 0.42), 0.5 + 0.5 * sb);
                alb = mix(alb, float3(0.48, 0.22, 0.24), smoothstep(0.75, 1.0, -sb) * 0.6);
                if (pp.z < -0.05) alb = float3(0.93, 0.63, 0.52);
                if (abs(pp.x) < 0.5 && pp.y < 3.1 && pp.z < -1.3) alb *= 0.35;
                float dif = max(dot(n, L), 0.0) * sh;
                float3 h = normalize(L - rd);
                float3 col = alb * alb * (float3(2.6, 2.1, 1.65) * dif + float3(0.42, 0.33, 0.4) * (0.5 + 0.5 * n.y) * ao)
                        + float3(1.0, 0.85, 0.7) * pow(max(dot(n, h), 0.0), 30.0) * 0.35 * sh;
                col += alb * float3(0.35, 0.12, 0.08) * pow(1.0 - max(-dot(n, rd), 0.0), 3.0) * ao;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                return over(c, sqrt(clamp(col, 0.0, 1.0)), a);
            }
            float4 ring(float2 p) {
                float v = rv(p);
                float tu = turns(p);
                if (v > 1.2 || v < (abs(tu - 0.5) < 0.07 ? -5.8 : -2.3)) return float4(0.0);
                float4 c = float4(0.0);
                // The band: a rounded sandstone moulding, lit from the top left.
                float2 rh = p / max(length(p), 1.0);
                float s = clamp(v * 2.0, -1.0, 1.0) * 0.9;
                float3 n = float3(rh * s, sqrt(1.0 - s * s));
                float3 L = normalize(float3(-0.5, -0.65, 0.6));
                float dif = max(dot(n, L), 0.0);
                float2 w = p / uW;
                float sb = sin(v * 3.2 + 2.4 * vnoise(w * 0.45) + 1.2 * vnoise(w * 1.3 + 4.0));
                float3 alb = mix(float3(0.75, 0.38, 0.31), float3(0.9, 0.62, 0.48), 0.5 + 0.5 * sb);
                alb = mix(alb, float3(0.93, 0.8, 0.62), smoothstep(0.8, 1.0, sb) * 0.7);
                alb = mix(alb, float3(0.45, 0.2, 0.23), smoothstep(0.7, 1.0, -sb) * 0.7);
                float3 col = alb * (0.38 + 0.8 * dif) + float3(1.0, 0.88, 0.75) * pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 24.0) * 0.3;
                c = over(c, float3(0.12, 0.04, 0.04), fill(abs(v) - 0.66) * 0.9);
                c = over(c, col, band(p));
                // A warm glint of sun runs round the moulding once in 24 s.
                float gl = fract(tu - uT / 24.0 + 0.5) - 0.5;
                c = over(c, float3(1.0, 0.9, 0.72), exp(-gl * gl * ringLen() * ringLen() * 0.05) * fill(abs(v + 0.18) - 0.2) * 0.8);
                float4 hero = jorHero(-at(p, 0.5));
                return hero + c * (1.0 - hero.a);
            }
            """;

    // Jordan: the Siq. Dark curving canyon walls down both edges, a sliver of sky above, and where the
    // gorge opens at the bottom the Treasury stands in sunlight (raymarched). The sunlit patch on it
    // slides slowly and dust drifts through the light.
    static final String CHAT = """
            float jorBox(float3 p, float3 b) { float3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0); }
            float jorTri(float2 p, float hw, float h) { float2 q = float2(abs(p.x), p.y); return max(dot(q - float2(0.0, h), normalize(float2(h, hw))), -q.y); }
            // The facade, 10 units tall, base at y = 0, cliff face at z = 0, recess back wall at z = -1.4.
            float jorMap(float3 p) {
                float ax = abs(p.x);
                float rock = max(p.z, -max(sdBox(p.xy - float2(0.0, 5.3), float2(3.45, 5.6)), -p.z - 1.4));
                float d = jorBox(p - float3(0.0, 0.18, -1.0), float3(3.35, 0.18, 0.45));
                float cx = 0.55 + 1.1 * clamp(floor(ax / 1.1), 0.0, 2.0);
                float3 c = float3(ax - cx, p.y, p.z + 0.62);
                d = min(d, max(length(c.xz) - 0.21, abs(p.y - 2.0) - 1.65));
                d = min(d, jorBox(c - float3(0.0, 3.72, 0.0), float3(0.28, 0.14, 0.28)));
                d = min(d, jorBox(p - float3(0.0, 4.12, -0.9), float3(3.35, 0.26, 0.55)));
                d = min(d, max(jorTri(p.xy - float2(0.0, 4.38), 2.25, 0.95), abs(p.z + 0.95) - 0.5));
                d = min(d, jorBox(p - float3(0.0, 5.1, -1.15), float3(3.35, 0.3, 0.27)));
                float r = length(float2(p.x, p.z + 0.8));
                d = min(d, max(r - 0.78, abs(p.y - 6.65) - 1.25));
                d = min(d, max(r - 0.92, abs(p.y - 8.0) - 0.13));
                d = min(d, max(r - 0.92 * clamp((9.05 - p.y) / 0.92, 0.0, 1.0), abs(p.y - 8.6) - 0.46) * 0.7);
                d = min(d, sdEllipse(float2(r, p.y - 9.48), float2(0.3, 0.38)));
                float px = ax < 2.4 ? 1.78 : 3.02;
                d = min(d, max(length(float2(ax - px, p.z + 0.85)) - 0.16, abs(p.y - 6.65) - 1.25));
                d = min(d, jorBox(p - float3(0.0, 8.05, -0.95), float3(3.35, 0.16, 0.42)) + step(ax, 1.45) * 9.0);
                d = min(d, max(max(jorTri(p.xy - float2(0.0, 8.2), 3.4, 1.45), abs(p.z + 1.0) - 0.42), 1.5 - ax));
                return min(rock, d);
            }
            // Rose sandstone with its strata, by height and a wobble.
            float3 jorStone(float2 w, float n) {
                float sb = sin(w.y * 2.2 + 1.8 * n);
                float3 a = mix(float3(0.72, 0.36, 0.3), float3(0.88, 0.58, 0.45), 0.5 + 0.5 * sb);
                a = mix(a, float3(0.93, 0.78, 0.6), smoothstep(0.8, 1.0, sb) * 0.6);
                return mix(a, float3(0.46, 0.21, 0.24), smoothstep(0.75, 1.0, -sb) * 0.6);
            }
            // The light: the sun's patch slides across the cliff and the facade in 120 s.
            float jorSun(float2 uv) {
                float e = 0.3 + 0.14 * sin(uT * TAU / 120.0);
                return smoothstep(-0.02, 0.02, (uv.x - e) * 0.85 + (uv.y - uH() * 0.75) * 0.5);
            }
            float3 scene(float2 uv) {
                float H = uH(), x = uv.x, y = uv.y;
                // Far cliff in the gorge, lit warm where the sun reaches.
                float n0 = vnoise(uv * float2(6.0, 3.0));
                float sun = jorSun(uv);
                float3 far = mix(float3(0.8, 0.47, 0.4), jorStone(uv * float2(1.0, 5.0), n0), 0.45);
                float deep = smoothstep(H * 0.25, H * 0.9, y);
                float3 c = far * (float3(0.26, 0.2, 0.22) + float3(0.2, 0.16, 0.15) * deep + float3(0.62, 0.5, 0.38) * sun * deep);
                // A sliver of evening sky at the top.
                c = mix(c, mix(float3(0.98, 0.83, 0.62), float3(0.55, 0.68, 0.86), smoothstep(0.2, 0.0, y)), smoothstep(0.32, 0.18, y + 0.1 * n0));
                // The Treasury, marched only inside its box.
                float2 bc = float2(0.5, H * 0.95);
                float S = 0.057;
                float2 u = float2(x - bc.x, bc.y - y) / S;
                if (abs(u.x) < 4.6 && u.y > -0.5 && u.y < 11.4) {
                    float yaw = -0.2;
                    float3 ro = float3(u, 4.0), rd = float3(0.0, 0.0, -1.0);
                    ro.xz = rot(ro.xz, yaw); rd.xz = rot(rd.xz, yaw);
                    float t = 0.0;
                    for (int i = 0; i < 40; i++) {
                        float d = jorMap(ro + rd * t);
                        if (d < 0.008 || t > 8.0) break;
                        t += d;
                    }
                    float3 pp = ro + rd * t;
                    float2 e = float2(0.03, -0.03);
                    float3 nn = normalize(e.xyy * jorMap(pp + e.xyy) + e.yyx * jorMap(pp + e.yyx) + e.yxy * jorMap(pp + e.yxy) + e.xxx * jorMap(pp + e.xxx));
                    float3 L = normalize(float3(-0.5, 0.6, 0.6));
                    L.xz = rot(L.xz, yaw);
                    float sh = 1.0, st = 0.08;
                    for (int i = 0; i < 8; i++) { float h = jorMap(pp + nn * 0.02 + L * st); sh = min(sh, 6.0 * h / st); st += clamp(h, 0.15, 0.8); }
                    sh = (0.25 + 0.75 * clamp(sh, 0.0, 1.0)) * sun;
                    float ao = clamp(0.45 + 0.55 * jorMap(pp + nn * 0.5) / 0.5, 0.0, 1.0) * (smoothstep(-1.5, -0.3, pp.z) * 0.6 + 0.4);
                    float3 alb = pp.z < -0.05 ? float3(0.86, 0.52, 0.43) : jorStone(float2(pp.x * S, pp.y * S * 14.0), n0);
                    if (abs(pp.x) < 0.5 && pp.y < 3.1 && pp.z < -1.3) alb *= 0.3;
                    float dif = max(dot(nn, L), 0.0) * sh;
                    float3 col = alb * alb * (float3(2.3, 1.8, 1.3) * dif + float3(0.85, 0.62, 0.6) * (0.6 + 0.4 * nn.y) * ao)
                            + float3(1.0, 0.85, 0.7) * pow(max(dot(nn, normalize(L - rd)), 0.0), 30.0) * 0.3 * sh;
                    // Only the carved recess replaces the far cliff, so no box edge shows.
                    float m = smoothstep(-0.0, -0.06, pp.z);
                    col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                    c = mix(c, c * 0.55, smoothstep(0.18, 0.0, abs(sdBox(u - float2(0.0, 5.3), float2(3.45, 5.6)))) * (1.0 - m));
                    c = mix(c, col, m);
                }
                // Sand floor of the gorge, and the Treasury's shadow on it.
                float fl = H * 0.95 + 0.004 * sin(x * 9.0);
                float3 sand = mix(float3(0.86, 0.6, 0.44), float3(0.6, 0.36, 0.3), smoothstep(0.0, 0.12, y - fl));
                c = mix(c, sand * (0.6 + 0.5 * sun), fillp(fl - y, 2.0));
                // The Siq walls in front: dark, curving, a warm bounce on their lips.
                float n1 = vnoise(float2(y * 3.0, 1.7)), n2 = vnoise(float2(y * 3.0, 8.3));
                float open = smoothstep(H * 0.35, H * 0.72, y);
                float xl = 0.37 - 0.33 * open + 0.1 * sin(y * 2.6) * (1.0 - open) + 0.05 * (n1 - 0.5);
                float xr = 0.63 + 0.33 * open + 0.09 * sin(y * 2.2 + 1.3) * (1.0 - open) + 0.05 * (n2 - 0.5);
                float wd = max(xl - x, x - xr);
                float lip = max(wd, 0.0);
                float3 wall = jorStone(float2(lip * 3.0, y * 7.0 + 2.0 * fbm(float2(lip * 4.0, y * 1.5))), n1);
                float lit = 0.4 + 0.6 * smoothstep(0.2, H, y);
                float3 wc = wall * (0.14 + 0.1 * vnoise(float2(lip * 30.0, y * 4.0)) + 0.6 * exp(-lip * 12.0) * lit) * float3(1.0, 0.8, 0.78);
                wc *= 0.55 + 0.45 * smoothstep(0.0, 0.006, lip);
                c = mix(c, wc, fillp(-wd, 2.0));
                // Dust drifting through the light.
                float ph = uT * TAU / 120.0;
                float2 dq = float2(x * 40.0 + 4.0 * sin(ph) + 1.5 * sin(ph * 3.0), y * 40.0 - 3.0 * cos(ph));
                float dust = smoothstep(0.92, 1.0, hash2(floor(dq))) * smoothstep(0.35, 0.05, length(fract(dq) - 0.5));
                c += float3(1.0, 0.85, 0.6) * dust * sun * smoothstep(H * 0.5, H * 0.8, y) * 0.35 * step(wd, 0.0);
                return c;
            }
            """;

    // Jordan, small: the Treasury as a bold sticker standing on the two-tone rose band at 6 o'clock
    // (so it stands upright over the photo's edge); a warm glint slides across it in 24 s.
    static final String SMALL = """
            float jorSTri(float2 p, float hw, float h) { float2 q = float2(abs(p.x), p.y); return max(dot(q - float2(0.0, h), normalize(float2(h, hw))), -q.y); }
            float4 jorSLit(float4 c, float d, float k, float2 q, float3 col, float g) {
                // Flat part lit by a key from the top left, and a warm glint sliding across.
                float l = clamp(0.45 - 0.09 * q.x + 0.05 * (q.y - 5.0), 0.0, 1.0);
                float3 lc = col * (0.66 + 0.5 * l) + float3(0.4, 0.26, 0.16) * exp(-(q.x - g) * (q.x - g) * 0.5) * 0.55;
                return sCol(c, d, k, lc);
            }
            float4 ring(float2 p) {
                float4 c = sBand(p, float3(0.86, 0.5, 0.4), float3(0.7, 0.34, 0.29), fit(3.0));
                float k = 0.4;
                float2 q = sAt(p, 0.5, k) + float2(0.0, 1.5);
                if (abs(q.x) > 5.0 || q.y < -1.5 || q.y > 11.5) return c;
                float g = mix(-6.0, 6.0, smoothstep(0.0, 1.0, fract(uT / 24.0) * 3.0 - 1.0));
                float ax = abs(q.x);
                // Lower storey with its pediment; the upper storey's pavilions with half pediments
                // rising to the tholos; the tholos with its cone and urn.
                float low = sdBox(q - float2(0.0, 2.1), float2(3.3, 2.1));
                low = min(low, jorSTri(q - float2(0.0, 4.15), 2.35, 1.0));
                float pav = sdBox(float2(ax - 2.45, q.y - 6.75), float2(0.85, 1.25));
                pav = min(pav, max(jorSTri(q - float2(0.0, 8.0), 3.4, 1.55), 1.6 - ax));
                float tho = sdBox(q - float2(0.0, 6.75), float2(0.85, 1.3));
                tho = min(tho, jorSTri(q - float2(0.0, 8.05), 1.0, 1.0));
                tho = min(tho, sdEllipse(q - float2(0.0, 9.45), float2(0.42, 0.5)));
                float3 st = float3(0.96, 0.66, 0.54);
                c = sInk(c, low, k);
                c = jorSLit(c, low, k, q, st, g);
                c = sInk(c, min(pav, tho), k);
                c = jorSLit(c, pav, k, q, st * 0.88, g);
                c = jorSLit(c, tho, k, q, st, g);
                // The doorway and the columns' shadow lines, the only details kept.
                float col = abs(fract(q.x / 1.1) - 0.5) * 1.1;
                c = over(c, float3(0.55, 0.24, 0.21), fill((max(col - 0.13, abs(q.y - 2.0) - 1.65)) * k) * 0.85);
                c = over(c, float3(0.3, 0.09, 0.08), fill(sdBox(q - float2(0.0, 1.3), float2(0.45, 1.3)) * k));
                // One specular highlight on the urn.
                c = over(c, float3(1.0, 0.95, 0.85), fill((length(q - float2(-0.14, 9.6)) - 0.14) * k) * 0.9);
                return c;
            }
            """;
}
