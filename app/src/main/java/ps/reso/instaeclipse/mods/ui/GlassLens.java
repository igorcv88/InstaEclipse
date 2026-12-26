package ps.reso.instaeclipse.mods.ui;

import android.annotation.TargetApi;
import android.graphics.Color;
import android.graphics.RuntimeShader;

import java.util.Arrays;

/**
 * The glass material: refraction, colouring and edge light in one AGSL pass (Android 13+), over a
 * backdrop that was already blurred.
 *
 * <ol>
 *   <li><b>Lens.</b> Only a band inside the outline bends the backdrop, inward, so it never samples
 *       outside the recording; the body gets a faint dome.</li>
 *   <li><b>Colour.</b> A neutral wash (black in dark mode, white in light mode) or, for an accent /
 *       custom tint, the light filtered by that colour in linear light. No grey or white veil.</li>
 *   <li><b>Edge.</b> A thin contour, a directional bevel and a glint whose strength follows the
 *       backdrop pixels entering at that point of the outline.</li>
 * </ol>
 *
 * <p>Ported from WaEnhancerX ({@code com.waenhancer.theme.KyantLens}, GPL-3.0), with four corner
 * radii instead of one and without the parts only WhatsApp needs. Its lens comes from
 * Kyant0/AndroidLiquidGlass and its light directions from compose-miuix-ui/miuix (both
 * Apache-2.0). See NOTICE.
 */
final class GlassLens {

    /** Widest edge band at full refraction, dp. */
    static final float MAX_BAND_DP = 32f;
    /** Share of the short side the band may take, and of the band the backdrop may move. */
    static final float MAX_BAND_FRACTION = 0.40f, MAX_SHIFT_FRACTION = 0.55f;
    /** Largest shrink of the body toward the centre. */
    static final float CORE_MAX = 0.30f;
    /** Edge light of the material at the Liquid preset's edge slider. */
    private static final float EDGE_REFERENCE = 74f;
    private static final float BAR_CONTOUR = 1.6f, APP_CONTOUR = 1.8f;
    private static final float BAR_STROKE_DP = 1.15f, APP_STROKE_DP = 1.25f;
    private static final float BLOOM_DP = 2f, HIGHLIGHT = 0.32f;
    /** How much of the light an accent / custom tint filters. */
    static final float HUE_AMOUNT = 0.7f;

    private static final float[] LIGHT_TOP = lightDir(0.5f - 0.70710677f, 0.7f - 0.70710677f, -0.05f);
    private static final float[] LIGHT_BOTTOM = lightDir(0.5f, 0.8f, -0.5f);

    private GlassLens() {}

    /** What one glass piece looks like, in pixels, for the shader. */
    static final class Look {
        float band, shift, depth, chroma, core, dispersion;
        int wash;
        float[] filter = {1f, 1f, 1f};
        float hue, stroke, bloom, contour, highlight, body, dynamic = 1f, bevel = 1f;
        boolean bar;

        private float[] values(float x, float y, float w, float h, float[] radii) {
            return new float[]{x, y, w, h, radii[0], radii[1], radii[2], radii[3], band, shift, depth, chroma, core,
                    dispersion, Float.intBitsToFloat(wash & 0x7FFFFFFF), (wash >>> 31), filter[0], filter[1], filter[2], hue,
                    stroke, bloom, contour, highlight, body, bar ? 1f : 0f, dynamic, bevel};
        }
    }

    /**
     * The look of a {@code w}x{@code h} piece with corner radius {@code radius} for the user's
     * glass settings. {@code wash} is the tint over the backdrop (alpha included). {@code bar}: the
     * floating tab bar, whose lens reaches further in and bends more.
     */
    static Look look(GlassConfig.Params p, float w, float h, float radius, float density, int wash, boolean bar) {
        Look k = new Look();
        k.bar = bar;
        k.wash = wash;
        float want = p.lensBandDp() * density, shorter = Math.min(w, h);
        if (bar) {
            k.band = Math.min(want, shorter / 2f);
            k.shift = want * 0.65f * p.edgeStrength / 100f;
            k.depth = p.lensDepth();
            k.chroma = p.lensChroma();
        } else {
            k.band = Math.min(want, shorter * MAX_BAND_FRACTION);
            if (radius > 0f) k.band = Math.min(k.band, radius);
            k.shift = k.band * MAX_SHIFT_FRACTION * p.edgeStrength / 100f;
            k.core = p.usesLens() ? p.depth / 100f * CORE_MAX * 0.6f : 0f;
            k.dispersion = p.usesLens() ? p.chromaticAberration / 100f : 0f;
        }
        if (p.tintMode == GlassConfig.TintMode.ACCENT || p.tintMode == GlassConfig.TintMode.CUSTOM) {
            k.filter = filter(wash);
            k.hue = HUE_AMOUNT;
        }
        float edge = Math.min(1.35f, p.edgeHighlight / EDGE_REFERENCE);
        k.stroke = (bar ? BAR_STROKE_DP : APP_STROKE_DP) * density * p.rimWidth / 42f;
        k.dynamic = p.dynamicLight / 50f;
        k.bevel = p.bevelLight / 100f;
        k.contour = (bar ? BAR_CONTOUR : APP_CONTOUR) * edge;
        k.bloom = BLOOM_DP * density;
        k.highlight = HIGHLIGHT * edge;
        k.body = p.glowFactor() * 0.35f;
        return k;
    }

    /** Edge band of a message bubble, its shift and its stroke, dp. */
    private static final float BUBBLE_BAND_DP = 12f, BUBBLE_SHIFT_DP = 8f, BUBBLE_STROKE_DP = 0.85f, BUBBLE_HIGHLIGHT = 0.8f;

    /** The look of a message bubble: the bubble's colour is already in the backdrop, so no wash. */
    static Look bubble(GlassConfig.Params p, float w, float h, float[] radii, float density) {
        float radius = 0f;
        for (float r : radii) radius = Math.max(radius, r);
        Look k = look(p, w, h, radius, density, 0, false);
        float force = p.usesLens() ? Math.min(1.4f, p.lensBandDp() / 24f) : 0f;
        k.band = Math.min(Math.min(BUBBLE_BAND_DP * density * force, Math.min(w, h) * MAX_BAND_FRACTION), radius);
        k.shift = Math.min(BUBBLE_SHIFT_DP * density * force, k.band * MAX_SHIFT_FRACTION) * p.edgeStrength / 100f;
        k.hue = 0f;
        k.core = 0f;
        k.stroke = BUBBLE_STROKE_DP * density;
        k.highlight *= BUBBLE_HIGHLIGHT;
        return k;
    }

    /** The colour as a glass filter: linear-light RGB with the brightest channel at 1; greys filter nothing. */
    static float[] filter(int rgb) {
        double r = linear(Color.red(rgb) / 255d), g = linear(Color.green(rgb) / 255d), b = linear(Color.blue(rgb) / 255d);
        double max = Math.max(r, Math.max(g, b));
        if (max < 1e-4) return new float[]{1f, 1f, 1f};
        return new float[]{(float) (r / max), (float) (g / max), (float) (b / max)};
    }

    private static double linear(double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static float[] lightDir(float x, float y, float z) {
        float dx = x - 0.5f, dy = y - 0.7f;
        float len = (float) Math.max(1e-6, Math.sqrt(dx * dx + dy * dy + z * z));
        return new float[]{dx / len, dy / len, z / len};
    }

    @TargetApi(33)
    static Object create() {
        return new RuntimeShader(SHADER);
    }

    private static final java.util.Map<Object, float[]> placed = new java.util.WeakHashMap<>();

    /**
     * Writes the uniforms of the piece whose top left corner is at {@code x,y} in the recorded
     * backdrop. {@code radii}: top left, top right, bottom right, bottom left. Returns true when
     * something changed: a RenderEffect keeps the uniforms it was made with, so it has to be rebuilt.
     */
    @TargetApi(33)
    static boolean set(Object shader, float x, float y, float w, float h, float[] radii, Look k) {
        float[] now = k.values(x, y, w, h, radii);
        if (Arrays.equals(now, placed.get(shader))) return false;
        RuntimeShader s = (RuntimeShader) shader;
        s.setFloatUniform("uSize", w, h);
        s.setFloatUniform("uOrigin", x, y);
        s.setFloatUniform("uRadii", radii[0], radii[1], radii[2], radii[3]);
        s.setFloatUniform("uRefractH", k.band);
        s.setFloatUniform("uRefractA", k.shift);
        s.setFloatUniform("uDepth", k.depth);
        s.setFloatUniform("uChroma", k.chroma);
        s.setFloatUniform("uTint", Color.red(k.wash) / 255f, Color.green(k.wash) / 255f,
                Color.blue(k.wash) / 255f, Color.alpha(k.wash) / 255f);
        s.setFloatUniform("uStrokeW", k.stroke);
        s.setFloatUniform("uBloom", k.bloom);
        s.setFloatUniform("uHighlight", k.highlight);
        s.setFloatUniform("uContourGain", k.contour);
        s.setFloatUniform("uAppChrome", k.bar ? 0f : 1f);
        s.setFloatUniform("uLight1", LIGHT_TOP[0], LIGHT_TOP[1], LIGHT_TOP[2]);
        s.setFloatUniform("uLight1I", 1f);
        s.setFloatUniform("uLight2", LIGHT_BOTTOM[0], LIGHT_BOTTOM[1], LIGHT_BOTTOM[2]);
        s.setFloatUniform("uLight2I", 0.4f);
        s.setFloatUniform("uHue", k.filter[0], k.filter[1], k.filter[2], k.hue);
        s.setFloatUniform("uCore", k.core);
        s.setFloatUniform("uBody", k.body);
        s.setFloatUniform("uDynamic", k.dynamic);
        s.setFloatUniform("uBevel", k.bevel);
        s.setFloatUniform("uDispersion", k.dispersion);
        placed.put(shader, now);
        return true;
    }

    static final String SHADER = ""
            + "uniform shader content;\n"
            + "uniform float2 uSize;\n"
            + "uniform float2 uOrigin;\n"
            + "uniform float4 uRadii;\n"
            + "uniform float uRefractH;\n"
            + "uniform float uRefractA;\n"
            + "uniform float uDepth;\n"
            + "uniform float uChroma;\n"
            + "uniform float4 uTint;\n"
            + "uniform float uStrokeW;\n"
            + "uniform float uBloom;\n"
            + "uniform float uHighlight;\n"
            + "uniform float uContourGain;\n"
            + "uniform float uAppChrome;\n"
            + "uniform float3 uLight1;\n"
            + "uniform float uLight1I;\n"
            + "uniform float3 uLight2;\n"
            + "uniform float uLight2I;\n"
            // Accent / custom tint: the colour as a linear-light filter (rgb) and its amount (a).
            + "uniform float4 uHue;\n"
            // Material controls of the app chrome (every surface but the tab bar).
            + "uniform float uCore;\n"
            + "uniform float uBody;\n"
            + "uniform float uDynamic;\n"
            + "uniform float uBevel;\n"
            + "uniform float uDispersion;\n"
            + "\n"
            + "float sdRR(float2 p, float2 b, float r) {\n"
            + "    float2 q = abs(p) - b + r;\n"
            + "    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "\n"
            // Kyant's gradient of the rounded box: radial in the corners, axis-aligned along the
            // straight runs. Evaluated with a larger radius than the shape so the corners turn
            // smoothly instead of snapping between the two axes.
            + "float2 gradRR(float2 p, float2 b, float r) {\n"
            + "    float2 c = abs(p) - (b - float2(r));\n"
            + "    float2 s = sign(p);\n"
            + "    if (c.x >= 0.0 || c.y >= 0.0) {\n"
            + "        float2 m = max(c, 0.0);\n"
            + "        float l = length(m);\n"
            + "        if (l > 0.0001) return s * (m / l);\n"
            + "    }\n"
            + "    float gx = step(c.y, c.x);\n"
            + "    return s * float2(gx, 1.0 - gx);\n"
            + "}\n"
            + "\n"
            + "half4 main(float2 coord) {\n"
            + "    float2 hs = uSize * 0.5;\n"
            + "    float2 lc = coord - uOrigin;\n"
            + "    float2 p = lc - hs;\n"
            + "    float r = p.x < 0.0 ? (p.y < 0.0 ? uRadii.x : uRadii.w) : (p.y < 0.0 ? uRadii.y : uRadii.z);\n"
            + "    r = min(r, min(hs.x, hs.y));\n"
            + "    float sd = sdRR(p, hs, r);\n"
            + "    float cov = clamp(0.5 - sd, 0.0, 1.0);\n"
            + "    if (cov <= 0.0) return half4(0.0);\n"
            + "    float4 col;\n"
            + "    float depth = max(-sd, 0.0);\n"
            + "    if (uRefractH > 0.0 && uRefractA > 0.0 && depth < uRefractH) {\n"
            + "        float x = 1.0 - depth / uRefractH;\n"
            + "        if (uAppChrome > 0.5) {\n"
            // A smooth, bounded inward map magnifies the already blurred image. Its
            // normal derivative stays positive, so it cannot fold the source over itself.
            + "            float d = uRefractA * x * x * (3.0 - 2.0 * x);\n"
            + "            float2 n = gradRR(p, hs, r);\n"
            + "            if (uDispersion > 0.0) {\n"
            // Every channel uses the same bounded map scaled down (never up), so each one
            // keeps the positive Jacobian of the baseline; the split vanishes with d.
            + "                float s = 0.7 * uDispersion;\n"
            + "                float4 cr = float4(content.eval(coord - d * n));\n"
            + "                float4 cg = float4(content.eval(coord - d * (1.0 - 0.5 * s) * n));\n"
            + "                float4 cb = float4(content.eval(coord - d * (1.0 - s) * n));\n"
            + "                col = float4(cr.r, cg.g, cb.b, (cr.a + cg.a + cb.a) / 3.0);\n"
            + "            } else {\n"
            + "                col = float4(content.eval(coord - d * n));\n"
            + "            }\n"
            // A partial source can leave the shifted sample less covered than the body.
            // Restore only coverage present at this position in the same blurred input.
            + "            if (col.a < 0.999) {\n"
            + "                float4 base = float4(content.eval(coord));\n"
            + "                col += base * (max(base.a - col.a, 0.0) / max(base.a, 0.0001));\n"
            + "            }\n"
            + "        } else {\n"
            + "            float d = (1.0 - sqrt(max(1.0 - x * x, 0.0))) * uRefractA;\n"
            + "            float gr = min(r * 1.5, min(hs.x, hs.y));\n"
            + "            float pl = length(p);\n"
            + "            float2 g = gradRR(p, hs, gr) + uDepth * (pl > 0.0001 ? p / pl : float2(0.0));\n"
            + "            float gl = length(g);\n"
            + "            g = gl > 0.0001 ? g / gl : float2(0.0);\n"
            + "            float2 rc = coord - d * g;\n"
            // Strongest in the corners, but the long edges split the light too: scaled by the
            // position alone, the middle of a wide bar showed no colour at all.
            + "            if (uChroma > 0.0) {\n"
            + "                float2 dv = -d * g * (uChroma * (0.45 + 0.55 * abs(p.x * p.y) / max(hs.x * hs.y, 1.0)));\n"
            + "                float4 c0 = float4(content.eval(rc + dv));\n"
            + "                float4 c1 = float4(content.eval(rc + dv * (2.0 / 3.0)));\n"
            + "                float4 c2 = float4(content.eval(rc + dv * (1.0 / 3.0)));\n"
            + "                float4 c3 = float4(content.eval(rc));\n"
            + "                float4 c4 = float4(content.eval(rc - dv * (1.0 / 3.0)));\n"
            + "                float4 c5 = float4(content.eval(rc - dv * (2.0 / 3.0)));\n"
            + "                float4 c6 = float4(content.eval(rc - dv));\n"
            + "                col.r = c0.r / 3.5 + c1.r / 3.5 + c2.r / 3.5 + c6.r / 7.0;\n"
            + "                col.g = c1.g / 7.0 + c2.g / 3.5 + c3.g / 3.5 + c4.g / 3.5;\n"
            + "                col.b = c4.b / 3.0 + c5.b / 3.0 + c6.b / 3.0;\n"
            + "                col.a = (c0.a + c1.a + c2.a + c3.a + c4.a + c5.a + c6.a) / 7.0;\n"
            + "            } else {\n"
            + "                col = float4(content.eval(rc));\n"
            + "            }\n"
            + "        }\n"
            + "    } else if (uAppChrome > 0.5 && uCore > 0.0) {\n"
            // Core dome: an anisotropic scaling toward the centre, faded in from the end of
            // the edge band to the medial depth. Each axis shrinks by at most uCore (< 1), so
            // the map stays inside the shape (sdRR is monotone in |x| and |y|) and its
            // Jacobian determinant is AB + A·b·v + B·a·u > 0. Zero in the band, so it never
            // compounds the edge map's compression.
            + "        float band = (uRefractA > 0.0) ? uRefractH : 0.0;\n"
            + "        float dmax = min(hs.x, hs.y);\n"
            + "        float w = dmax > band + 0.5 ? smoothstep(band, dmax, depth) : 0.0;\n"
            + "        float2 k = uCore * float2(min(1.0, hs.y / max(hs.x, 0.0001)),\n"
            + "                                  min(1.0, hs.x / max(hs.y, 0.0001)));\n"
            + "        col = float4(content.eval(coord - p * k * w));\n"
            + "        if (col.a < 0.999) {\n"
            + "            float4 base = float4(content.eval(coord));\n"
            + "            col += base * (max(base.a - col.a, 0.0) / max(base.a, 0.0001));\n"
            + "        }\n"
            + "    } else {\n"
            + "        col = float4(content.eval(coord));\n"
            + "    }\n"
            + "\n"
            // Retain the live refracted colour for the bevel reflection, before the wash.
            + "    float3 transmitted = clamp(col.rgb / max(col.a, 0.0001), 0.0, 1.0);\n"
            // Tinted glass: the light passing through is filtered by the chosen colour in linear
            // light (uHue.rgb: that colour scaled so its brightest channel is 1), mixed by the
            // amount. No white or grey is added, so there is no milky cast, and the backdrop's
            // detail keeps its contrast ratios.
            + "    if (uHue.a > 0.0) {\n"
            + "        float3 tgC = transmitted;\n"
            + "        float3 tgLin = mix(tgC / 12.92, pow((tgC + 0.055) / 1.055, float3(2.4)), step(0.04045, tgC));\n"
            + "        tgLin *= mix(float3(1.0), uHue.rgb, uHue.a);\n"
            + "        tgC = mix(tgLin * 12.92, 1.055 * pow(tgLin, float3(1.0 / 2.4)) - 0.055, step(0.0031308, tgLin));\n"
            + "        col.rgb = clamp(tgC, 0.0, 1.0) * col.a;\n"
            + "    }\n"
            // Surface: the flat tint drawn over the lensed backdrop (premultiplied source-over).
            + "    col = col * (1.0 - uTint.a) + float4(uTint.rgb * uTint.a, uTint.a);\n"
            // Body light: a moderate multiplicative gain. Black stays black; no white veil.
            + "    if (uBody > 0.0) col.rgb = min(col.rgb * (1.0 + 0.35 * uBody), float3(col.a));\n"
            + "\n"
            // One continuous material: a narrow grazing reflection persists around the
            // outline and overlaps the soft bevel. Both use the same live colour.
            + "    if (uHighlight > 0.0) {\n"
            + "        float band = max(uBloom * 2.0, 1.0);\n"
            + "        float t = clamp(depth / band, 0.0, 1.0);\n"
            + "        float envelope = 16.0 * t * t * (1.0 - t) * (1.0 - t);\n"
            + "        float2 n = gradRR(p, hs, r);\n"
            + "        float l1 = max(dot(n, uLight1.xy), 0.0);\n"
            + "        float l2 = max(dot(n, uLight2.xy), 0.0);\n"
            + "        float light = l1 * l1 * l1 * l1 * uLight1I\n"
            + "                    + l2 * l2 * l2 * l2 * uLight2I;\n"
            // The reflected colour and intensity follow the live backdrop. No timer or
            // extra capture: scrolling changes the same samples used by the glass body.
            + "        float3 incident = transmitted;\n"
            + "        float incidentCoverage = 1.0;\n"
            // Project to the nearest outline, half a pixel inside it. The rim sees
            // light entering there, independently of where the bevel bends the image.
            + "        if (uAppChrome > 0.5 && depth < band * 2.0) {\n"
            + "            float4 entry = float4(content.eval(coord - n * (sd + 0.5)));\n"
            + "            incident = clamp(entry.rgb / max(entry.a, 0.0001), 0.0, 1.0);\n"
            + "            incidentCoverage = entry.a;\n"
            + "        }\n"
            + "        float luminance = dot(incident, float3(0.2126, 0.7152, 0.0722)) * incidentCoverage;\n"
            + "        float response = mix(0.35, 1.0, smoothstep(0.0, 0.75, luminance));\n"
            // A nonzero all-angle floor keeps dark/back-facing edges visible. Gaussian
            // falloff starts at the actual outline: no inset stroke or second contour.
            // Inspired by OneUILiquidGlass's persistent contour plus directional runs;
            // unlike its compositor-only popup overlay we can modulate live pixels here.
            + "        float sigma = max(uStrokeW * 0.65, 0.75);\n"
            + "        float contour = exp(-0.5 * depth * depth / (sigma * sigma));\n"
            + "        float contourGain = (0.10 + 0.20 * smoothstep(0.0, 0.75, luminance))\n"
            + "                          * (0.85 + 0.15 * clamp(light, 0.0, 1.0)) * uContourGain;\n"
            // App chrome: the 0.08 floor is the persistent contour; the luminance term and
            // the directional term are the dynamic share (uDynamic 1 = baseline).
            + "        if (uAppChrome > 0.5) contourGain =\n"
            + "                (0.08 + 0.42 * smoothstep(0.08, 0.85, luminance) * uDynamic)\n"
            + "                * mix(1.0, 0.85 + 0.15 * clamp(light, 0.0, 1.0), min(uDynamic, 1.0)) * uContourGain;\n"
            + "        float bevelGain = light * envelope * uHighlight * response\n"
            + "                * (uAppChrome > 0.5 ? uBevel : 1.0);\n"
            // A bright message/photo moving behind one segment increases the local grazing
            // glint, while the opposite segment retains its own lower luminance. Only the live
            // backdrop pixel is sampled; this is never a fixed decorative stroke.
            + "        float whiteEdge = smoothstep(0.42, 0.98, luminance);\n"
            // The exponential tail never reaches zero; it is faded out between one and two
            // band widths so the body inside the rim stays exactly the material colour.
            + "        float glint = whiteEdge * whiteEdge * exp(-depth / max(uBloom * 1.6, 1.0))\n"
            + "                    * (1.0 - smoothstep(band, band * 2.0, depth))\n"
            + "                    * 0.14 * uContourGain * (uAppChrome > 0.5 ? uDynamic : 1.0);\n"
            + "        if (uAppChrome > 0.5) {\n"
            // Screen app-chrome rims towards white, tinted slightly by the local backdrop.
            // The floating tab bar keeps its own contour below.
            + "            float reflection = clamp(contour * contourGain + bevelGain * 0.5\n"
            + "                    + glint * (0.18 / 0.14), 0.0, 0.82);\n"
            + "            float peak = max(max(incident.r, incident.g), incident.b);\n"
            + "            float3 hue = incident / max(peak, 0.0001);\n"
            + "            float3 reflected = mix(float3(1.0), hue, 0.12 * whiteEdge) * col.a;\n"
            + "            col.rgb += max(reflected - col.rgb, float3(0.0)) * reflection;\n"
            + "        } else {\n"
            + "            float reflection = clamp(contour * contourGain + bevelGain * 0.45 + glint, 0.0, 0.62);\n"
            + "            float3 reflected = mix(float3(1.0), transmitted, 0.15) * col.a;\n"
            + "            float bodyLuma = dot(col.rgb / max(col.a, 0.0001), float3(0.2126, 0.7152, 0.0722));\n"
            + "            float bright = smoothstep(0.65, 0.95, bodyLuma);\n"
            + "            float contourShare = contour * contourGain / max(contour * contourGain + bevelGain * 0.45, 0.0001);\n"
            + "            float3 target = mix(max(col.rgb, reflected), col.rgb * 0.55, bright * contourShare);\n"
            + "            col.rgb = mix(col.rgb, target, reflection);\n"
            + "        }\n"
            + "    }\n"
            + "    return half4(col * cov);\n"
            + "}\n";
}
