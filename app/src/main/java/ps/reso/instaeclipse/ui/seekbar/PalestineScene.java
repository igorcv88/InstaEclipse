package ps.reso.instaeclipse.ui.seekbar;

/**
 * Palestine: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/palestine.md
 */
final class PalestineScene {

    private PalestineScene() {}

    // Palestine: the Dome of the Rock stands at 6 o'clock on its stone platform, raymarched and
    // lit: marble lower walls, blue and white tiles with arched windows, the tiled drum, the gold dome
    // with its crescent finial. It turns a quarter turn every 24 s (the plan repeats every quarter)
    // while a light sweeps the gold. The band is a run of glazed Ottoman tiles with marble rims.
    static final String RING = """
            float palSat(float x) { return clamp(x, 0.0, 1.0); }
            float palOct(float2 p, float r) {
                const float2 k = float2(-0.9238795, 0.3826834);
                p = abs(p);
                p -= 2.0 * min(dot(k, p), 0.0) * k;
                p -= 2.0 * min(dot(float2(-k.x, k.y), p), 0.0) * float2(-k.x, k.y);
                p -= float2(clamp(p.x, -0.4142136 * r, 0.4142136 * r), r);
                return length(p) * sign(p.y);
            }
            float palPrism(float3 p, float r, float y0, float y1) {
                float2 w = float2(palOct(p.xz, r), abs(p.y - 0.5 * (y0 + y1)) - 0.5 * (y1 - y0));
                return min(max(w.x, w.y), 0.0) + length(max(w, 0.0));
            }
            float palCyl(float3 p, float r, float y0, float y1) {
                float2 d = float2(length(p.xz) - r, abs(p.y - 0.5 * (y0 + y1)) - 0.5 * (y1 - y0));
                return min(max(d.x, d.y), 0.0) + length(max(d, 0.0));
            }
            // The building in metres, y up from the platform top. Finial drawn 1.6x so it reads small.
            float palMap(float3 p) {
                float d = palPrism(p, 25.5, -2.6, 0.0);                       // the raised platform
                d = min(d, palPrism(p, 24.0, 0.0, 11.0));                     // the octagon, sides 19.9 m
                d = min(d, palPrism(p, 24.35, 11.0, 12.0));                   // parapet
                float2 s = abs(p.xz); s = s.x > s.y ? s.yx : s;
                d = min(d, max(sdBox(s - float2(0.0, 25.0), float2(4.2, 1.6)), abs(p.y - 3.6) - 3.6));   // four porches
                d = min(d, palCyl(p, 11.5, 11.0, 20.2));                      // the drum
                float r = length(p.xz);
                float k = length((p - float3(0.0, 20.0, 0.0)) / float3(10.7, 12.6, 10.7));
                float dome = (k - 1.0) * 10.7;
                float cone = (r - (35.0 - p.y) * 0.62) * 0.85;
                dome = max(smin(dome, max(cone, 20.0 - p.y), 2.2), 20.0 - p.y);
                d = min(d, dome);
                d = min(d, max(r - 0.55, abs(p.y - 36.5) - 3.0));               // finial rod
                d = min(d, length(p - float3(0.0, 36.2, 0.0)) - 1.05);
                // the crescent, crossed so it looks the same after each quarter turn
                float2 c = p.xy - float2(0.0, 40.6), c2 = p.zy - float2(0.0, 40.6);
                float cr = max(max(length(c) - 1.8, 1.45 - length(c - float2(0.0, 0.75))), abs(p.z) - 0.4);
                cr = min(cr, max(max(length(c2) - 1.8, 1.45 - length(c2 - float2(0.0, 0.75))), abs(p.x) - 0.4));
                return min(d, cr);
            }
            // Albedo (rgb) and gloss (a). pm = metres per pixel, used to soften patterns too fine to draw.
            float4 palMat(float3 p, float pm, float4 sweep) {
                float r = length(p.xz), e = pm * 0.7;
                if (p.y > 20.1 && r < 11.0 || p.y > 33.0) {
                    float3 g = float3(0.95, 0.68, 0.24);
                    float sw = (dot(p - float3(0.0, 27.0, 0.0), sweep.xyz) - sweep.w) / 3.5;
                    g = mix(g, float3(1.0, 0.93, 0.66), 0.8 * exp(-sw * sw));
                    return float4(g, 1.0);
                }
                if (p.y < -0.05) {
                    float l = smoothstep(e, -e, abs(fract(p.y / 1.07) - 0.5) * 1.07 - 0.45) * 0.12;
                    return float4(float3(0.78, 0.7, 0.57) * (1.0 - l), 0.15);
                }
                float a = atan(p.z, p.x);
                if (p.y > 12.05 && r < 11.7) {                                  // the drum
                    float3 c = float3(0.13, 0.32, 0.68);
                    float u = abs(fract(a * 16.0 / TAU) - 0.5) * TAU * 11.5 / 16.0;
                    float w = smoothstep(e, -e, u - 0.95) * smoothstep(e, -e, max(13.6 - p.y, p.y - 16.6 - sqrt(max(0.9 - u * u, 0.0)) * 0.9));
                    c = mix(c, float3(0.03, 0.06, 0.16), w);
                    float band = smoothstep(e, -e, abs(p.y - 18.6) - 0.9);
                    float gl = mix(step(0.55, vnoise(float2(fract(a * 16.0 / TAU) * 6.0, p.y * 3.0))), 0.35, palSat(pm - 0.5));
                    c = mix(c, mix(float3(0.06, 0.14, 0.42), float3(0.93, 0.94, 0.96), gl), band);
                    c = mix(c, float3(0.35, 0.68, 0.8), smoothstep(e, -e, abs(p.y - 12.6) - 0.35));
                    return float4(c, 0.55);
                }
                if (p.y > 11.6 && r < 23.5) return float4(0.36, 0.39, 0.44, 0.5);  // the lead roof
                if (p.y > 10.95) return float4(0.3, 0.6, 0.74, 0.5);             // parapet
                const float sec = 0.7853982;
                float n = floor(a / sec + 0.5);
                float2 f = rot(p.xz, -n * sec);                                   // f.x out, f.y along the face
                if (f.x < 23.8) return float4(0.9, 0.87, 0.8, 0.3);               // the porches
                if (p.y < 4.6) {                                                  // marble with panels
                    float pu = abs(fract(f.y / 2.84 + 0.5) - 0.5) * 2.84;
                    float pan = smoothstep(e, -e, pu - 1.1) * smoothstep(e, -e, abs(p.y - 2.5) - 1.5);
                    return float4(mix(float3(0.93, 0.91, 0.87), float3(0.8, 0.8, 0.82), pan * 0.6), 0.45);
                }
                float3 c = float3(0.12, 0.31, 0.66);
                float u = abs(fract(f.y / 2.84 + 0.5) - 0.5) * 2.84;
                float fr = smoothstep(e, -e, u - 1.0) * smoothstep(e, -e, max(5.5 - p.y, p.y - 8.6 - sqrt(max(1.0 - u * u, 0.0))));
                c = mix(c, float3(0.3, 0.64, 0.8), fr);
                float w = smoothstep(e, -e, u - 0.72) * smoothstep(e, -e, max(5.9 - p.y, p.y - 8.4 - sqrt(max(0.52 - u * u, 0.0))));
                c = mix(c, float3(0.03, 0.06, 0.16), w);
                float band = smoothstep(e, -e, abs(p.y - 10.25) - 0.6);
                float gl = mix(step(0.55, vnoise(float2(f.y * 2.0, p.y * 3.0))), 0.35, palSat(pm - 0.5));
                c = mix(c, mix(float3(0.06, 0.14, 0.42), float3(0.93, 0.94, 0.96), gl), band);
                c = mix(c, float3(0.86, 0.9, 0.92), smoothstep(-e, e, abs(f.y) - 9.45));       // the corners
                return float4(c, 0.55);
            }
            // Camera: pitch looks down a little, yaw turns the building.
            float3 palW(float3 v, float cy, float sy, float cp, float sp) {
                v = float3(v.x, cp * v.y - sp * v.z, sp * v.y + cp * v.z);
                return float3(cy * v.x + sy * v.z, v.y, -sy * v.x + cy * v.z);
            }
            float3 palV(float3 v, float cy, float sy, float cp, float sp) {
                v = float3(cy * v.x - sy * v.z, v.y, sy * v.x + cy * v.z);
                return float3(v.x, cp * v.y + sp * v.z, -sp * v.y + cp * v.z);
            }
            // The hero, h in strokes from the band's bottom centre (y up). Premultiplied.
            float4 palDome(float2 h) {
                const float S = 9.5, PIV = 17.0;
                float pm = S / uW;
                float2 m = (h - float2(0.0, -0.33)) * S;
                float yaw = 0.3 + uT / 24.0 * 1.5707963, pit = -0.1;
                float cy = cos(yaw), sy = sin(yaw), cp = cos(pit), sp = sin(pit);
                float3 ro = palW(float3(m.x, m.y - PIV, 60.0), cy, sy, cp, sp) + float3(0.0, PIV, 0.0);
                float3 rd = palW(float3(0.0, 0.0, -1.0), cy, sy, cp, sp);
                float t = 20.0, md = 1e3, mt = 20.0;
                for (int i = 0; i < 28; i++) {
                    float d = palMap(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.02 || t > 100.0) break;
                    t += d * 0.95;
                }
                float a = smoothstep(pm * 0.9, 0.0, md - 0.02);
                float ol = smoothstep(pm * 2.2, pm * 0.6, md);
                float4 c = float4(0.0);
                c = over(c, float3(0.05, 0.04, 0.06), ol * 0.85);
                if (a <= 0.0) return c;
                float3 p = ro + rd * mt;
                float2 k = float2(0.05, -0.05);
                float3 n = normalize(k.xyy * palMap(p + k.xyy) + k.yyx * palMap(p + k.yyx) + k.yxy * palMap(p + k.yxy) + k.xxx * palMap(p + k.xxx));
                float3 w = palV(n, cy, sy, cp, sp);
                float3 key = normalize(float3(-0.5, 0.7, 0.5)), kl = palW(key, cy, sy, cp, sp);
                float sh = 1.0, st = 1.0;
                for (int i = 0; i < 5; i++) { float d = palMap(p + n * 0.2 + kl * st); sh = min(sh, 4.0 * d / st); st += clamp(d, 1.0, 6.0); }
                sh = smoothstep(0.0, 1.0, palSat(sh));
                float ao = palSat(0.45 + 0.55 * palMap(p + n * 2.5) / 2.5);
                float4 mt4 = palMat(p, pm, float4(palW(float3(0.8, 0.6, 0.3), cy, sy, cp, sp), -24.0 + 48.0 * fract(uT / 6.0)));
                float3 alb = mt4.rgb * mt4.rgb;
                float nl = dot(w, key), dif = palSat(nl) * sh;
                float gold = step(0.9, mt4.a);
                float3 col = alb * (float3(2.4, 2.2, 1.95) * dif + float3(0.45, 0.52, 0.7) * (0.5 + 0.5 * w.y) * ao + float3(0.5, 0.42, 0.3) * palSat(-w.y) * 0.6) * (1.0 - 0.7 * gold);
                float3 hv = normalize(key + float3(0.0, 0.0, 1.0));
                float3 sc = mt4.a > 0.9 ? float3(1.0, 0.8, 0.45) : float3(1.0);
                col += sc * mt4.a * pow(palSat(dot(w, hv)), 40.0) * 2.2 * sh;
                float fr = pow(1.0 - palSat(w.z), 3.0);
                float3 rf = reflect(float3(0.0, 0.0, -1.0), w);
                col += gold * alb * (0.12 + 1.5 * smoothstep(-0.1, 0.75, rf.y) * (0.5 + 0.5 * sh) + 0.8 * smoothstep(0.3, -0.6, rf.x) * smoothstep(-0.3, 0.3, rf.y)) * ao;
                col += float3(0.75, 0.85, 1.0) * fr * palSat(0.3 + 0.8 * w.y - 0.4 * w.x) * 0.35 * ao;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                return over(c, sqrt(clamp(col, 0.0, 1.0)), a);
            }
            // An olive sprig lying along the band: q in strokes, x along the stem (0..2.6), y across.
            float4 palSprig(float4 c, float2 q, float sw) {
                q = rot(q, sw);
                float st = sdSeg(q, float2(0.0, 0.0), float2(2.5, 0.0)) - 0.05;
                float lf = 1e3, ol = 1e3;
                for (int i = 0; i < 5; i++) {
                    float fi = float(i), sd = mod(fi, 2.0) * 2.0 - 1.0;
                    float2 b = float2(0.35 + fi * 0.5, 0.0);
                    float2 l = rot(q - b, -sd * 0.75) - float2(0.34, 0.0);
                    lf = min(lf, sdEllipse(l, float2(0.36, 0.1)));
                }
                ol = min(sdEllipse(q - float2(1.15, 0.22), float2(0.13, 0.16)), sdEllipse(q - float2(1.95, -0.22), float2(0.12, 0.15)));
                float d = min(min(st, lf), ol);
                c = over(c, float3(0.04, 0.05, 0.03), fill(d - 0.09) * 0.9);
                float3 lc = mix(float3(0.33, 0.42, 0.24), float3(0.62, 0.7, 0.55), palSat(0.5 + q.y * 2.0));
                c = over(c, float3(0.36, 0.3, 0.2), fill(st));
                c = over(c, lc, fill(lf));
                c = over(c, float3(0.24, 0.2, 0.26), fill(ol));
                c = over(c, float3(0.75, 0.7, 0.8), fill(length(q - float2(1.1, 0.27)) - 0.035) + fill(length(q - float2(1.9, -0.17)) - 0.035));
                return c;
            }
            // A watermelon slice standing on the band, rind down: q in strokes, x forward, y up.
            float4 palMelon(float4 c, float2 q) {
                float2 m = q - float2(0.0, 1.2);
                float disc = sdCircle(m, 0.95);
                float hs = max(disc, m.y);
                c = over(c, float3(0.05, 0.04, 0.04), fill(hs - 0.12) * 0.9);
                float lit = palSat(0.55 - 0.45 * (m.x * 0.7 + m.y * 0.7) / 0.95);
                c = over(c, mix(float3(0.06, 0.3, 0.12), float3(0.22, 0.62, 0.28), lit), fill(hs));
                c = over(c, float3(0.95, 0.96, 0.86), fill(max(disc + 0.17, m.y)));
                float3 fl = mix(float3(0.7, 0.08, 0.12), float3(1.0, 0.3, 0.32), palSat(0.4 - m.x * 0.5 - m.y * 0.8));
                c = over(c, fl, fill(max(disc + 0.27, m.y)));
                float2 s = float2(fract(m.x / 0.38 + 0.5) - 0.5, m.y + 0.36) * float2(0.38, 1.0);
                c = over(c, float3(0.07, 0.04, 0.04), fill(sdEllipse(s, float2(0.05, 0.09))) * step(abs(m.x), 0.5));
                c = over(c, float3(1.0), 0.55 * fill(sdEllipse(m - float2(-0.38, -0.2), float2(0.18, 0.05))) * step(m.y, 0.0));
                return c;
            }
            // Keffiyeh cloth: white cotton, the black fishnet woven over and under in the middle, bold
            // edge lines, the olive-leaf zigzag inside and thin green and red lines outside. The cloth
            // ripples round the ring and a sheen of light runs along it.
            float4 ring(float2 p) {
                float v = rv(p);
                float4 c = float4(0.0);
                float id;
                float n = fit(1.15);
                float2 g = cells(p, n, 0.0, id);
                float cl = ringLen() / n;
                float tu = turns(p);
                float fw = sin(tu * TAU * 7.0 - uT * TAU / 3.0), fw2 = cos(tu * TAU * 7.0 - uT * TAU / 3.0);
                float s = clamp(v / 0.5 + 0.08 * fw, -1.0, 1.0);
                float2 rd = normalize(p);
                float lam = 0.86 + 0.16 * (dot(rd, normalize(float2(-0.55, -0.83))) * s * 0.85 + sqrt(1.0 - s * s) * 0.5);
                lam *= 0.93 + 0.09 * fw2;
                lam *= 1.0 - 0.18 * pow(abs(s), 6.0);
                float u = g.x / cl;
                float a1 = u + v / cl, a2 = u - v / cl;
                float d1 = abs(fract(a1 + 0.5) - 0.5) * cl, d2 = abs(fract(a2 + 0.5) - 0.5) * cl;
                float top = mod(floor(a1 + 0.5) + floor(a2 + 0.5), 2.0);
                float dt = top > 0.5 ? d1 : d2, db = top > 0.5 ? d2 : d1;
                float inNet = fill(abs(v) - 0.29);
                float3 t = float3(0.97, 0.96, 0.92) * (1.0 - 0.07 * vnoise(float2(g.x * 7.0 + id * 3.1, v * 9.0)));
                t *= 1.0 - 0.3 * fill(dt - 0.1) * (1.0 - fill(dt - 0.045)) * inNet;              // shadow of the top thread
                t = mix(t, float3(0.08), fill(db - 0.045) * inNet * (1.0 - 0.85 * fill(dt - 0.085)));
                t = mix(t, float3(0.05) + 0.28 * palSat(1.0 - dt / 0.05), fill(dt - 0.045) * inNet);
                t = mix(t, float3(0.05), fill(abs(abs(v) - 0.35) - 0.035));                    // bold edge lines
                float zz = abs(fract(g.x / 0.34 + 0.5) - 0.5) * 0.34;
                t = mix(t, float3(0.06), fill(abs(-v - 0.445 + (zz - 0.085) * 0.55) - 0.02));    // olive-leaf zigzag
                t = mix(t, float3(0.0, 0.52, 0.26), fill(abs(v - 0.42) - 0.028));
                t = mix(t, float3(0.86, 0.08, 0.16), fill(abs(v - 0.475) - 0.025));
                float3 col = t * lam;
                float gp = fract(tu - uT / 6.0 + 0.5) - 0.5, gp2 = fract(tu + uT / 8.0) - 0.5;
                float rim = pow(palSat(1.0 - abs(s + 0.4) * 1.5), 2.0);
                col += float3(1.0, 0.95, 0.85) * rim * (0.05 + 0.3 * exp(-gp * gp * 60.0) + 0.12 * exp(-gp2 * gp2 * 150.0));
                c = over(c, float3(0.03, 0.03, 0.04), fill(abs(v) - 0.6) * 0.9);
                c = over(c, clamp(col, 0.0, 1.0), band(p));
                // A watermelon slice walks round the cloth, rocking.
                float pos = uT / 24.0 + 0.25;
                float2 q = at(p, pos);
                if (abs(q.x) < 2.0 && q.y < 1.0 && q.y > -3.6) {
                    q.y = -q.y;
                    float rk = 0.14 * sin(uT * TAU / 1.5);
                    q = rot(q - float2(0.0, 0.5), rk) + float2(0.0, 0.5);
                    c = palMelon(c, (q - float2(0.0, 0.5)) / 1.3 + float2(0.0, 0.5));
                }
                // Olive sprigs on the band each side of the hero, swaying a little.
                float2 h = float2(p.x, uR - p.y) / uW;
                if (abs(h.x) > 2.6 && abs(h.x) < 7.2 && p.y > 0.0) {
                    float sd = sign(h.x);
                    float2 o = at(p, 0.5 - sd * 3.0 / ringLen());
                    c = palSprig(c, float2(-o.x * sd, o.y), 0.08 * sin(uT * TAU / 4.0 + sd));
                }
                // The Dome of the Rock, small, at 6 o'clock with a soft shadow on the cloth.
                if (abs(h.x) < 3.4 && h.y > -1.3 && h.y < 4.6) {
                    c = over(c, float3(0.0), 0.35 * exp(-h.x * h.x * 0.2 - (h.y - 0.05) * (h.y - 0.05) * 18.0) * band(p));
                    float4 d = palDome(h);
                    c = d + c * (1.0 - d.a);
                }
                return c;
            }
            """;

    // Palestine: Jerusalem's old city seen from the Mount of Olives. The Dome of the Rock stands on
    // its platform behind the crenellated eastern wall and the Golden Gate, the old city's stone houses
    // and small roof domes beyond it, olive trees in front swaying slowly. Light mode is a clear
    // morning with the sun on the gold; dark mode is dusk with floodlights and warm windows. Once a
    // minute a soft light sweeps across the dome.
    static final String CHAT = """
            float palSat(float x) { return clamp(x, 0.0, 1.0); }
            float palOct(float2 p, float r) {
                const float2 k = float2(-0.9238795, 0.3826834);
                p = abs(p);
                p -= 2.0 * min(dot(k, p), 0.0) * k;
                p -= 2.0 * min(dot(float2(-k.x, k.y), p), 0.0) * float2(-k.x, k.y);
                p -= float2(clamp(p.x, -0.4142136 * r, 0.4142136 * r), r);
                return length(p) * sign(p.y);
            }
            float palPrism(float3 p, float r, float y0, float y1) {
                float2 w = float2(palOct(p.xz, r), abs(p.y - 0.5 * (y0 + y1)) - 0.5 * (y1 - y0));
                return min(max(w.x, w.y), 0.0) + length(max(w, 0.0));
            }
            float palCyl(float3 p, float r, float y0, float y1) {
                float2 d = float2(length(p.xz) - r, abs(p.y - 0.5 * (y0 + y1)) - 0.5 * (y1 - y0));
                return min(max(d.x, d.y), 0.0) + length(max(d, 0.0));
            }
            // The building in metres, y up from the plinth top.
            float palMap(float3 p) {
                float d = palPrism(p, 27.0, -1.6, 0.0);                       // the plinth
                d = min(d, palPrism(p, 24.0, 0.0, 11.0));                     // the octagon, sides 19.9 m
                d = min(d, palPrism(p, 24.35, 11.0, 12.0));                   // parapet
                float2 s = abs(p.xz); s = s.x > s.y ? s.yx : s;
                d = min(d, max(sdBox(s - float2(0.0, 25.0), float2(4.2, 1.6)), abs(p.y - 3.6) - 3.6));   // four porches
                d = min(d, palCyl(p, 11.5, 11.0, 20.2));                      // the drum
                float r = length(p.xz);
                float k = length((p - float3(0.0, 20.0, 0.0)) / float3(10.7, 12.6, 10.7));
                float dome = (k - 1.0) * 10.7;
                float cone = (r - (35.0 - p.y) * 0.62) * 0.85;
                dome = max(smin(dome, max(cone, 20.0 - p.y), 2.2), 20.0 - p.y);
                d = min(d, dome);
                d = min(d, max(r - 0.35, abs(p.y - 35.5) - 2.0));               // finial rod
                d = min(d, length(p - float3(0.0, 35.6, 0.0)) - 0.7);
                float2 c = p.xy - float2(0.0, 38.2);
                float cr = max(length(c) - 1.1, 0.9 - length(c - float2(0.0, 0.45)));
                return min(d, max(cr, abs(p.z) - 0.25));
            }
            // Albedo (rgb) and gloss (a). pm = metres per pixel, used to soften patterns too fine to draw.
            float4 palMat(float3 p, float pm, float4 sweep) {
                float r = length(p.xz), e = pm * 0.7;
                if (p.y > 20.1 && r < 11.0 || p.y > 33.0) {
                    float3 g = float3(0.95, 0.68, 0.24);
                    float sw = (dot(p - float3(0.0, 27.0, 0.0), sweep.xyz) - sweep.w) / 3.5;
                    g = mix(g, float3(1.0, 0.93, 0.66), 0.8 * exp(-sw * sw));
                    return float4(g, 1.0);
                }
                if (p.y < -0.05) {
                    float l = smoothstep(e, -e, abs(fract(p.y / 1.07) - 0.5) * 1.07 - 0.45) * 0.12;
                    return float4(float3(0.78, 0.7, 0.57) * (1.0 - l), 0.15);
                }
                float a = atan(p.z, p.x);
                if (p.y > 12.05 && r < 11.7) {                                  // the drum
                    float3 c = float3(0.13, 0.32, 0.68);
                    float u = abs(fract(a * 16.0 / TAU) - 0.5) * TAU * 11.5 / 16.0;
                    float w = smoothstep(e, -e, u - 0.95) * smoothstep(e, -e, max(13.6 - p.y, p.y - 16.6 - sqrt(max(0.9 - u * u, 0.0)) * 0.9));
                    c = mix(c, float3(0.03, 0.06, 0.16), w);
                    float band = smoothstep(e, -e, abs(p.y - 18.6) - 0.9);
                    float gl = mix(step(0.55, vnoise(float2(fract(a * 16.0 / TAU) * 6.0, p.y * 3.0))), 0.35, palSat(pm - 0.5));
                    c = mix(c, mix(float3(0.06, 0.14, 0.42), float3(0.93, 0.94, 0.96), gl), band);
                    c = mix(c, float3(0.35, 0.68, 0.8), smoothstep(e, -e, abs(p.y - 12.6) - 0.35));
                    return float4(c, 0.55);
                }
                if (p.y > 11.6 && r < 23.5) return float4(0.36, 0.39, 0.44, 0.5);  // the lead roof
                if (p.y > 10.95) return float4(0.3, 0.6, 0.74, 0.5);             // parapet
                const float sec = 0.7853982;
                float n = floor(a / sec + 0.5);
                float2 f = rot(p.xz, -n * sec);                                   // f.x out, f.y along the face
                if (f.x < 23.8) return float4(0.9, 0.87, 0.8, 0.3);               // the porches
                if (p.y < 4.6) {                                                  // marble with panels
                    float pu = abs(fract(f.y / 2.84 + 0.5) - 0.5) * 2.84;
                    float pan = smoothstep(e, -e, pu - 1.1) * smoothstep(e, -e, abs(p.y - 2.5) - 1.5);
                    return float4(mix(float3(0.93, 0.91, 0.87), float3(0.8, 0.8, 0.82), pan * 0.6), 0.45);
                }
                float3 c = float3(0.12, 0.31, 0.66);
                float u = abs(fract(f.y / 2.84 + 0.5) - 0.5) * 2.84;
                float fr = smoothstep(e, -e, u - 1.0) * smoothstep(e, -e, max(5.5 - p.y, p.y - 8.6 - sqrt(max(1.0 - u * u, 0.0))));
                c = mix(c, float3(0.3, 0.64, 0.8), fr);
                float w = smoothstep(e, -e, u - 0.72) * smoothstep(e, -e, max(5.9 - p.y, p.y - 8.4 - sqrt(max(0.52 - u * u, 0.0))));
                c = mix(c, float3(0.03, 0.06, 0.16), w);
                float band = smoothstep(e, -e, abs(p.y - 10.25) - 0.6);
                float gl = mix(step(0.55, vnoise(float2(f.y * 2.0, p.y * 3.0))), 0.35, palSat(pm - 0.5));
                c = mix(c, mix(float3(0.06, 0.14, 0.42), float3(0.93, 0.94, 0.96), gl), band);
                c = mix(c, float3(0.86, 0.9, 0.92), smoothstep(-e, e, abs(f.y) - 9.45));       // the corners
                return float4(c, 0.55);
            }
            // Camera: pitch looks down a little, yaw turns the building.
            float3 palW(float3 v, float cy, float sy, float cp, float sp) {
                v = float3(v.x, cp * v.y - sp * v.z, sp * v.y + cp * v.z);
                return float3(cy * v.x + sy * v.z, v.y, -sy * v.x + cy * v.z);
            }
            float3 palV(float3 v, float cy, float sy, float cp, float sp) {
                v = float3(cy * v.x - sy * v.z, v.y, sy * v.x + cy * v.z);
                return float3(v.x, cp * v.y + sp * v.z, -sp * v.y + cp * v.z);
            }
            float3 palTree(float3 c, float2 q, float s, float t, float D) {
                // q: trunk foot, y up, width units. Gnarled trunk, a wide silvery crown.
                if (abs(q.x) > 0.16 * s || q.y < -0.01 || q.y > 0.26 * s) return c;
                float tr = sdSeg(q, float2(0.0, 0.0), float2(0.018 * s, 0.08 * s)) - 0.011 * s;
                tr = min(tr, sdSeg(q, float2(0.016 * s, 0.06 * s), float2(-0.035 * s, 0.11 * s)) - 0.006 * s);
                tr = min(tr, sdSeg(q, float2(0.017 * s, 0.07 * s), float2(0.05 * s, 0.115 * s)) - 0.005 * s);
                float3 bark = mix(float3(0.36, 0.3, 0.24), float3(0.12, 0.1, 0.1), D);
                c = mix(c, bark * (0.8 + 0.4 * smoothstep(0.01 * s, -0.01 * s, q.x)), fillp(tr, 1.5));
                float sw = sin(t * TAU / 20.0 + q.x * 4.0) * 0.004 * s;
                float2 k = q - float2(sw, 0.15 * s);
                float n = vnoise(k * 70.0 / s + 3.0);
                float can = sdEllipse(k, float2(0.14, 0.075) * s) - (n - 0.5) * 0.035 * s;
                float lit = smoothstep(-0.05, 0.07, k.y / s - k.x / s * 0.4) * (0.6 + 0.4 * n);
                float3 lf = mix(float3(0.24, 0.32, 0.2), float3(0.6, 0.68, 0.48), lit);
                lf = mix(lf, float3(0.12, 0.14, 0.15) + lit * float3(0.2, 0.16, 0.14), D);
                c = mix(c, c * 0.6, fillp(can + 0.012 * s, 6.0) * 0.5);
                return mix(c, lf, fillp(can, 1.5));
            }
            float3 scene(float2 uv) {
                float H = uH(), t = uT, x = uv.x, D = uDark;
                float y = uv.y / H;
                // Sky: clear morning or dusk with the glow behind the city.
                float3 top = mix(float3(0.3, 0.55, 0.85), float3(0.08, 0.1, 0.24), D);
                float3 hor = mix(float3(0.96, 0.86, 0.7), float3(0.98, 0.6, 0.42), D);
                float3 c = mix(top, hor, smoothstep(0.05, 0.72, y));
                float cl = vnoise(float2(x * 3.0 + 0.04 * sin(t * TAU / 120.0), y * 14.0)) * smoothstep(0.15, 0.4, y) * smoothstep(0.66, 0.45, y);
                c = mix(c, mix(float3(1.0, 0.98, 0.95), float3(0.95, 0.55, 0.5), D), smoothstep(0.55, 0.85, cl) * 0.35);
                float2 mp = uv - float2(0.8, H * 0.14);
                float moon = max(sdCircle(mp, 0.03), -sdCircle(mp - float2(0.013, -0.007), 0.027));
                c = mix(c, float3(1.0, 0.95, 0.82), fillp(moon, 1.5) * 0.9 * D);
                // Far western hills in haze.
                float h0 = H * 0.66 + 0.012 * sin(x * 5.0 + 1.0) + 0.006 * sin(x * 13.0);
                c = mix(c, mix(float3(0.7, 0.74, 0.8), float3(0.36, 0.28, 0.38), D), fillp(h0 - uv.y, 2.0) * 0.8);
                // The old city: stone houses with small white roof domes, a few towers, lit windows at dusk.
                float base = H * 0.785;
                float cw = 0.038, ci = floor(x / cw), fx = fract(x / cw) - 0.5;
                float hh = 0.018 + 0.03 * hash(ci * 3.7) + 0.02 * smoothstep(0.35, 0.0, abs(x - 0.5));
                float top2 = H * 0.71 - hh + 0.02 * sin(x * 3.0);
                float house = top2 - uv.y;
                float rd = hash(ci + 7.0) > 0.55 ? sdCircle(float2(fx * cw, uv.y - top2), 0.0085) : 1.0;
                float tw = max(abs(x - 0.13) - 0.006, H * 0.6 - uv.y);
                tw = min(tw, max(abs(x - 0.86) - 0.007, H * 0.62 - uv.y));
                float3 stone = mix(float3(0.82, 0.7, 0.52), float3(0.42, 0.34, 0.36), D) * (0.84 + 0.16 * hash(ci));
                stone *= 1.0 - 0.1 * smoothstep(0.3, 0.5, fx) - 0.12 * smoothstep(top2, top2 + 0.05, uv.y);
                c = mix(c, stone * 0.92, fillp(tw, 1.5));
                c = mix(c, stone, fillp(min(house, rd), 1.5));
                float2 wv = float2(fract(x / 0.011) - 0.5, fract(uv.y / 0.013) - 0.5);
                float lit = step(hash(floor(x / 0.011) * 7.1 + floor(uv.y / 0.013) * 3.3), 0.28) * step(abs(wv.x), 0.2) * step(abs(wv.y), 0.22);
                c = mix(c, float3(1.0, 0.78, 0.42), lit * fillp(house + 0.006, 1.0) * D * 0.9);
                // The temple platform: a broad pale terrace with a low arcade on its steps.
                float plat = uv.y - (base - 0.004);
                c = mix(c, mix(float3(0.84, 0.78, 0.66), float3(0.38, 0.3, 0.3), D), fillp(-plat, 1.5) * step(uv.y, base + 0.05));
                // The Dome of the Rock, raymarched in its own box.
                const float SC = 0.011, PIV = 17.0;
                if (abs(x - 0.5) < 0.34 && uv.y > base - 0.45 && uv.y < base + 0.04) {
                    float pm = 1.0 / (SC * uRes.x);
                    float2 m = float2(x - 0.5, base - uv.y) / SC;
                    float yaw = 0.38, pit = -0.16;
                    float cy = cos(yaw), sy = sin(yaw), cp = cos(pit), sp = sin(pit);
                    float3 ro = palW(float3(m.x, m.y - PIV, 80.0), cy, sy, cp, sp) + float3(0.0, PIV, 0.0);
                    float3 rd = palW(float3(0.0, 0.0, -1.0), cy, sy, cp, sp);
                    float tt = 40.0, md = 1e3, mt = 40.0;
                    for (int i = 0; i < 40; i++) {
                        float d = palMap(ro + rd * tt);
                        if (d < md) { md = d; mt = tt; }
                        if (d < 0.02 || tt > 125.0) break;
                        tt += d * 0.95;
                    }
                    float a = smoothstep(pm * 0.9, 0.0, md - 0.02);
                    // ground shadow on the terrace
                    c = mix(c, c * 0.7, (1.0 - a) * exp(-m.x * m.x / 900.0 - (m.y + 1.0) * (m.y + 1.0) / 6.25) * step(m.y, 0.0));
                    if (a > 0.0) {
                        float3 p = ro + rd * mt;
                        float2 k = float2(0.05, -0.05);
                        float3 n = normalize(k.xyy * palMap(p + k.xyy) + k.yyx * palMap(p + k.yyx) + k.yxy * palMap(p + k.yxy) + k.xxx * palMap(p + k.xxx));
                        float3 w = palV(n, cy, sy, cp, sp);
                        float3 key = normalize(mix(float3(-0.55, 0.6, 0.6), float3(0.25, -0.15, 1.0), D));
                        float3 kc = mix(float3(1.95, 1.8, 1.55), float3(1.6, 1.1, 0.7), D);
                        float ao = palSat(0.45 + 0.55 * palMap(p + n * 2.5) / 2.5);
                        float4 mt4 = palMat(p, pm, float4(palW(float3(0.8, 0.6, 0.3), cy, sy, cp, sp), -30.0 + 96.0 * smoothstep(0.0, 1.0, fract(t / 60.0))));
                        float gold = step(0.9, mt4.a);
                        float3 alb = mt4.rgb * mt4.rgb;
                        float dif = palSat(dot(w, key));
                        float3 amb = mix(float3(0.45, 0.52, 0.7), float3(0.22, 0.2, 0.34), D);
                        float3 col = alb * (kc * dif + amb * (0.5 + 0.5 * w.y) * ao) * (1.0 - 0.7 * gold);
                        float3 hv = normalize(key + float3(0.0, 0.0, 1.0));
                        col += (gold > 0.5 ? float3(1.0, 0.8, 0.45) : float3(1.0)) * mt4.a * pow(palSat(dot(w, hv)), 40.0) * 2.0 * (1.0 - 0.75 * D);
                        float3 rf = reflect(float3(0.0, 0.0, -1.0), w);
                        float3 env = mix(float3(1.5, 1.45, 1.35), float3(1.1, 0.6, 0.45), D);
                        col += gold * alb * (0.15 + env * smoothstep(-0.1, 0.75, rf.y) + 0.8 * smoothstep(0.3, -0.6, rf.x) * smoothstep(-0.3, 0.3, rf.y)) * ao;
                        col += mix(float3(0.7, 0.8, 1.0), float3(1.0, 0.55, 0.4), D) * pow(1.0 - palSat(w.z), 3.0) * 0.4 * ao;
                        col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                        c = mix(c, sqrt(clamp(col, 0.0, 1.0)), a);
                    }
                }
                // The eastern city wall with its battlements, and the Golden Gate's double arch.
                float wt = H * 0.812 + 0.004 * sin(x * 7.0);
                float mer = step(fract(x / 0.018), 0.5) * 0.008;
                float gate = max(abs(x - 0.31) - 0.055, wt - 0.035 - uv.y);
                float gd = sdCircle(float2(abs(x - 0.31) - 0.026, uv.y - (wt - 0.035)), 0.019);
                float wall = min(min(wt - mer - uv.y, gate), gd);
                float3 ws = mix(float3(0.74, 0.6, 0.42), float3(0.3, 0.23, 0.26), D);
                ws *= 0.92 + 0.08 * step(0.5, fract(uv.y / 0.008 + step(0.5, fract(x / 0.02)) * 0.5));
                c = mix(c, ws, fillp(wall, 1.5));
                float2 gq = float2(abs(abs(x - 0.31) - 0.026) , uv.y - (wt + 0.006));
                float ga = min(max(abs(gq.x) - 0.014, abs(gq.y - 0.012) - 0.012), sdCircle(gq, 0.014));
                c = mix(c, ws * 0.55, fillp(ga, 1.2));
                c = mix(c, ws * 0.8, fillp(abs(uv.y - wt - 0.002) - 0.0015, 1.0) * fillp(wall, 1.0));
                // Slope with olive trees in front.
                float g = H * 0.9 + 0.025 * sin(x * 4.0 + 1.0);
                float3 soil = mix(float3(0.66, 0.58, 0.44), float3(0.17, 0.14, 0.16), D);
                c = mix(c, soil * (0.9 + 0.1 * smoothstep(H * 0.9, H, uv.y)), fillp(g - uv.y, 2.0));
                c = palTree(c, float2(x - 0.1, g - uv.y + 0.02), 1.25, t, D);
                c = palTree(c, float2(x - 0.62, g - uv.y + 0.05), 0.8, t + 6.0, D);
                c = palTree(c, float2(x - 0.92, g - uv.y + 0.0), 1.35, t + 12.0, D);
                return c;
            }
            """;

    // Palestine: a cobalt and white tile band, the Dome of the Rock as a bold sticker at 6 o'clock:
    // stone platform, blue octagon on a marble base, tiled drum, gold dome with a glint that slides
    // across it, finial. Lit from the top left.
    static final String SMALL = """
            float palSat01(float x) { return clamp(x, 0.0, 1.0); }
            float4 palShade(float4 c, float d, float k, float3 col, float2 q, float2 cen, float w) {
                float g = clamp((q.x - cen.x) / w * 0.5 - (q.y - cen.y) / w * 0.3, -1.0, 1.0);
                return sCol(c, d, k, col * (1.0 - 0.32 * g));
            }
            float4 ring(float2 p) {
                // Keffiyeh band: white cloth, a bold black net, a sheen running round.
                float id, v = rv(p), n = fit(1.3);
                float2 g = cells(p, n, 0.0, id);
                float cl = ringLen() / n, u = g.x / cl;
                float d1 = abs(fract(u + v / cl + 0.5) - 0.5) * cl, d2 = abs(fract(u - v / cl + 0.5) - 0.5) * cl;
                float3 kc = mix(float3(0.97, 0.96, 0.92), INK, fill(min(d1, d2) - 0.1) * fill(abs(v) - 0.3));
                kc = mix(kc, INK, fill(abs(abs(v) - 0.4) - 0.06));
                float gp = fract(turns(p) - uT / 6.0 + 0.5) - 0.5;
                kc = kc * (0.88 + 0.12 * cos(turns(p) * TAU * 7.0 - uT * TAU / 3.0)) + 0.3 * exp(-gp * gp * 60.0) * palSat01(0.5 - v);
                float4 c = over(over(float4(0.0), INK, fill(abs(v) - 0.72) * 0.9), clamp(kc, 0.0, 1.0), band(p));
                float2 h = float2(p.x, uR - p.y) / uW;
                if (abs(h.x) > 4.2 || h.y < -1.4 || h.y > 5.4) return c;
                float k = 2.0;
                float2 q = (h - float2(0.0, 0.98)) / k;
                // Silhouette parts.
                float plat = sdBox(q - float2(0.0, -0.62), float2(1.75, 0.1));
                float2 o = q - float2(0.0, -0.05);
                float oct = max(sdBox(o, float2(1.55, 0.45)), dot(float2(abs(o.x), o.y), float2(0.97, 0.26)) - 1.56);
                float drum = sdBox(q - float2(0.0, 0.56), float2(0.74, 0.16));
                float2 dq = q - float2(0.0, 0.72);
                float dome = max(min(sdEllipse(dq, float2(0.74, 0.86)), max(abs(dq.x) * 1.4 + dq.y - 1.02, -dq.y)), -dq.y);
                float fin = sdSeg(q, float2(0.0, 1.62), float2(0.0, 1.88)) - 0.07;
                float all = min(min(min(plat, oct), min(drum, dome)), fin);
                c = sInk(c, all, k);
                c = palShade(c, plat, k, float3(0.82, 0.74, 0.6), q, float2(0.0, -0.62), 1.9);
                c = palShade(c, oct, k, float3(0.16, 0.38, 0.78), q, float2(0.0, -0.05), 1.5);
                // marble base, the window band, and the side faces turned away from the light
                c = palShade(c, max(oct, q.y + 0.2), k, float3(0.95, 0.93, 0.88), q, float2(0.0, -0.3), 1.5);
                c = over(c, float3(0.04, 0.08, 0.24), fill(max(oct, max(abs(o.y - 0.08) - 0.13, abs(fract(o.x / 0.42 + 0.5) - 0.5) * 0.42 - 0.08))) * 0.85);
                c = over(c, float3(0.0), fill(max(oct, 1.04 - abs(o.x))) * (o.x > 0.0 ? 0.24 : 0.08));
                c = palShade(c, drum, k, float3(0.13, 0.32, 0.68), q, float2(0.0, 0.56), 0.7);
                c = over(c, float3(0.93, 0.95, 0.97), fill(max(drum, abs(q.y - 0.62) - 0.04)) * 0.8);
                c = palShade(c, dome, k, float3(0.98, 0.72, 0.22), q, float2(-0.1, 0.95), 0.7);
                c = over(c, float3(0.55, 0.32, 0.05), fill(max(dome, 0.55 - length(dq - float2(-0.3, 0.4)))) * 0.45);
                float gx = -0.3 + 0.14 * sin(uT * TAU / 6.0);
                c = over(c, float3(1.0, 0.97, 0.85), fill(sdEllipse(dq - float2(gx, 0.5), float2(0.13, 0.2))) * 0.95);
                c = sCol(c, fin, k, float3(0.98, 0.78, 0.3));
                return c;
            }
            """;
}
