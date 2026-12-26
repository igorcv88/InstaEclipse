package ps.reso.instaeclipse.ui.seekbar;

/**
 * India: story ring (full and small) and the living chat background, see {@link SceneShaders}
 * and {@link ScenesSmall}. Art sheet: docs/characters/india.md
 */
final class IndiaScene {

    private IndiaScene() {}

    static final String RING = """
            // India: a Bengal tiger walks round a white marble band inlaid with carnelian flowers
            // on a jade vine (pietra dura). The tiger is an SDF marched only inside its own box.
            float tgEll(float3 p, float3 r) { float k = length(p / r); return k * (k - 1.0) / max(length(p / (r * r)), 1e-4); }
            float tgCap(float3 p, float3 a, float3 b, float ra, float rb) {
                float3 pa = p - a, ba = b - a;
                float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
                return length(pa - ba * h) - mix(ra, rb, h);
            }
            // The tiger patrols the bottom arc (always upright): there and back in 24 s, turning to face
            // the viewer at each end. tgW is the stride phase, from the distance walked.
            float tgU() { return uT * TAU / 24.0; }
            float tgPos() { return 0.5 + 0.11 * sin(tgU()); }
            float tgW() {
                float u = tgU(), s = sin(u);
                return (u < 1.5708 ? s : (u < 4.7124 ? 2.0 - s : 4.0 + s)) * 3.0 * TAU;
            }
            float3 tgHead() { return float3(1.95, 1.62 + 0.035 * sin(tgW() * 2.0), 0.0); }
            float tgLeg(float3 p, float3 hip, float ph) {
                float3 ft = float3(hip.x + 0.34 * sin(ph), 0.1 + 0.2 * max(0.0, cos(ph)), hip.z);
                float d = tgCap(p, hip, ft, 0.24, 0.13);
                return min(d, tgEll(p - ft - float3(0.07, 0.0, 0.0), float3(0.2, 0.11, 0.14)));
            }
            float tgMap(float3 p) {
                float w = tgW();
                float b = tgEll(p - float3(-0.1, 1.33, 0.0), float3(1.55, 0.46, 0.44));
                b = smin(b, tgEll(p - float3(0.95, 1.38, 0.0), float3(0.68, 0.55, 0.46)), 0.3);
                b = smin(b, tgEll(p - float3(-1.05, 1.36, 0.0), float3(0.62, 0.5, 0.46)), 0.3);
                float3 h = (p - tgHead()) / 1.12;
                float hd = tgEll(h, float3(0.48, 0.44, 0.46));
                hd = smin(hd, tgEll(h - float3(0.36, -0.14, 0.0), float3(0.3, 0.22, 0.26)), 0.12);
                hd = smin(hd, tgEll(h - float3(0.02, -0.12, 0.0), float3(0.38, 0.36, 0.56)), 0.12);
                hd = min(hd, tgEll(float3(h.x + 0.1, h.y - 0.4, abs(h.z) - 0.3), float3(0.1, 0.15, 0.12)));
                b = smin(b, hd * 1.12, 0.2);
                b = smin(b, tgLeg(p, float3(1.05, 1.05, 0.27), w + 1.5708), 0.12);
                b = smin(b, tgLeg(p, float3(0.95, 1.05, -0.27), w + 4.7124), 0.12);
                b = smin(b, tgLeg(p, float3(-1.05, 1.1, 0.27), w), 0.12);
                b = smin(b, tgLeg(p, float3(-1.15, 1.1, -0.27), w + 3.1416), 0.12);
                float sw = 0.18 * sin(w * 0.5);
                float3 t1 = float3(-2.0, 0.75, sw), t2 = float3(-2.35, 0.3 + 0.08 * sin(w * 0.5 + 1.0), sw * 1.8 + 0.1);
                float tl = min(tgCap(p, float3(-1.6, 1.4, 0.0), t1, 0.14, 0.11), tgCap(p, t1, t2, 0.11, 0.11));
                return min(b, tl);
            }
            float3 tgMat(float3 p) {
                float3 org = float3(0.9, 0.38, 0.05), wht = float3(0.97, 0.95, 0.9), blk = float3(0.09, 0.07, 0.06);
                float3 h = (p - tgHead()) / 1.12;
                float n = vnoise(p.xy * 3.0 + p.z);
                if (length(h - float3(0.05, 0.0, 0.0)) < 0.62 && p.x > 1.45) {
                    float3 e = float3(h.x - 0.33, h.y - 0.08, abs(h.z) - 0.2);
                    if (length(e) < 0.075) return float3(0.85, 0.62, 0.12) * step(0.03, abs(e.y + e.z * 0.3)) + blk * 0.3;
                    if (h.x > 0.6 && h.y > -0.1 && abs(h.z) < 0.12) return float3(0.62, 0.3, 0.3);
                    if (h.y > 0.3 && abs(h.z) > 0.18) return abs(h.z) > 0.3 && h.x > -0.05 ? wht : blk;
                    if (h.x > 0.45 && h.y < -0.06 || abs(h.z) > 0.4 && h.y < -0.12 || h.y < -0.3) return wht;
                    if (abs(h.y - 0.18) < 0.06 && abs(abs(h.z) - 0.2) < 0.1 && h.x > 0.25) return wht;
                    if (h.y > 0.18 && abs(fract(h.z * 4.0 + 0.5) - 0.5) < 0.14 && h.x < 0.35 && abs(h.z) < 0.3) return blk;
                    if (abs(h.z) > 0.3 && abs(sin(h.y * 14.0 + n)) < 0.22) return blk;
                    return org;
                }
                if (p.x < -1.62 && p.y < 1.45) {
                    float al = length(p.xy - float2(-1.6, 1.4));
                    return al > 1.25 ? blk : (abs(sin(al * 8.0)) < 0.35 ? blk : org);
                }
                if (p.y < 0.98 + 0.08 * n && p.y > 0.8 && abs(p.z) < 0.3 || p.x > 1.3 && p.y < 1.32 && p.y > 0.85 && abs(p.z) < 0.32 || p.y < 0.2) return wht;
                float sf = mix(0.6, 1.0, smoothstep(5.0, 11.0, uW));
                float st = abs(sin(p.x * 6.5 * sf + 0.9 * sin(p.y * 3.5 + p.z * 2.0) + n * 1.6 * sf));
                if (p.y < 1.0) st = abs(sin(p.y * 9.0 * sf + n * 1.5));
                if (st < (0.26 * smoothstep(0.85, 1.4, p.y) + (p.y < 1.0 ? 0.18 : 0.0)) * (0.8 + 0.2 * smoothstep(5.0, 11.0, uW))) return blk;
                return mix(org, float3(0.96, 0.62, 0.25), smoothstep(1.2, 0.85, p.y) * 0.6);
            }
            float4 tiger(float2 p) {
                float a = tgPos();
                float2 q = at(p, a);
                const float K = 1.9;
                float2 v = float2(q.x, -q.y - 0.15) / K;
                if (abs(v.x) > 2.7 || v.y < -0.6 || v.y > 2.9) return float4(0.0);
                // Ray in the view frame: x forward, y up, z to the viewer; then into the model frame.
                float yaw = mix(2.29, 0.85, smoothstep(-0.35, 0.35, cos(tgU())));
                float cy = cos(yaw), sy = sin(yaw), cp = cos(0.22), sp = sin(0.22);
                float3 ro = float3(v, 3.0), rd = float3(0.0, 0.0, -1.0);
                ro.yz = float2(cp * ro.y - sp * ro.z, sp * ro.y + cp * ro.z);
                rd.yz = float2(cp * rd.y - sp * rd.z, sp * rd.y + cp * rd.z);
                ro.xz = float2(cy * ro.x + sy * ro.z, -sy * ro.x + cy * ro.z);
                rd.xz = float2(cy * rd.x + sy * rd.z, -sy * rd.x + cy * rd.z);
                float t = 0.0, md = 1e3;
                for (int i = 0; i < 32; i++) {
                    float d = tgMap(ro + rd * t);
                    md = min(md, d);
                    if (d < 0.004 || t > 6.0) break;
                    t += d * 0.9;
                }
                float4 c = over(float4(0.0), float3(0.06, 0.04, 0.03), clamp(0.6 + 0.07 * uW - md * K * uW, 0.0, 1.0) * 0.9);
                if (md > 0.02) return c;
                float3 pp = ro + rd * t;
                float2 e = float2(0.02, -0.02);
                float3 nn = normalize(e.xyy * tgMap(pp + e.xyy) + e.yyx * tgMap(pp + e.yyx) + e.yxy * tgMap(pp + e.yxy) + e.xxx * tgMap(pp + e.xxx));
                // Key light from the screen's top left, in the model frame.
                float g = a * TAU;
                float2 tt = float2(cos(g), sin(g)), nr = float2(sin(g), -cos(g)), ls = normalize(float2(-0.45, -0.8));
                float3 L = normalize(float3(dot(ls, tt) * 0.75, -dot(ls, nr) * 0.75, 0.65));
                L.yz = float2(cp * L.y - sp * L.z, sp * L.y + cp * L.z);
                L.xz = float2(cy * L.x + sy * L.z, -sy * L.x + cy * L.z);
                float sh = 1.0, st = 0.08;
                for (int i = 0; i < 6; i++) { float d = tgMap(pp + nn * 0.03 + L * st); sh = min(sh, 6.0 * d / st); st += clamp(d, 0.08, 0.4); }
                sh = smoothstep(0.0, 1.0, clamp(sh, 0.0, 1.0));
                float ao = clamp(0.45 + 0.55 * tgMap(pp + nn * 0.25) / 0.25, 0.0, 1.0);
                float3 alb = tgMat(pp);
                alb *= 0.88 + 0.24 * hash2(floor(pp.xy * 26.0 + pp.z * 7.0));
                alb *= alb;
                float nl = dot(nn, L), dif = clamp(nl, 0.0, 1.0) * sh, wrap = clamp(nl * 0.5 + 0.5, 0.0, 1.0);
                float3 V = -rd;
                float fr = pow(1.0 - clamp(dot(nn, V), 0.0, 1.0), 3.0);
                float3 col = alb * (float3(2.3, 2.1, 1.9) * dif + float3(0.45, 0.5, 0.65) * (0.5 + 0.5 * nn.y) * ao);
                col += alb * float3(0.9, 0.45, 0.25) * wrap * (1.0 - dif) * 0.6;
                col += 0.12 * pow(clamp(dot(nn, normalize(L + V)), 0.0, 1.0), 12.0) * sh;
                col += (alb * 0.6 + 0.25) * float3(1.0, 0.92, 0.8) * fr * 0.7 * ao;
                col = col * (2.2 * col + 0.05) / (col * (2.1 * col + 0.62) + 0.14);
                col = sqrt(clamp(col, 0.0, 1.0));
                return over(c, col, clamp(1.0 - (md - 0.004) * K * uW * 1.5, 0.0, 1.0));
            }
            float4 ring(float2 p) {
                float v = rv(p);
                float4 c = float4(0.0);
                if (v > 1.2 || v < -5.8) return c;
                c = over(c, float3(0.07, 0.06, 0.07), fill(abs(v) - 0.64) * 0.85);
                // Marble tube lit from the top left.
                float2 rn = normalize(p);
                float k = clamp(v * 2.0, -1.0, 1.0);
                float3 N = normalize(float3(rn * k, sqrt(max(1.0 - k * k, 0.0)) + 0.2));
                float3 L = normalize(float3(-0.45, -0.75, 0.65));
                float dif = max(dot(N, L), 0.0);
                float sp = pow(max(dot(N, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 40.0);
                float s = turns(p) * ringLen();
                float3 alb = float3(0.93, 0.91, 0.87) - 0.06 * smoothstep(0.55, 0.8, vnoise(float2(s * 0.7, v * 2.0 + s * 0.3)));
                float id;
                float n = fit(2.2);
                float2 g = cells(p, n, 0.0, id);
                float cl = ringLen() / n;
                float vine = abs(g.y - 0.12 * sin(g.x / cl * TAU)) - 0.035;
                float2 lf = float2(abs(g.x) - cl * 0.3, g.y - 0.12 * sin(sign(g.x) * 0.3 * TAU) * sign(g.x));
                float leaf = sdEllipse(rot(lf, 0.5 * sign(g.x)), float2(0.2, 0.08));
                float r = length(g), an = atan(g.y, g.x);
                float flw = r - 0.2 * (0.6 + 0.4 * abs(cos(an * 2.5)));
                float3 inl = alb;
                inl = mix(inl, float3(0.15, 0.4, 0.27), fill(min(vine, leaf)));
                inl = mix(inl, float3(0.66, 0.15, 0.11), fill(flw));
                inl = mix(inl, float3(0.92, 0.72, 0.25), fill(r - 0.06));
                inl = mix(inl, float3(0.1, 0.09, 0.1), fill(abs(abs(v) - 0.37) - 0.035));
                float3 col = inl * (0.42 + 0.7 * dif) + float3(1.0, 0.98, 0.94) * sp * 0.35;
                col *= 1.0 - 0.25 * smoothstep(0.35, 0.5, abs(v));
                c = over(c, col, band(p));
                // Soft contact shadow of the tiger on the marble.
                float2 q = at(p, tgPos());
                c = over(c, float3(0.0), 0.35 * exp(-dot((q + float2(0.2, 0.0)) / float2(2.6, 0.5), (q + float2(0.2, 0.0)) / float2(2.6, 0.5))) * band(p));
                float4 tg = tiger(p);
                return tg + c * (1.0 - tg.a);
            }
            """;

    static final String CHAT = """
            // India: the Taj Mahal at dawn, modelled in 3D and lit pink-gold from the east (right),
            // its dome mirrored in the long pool between cypress rows; pink lotus at the bottom.
            float tjArch(float2 p, float hw, float h0) {
                float a = max(max(length(p - float2(-0.6 * hw, h0)) - 1.6 * hw, length(p - float2(0.6 * hw, h0)) - 1.6 * hw), h0 - p.y);
                return min(sdBox(p - float2(0.0, h0 * 0.5), float2(hw, h0 * 0.5)), a);
            }
            float tjBox(float3 p, float3 b) { float3 q = abs(p) - b; return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0); }
            float tjCyl(float3 p, float r, float h) { float2 d = float2(length(p.xz) - r, abs(p.y) - h); return min(max(d.x, d.y), 0.0) + length(max(d, 0.0)); }
            // Onion dome: a ball drawn up into a short point (profile q = radius, height from the ball's centre).
            float tjOn(float2 q, float r) {
                float b = length(q) - r;
                float t = max(dot(float2(q.x, q.y - 1.5 * r), normalize(float2(2.1, 1.0))), -q.y);
                return smin(b, t, 0.3 * r);
            }
            float map(float3 p) {
                float d = tjBox(p - float3(0.0, 3.0, 0.0), float3(47.75, 3.0, 47.75));
                float b = max(tjBox(p - float3(0.0, 20.0, 0.0), float3(28.6, 14.0, 28.6)), (abs(p.x) + abs(p.z)) * 0.7071 - 33.0);
                b = min(b, tjBox(p - float3(0.0, 22.0, 0.0), float3(10.5, 16.0, 29.3)));
                b = max(b, -max(tjArch(float2(p.x, p.y - 7.0), 7.0, 14.5), 26.5 - p.z));
                // Two stacked niches on each wing face and on each chamfered corner face (u along it, w out of it).
                float2 s = float2(abs(p.x) - 14.3, p.y), u = float2((abs(p.x) - abs(p.z)) * 0.7071, p.y);
                float w = (abs(p.x) + abs(p.z)) * 0.7071;
                b = max(b, -max(min(tjArch(s - float2(0.0, 7.5), 2.6, 6.5), tjArch(s - float2(0.0, 21.0), 2.6, 6.5)), 27.4 - p.z));
                b = max(b, -max(min(tjArch(u - float2(0.0, 7.5), 3.6, 6.5), tjArch(u - float2(0.0, 21.0), 3.6, 6.5)), 31.6 - w));
                d = min(d, b);
                d = min(d, tjCyl(p - float3(0.0, 40.0, 0.0), 13.2, 6.0));
                float rr = length(p.xz);
                d = min(d, tjOn(float2(rr, (p.y - 53.0) * 0.86), 14.0) / 1.0);
                d = min(d, min(length(float2(rr, max(abs(p.y - 80.0) - 4.5, 0.0))) - 0.5, length(float2(rr, p.y - 78.5)) - 1.3));
                float3 c = float3(abs(p.x) - 19.0, p.y, abs(p.z) - 19.0);
                float rc = length(c.xz);
                d = min(d, min(tjCyl(c - float3(0.0, 38.0, 0.0), 4.0, 4.0), tjOn(float2(rc, c.y - 43.0), 4.2)));
                float3 m = float3(abs(p.x) - 44.0, p.y, abs(p.z) - 44.0);
                float rm = length(m.xz);
                float mn = max(rm - mix(2.9, 2.2, (m.y - 6.0) / 40.0), abs(m.y - 26.0) - 20.0);
                float by = m.y - 19.0 - clamp(floor((m.y - 19.0) / 13.0 + 0.5), 0.0, 2.0) * 13.0;
                mn = min(mn, max(rm - 3.7, abs(by) - 0.6));
                mn = min(mn, min(tjCyl(m - float3(0.0, 47.5, 0.0), 2.6, 1.8), tjOn(float2(rm, m.y - 50.0), 2.9)));
                return min(d, mn);
            }
            float3 tjMat(float3 p) {
                float3 c = float3(0.95, 0.93, 0.9);
                if (p.y > 76.5) return float3(0.95, 0.74, 0.36);
                if (p.z > 29.0 && abs(p.x) < 10.6 && (abs(abs(p.x) - 9.3) < 0.45 && p.y > 7.0 && p.y < 36.5 || abs(p.y - 36.6) < 0.45)) return float3(0.25, 0.23, 0.24);
                if (p.z > 47.0 && p.y < 5.2 && p.y > 0.8 && tjArch(float2(abs(fract(p.x / 6.5) - 0.5) * 6.5, p.y - 0.8), 2.0, 2.2) < 0.0) return c * 0.72;
                if (p.y > 34.5 && p.y < 42.0 && length(p.xz) > 3.0 && abs(fract(atan(p.z - 19.0 * sign(p.z), p.x - 19.0 * sign(p.x)) * 1.273 + 0.5) - 0.5) < 0.25 && abs(abs(p.x) - 19.0) < 5.0 && abs(abs(p.z) - 19.0) < 5.0 && p.y < 41.0) return c * 0.45;
                return c;
            }
            float4 taj(float2 uv) {
                float X = (uv.x - 0.5) * 150.0, Y = (0.64 - uv.y) * 150.0;
                if (abs(X) > 49.0 || Y < -0.5 || Y > 86.0) return float4(0.0);
                float3 rd = normalize(float3(0.0, -0.07, -1.0));
                float3 ro = float3(X, Y, 0.0) - rd * 52.0;
                float t = 0.0, d = 1.0;
                for (int i = 0; i < 40; i++) {
                    d = map(ro + rd * t);
                    if (d < 0.005 || t > 130.0) break;
                    t += d;
                }
                if (d > 0.3) return float4(0.0);
                float3 p = ro + rd * t;
                float2 e = float2(0.08, -0.08);
                float3 n = normalize(e.xyy * map(p + e.xyy) + e.yyx * map(p + e.yyx) + e.yxy * map(p + e.yxy) + e.xxx * map(p + e.xxx));
                float3 L = normalize(float3(0.85, 0.35, 0.4));
                float sh = 1.0, st = 0.6;
                // Short shadow rays: the chhatris shade the drum, but the far minarets don't smear the wings.
                for (int i = 0; i < 10; i++) { float h = map(p + n * 0.15 + L * st); sh = min(sh, 12.0 * h / st); st += clamp(h, 0.6, 3.0); if (st > 16.0) break; }
                sh = clamp(sh, 0.0, 1.0);
                float ao = clamp(0.35 + 0.65 * map(p + n * 2.5) / 2.5, 0.0, 1.0);
                float3 alb = tjMat(p);
                float dif = clamp(dot(n, L), 0.0, 1.0) * sh;
                float3 col = alb * (float3(1.3, 0.92, 0.7) * dif + float3(0.3, 0.3, 0.46) * (0.55 + 0.45 * n.y) * ao + float3(0.25, 0.18, 0.15) * clamp(-n.y, 0.0, 1.0));
                col += float3(1.0, 0.8, 0.6) * pow(clamp(dot(reflect(rd, n), L), 0.0, 1.0), 24.0) * 0.35 * sh * (p.y > 76.5 ? 2.0 : 0.4);
                col = mix(sqrt(clamp(col, 0.0, 1.0)), float3(0.93, 0.76, 0.7), 0.16);
                return float4(col, clamp(1.0 - d / 0.3, 0.0, 1.0));
            }
            // The Taj as a flat outline, for its blurred reflection. x, y in metres.
            float tj2(float2 q) {
                q.x = abs(q.x);
                float d = sdBox(q - float2(0.0, 3.0), float2(47.75, 3.0));
                d = min(d, sdBox(q - float2(0.0, 20.0), float2(31.0, 14.0)));
                d = min(d, sdBox(q - float2(0.0, 22.0), float2(10.5, 16.0)));
                d = min(d, sdBox(q - float2(0.0, 40.0), float2(13.2, 6.0)));
                d = min(d, tjOn((q - float2(0.0, 53.0)) * float2(1.0, 0.86), 14.0));
                d = min(d, sdBox(q - float2(0.0, 80.0), float2(0.5, 4.5)));
                d = min(d, min(sdBox(q - float2(19.0, 38.0), float2(4.0, 4.0)), tjOn(q - float2(19.0, 43.0), 4.2)));
                return min(d, min(sdBox(q - float2(44.0, 27.0), float2(2.6, 21.0)), tjOn(q - float2(44.0, 50.0), 2.9)));
            }
            float3 sky(float2 uv) {
                float y = uv.y / 0.64;
                float3 c = mix(float3(0.17, 0.19, 0.36), float3(0.55, 0.45, 0.62), smoothstep(0.0, 0.65, y));
                c = mix(c, float3(0.99, 0.75, 0.57), smoothstep(0.5, 1.0, y));
                c += float3(1.0, 0.6, 0.35) * 0.4 * exp(-length((uv - float2(1.12, 0.64)) * float2(1.0, 2.6)) * 2.2);
                float a = uT * TAU / 120.0;
                float cl = vnoise(float2(uv.x * 3.0 + cos(a) * 0.8, uv.y * 14.0 + sin(a) * 0.8));
                c = mix(c, float3(0.98, 0.72, 0.68), smoothstep(0.55, 0.85, cl) * smoothstep(0.1, 0.35, uv.y) * smoothstep(0.62, 0.4, uv.y) * 0.4);
                return c;
            }
            float4 lotus(float4 c, float2 q, float s, float ph) {
                float2 u = rot(float2(q.x, -q.y) / s, 0.05 * sin(uT * TAU / 30.0 + ph));
                if (abs(u.x) > 1.3 || u.y < -0.25 || u.y > 1.15) return c;
                for (int i = 0; i < 7; i++) {
                    float fi = float(i), j = floor((7.0 - fi) * 0.5), sg = mod(fi, 2.0) * 2.0 - 1.0;
                    float ang = sg * j * 0.42, L = 1.0 - 0.1 * j, W = 0.26 + 0.02 * j;
                    float2 b = float2(0.0, j * 0.05 - 0.05 * step(j, 1.5));
                    float2 pr = rot(u - b, ang);
                    float dd = max(sdEllipse(pr - float2(0.0, L * 0.5), float2(W, L * 0.5)), abs(pr.x) - W * 1.6 * (1.0 - pr.y / L));
                    float h = clamp(pr.y / L, 0.0, 1.0);
                    float3 pc = mix(float3(0.99, 0.9, 0.9), float3(0.9, 0.4, 0.58), h * h);
                    pc *= 0.8 + 0.22 * clamp(pr.x / W, -1.0, 1.0) * cos(ang) + 0.12 * (1.0 - j / 3.0);
                    float4 cc = over(c, float3(0.55, 0.18, 0.3), clamp(0.5 - dd * s * 600.0 + 1.0, 0.0, 1.0));
                    c = over(cc, pc, clamp(0.5 - dd * s * 600.0, 0.0, 1.0));
                }
                return over(c, float3(0.95, 0.8, 0.3), clamp(0.5 - sdEllipse(u - float2(0.0, 0.55), float2(0.14, 0.06)) * s * 600.0, 0.0, 1.0));
            }
            float3 scene(float2 uv) {
                float H = uH(), x = uv.x, base = 0.64, kerb = H - 0.36;
                float a = uT * TAU / 120.0;
                float2 lo = float2(cos(a), sin(a));
                float3 c = sky(uv);
                if (uv.y > base) {
                    float d = uv.y - base;
                    float w = 0.03 + d * 0.13, dx = abs(x - 0.5);
                    // Lawns, then sandstone walks either side of the pool.
                    float3 g = mix(float3(0.42, 0.46, 0.38), float3(0.13, 0.25, 0.16), smoothstep(0.0, 0.5, d));
                    g *= 0.85 + 0.3 * vnoise(float2(x * 30.0, d * 200.0 / (0.15 + d)));
                    c = g;
                    c = mix(c, float3(0.76, 0.55, 0.46) * (0.85 + 0.15 * smoothstep(0.0, 0.4, d)), step(dx, w * 1.3 + 0.004));
                    if (dx < w) {
                        float rp = vnoise(float2(x * 50.0, d * 90.0 / (0.2 + d)) + lo * 2.0) - 0.5;
                        float2 m = float2(x + rp * 0.004 * (0.3 + d) - 0.5, d) * 150.0;
                        float3 wv = sky(float2(x, base - d * 0.5)) * float3(0.8, 0.85, 0.92);
                        float td = tj2(m);
                        float3 tc = mix(float3(0.72, 0.6, 0.62), float3(0.95, 0.8, 0.72), smoothstep(-10.0, 15.0, m.x));
                        wv = mix(wv, tc * 0.88, clamp(0.5 - td / 2.5, 0.0, 1.0) * 0.8);
                        wv *= 0.93 + 0.14 * vnoise(float2(x * 6.0, d * 260.0 / (0.2 + d)) - lo * 3.0);
                        c = mix(wv, float3(0.95, 0.92, 0.88), smoothstep(w - 0.0025, w, dx));
                    }
                    // Cypress rows, the nearer ones taller.
                    for (int i = 0; i < 6; i++) {
                        float z = 0.035 * pow(1.75, float(i));
                        float hh = 0.05 + z * 0.4, wy = base + z;
                        float cx = 0.5 + (0.03 + z * 0.13) * 1.3 + 0.03 + z * 0.12;
                        float2 q = float2(abs(x - 0.5) - (cx - 0.5), uv.y - wy + hh * 0.5);
                        float cd = max(sdEllipse(q, float2(hh * 0.12, hh * 0.5)), q.y - hh * 0.45);
                        float3 tc = mix(float3(0.06, 0.16, 0.1), float3(0.25, 0.34, 0.2), clamp(q.x / (hh * 0.12) * 0.5 + 0.5, 0.0, 1.0) * step(0.5, x) + 0.15);
                        c = mix(c, mix(tc, float3(0.6, 0.52, 0.55), 0.3 * exp(-z * 6.0)), fillp(cd, 1.2));
                    }
                    // Morning mist lying low over the garden.
                    c = mix(c, float3(0.93, 0.8, 0.76), 0.35 * exp(-d * 14.0) * (0.6 + 0.4 * vnoise(float2(x * 4.0, d * 10.0) + lo * 1.5)));
                }
                float4 tj = taj(uv);
                c = mix(c, tj.rgb, tj.a);
                // The lotus pond at the bottom.
                if (uv.y > kerb - 0.02) {
                    c = mix(c, float3(0.9, 0.86, 0.82), step(uv.y, kerb + 0.006) * step(kerb - 0.012, uv.y));
                    if (uv.y > kerb + 0.006) {
                        float dw = uv.y - kerb;
                        float3 wv = mix(float3(0.55, 0.5, 0.62), float3(0.16, 0.22, 0.3), smoothstep(0.0, 0.3, dw));
                        wv *= 0.9 + 0.2 * vnoise(float2(x * 14.0, dw * 60.0) + lo * 2.5);
                        c = wv;
                    }
                    float4 f = float4(0.0);
                    for (int i = 0; i < 5; i++) {
                        float fi = float(i);
                        float2 pc = float2(fract(0.13 + fi * 0.27 + 0.1 * hash(fi)) * 1.1 - 0.05, kerb + 0.08 + 0.055 * fi + 0.02 * hash(fi + 3.0));
                        float r = 0.07 + 0.025 * fi;
                        float2 q = uv - pc;
                        q.x += 0.004 * sin(uT * TAU / 40.0 + fi);
                        float pd = sdEllipse(q, float2(r, r * 0.32));
                        float an = atan(q.y / 0.32, q.x);
                        float3 lc = mix(float3(0.16, 0.36, 0.18), float3(0.38, 0.56, 0.3), clamp(-q.y / (r * 0.32) * 0.5 + 0.5, 0.0, 1.0));
                        lc *= 0.9 + 0.1 * cos(an * 14.0);
                        f = over(f, float3(0.05, 0.12, 0.08), fillp(pd - 0.003, 1.2) * 0.8);
                        f = over(f, lc, fillp(pd, 1.2));
                    }
                    f = lotus(f, uv - float2(0.2, H - 0.16), 0.12, 0.0);
                    f = lotus(f, uv - float2(0.7, H - 0.25), 0.08, 2.0);
                    f = lotus(f, uv - float2(0.92, H - 0.07), 0.13, 4.0);
                    c = c * (1.0 - f.a) + f.rgb;
                }
                return c;
            }
            """;

    static final String SMALL = """
            // India: marble and jade band; a tiger's head sticker patrols the bottom arc, always upright.
            float4 ring(float2 p) {
                float4 c = sBand(p, float3(0.94, 0.92, 0.88), float3(0.2, 0.5, 0.33), fit(2.0));
                float k = 4.2;
                float g = (0.5 + 0.08 * sin(uT * TAU / 24.0)) * TAU;
                float2 ctr = float2(sin(g), -cos(g)) * (uR - 1.6 * uW);
                float2 q = (p - ctr) / (k * uW);
                q.y = -q.y;
                q = rot(q, 0.12 * sin(uT * TAU / 6.0));
                float2 m = float2(abs(q.x), q.y);
                float head = smin(sdEllipse(q - float2(0.0, 0.05), float2(0.5, 0.44)), sdEllipse(m - float2(0.3, -0.12), float2(0.32, 0.26)), 0.1);
                float ear = sdCircle(m - float2(0.34, 0.38), 0.15);
                c = sInk(c, min(head, ear), k);
                c = sCol(c, ear, k, float3(0.1, 0.08, 0.07));
                c = sCol(c, sdCircle(m - float2(0.35, 0.37), 0.06), k, float3(0.97, 0.95, 0.9));
                // Shaded like a ball: key light from the top left, one highlight.
                float3 nn = normalize(float3(q / 0.55, sqrt(max(1.0 - dot(q, q) / 0.3, 0.05))));
                float lit = clamp(dot(nn, normalize(float3(-0.5, 0.6, 0.65))), 0.0, 1.0);
                float3 org = float3(0.95, 0.47, 0.08) * (0.62 + 0.5 * lit);
                float3 wht = float3(0.98, 0.96, 0.92) * (0.75 + 0.3 * lit);
                c = sCol(c, head, k, org);
                c = sCol(c, max(head, sdEllipse(m - float2(0.26, -0.14), float2(0.28, 0.2))), k, wht);
                c = sCol(c, max(head, sdEllipse(m - float2(0.17, 0.12), float2(0.1, 0.05))), k, wht);
                // Stripes: forehead bars and cheek strokes.
                float fs = min(sdBox(q - float2(0.0, 0.33), float2(0.035, 0.08)), sdBox(m - float2(0.11, 0.3), float2(0.03, 0.06)));
                fs = min(fs, sdSeg(m, float2(0.52, 0.06), float2(0.36, 0.0)) - 0.03);
                fs = min(fs, sdSeg(m, float2(0.5, -0.12), float2(0.38, -0.1)) - 0.03);
                c = sCol(c, max(fs, head), k, float3(0.1, 0.08, 0.07));
                c = sCol(c, sdEllipse(m - float2(0.16, 0.05), float2(0.065, 0.05)), k, float3(0.1, 0.08, 0.07));
                c = sCol(c, sdEllipse(m - float2(0.17, 0.065), float2(0.03, 0.022)), k, float3(0.95, 0.75, 0.2));
                c = sCol(c, sdEllipse(q - float2(0.0, -0.08), float2(0.09, 0.06)), k, float3(0.85, 0.45, 0.48));
                c = over(c, float3(1.0), fill((length((q - float2(-0.22, 0.24)) / float2(1.4, 1.0)) - 0.06) * k) * 0.7);
                return c;
            }
            """;
}
