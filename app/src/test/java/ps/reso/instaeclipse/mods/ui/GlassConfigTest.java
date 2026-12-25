package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.*;

import android.graphics.RectF;

import org.junit.After;
import org.junit.Test;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;

public class GlassConfigTest {

    @After
    public void tearDown() {
        FeatureFlags.glassConfigJson = "";
        FeatureFlags.liquidGlass = false;
        GlassConfig.invalidate();
    }

    @Test
    public void withoutSavedGlassTheMaterialIsClear() {
        // The old switch stood for "blurred", which showed as a white veil without refraction.
        FeatureFlags.glassConfigJson = "";
        for (boolean old : new boolean[]{false, true}) {
            FeatureFlags.liquidGlass = old;
            GlassConfig.invalidate();
            assertEquals(GlassConfig.Style.LIQUID, GlassConfig.current().global.style);
        }
    }

    @Test
    public void oldFrostedDefaultBecomesClearButAChosenOneStays() {
        String now = GlassConfig.defaults(true).withGlobal(GlassConfig.Params.preset(GlassConfig.Style.FROSTED)).toJson();
        assertEquals("chosen in this version", GlassConfig.Style.FROSTED, GlassConfig.parse(now, false).global.style);
        String old = now.replace("\"v\":2", "\"v\":1");
        assertNotEquals(now, old);
        assertEquals("never touched", GlassConfig.Style.LIQUID, GlassConfig.parse(old, false).global.style);

        GlassConfig.Params.Builder b = GlassConfig.Params.preset(GlassConfig.Style.FROSTED).toBuilder();
        b.blur += 7;
        String tuned = GlassConfig.defaults(true).withGlobal(b.build()).toJson().replace("\"v\":2", "\"v\":1");
        assertEquals("adjusted by hand", GlassConfig.Style.FROSTED, GlassConfig.parse(tuned, false).global.style);
    }

    @Test
    public void edgeControlsAreSavedAndReachTheLens() {
        GlassConfig.Params liquid = GlassConfig.Params.preset(GlassConfig.Style.LIQUID);
        GlassConfig.Params.Builder b = liquid.toBuilder();
        b.edgeStrength = 50;
        b.rimWidth = 84;
        b.dynamicLight = 0;
        b.bevelLight = 20;
        GlassConfig.Params p = b.build();
        assertNotEquals(liquid, p);
        assertEquals(p, GlassConfig.parse(GlassConfig.defaults(true).withGlobal(p).toJson(), false).global);

        GlassLens.Look own = GlassLens.look(liquid, 600, 160, 80, 3f, 0, false), set = GlassLens.look(p, 600, 160, 80, 3f, 0, false);
        assertEquals("the preset is the material itself", 1f, own.dynamic, 0.001f);
        assertEquals(1f, own.bevel, 0.001f);
        assertEquals(own.shift / 2, set.shift, 0.01f);
        assertEquals(own.stroke * 2, set.stroke, 0.01f);
        assertEquals(0f, set.dynamic, 0.001f);
        assertEquals(0.2f, set.bevel, 0.001f);
    }

    @Test
    public void glassFollowsThePageAndSlowsDownOnlyWhenItNeverStops() {
        GlassLook.Damage d = new GlassLook.Damage();
        assertEquals(0, d.decide(false, 0));
        for (long t = 0; t < GlassLook.Damage.LONG_MS; t += 8) assertEquals(1, d.decide(true, t));
        assertTrue("an endless animation", d.decide(true, GlassLook.Damage.LONG_MS) < 0);
        assertEquals(1, d.decide(true, GlassLook.Damage.LONG_MS + GlassLook.Damage.SLOW_GAP_MS));
        assertEquals("still again", 0, d.decide(false, GlassLook.Damage.LONG_MS + 101));
        assertEquals("a new scroll is immediate", 1, d.decide(true, GlassLook.Damage.LONG_MS + 102));
    }

    @Test
    public void allFourStylePresetsHaveDistinctMeaningfulOptics() {
        GlassConfig.Params liquid = GlassConfig.Params.preset(GlassConfig.Style.LIQUID);
        GlassConfig.Params frosted = GlassConfig.Params.preset(GlassConfig.Style.FROSTED);
        GlassConfig.Params clear = GlassConfig.Params.preset(GlassConfig.Style.CLEAR);
        GlassConfig.Params solid = GlassConfig.Params.preset(GlassConfig.Style.SOLID);

        assertTrue(liquid.usesLens());
        assertTrue(liquid.refraction > clear.refraction);
        assertTrue(frosted.blurDp() > liquid.blurDp());
        assertFalse(frosted.usesLens());
        assertTrue(clear.tint < liquid.tint);
        assertEquals(0f, solid.blurDp(), 0.001f);
        assertFalse(solid.usesLens());
        assertTrue(solid.tintAlpha(true, true) >= 0.85f);
    }

    @Test
    public void jsonRoundTripPreservesGlobalNavAndOverrides() {
        GlassConfig.Params customGlobal = new GlassConfig.Params(
                GlassConfig.Style.CLEAR, 14, 60, 50, 33, 48, 22,
                GlassConfig.TintMode.CUSTOM, 0xFF11AAFF, 88, 70, 40, false, 80);
        GlassConfig.Params sheetOverride = GlassConfig.Params.preset(GlassConfig.Style.FROSTED)
                .toBuilder().build();

        GlassConfig.Snapshot original = GlassConfig.defaults(true)
                .withNavMode(GlassConfig.NavMode.COMPACT)
                .withNavPosition(GlassConfig.NavPosition.TOP)
                .withGlobal(customGlobal)
                .withOverride(GlassConfig.Surface.SHEETS, true, sheetOverride);

        String json = original.toJson();
        GlassConfig.Snapshot parsed = GlassConfig.parse(json, false);

        assertEquals(GlassConfig.NavMode.COMPACT, parsed.navMode);
        assertEquals(GlassConfig.NavPosition.TOP, parsed.navPosition);
        assertEquals(customGlobal, parsed.global);
        assertTrue(parsed.hasOverride(GlassConfig.Surface.SHEETS));
        assertFalse(parsed.hasOverride(GlassConfig.Surface.CHATS));
        assertEquals(sheetOverride, parsed.forSurface(GlassConfig.Surface.SHEETS));
        assertEquals(customGlobal, parsed.forSurface(GlassConfig.Surface.NAV_BAR));
        assertEquals(customGlobal, parsed.forSurface(GlassConfig.Surface.TOP_BAR));
        assertEquals(customGlobal, parsed.forSurface(GlassConfig.Surface.CHATS));
    }

    @Test
    public void clearOverrideRestoresGlobalInheritance() {
        GlassConfig.Params solid = GlassConfig.Params.preset(GlassConfig.Style.SOLID);
        GlassConfig.Snapshot s = GlassConfig.defaults(true)
                .withOverride(GlassConfig.Surface.CHATS, true, solid);
        assertEquals(GlassConfig.Style.SOLID, s.forSurface(GlassConfig.Surface.CHATS).style);

        GlassConfig.Snapshot cleared = s.clearOverride(GlassConfig.Surface.CHATS);
        assertFalse(cleared.hasOverride(GlassConfig.Surface.CHATS));
        assertEquals(cleared.global, cleared.forSurface(GlassConfig.Surface.CHATS));
    }

    @Test
    public void malformedJsonFallsBackCleanly() {
        GlassConfig.Snapshot s = GlassConfig.parse("{not valid json", true);
        assertEquals(GlassConfig.Style.LIQUID, s.global.style);
        assertEquals(GlassConfig.NavMode.ADAPTIVE, s.navMode);
        assertEquals(GlassConfig.NavPosition.BOTTOM, s.navPosition);
    }

    @Test
    public void parametersClampIntoValidBounds() {
        GlassConfig.Params p = new GlassConfig.Params(
                GlassConfig.Style.LIQUID, -50, 250, 999, -1, 150, 120,
                GlassConfig.TintMode.AUTO, 0x123456, 200, -10, 500, true, -20);
        assertEquals(0, p.blur);
        assertEquals(100, p.refraction);
        assertEquals(100, p.depth);
        assertEquals(0, p.chromaticAberration);
        assertEquals(100, p.vibrancy);
        assertEquals(100, p.tint);
        assertEquals(100, p.edgeHighlight);
        assertEquals(0, p.glassGlow);
        assertEquals(100, p.shadow);
        assertEquals(0, p.lensElasticity);
        assertEquals(0xFF123456, p.tintColor);
    }

    @Test
    public void applyInHostSyncsLegacyLiquidFlag() {
        GlassConfig.Snapshot frosted = GlassConfig.defaults(true)
                .withGlobal(GlassConfig.Params.preset(GlassConfig.Style.FROSTED));
        GlassConfig.applyInHost(frosted);
        assertFalse(FeatureFlags.liquidGlass);
        assertEquals(GlassConfig.Style.FROSTED, GlassConfig.current().global.style);

        GlassConfig.Snapshot clear = frosted.withGlobal(GlassConfig.Params.preset(GlassConfig.Style.CLEAR));
        GlassConfig.applyInHost(clear);
        assertTrue(FeatureFlags.liquidGlass);
        assertEquals(GlassConfig.Style.CLEAR, GlassConfig.current().global.style);
    }

    @Test
    public void glassLiveRecognizesAllGlassPreferenceKeys() {
        assertTrue(GlassLive.isGlassKey("glassConfigJson"));
        assertTrue(GlassLive.isGlassKey("liquidGlass"));
        assertTrue(GlassLive.isGlassKey("glassTabBar"));
        assertTrue(GlassLive.isGlassKey("floatingTabBar"));
        assertTrue(GlassLive.isGlassKey("glassReelsBehind"));
        assertTrue(GlassLive.isGlassKey("glassSheets"));
        assertTrue(GlassLive.isGlassKey("glassTopBar"));
        assertTrue(GlassLive.isGlassKey("glassChats"));
        assertTrue(GlassLive.isGlassKey("glassReelsButtons"));
        assertTrue(GlassLive.isGlassKey("glassExploreBar"));
        assertTrue(GlassLive.isGlassKey("glassProfileBar"));
        assertTrue(GlassLive.isGlassKey("glassStoryBar"));
        assertTrue(GlassLive.isGlassKey("glassMenus"));
        assertFalse(GlassLive.isGlassKey("edgeToEdge"));
        assertFalse(GlassLive.isGlassKey("customThemeEnabled"));
    }

    @Test
    public void effectFingerprintChangesWhenOpticalSlidersChange() {
        GlassConfig.Params base = GlassConfig.Params.preset(GlassConfig.Style.LIQUID);
        GlassConfig.Params.Builder b = base.toBuilder();
        b.blur = base.blur + 10;
        assertNotEquals(base.effectFingerprint(), b.build().effectFingerprint());

        GlassConfig.Params.Builder b2 = base.toBuilder();
        b2.chromaticAberration = 90;
        assertNotEquals(base.effectFingerprint(), b2.build().effectFingerprint());
    }
}
