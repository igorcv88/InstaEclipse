package ps.reso.instaeclipse.ui.seekbar;

import androidx.annotation.Nullable;

/** Small-size rings for characters 15-19, 22-29, see {@link ScenesSmall}. */
final class ScenesSmallB {

    private ScenesSmallB() {}

    @Nullable
    static String ring(int style) {
        switch (style) {
            case 17: return REAPER;
            case 22: return PalestineScene.SMALL;
            case 23: return FranceScene.SMALL;
            case 24: return UkScene.SMALL;
            case 25: return EnglandScene.SMALL;
            case 26: return RussiaScene.SMALL;
            case 27: return IndiaScene.SMALL;
            default: return null;
        }
    }

    // Reaper: one bold hooded reaper in a dark cloak with his scythe, drifting along the bottom of the mist band, upright.
    static final String REAPER = """
            float4 ring(float2 p) {
                float v = rv(p);
                // Mist band, two tones, rounded: lighter on the side facing the top-left key light.
                float4 c = over(float4(0.0), INK, fill(abs(v) - 0.72) * 0.9);
                float s = clamp(v / 0.5, -1.0, 1.0);
                float2 rd = p / max(length(p), 1.0);
                float3 Lk = normalize(float3(-0.5, -0.7, 0.75));
                float3 bn = float3(rd * s * 0.8, sqrt(max(1.0 - s * s * 0.64, 0.0)));
                float id;
                cells(p, fit(3.0), 0.0, id);
                float3 mist = mod(id, 2.0) < 0.5 ? float3(0.24, 0.28, 0.38) : float3(0.3, 0.35, 0.46);
                c = over(c, mist * (0.6 + 0.65 * clamp(dot(bn, Lk), 0.0, 1.0)), band(p));
                // He drifts along the bottom arc, 5 to 7 o'clock and back, always upright on screen.
                float k = 2.5, g = (0.5 + sin(uT * TAU / 24.0) / 12.0) * TAU;
                float2 d = (p - float2(sin(g), -cos(g)) * uR) / uW;
                float2 q = float2(d.x, -d.y) / k;
                if (abs(q.x) > 0.9 || q.y < -0.5 || q.y > 1.6) return c;
                q.y -= 0.06 * sin(uT * TAU / 3.0);
                float2 Lb = normalize(float2(-0.55, 0.83));
                float hood = smin(sdCircle(q - float2(0.0, 0.92), 0.27), sdSeg(q, float2(-0.1, 1.0), float2(-0.3, 1.28)) - 0.05, 0.12);
                float body = smin(hood, max(sdEllipse(q - float2(-0.05, 0.5), float2(0.34, 0.46)), 0.2 - q.y), 0.1);
                float staff = sdSeg(q, float2(0.42, 0.15), float2(0.42, 1.25)) - 0.07;
                float blade = max(max(sdCircle(q - float2(0.02, 1.0), 0.48), -sdCircle(q - float2(0.08, 0.82), 0.46)),
                        max(q.x - 0.46, 1.0 - q.y));
                c = sInk(c, min(body, min(staff, blade)), k);
                c = sCol(c, staff, k, float3(0.6, 0.42, 0.24));
                c = sCol(c, blade, k, float3(0.78, 0.82, 0.9));
                c = sCol(c, max(blade, -sdCircle(q - float2(0.05, 0.9), 0.44)), k, float3(1.0));
                // Cloak with a key-light gradient across it and a cool moon rim on the far side.
                float2 ce = (q - float2(-0.03, 0.65)) / float2(0.36, 0.55);
                float lit = clamp(0.5 + 0.6 * dot(ce, Lb), 0.0, 1.0);
                float3 cl = mix(float3(0.17, 0.16, 0.25), float3(0.44, 0.41, 0.58), lit);
                cl += float3(0.3, 0.35, 0.5) * smoothstep(0.7, 1.0, length(ce)) * (1.0 - lit);
                c = sCol(c, body, k, cl);
                c = sCol(c, sdCircle(q - float2(-0.03, 0.65) - Lb * float2(0.18, 0.3), 0.07), k, float3(0.62, 0.6, 0.75));
                c = sCol(c, sdEllipse(q - float2(0.09, 0.9), float2(0.15, 0.17)), k, float3(0.02, 0.02, 0.03));
                c = sCol(c, sdCircle(float2(abs(q.x - 0.13) - 0.06, q.y - 0.92), 0.04), k, float3(0.88, 0.91, 0.96));
                return c;
            }
            """;

}
