package ps.reso.instaeclipse.ui.seekbar;

import androidx.annotation.Nullable;

/** Character rings and chat scenes, see {@link SceneShaders}. */
final class ScenesB {

    private ScenesB() {}

    @Nullable
    static String ring(int style) {
        switch (style) {
            case 9: return FISH_RING;
            default: return null;
        }
    }

    @Nullable
    static String chat(int style) {
        switch (style) {
            case 9: return FISH_CHAT;
            default: return null;
        }
    }

    // Fish: the ring is a strip of green-teal koi pond seen from above, sunlight dancing in it; three
    // koi glide round in a loose line, tails swaying: a kohaku (white with red patches), a tancho
    // (white with a red crown) and a black-and-gold one.
    static final String FISH_RING = """
            float4 koiOne(float4 c, float2 q, float w, float kind) {
                // q: x forward, y across (top view), strokes. w: body sway.
                q.y -= w * (0.35 - q.x) * (0.35 - q.x) * 0.35;
                float head = sdEllipse(q - float2(0.32, 0.0), float2(0.5, 0.29));
                float body = sdEllipse(q - float2(-0.3, 0.0), float2(0.66, 0.21));
                float b = smin(head, body, 0.2);
                float2 tq = q - float2(-0.95, 0.0);
                tq.y -= w * 0.15;
                float tail = sdEllipse(tq - float2(-0.06, 0.0), float2(0.2, 0.3));
                float2 fq = float2(q.x - 0.18, abs(q.y) - 0.3);
                float fins = sdEllipse(rot(fq, -0.5), float2(0.2, 0.09));
                float d = min(min(b, tail), fins);
                c = over(c, float3(0.0, 0.05, 0.06), fill(sdEllipse(q - float2(-0.15, -0.22), float2(0.95, 0.3)) - 0.12) * 0.32);   // shadow on the pond floor
                c = over(c, float3(0.04, 0.1, 0.1), fill(d - 0.12) * 0.85);
                c = over(c, float3(0.97, 0.96, 0.92), fill(min(tail, fins)) * 0.85);
                float3 base = kind > 1.5 ? float3(0.98, 0.74, 0.22) : float3(0.98, 0.97, 0.93);
                c = over(c, base, fill(b));
                // Patches.
                float pat = sin(q.x * 5.5 + 1.0 + kind) + 0.6 * sin(q.y * 6.0 + q.x * 2.0) - 0.15;
                float3 pc = kind > 1.5 ? float3(0.08, 0.07, 0.07) : float3(0.9, 0.26, 0.12);
                float pm = kind > 0.5 && kind < 1.5 ? fill(sdCircle(q - float2(0.38, 0.0), 0.2)) : smoothstep(0.0, 0.25, pat) * fill(b + 0.06);
                c = over(c, pc, pm);
                // Eyes on the sides of the head.
                c = over(c, float3(0.06), fill(sdCircle(float2(q.x - 0.6, abs(q.y) - 0.17), 0.06)));
                // 3D: the body is lit as a rounded back with a wet highlight along the spine.
                float2 e = (q - float2(0.0, 0.0)) / float2(1.0, 0.3);
                float nz = sqrt(max(1.0 - dot(e, e), 0.0));
                float dl = max(dot(normalize(float3(e.x * 0.6, e.y, nz)), normalize(float3(0.35, 0.45, 0.82))), 0.0);
                float m = fill(b);
                c.rgb = mix(c.rgb, c.rgb * (0.55 + 0.6 * dl), m);
                c.rgb += float3(1.0) * pow(dl, 18.0) * 0.55 * m;
                return c;
            }
            float4 ring(float2 p) {
                float v = rv(p), a = turns(p);
                float4 c = float4(0.0);
                float b = band(p);
                c = over(c, float3(0.03, 0.12, 0.12), fill(abs(v) - 0.62) * 0.9);
                float3 water = mix(float3(0.07, 0.27, 0.28), float3(0.16, 0.44, 0.4), clamp(0.5 - v, 0.0, 1.0));
                float k1 = fit(1.6), k2 = fit(2.6);
                float cs = sin((a * k1 + uT / 6.0) * TAU + v * 2.5) * sin((a * k2 - uT / 4.0) * TAU - v * 1.5);
                water += smoothstep(0.35, 0.9, cs) * float3(0.14, 0.18, 0.12);
                c = over(c, water, b);
                // Three koi, one lap every 12 s.
                float sp = 3.1 / ringLen();
                for (int i = 0; i < 3; i++) {
                    float fi = float(i);
                    float pos = uT / 12.0 - fi * sp;
                    float2 q = at(p, pos);
                    q.y = -q.y;
                    float sc = fi == 0.0 ? 1.4 : 1.25;
                    q = (q - float2(0.0, 0.1 * sin(uT * TAU / 3.0 + fi * 2.0))) / sc;
                    float w = 0.5 * sin(uT * TAU + fi * 1.7);
                    c = koiOne(c, q, w, fi);
                }
                return c;
            }
            """;

    // Fish: a calm koi pond from above. Dappled light moves slowly over green water, lily pads float
    // in two corners and three koi glide slowly round the edges, their shadows on the pond floor.
    static final String FISH_CHAT = """
            float3 koiTop(float3 c, float2 q, float w, float kind, float2 Lq) {
                // q: x forward, y across, about 2 units long. Lq: the key light in this frame.
                q.y -= w * (0.35 - q.x) * (0.35 - q.x) * 0.3;
                float b = smin(sdEllipse(q - float2(0.32, 0.0), float2(0.5, 0.29)), sdEllipse(q - float2(-0.3, 0.0), float2(0.66, 0.21)), 0.2);
                float tail = sdEllipse(q - float2(-1.07, w * 0.2), float2(0.22, 0.3));
                float fins = sdEllipse(rot(float2(q.x - 0.18, abs(q.y) - 0.3), -0.5), float2(0.2, 0.09));
                float s = 0.06;
                c = mix(c, c * 0.55, fillp((min(b, min(tail, fins)) - 0.05) * s, 1.5) * 0.7);
                c = mix(c, float3(0.92, 0.93, 0.88), fillp(min(tail, fins) * s, 1.5) * 0.55);
                float3 base = kind > 1.5 ? float3(0.95, 0.72, 0.25) : float3(0.97, 0.96, 0.92);
                float pat = sin(q.x * 4.2 + 1.0 + kind) + 0.6 * sin(q.y * 6.0 + q.x * 2.0) - 0.15;
                float3 pc = kind > 1.5 ? float3(0.1, 0.09, 0.08) : float3(0.9, 0.27, 0.12);
                float pm = kind > 0.5 && kind < 1.5 ? fillp(sdCircle(q - float2(0.38, 0.0), 0.2) * s, 1.5) : smoothstep(0.0, 0.25, pat) * fillp((b + 0.06) * s, 1.5);
                base = mix(base, pc, pm);
                // the body lit as a rounded back: key light, a wet highlight along the spine, rim light
                float2 e = q / float2(1.0, 0.3);
                float3 n = normalize(float3(e.x * 0.5, e.y, sqrt(max(1.0 - dot(e, e), 0.0)) + 0.1));
                float3 L = normalize(float3(Lq, 0.8));
                float dif = max(dot(n, L), 0.0);
                float3 col = base * (0.45 + 0.7 * dif);
                col += float3(1.0) * pow(max(dot(n, normalize(L + float3(0.0, 0.0, 1.0))), 0.0), 24.0) * 0.5;
                col += float3(0.7, 0.95, 0.9) * pow(1.0 - n.z, 2.0) * 0.2;
                c = mix(c, col, fillp(b * s, 1.5));
                c = mix(c, float3(0.06), fillp(sdCircle(float2(q.x - 0.62, abs(q.y) - 0.16), 0.05) * s, 1.2));
                return c;
            }
            float3 scene(float2 uv) {
                float H = uH(), t = uT;
                float2 Ls = normalize(float2(-0.55, -0.83));
                float3 c = mix(float3(0.12, 0.3, 0.3), float3(0.07, 0.2, 0.22), uv.y / H);
                // Depth: the pond floor darkens towards the middle; dappled light drifts slowly over it.
                c *= 0.85 + 0.15 * smoothstep(0.1, 0.45, abs(uv.x - 0.5) + abs(uv.y / H - 0.5) * 0.4);
                float n = fbm(uv * 4.0 + float2(sin(t * TAU / 120.0), cos(t * TAU / 120.0)) * 0.8);
                c += smoothstep(0.5, 0.8, n) * float3(0.05, 0.07, 0.05);
                float cs = vnoise(uv * 24.0 + float2(sin(t * TAU / 60.0), cos(t * TAU / 60.0)) * 1.5);
                c += smoothstep(0.6, 0.7, cs) * smoothstep(0.8, 0.7, cs) * float3(0.035, 0.05, 0.04) * smoothstep(0.15, 0.4, abs(uv.x - 0.5));
                // Koi gliding round the edges, each on its own slow loop, shadow first.
                for (int i = 0; i < 3; i++) {
                    float fi = float(i);
                    float per = fi == 0.0 ? 60.0 : (fi == 1.0 ? 40.0 : 120.0);
                    float dirn = fi == 1.0 ? -1.0 : 1.0;
                    float th = dirn * t * TAU / per + fi * 2.1;
                    float2 R = float2(0.34 + 0.04 * fi, H * (0.4 - 0.03 * fi));
                    float2 o = float2(0.5, H * 0.5) + R * float2(cos(th), sin(th));
                    float2 dir = normalize(dirn * R * float2(-sin(th), cos(th)));
                    float2 r = uv - o;
                    float2 q = float2(dot(r, dir), dot(r, float2(-dir.y, dir.x))) / 0.06;
                    if (abs(q.x) > 2.6 || abs(q.y) > 2.0) continue;
                    float2 Lq = float2(dot(Ls, dir), dot(Ls, float2(-dir.y, dir.x)));
                    float w = 0.6 * sin(t * TAU / 3.0 + fi);
                    float sh = sdEllipse(q + Lq * 0.6 - float2(-0.3, 0.0), float2(1.25, 0.38)) * 0.06;
                    c = mix(c, c * 0.6, fillp(sh, 8.0) * 0.7);
                    c = koiTop(c, q, w, fi, Lq);
                }
                // Lily pads in two corners, turning very slowly: lifted on the water with a shadow, lit
                // across their surface, veins, a bright rim on the lit side.
                for (int i = 0; i < 3; i++) {
                    float fi = float(i);
                    float2 pc = fi < 1.5 ? float2(0.08 + fi * 0.1, 0.12 + fi * 0.09) : float2(0.9, H - 0.16);
                    float pr = fi == 1.0 ? 0.055 : 0.08;
                    float ang = t * TAU / 120.0 * (fi == 1.0 ? -1.0 : 1.0) + fi * 2.0;
                    float2 r = rot(uv - pc, ang);
                    float pad = max(sdCircle(r, pr), -max(abs(r.y) - 0.15 * r.x, -r.x));
                    c = mix(c, c * 0.55, fillp(sdCircle(uv - pc - float2(0.012, 0.016), pr), 7.0) * 0.65);
                    float2 sl = rot(uv - pc, 0.0) / pr;
                    float lit = clamp(0.55 + dot(sl, -Ls) * -0.35, 0.0, 1.0);
                    float3 pcol = mix(float3(0.16, 0.36, 0.16), float3(0.42, 0.66, 0.3), lit);
                    float vein = abs(fract(atan(r.y, r.x) / TAU * 14.0) - 0.5);
                    pcol *= 0.92 + 0.08 * smoothstep(0.0, 0.12, vein);
                    pcol += float3(0.6, 0.8, 0.5) * smoothstep(0.75, 1.0, length(sl)) * clamp(dot(normalize(sl + 0.0001), Ls), 0.0, 1.0) * 0.35;
                    c = mix(c, float3(0.06, 0.14, 0.08), fillp(pad - 0.002, 1.5));
                    c = mix(c, pcol, fillp(pad, 1.5));
                }
                // A pink lotus bud on the corner pad, lit from the top left.
                float2 lo = float2(0.17, 0.2);
                float2 lq = (uv - lo) / 0.026;
                float ld = length(lq) - 1.0;
                float3 lcol = mix(float3(1.0, 0.82, 0.88), float3(0.8, 0.38, 0.52), clamp(0.5 - dot(lq, Ls) * 0.5, 0.0, 1.0));
                float pet = abs(fract(atan(lq.y, lq.x) / TAU * 6.0) - 0.5);
                lcol *= 0.85 + 0.15 * smoothstep(0.05, 0.3, pet);
                c = mix(c, c * 0.6, fillp((length(uv - lo - float2(0.008, 0.01)) - 0.026), 6.0) * 0.6);
                c = mix(c, lcol, fillp(ld * 0.026, 1.5));
                c = mix(c, float3(1.0, 0.92, 0.6), fillp((length(lq) - 0.25) * 0.026, 1.5));
                return c;
            }
            """;

}
