package ps.reso.instaeclipse.ui.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Collections;
import java.util.Set;

/** The static shader checks of docs/COSMETICS-APP.md. */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class CosmeticShaderTest {
    private static final Set<String> NONE = Collections.emptySet();

    private static final String RING = String.join("\n",
            "// Halo ring, by Eclipse Mods. while loops are fine in comments: while(true) #define X",
            "uniform float2 iResolution;",
            "uniform float  iTime;",
            "uniform float  iDark;",
            "uniform half4  iAccent;",
            "uniform float  iInner;",
            "uniform float  iOuter;",
            "uniform float  iProgress;",
            "/* block comment, café */",
            "float glow(float d) { return exp(-d * d); }",
            "half4 main(float2 p) {",
            "    float2 c = p - iResolution * 0.5;",
            "    float r = length(c);",
            "    float a = 0.0;",
            "    for (int i = 0; i < 8; i++) { a += 0.1 * sin(iTime + float(i)); }",
            "    for (float k = 0.0; k <= 64.0; k += 1.0) { a += 0.0; }",
            "    float m = smoothstep(iInner, iOuter, r) * iProgress;",
            "    return half4(iAccent.rgb * (m + a), iAccent.a * m);",
            "}");

    private static final String LIVE = String.join("\n",
            "uniform float2 iResolution;",
            "uniform float iTime;",
            "half4 main(float2 fragCoord) { return half4(fract(fragCoord / iResolution), 0.5 + 0.5 * sin(iTime), 1.0); }");

    @Test public void acceptsContractShaders() {
        assertNull(CosmeticShader.check(RING, "ring", NONE));
        assertNull(CosmeticShader.check(RING, "ring_small", NONE));
        assertNull(CosmeticShader.check(LIVE, "wallpaper.live", NONE));
        assertNull(CosmeticShader.check(LIVE, "chatscene", NONE));
        assertNull(CosmeticShader.check(LIVE, "typingdots", NONE));
    }

    @Test public void refusesUnknownUniform() {
        assertNotNull(CosmeticShader.check("uniform float iSecret;\n" + LIVE, "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check(LIVE.replace("uniform float iTime;", "uniform float2 iTime;"), "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check("uniform float iTime, iFoo;\n" + LIVE.replace("uniform float iTime;\n", ""), "wallpaper.live", NONE));
    }

    @Test public void ringUniformsOnlyOnRings() {
        assertNotNull(CosmeticShader.check(RING, "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check("uniform float iInner;\n" + LIVE, "chatscene", NONE));
        // iProgress is for the story bar and the like too, iInner is not
        String prog = "uniform float iProgress;\n" + LIVE;
        assertNull(CosmeticShader.check(prog, "storybar", NONE));
        assertNull(CosmeticShader.check(prog, "like", NONE));
        assertNotNull(CosmeticShader.check(prog, "typingdots", NONE));
        assertNotNull(CosmeticShader.check("uniform float iInner;\n" + LIVE, "like", NONE));
    }

    @Test public void refusesWhileAndDo() {
        assertNotNull(CosmeticShader.check(LIVE.replace("{ return", "{ while (true) {} return"), "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check(LIVE.replace("{ return", "{ do { } while (false); return"), "wallpaper.live", NONE));
    }

    @Test public void forBoundsMustBeConstantAndSmall() {
        String body = "{ float a = 0.0; %s { a += 1.0; } return half4(a); }";
        String head = "uniform float iTime;\nhalf4 main(float2 p) ";
        assertNull(CosmeticShader.check(head + String.format(body, "for (int i = 0; i < 64; i++)"), "chatscene", NONE));
        assertNotNull(CosmeticShader.check(head + String.format(body, "for (int i = 0; i < 100; i++)"), "chatscene", NONE));
        assertNotNull(CosmeticShader.check(head + String.format(body, "for (int i = 0; i < 65; i++)"), "chatscene", NONE));
        assertNotNull(CosmeticShader.check(head + String.format(body, "for (float i = 0.0; i < iTime; i += 1.0)"), "chatscene", NONE));
        assertNotNull(CosmeticShader.check(head + String.format(body, "for (int i = 0; j < 8; i++)"), "chatscene", NONE));
        assertNotNull(CosmeticShader.check(head + String.format(body, "for (;;)"), "chatscene", NONE));
    }

    @Test public void refusesDirectivesLayoutAndGlobals() {
        assertNotNull(CosmeticShader.check("#define N 4\n" + LIVE, "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check("layout(color) uniform half4 iAccent;\n" + LIVE, "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check("in float2 pos;\n" + LIVE, "wallpaper.live", NONE));
        // inout as a function parameter is fine
        assertNull(CosmeticShader.check("void f(inout float x) { x += 1.0; }\n" + LIVE, "wallpaper.live", NONE));
    }

    @Test public void needsMain() {
        assertNotNull(CosmeticShader.check("uniform float iTime;\nhalf4 notmain(float2 p) { return half4(1); }", "chatscene", NONE));
        assertNotNull(CosmeticShader.check("uniform float iTime;\nfloat4 main(float2 p) { return float4(1); }", "chatscene", NONE));
    }

    @Test public void imagesOnlyWhenNamed() {
        String src = "uniform shader iImage0;\nuniform shader iImage1;\n" + LIVE;
        assertNotNull(CosmeticShader.check(src, "chatscene", Set.of("iImage0")));
        assertNull(CosmeticShader.check(src, "chatscene", Set.of("iImage0", "iImage1")));
        assertNotNull(CosmeticShader.check("uniform shader iImage4;\n" + LIVE, "chatscene", Set.of("iImage4")));
        assertNotNull(CosmeticShader.check("uniform float iImage0;\n" + LIVE, "chatscene", Set.of("iImage0")));
    }

    @Test public void otherRefusals() {
        assertNotNull(CosmeticShader.check(LIVE, "wallpaper.static", NONE));
        assertNotNull(CosmeticShader.check(LIVE.replace("0.5 +", "0.5 ×"), "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check("/* open " + LIVE, "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check(LIVE + "\n" + "x".repeat(64 * 1024), "wallpaper.live", NONE));
        assertNotNull(CosmeticShader.check("uniform float iTime;\nuniform float iTime;\n" + LIVE.replace("uniform float iTime;\n", ""), "wallpaper.live", NONE));
        assertEquals("empty", CosmeticShader.check("", "ring", NONE));
    }

    @Test public void compileIsNullBelowAndroid13OrWhenRefused() {
        CosmeticShader.clearForTest();
        // sdk 34 here: a refused text never reaches RuntimeShader and is remembered
        assertNull(CosmeticShader.compile("k1", "#define X\n" + LIVE, "wallpaper.live", null));
        assert CosmeticShader.failed("k1");
    }
}
