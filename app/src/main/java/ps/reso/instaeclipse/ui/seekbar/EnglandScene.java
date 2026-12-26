package ps.reso.instaeclipse.ui.seekbar;

/**
 * England: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/england.md
 */
final class EnglandScene {

    private EnglandScene() {}

    // England: a scarlet cloth band with gold cord and enamelled Tudor roses; a Life Guard of the
    // Household Cavalry on a black horse, modelled in 3D, patrols the bottom arc and turns at each end.
    static final String RING = """
            // Life Guard on a black horse. Model units: ground y = 0, plume top ~18.4, horse faces +x.
            float enCap(float3 p, float3 a, float3 b, float ra, float rb) {
                float3 pa = p - a, ba = b - a;
                float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
                return length(pa - ba * h) - mix(ra, rb, h);
            }
            float enEll(float3 p, float3 r) { float k = length(p / r); return k * (k - 1.0) / max(length(p / (r * r)), 1e-4); }
            float enGait = 1.0;
            float map(float3 p) {
                float side = p.z > 0.0 ? 1.0 : -1.0, s = sin(uT * TAU) * side * enGait;
                float3 q = float3(p.xy, abs(p.z));
                float b = enEll(p - float3(0.0, 9.0, 0.0), float3(5.3, 2.9, 2.3));
                b = smin(b, enCap(p, float3(4.0, 10.2, 0.0), float3(6.0, 13.9, 0.0), 1.8, 1.15), 1.0);
                b = smin(b, enCap(p, float3(6.2, 14.3, 0.0), float3(8.5, 12.3, 0.0), 1.2, 0.75), 0.6);
                b = min(b, enCap(q, float3(6.3, 15.0, 0.45), float3(6.0, 16.1, 0.5), 0.32, 0.1));
                b = smin(b, enCap(p, float3(-5.0, 10.2, 0.0), float3(-6.3, 5.6, 0.0), 0.65, 0.4), 0.6);
                for (int i = 0; i < 2; i++) {
                    float ls = i == 1 ? s : -s, hx = i == 1 ? 3.6 : -3.6;
                    float3 hip = float3(hx, 8.2, 1.1), kn = float3(hx + 0.6 * ls + 0.4, 4.4 + max(0.0, ls), 1.15);
                    float3 ft = float3(hx + 1.5 * ls, 0.5 + max(0.0, ls) * 1.6, 1.2);
                    b = smin(b, min(enCap(q, hip, kn, 1.1, 0.6), enCap(q, kn, ft, 0.55, 0.5)), 0.5);
                }
                b = min(b, enCap(q, float3(-0.4, 11.6, 1.3), float3(0.5, 8.1, 2.0), 0.62, 0.5));
                b = min(b, enEll(p - float3(-0.4, 14.0, 0.0), float3(1.3, 2.3, 1.25)));
                b = min(b, length(p - float3(-0.2, 16.9, 0.0)) - 0.9);
                b = min(b, enCap(q, float3(-0.3, 15.4, 1.15), float3(1.9, 12.6, 0.8), 0.45, 0.36));
                b = min(b, enEll(p - float3(-0.35, 17.4, 0.0), float3(1.05, 0.95, 1.0)));
                float sw = 0.15 * sin(uT * TAU + 1.0);
                return min(b, enCap(p, float3(-0.3, 18.4, 0.0), float3(-1.6 + sw, 15.9, 0.0), 0.4, 0.2));
            }
            float4 enMat(float3 p) {
                float3 q = float3(p.xy, abs(p.z));
                if (p.y > 17.9 && p.x < 0.1) return float4(0.97, 0.97, 0.96, 0.15);       // white plume
                if (length((p - float3(-0.35, 17.4, 0.0)) / float3(1.05, 0.95, 1.0)) < 1.12 && p.y > 16.95)
                    return float4(0.86, 0.88, 0.92, 1.0);                                  // steel helmet
                if (length(p - float3(-0.2, 16.9, 0.0)) < 1.0) return float4(0.96, 0.77, 0.63, 0.2);
                if (length((p - float3(-0.4, 14.0, 0.0)) / float3(1.3, 2.3, 1.25)) < 1.08)
                    return p.y > 13.3 ? float4(0.88, 0.9, 0.94, 1.0) : float4(0.74, 0.07, 0.11, 0.3);  // cuirass, tunic skirt
                if (enCap(q, float3(-0.3, 15.4, 1.15), float3(1.9, 12.6, 0.8), 0.45, 0.36) < 0.15)
                    return p.x > 1.35 ? float4(0.96, 0.96, 0.94, 0.25) : float4(0.74, 0.07, 0.11, 0.3);  // gauntlet, scarlet sleeve
                if (q.z > 1.45 && p.y > 7.6 && p.y < 11.8 && p.x > -1.4 && p.x < 1.4)
                    return p.y > 9.6 ? float4(0.95, 0.94, 0.9, 0.25) : float4(0.04, 0.04, 0.05, 1.0);  // breeches, jacked boots
                if (p.y > 10.0 && p.y < 11.9 && p.x > -3.2 && p.x < 2.2) return float4(0.11, 0.14, 0.3, 0.3);  // saddle cloth
                if (p.y < 1.1) return float4(0.05, 0.05, 0.05, 0.6);
                return float4(0.13, 0.1, 0.1, 0.5);                                       // black horse
            }
            float4 enHero(float2 q, float2 ls, float yaw) {
                // q in strokes (x forward, y towards the photo), ls = the screen light in that frame.
                float s = 0.36;
                float2 m = float2(q.x / s, (q.y + 1.1) / s);
                float3 piv = float3(1.0, 9.2, 0.0);
                float rad = 11.0, r2 = dot(m - piv.xy, m - piv.xy);
                if (r2 > rad * rad) return float4(0.0);
                float cy = cos(yaw), sy = sin(yaw), cp = cos(0.2), sp = sin(0.2);
                float3x3 R = float3x3(cy, 0.0, sy, 0.0, 1.0, 0.0, -sy, 0.0, cy) * float3x3(1.0, 0.0, 0.0, 0.0, cp, -sp, 0.0, sp, cp);
                float3 rd = R * float3(0.0, 0.0, -1.0), ro = R * float3(m - piv.xy, 0.0) + piv;
                float t = -sqrt(rad * rad - r2), md = 1e3, mt = t;
                for (int i = 0; i < 32; i++) {
                    float d = map(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.02 || t > rad) break;
                    t += d * 0.9;
                }
                float px = 1.0 / (uW * s), ow = 0.13 / s;
                float ia = 1.0 - smoothstep(0.0, px, md - ow);
                if (ia <= 0.0) return float4(0.0);
                float a = 1.0 - smoothstep(0.0, px, md - 0.03);
                float4 c = float4(0.03, 0.025, 0.035, 1.0) * ia * 0.95;
                if (a <= 0.0) return c;
                float3 p = ro + rd * mt;
                float2 e = float2(0.08, -0.08);
                float3 n = normalize(e.xyy * map(p + e.xyy) + e.yyx * map(p + e.yyx) + e.yxy * map(p + e.yxy) + e.xxx * map(p + e.xxx));
                float3 w = n * R;
                float3 key = normalize(float3(ls * 0.75, 0.62));
                float4 mt4 = enMat(p);
                float3 alb = mt4.rgb * mt4.rgb;
                float ao = clamp(0.3 + 0.7 * map(p + n * 1.2) / 1.2, 0.0, 1.0) * (0.75 + 0.25 * smoothstep(2.0, 9.0, p.y));
                float nl = dot(w, key), dif = clamp(nl, 0.0, 1.0);
                float3 col = alb * (float3(2.4, 2.25, 2.0) * dif + float3(0.45, 0.52, 0.7) * (0.55 + 0.45 * dot(w, float3(ls, 0.0))) * ao);
                col += alb * float3(0.9, 0.5, 0.4) * clamp(nl * 0.5 + 0.5, 0.0, 1.0) * (1.0 - dif) * 0.35;
                float3 hv = normalize(key + float3(0.0, 0.0, 1.0));
                col += mt4.a * pow(clamp(dot(w, hv), 0.0, 1.0), 40.0) * 2.0;
                float fr = pow(1.0 - clamp(w.z, 0.0, 1.0), 3.0);
                float3 rf = reflect(float3(0.0, 0.0, -1.0), w);
                col += mt4.a * mt4.a * (0.08 + 0.9 * fr) * mix(float3(0.25, 0.22, 0.2), float3(0.9, 0.95, 1.05), clamp(dot(rf.xy, ls) * 0.8 + 0.5, 0.0, 1.0)) * ao;
                col += float3(0.6, 0.7, 0.9) * fr * 0.35 * ao;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                return over(c, sqrt(clamp(col, 0.0, 1.0)), a);
            }
            float4 ring(float2 p) {
                float v = rv(p);
                float4 c = float4(0.0);
                float L = max(length(p), 1e-3);
                float2 rd = p / L, tg = float2(-rd.y, rd.x);
                float2 lsc = normalize(float2(-0.5, -0.8));
                float3 key = normalize(float3(lsc, 0.85));
                float3 hv = normalize(key + float3(0.0, 0.0, 1.0));
                // Scarlet cloth tube with gold cord at both edges and enamelled Tudor roses.
                c = over(c, float3(0.03, 0.025, 0.035), fill(abs(v) - 0.66) * 0.9);
                if (abs(v) < 0.7) {
                    float u = clamp(v / 0.5, -1.0, 1.0);
                    float3 N = float3(rd * u * 0.9, sqrt(max(1.0 - 0.81 * u * u, 0.0)));
                    float along = turns(p) * ringLen();
                    float3 base = float3(0.62, 0.05, 0.08) * (0.92 + 0.08 * sin(along * 9.0 + v * 9.0));
                    float gl = 0.12;
                    float cu = (abs(v) - 0.41) / 0.1;
                    if (abs(cu) < 1.0) {
                        float tw = fract(along * 2.2 + v * 4.0 * sign(v));
                        float cs = cu * 0.8 + (tw - 0.5) * 0.6;
                        N = normalize(N + float3(rd * sign(v) * cs, 0.0) + float3(tg * (tw - 0.5) * 0.8, 0.0));
                        base = float3(0.86, 0.66, 0.26) * (0.75 + 0.25 * smoothstep(0.0, 0.3, min(tw, 1.0 - tw)));
                        gl = 0.9;
                    }
                    float id;
                    float2 g = cells(p, fit(3.0), 0.0, id);
                    float r = length(g), ang = atan(g.y, g.x);
                    float pet = r - 0.27 * (0.84 + 0.16 * cos(ang * 5.0));
                    if (pet < 0.04) {
                        float inn = r - 0.16 * (0.82 + 0.18 * cos(ang * 5.0 + PI));
                        float2 dn = g / max(r, 1e-3) * clamp(r / 0.3, 0.0, 1.0) * 0.85;
                        N = normalize(float3(tg * dn.x + rd * dn.y, 0.6));
                        base = pet > 0.0 ? float3(0.08, 0.05, 0.05) : inn < 0.0 ? float3(0.97, 0.94, 0.88) : float3(0.85, 0.1, 0.14);
                        if (r < 0.06) base = float3(0.95, 0.75, 0.25);
                        gl = 0.5;
                    }
                    float dif = clamp(dot(N, key), 0.0, 1.0);
                    float3 lc = base * base * (0.3 + 1.9 * dif) + gl * pow(clamp(dot(N, hv), 0.0, 1.0), 26.0) * 1.2;
                    lc = lc * (2.2 * lc + 0.05) / (lc * (2.1 * lc + 0.62) + 0.14);
                    c = over(c, sqrt(clamp(lc, 0.0, 1.0)), band(p));
                }
                // The rider patrols the bottom arc, 4 to 8 o'clock and back, always upright on screen,
                // turning round in 3D at each end.
                float ph = uT * TAU / 24.0, vel = cos(ph);
                float a = 0.5 + sin(ph) / 6.0, g = a * TAU;
                float2 n = float2(sin(g), -cos(g));
                float2 up = normalize(float2(0.0, -1.0) * 0.65 - n * 0.35), F = float2(-up.y, up.x);
                // Lift the rider off the slope so the downhill hoof stays on the band.
                float2 d = (p - n * uR) / uW - up * (2.2 * abs(dot(F, n)));
                float2 q = float2(dot(d, F), dot(d, up));
                if (abs(q.x) < 5.5 && q.y > -1.8 && q.y < 6.0) {
                    float2 ls = float2(dot(lsc, F), dot(lsc, up));
                    enGait = smoothstep(0.1, 0.5, abs(vel));
                    float yaw = -0.5 - (PI - 1.0) * smoothstep(-0.2, 0.2, vel);
                    c = over(c, float3(0.0), 0.45 * exp(-(q.x * q.x) / 5.0 - (q.y + 1.1) * (q.y + 1.1) / 0.1) * fill(abs(v) - 0.66));
                    float4 h = enHero(q, ls, yaw);
                    c = h + c * (1.0 - h.a);
                }
                return c;
            }
            """;

    // England: Horse Guards in Whitehall on a soft morning, the clock turret over the arches and a
    // mounted Life Guard in each sentry box (3D); clouds drift, the clock turns, a horse nods.
    static final String CHAT = """
            // Horse Guards, Whitehall, on a soft London morning: pale stone front, the clock turret
            // and cupola over the arches, and two Life Guards in their sentry boxes, modelled in 3D.
            float enCap(float3 p, float3 a, float3 b, float ra, float rb) {
                float3 pa = p - a, ba = b - a;
                float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
                return length(pa - ba * h) - mix(ra, rb, h);
            }
            float enEll(float3 p, float3 r) { float k = length(p / r); return k * (k - 1.0) / max(length(p / (r * r)), 1e-4); }
            float map(float3 p) {
                float3 q = float3(p.xy, abs(p.z));
                float nod = 0.35 * smoothstep(0.6, 1.0, sin(uT * TAU / 40.0));
                float b = enEll(p - float3(0.0, 9.0, 0.0), float3(5.3, 2.9, 2.3));
                b = smin(b, enCap(p, float3(4.0, 10.2, 0.0), float3(6.0, 13.9, 0.0), 1.8, 1.15), 1.0);
                b = smin(b, enCap(p, float3(6.2, 14.3, 0.0), float3(8.5, 12.3 - nod * 2.0, nod), 1.2, 0.75), 0.6);
                b = min(b, enCap(q, float3(6.3, 15.0, 0.45), float3(6.0, 16.1, 0.5), 0.32, 0.1));
                b = smin(b, enCap(p, float3(-5.0, 10.2, 0.0), float3(-6.0, 5.4, 0.0), 0.65, 0.4), 0.6);
                b = smin(b, min(enCap(q, float3(3.6, 8.2, 1.1), float3(3.8, 0.5, 1.2), 1.0, 0.5), enCap(q, float3(-3.6, 8.2, 1.1), float3(-3.7, 0.5, 1.2), 1.1, 0.5)), 0.6);
                b = min(b, enCap(q, float3(-0.4, 11.6, 1.3), float3(0.5, 8.1, 2.0), 0.62, 0.5));
                b = min(b, enEll(p - float3(-0.4, 14.0, 0.0), float3(1.3, 2.3, 1.25)));
                b = min(b, length(p - float3(-0.2, 16.9, 0.0)) - 0.9);
                b = min(b, enCap(q, float3(-0.3, 15.4, 1.15), float3(1.9, 12.6, 0.8), 0.45, 0.36));
                b = min(b, enEll(p - float3(-0.35, 17.4, 0.0), float3(1.05, 0.95, 1.0)));
                return min(b, enCap(p, float3(-0.3, 18.4, 0.0), float3(-1.6, 15.9, 0.0), 0.4, 0.2));
            }
            float3 enMat(float3 p) {
                float3 q = float3(p.xy, abs(p.z));
                if (p.y > 17.9 && p.x < 0.1) return float3(0.97, 0.97, 0.96);
                if (length((p - float3(-0.35, 17.4, 0.0)) / float3(1.05, 0.95, 1.0)) < 1.12 && p.y > 16.95) return float3(0.86, 0.88, 0.92);
                if (length(p - float3(-0.2, 16.9, 0.0)) < 1.0) return float3(0.96, 0.77, 0.63);
                if (length((p - float3(-0.4, 14.0, 0.0)) / float3(1.3, 2.3, 1.25)) < 1.08)
                    return p.y > 13.3 ? float3(0.88, 0.9, 0.94) : float3(0.88, 0.05, 0.08);
                if (enCap(q, float3(-0.3, 15.4, 1.15), float3(1.9, 12.6, 0.8), 0.45, 0.36) < 0.15)
                    return p.x > 1.35 ? float3(0.96, 0.96, 0.94) : float3(0.88, 0.05, 0.08);
                if (q.z > 1.45 && p.y > 7.6 && p.y < 11.8 && p.x > -1.4 && p.x < 1.4)
                    return p.y > 9.6 ? float3(0.95, 0.94, 0.9) : float3(0.04, 0.04, 0.05);
                if (p.y > 10.0 && p.y < 11.9 && p.x > -3.2 && p.x < 2.2) return float3(0.11, 0.14, 0.3);
                return float3(0.15, 0.12, 0.12);
            }
            // A Life Guard in his sentry box: a raymarched rider inside the box's bounds only.
            float4 enSentry(float2 uv, float gy) {
                float sc = 0.0098;
                float2 m = float2((abs(uv.x - 0.5) - 0.285) / sc, (gy - 0.012 - uv.y) / sc);
                float3 piv = float3(1.0, 9.2, 0.0);
                float rad = 11.0, r2 = dot(m - piv.xy, m - piv.xy);
                if (r2 > rad * rad) return float4(0.0);
                float cy = cos(-2.0), sy = sin(-2.0), cp = cos(0.12), sp = sin(0.12);
                float3x3 R = float3x3(cy, 0.0, sy, 0.0, 1.0, 0.0, -sy, 0.0, cy) * float3x3(1.0, 0.0, 0.0, 0.0, cp, -sp, 0.0, sp, cp);
                float3 rd = R * float3(0.0, 0.0, -1.0), ro = R * float3(m - piv.xy, 0.0) + piv;
                float t = -sqrt(rad * rad - r2), md = 1e3, mt = t;
                for (int i = 0; i < 40; i++) {
                    float d = map(ro + rd * t);
                    if (d < md) { md = d; mt = t; }
                    if (d < 0.03 || t > rad) break;
                    t += d * 0.9;
                }
                float px = 3.0 / (uRes.x * sc);
                float a = 1.0 - smoothstep(0.0, px, md - 0.03);
                if (a <= 0.0) return float4(0.0);
                float3 p = ro + rd * mt;
                float2 e = float2(0.08, -0.08);
                float3 n = normalize(e.xyy * map(p + e.xyy) + e.yyx * map(p + e.yyx) + e.yxy * map(p + e.yxy) + e.xxx * map(p + e.xxx));
                float3 w = n * R;
                float side = sign(uv.x - 0.5);
                float3 key = normalize(float3(-0.55 * side, 0.65, 0.55));
                float3 alb = enMat(p);
                alb *= alb;
                float ao = clamp(0.35 + 0.65 * map(p + n * 1.2) / 1.2, 0.0, 1.0);
                float dif = clamp(dot(w, key), 0.0, 1.0) * 0.7;
                float3 col = alb * (float3(2.3, 2.15, 1.95) * dif + float3(0.5, 0.55, 0.68) * (0.6 + 0.4 * w.y) * ao);
                float3 hv = normalize(key + float3(0.0, 0.0, 1.0));
                float gl = alb.r > 0.6 || alb.b > 0.6 ? 1.0 : 0.4;
                col += gl * pow(clamp(dot(w, hv), 0.0, 1.0), 36.0) * 1.2 * (0.4 + 0.6 * dif);
                col += float3(0.55, 0.62, 0.75) * pow(1.0 - clamp(w.z, 0.0, 1.0), 3.0) * 0.25 * ao;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                return float4(sqrt(clamp(col, 0.0, 1.0)), a);
            }
            float3 scene(float2 uv) {
                float H = uH(), x = uv.x, y = uv.y;
                float ct = uT * TAU / 120.0;
                // Soft grey-blue sky, slow clouds drifting on a loop.
                float3 c = mix(float3(0.5, 0.64, 0.82), float3(0.93, 0.88, 0.8), smoothstep(0.0, H * 0.8, y));
                float2 cp = float2(x * 1.6, y * 2.4) + 0.35 * float2(cos(ct), sin(ct));
                float cl = fbm(cp) * 0.7 + fbm(cp * 2.3 + 3.1) * 0.3;
                c = mix(c, float3(0.95, 0.95, 0.94), smoothstep(0.48, 0.78, cl) * (1.0 - smoothstep(H * 0.3, H * 0.75, y)) * 0.65);
                float gy = H * 0.955;
                float3 haze = mix(c, float3(0.8, 0.84, 0.9), 0.4);
                float3 st = float3(0.9, 0.82, 0.66), stS = float3(0.62, 0.6, 0.58), slate = float3(0.3, 0.33, 0.38);
                float ax = abs(x - 0.5);
                // Wings, corner pavilions and the centre block.
                float wingT = gy - 0.27, pavT = gy - 0.33, cenT = gy - 0.37;
                float pav = step(abs(ax - 0.4), 0.07);
                float top = ax < 0.13 ? cenT : pav > 0.5 ? pavT : wingT;
                float roofT = top - (ax < 0.13 ? 0.0 : 0.035 - (pav > 0.5 ? 0.0 : 0.012));
                float roofW = ax < 0.13 ? 0.0 : pav > 0.5 ? 0.07 - abs(ax - 0.4) : 1.0;
                float roof = step(roofT + max(0.0, 0.035 - roofW * 0.6) * step(0.13, ax) * pav, y) * step(y, top) * step(0.13, ax);
                float3 bc = st;
                float bmask = step(top, y);
                // Pediment over the centre.
                float ped = step(cenT - 0.05 * (1.0 - ax / 0.13), y) * step(ax, 0.13) * step(y, cenT);
                bc = mix(bc, st * 1.03, ped);
                bmask = max(bmask, ped);
                // Cornice and string course: a bright lip with a shadow under it.
                float lip = abs(y - top - 0.006);
                bc *= 1.0 - 0.45 * smoothstep(0.014, 0.004, y - top) * step(top + 0.006, y);
                bc = mix(bc, st * 1.1, smoothstep(0.004, 0.001, lip));
                float sc2 = gy - 0.12;
                bc *= 1.0 - 0.35 * smoothstep(0.012, 0.002, y - sc2) * step(sc2, y);
                // Projecting blocks cast a shadow to their right (sun from the left).
                float edge = x < 0.5 ? x - 0.37 : x - 0.63;
                bc *= 1.0 - 0.4 * step(0.0, edge) * step(edge, 0.02) * step(top, y) * step(x, 0.65);
                float pedge = x - (x < 0.5 ? 0.17 : 0.97);
                bc *= 1.0 - 0.35 * step(0.0, pedge) * step(pedge, 0.015) * step(pavT, y) * step(abs(abs(x - 0.5) - 0.4), 0.09);
                // Windows: two floors of tall sashes, arched on the ground floor.
                float wx = fract(x / 0.05) - 0.5;
                float2 w1 = float2(wx * 0.05, y - (gy - 0.19));
                float win = min(sdBox(w1, float2(0.011, 0.03)), 1.0);
                float2 w2 = float2(wx * 0.05, y - (gy - 0.07));
                float win2 = min(sdBox(w2, float2(0.012, 0.035)), sdCircle(w2 + float2(0.0, 0.035), 0.012));
                float wins = min(win, win2) * step(0.135, ax) + step(ax, 0.135) * 1.0;
                bc = mix(bc, float3(0.17, 0.19, 0.24), fillp(wins, 1.0) * 0.9);
                bc = mix(bc, st * 1.12, fillp(abs(w1.y - 0.034) - 0.003, 1.0) * step(abs(w1.x), 0.015) * step(0.135, ax));
                // The three arches under the clock (the way through to the parade ground).
                float axx = abs(x - 0.5);
                float2 aq = float2(axx < 0.035 ? axx : axx - 0.08, y - (gy - 0.07));
                float arch = min(sdBox(aq - float2(0.0, 0.035), float2(0.026, 0.035)), sdCircle(aq, 0.026));
                arch = max(arch, axx - 0.11);
                bc = mix(bc, float3(0.08, 0.08, 0.1), fillp(arch, 1.0));
                // Venetian window and columns on the centre block.
                float2 vq = float2(axx, y - (gy - 0.22));
                float ven = min(min(sdBox(vq - float2(0.0, 0.02), float2(0.018, 0.04)), sdCircle(vq + float2(0.0, 0.02), 0.018)), sdBox(vq - float2(0.035, 0.03), float2(0.009, 0.03)));
                bc = mix(bc, float3(0.17, 0.19, 0.24), fillp(ven, 1.0) * step(axx, 0.13));
                float col = step(abs(fract((x - 0.5) / 0.06 + 0.5) - 0.5), 0.12) * step(axx, 0.12) * step(cenT + 0.01, y) * step(y, gy - 0.12);
                bc = mix(bc, st * 1.08, col * 0.6);
                bc = mix(bc, slate, roof);
                bc *= 0.9 + 0.16 * smoothstep(0.9, 0.0, x);
                bc = mix(bc, haze, 0.1);
                float bm = max(bmask, roof);
                c = mix(c, bc, bm);
                // Clock turret, clock face and cupola.
                float tt = cenT - 0.05;
                float tur = sdBox(float2(x - 0.5, y - (tt - 0.06)), float2(0.045, 0.06));
                float3 tc = st * (x < 0.5 ? 1.02 : 0.86);
                c = mix(c, mix(tc, haze, 0.2), fillp(tur, 1.0));
                bm = max(bm, fillp(tur, 1.0));
                float2 cq = float2(x - 0.5, y - (tt - 0.065));
                float face = sdCircle(cq, 0.027);
                c = mix(c, float3(0.15, 0.17, 0.22), fillp(face, 1.0));
                c = mix(c, float3(0.86, 0.68, 0.28), fillp(abs(face + 0.003) - 0.0025, 0.8));
                float mh = -ct, hh = -0.6;
                float hands = min(sdSeg(cq, float2(0.0), 0.021 * float2(sin(-mh), -cos(-mh))), sdSeg(cq, float2(0.0), 0.014 * float2(sin(-hh), -cos(-hh))));
                c = mix(c, float3(0.9, 0.74, 0.34), fillp(hands - 0.002, 0.8));
                float ct2 = tt - 0.12;
                float drum = sdBox(float2(x - 0.5, y - (ct2 - 0.03)), float2(0.03, 0.03));
                float dome = max(sdEllipse(float2(x - 0.5, y - (ct2 - 0.06)), float2(0.034, 0.03)), y - (ct2 - 0.06));
                float lant = min(sdBox(float2(x - 0.5, y - (ct2 - 0.1)), float2(0.008, 0.012)), sdSeg(float2(x - 0.5, y - ct2), float2(0.0, -0.11), float2(0.0, -0.15)) - 0.0018);
                float3 cupC = mix(float3(0.42, 0.47, 0.52), float3(0.68, 0.72, 0.75), smoothstep(0.03, -0.03, x - 0.5));
                c = mix(c, mix(st * (x < 0.5 ? 1.0 : 0.82), haze, 0.2), fillp(drum, 1.0));
                c = mix(c, float3(0.22, 0.24, 0.3), fillp(max(drum, abs(fract((x - 0.5) / 0.015) - 0.5) - 0.22), 1.0) * step(abs(y - (ct2 - 0.03)), 0.018));
                c = mix(c, mix(cupC, haze, 0.2), fillp(min(dome, lant), 1.0));
                bm = max(bm, fillp(min(min(dome, lant), drum), 1.0));
                // Pavement and kerb.
                float pv = step(gy, y);
                c = mix(c, mix(float3(0.58, 0.57, 0.55), float3(0.46, 0.45, 0.44), smoothstep(gy, H, y)), pv);
                c = mix(c, float3(0.7, 0.69, 0.66), fillp(abs(y - gy - 0.004) - 0.002, 1.0));
                // The sentry boxes: stone alcoves either side of the arches, a Life Guard in each.
                float2 bq = float2(ax - 0.285, y - gy);
                float box = min(sdBox(bq + float2(0.0, 0.1), float2(0.075, 0.1)), sdCircle(bq + float2(0.0, 0.2), 0.075));
                float inner = min(sdBox(bq + float2(0.0, 0.09), float2(0.06, 0.09)), sdCircle(bq + float2(0.0, 0.18), 0.06));
                c = mix(c, float3(0.12, 0.1, 0.1), fillp(box - 0.004, 1.0));
                bm = max(bm, max(fillp(box, 1.0), step(gy, y) * 0.5));
                c = mix(c, st * 0.92, fillp(box, 1.0));
                float shade = smoothstep(0.06, -0.06, bq.x * sign(x - 0.5) * -1.0);
                c = mix(c, mix(float3(0.24, 0.23, 0.23), float3(0.1, 0.1, 0.12), shade), fillp(inner, 1.0));
                c *= 1.0 - 0.35 * exp(-(bq.x - 0.01) * (bq.x - 0.01) / 0.003 - (bq.y + 0.004) * (bq.y + 0.004) / 0.00005) * step(y, gy + 0.02);
                if (ax > 0.17 && ax < 0.4 && y > gy - 0.27 && y < gy + 0.01) {
                    float4 g = enSentry(uv, gy);
                    c = mix(c, g.rgb, g.a);
                }
                // Light mode: the scrim lifts everything towards white, so the stone gets deeper shadows first.
                if (uDark < 0.5) c = mix(c, c * c * float3(0.92, 0.88, 0.84), bm);
                return c;
            }
            """;

    // England: scarlet and gold band, one Foot Guard bust in a shaded bearskin and scarlet tunic,
    // pacing the bottom arc upright.
    static final String SMALL = """
            // Shade a flat part like a rounded solid: o = offset from the part's centre / its size.
            float3 enLit(float3 c, float2 o, float2 ls) {
                float l = clamp(dot(o, ls), -1.0, 1.0);
                float sp = exp(-dot(o - ls * 0.45, o - ls * 0.45) * 14.0);
                return c * (0.78 + 0.42 * l) + sp * 0.35;
            }
            float4 ring(float2 p) {
                float4 c = sBand(p, float3(0.74, 0.07, 0.1), float3(0.72, 0.54, 0.2), fit(4.0));
                // The sentry paces the bottom arc, 5 to 7 o'clock and back, always upright on screen.
                float k = 2.7, g = (0.5 + sin(uT * TAU / 24.0) / 12.0) * TAU;
                float2 d = (p - float2(sin(g), -cos(g)) * uR) / uW;
                float2 q = float2(d.x, -d.y) / k;
                if (abs(q.x) > 0.8 || q.y < -0.6 || q.y > 1.3) return c;
                float2 ls = normalize(float2(-0.5, 0.8));
                q.y -= 0.03 * abs(sin(uT * TAU / 1.5));
                float tunic = sdBox(q - float2(0.0, 0.04), float2(0.3, 0.16)) - 0.1;
                float head = sdCircle(q - float2(0.0, 0.4), 0.15);
                float cap = sdEllipse(q - float2(0.0, 0.82), float2(0.23, 0.33));
                c = sInk(c, min(min(tunic, head), cap), k);
                c = sCol(c, tunic, k, enLit(float3(0.82, 0.08, 0.11), (q - float2(0.0, 0.06)) / 0.4, ls));
                c = sCol(c, max(tunic, abs(q.y + 0.07) - 0.05), k, enLit(float3(0.97, 0.96, 0.93), float2(q.x / 0.4, 0.0), ls));
                c = sCol(c, max(tunic, abs(q.y - 0.27) - 0.04), k, float3(0.1, 0.12, 0.3));
                c = sCol(c, head, k, enLit(float3(0.95, 0.76, 0.62), (q - float2(0.0, 0.4)) / 0.15, ls));
                float2 cq = (q - float2(0.0, 0.82)) / float2(0.23, 0.33);
                float fur = 0.9 + 0.1 * sin(q.x * 70.0 + q.y * 40.0);
                c = sCol(c, cap, k, enLit(float3(0.11, 0.1, 0.12) * fur, cq, ls));
                c = sCol(c, max(abs(length(q - float2(0.0, 0.43)) - 0.15) - 0.022, q.y - 0.36), k, float3(0.95, 0.75, 0.3));
                return c;
            }
            """;
}
