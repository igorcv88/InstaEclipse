package ps.reso.instaeclipse.ui.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Only well-formed, safe catalog items get through (docs/COSMETICS-APP.md). */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class CosmeticCatalogTest {
    static final String SHA_MAIN = "1a2b3c4d" + "0123456789abcdef0123456789abcdef0123456789abcdef01234567";
    static final String SHA_PREV = "5e6f7a8b" + "0123456789abcdef0123456789abcdef0123456789abcdef01234567";
    static final String SHA_SMALL = "99aa88bb" + "0123456789abcdef0123456789abcdef0123456789abcdef01234567";
    static final String SHA_TEX = "0badf00d" + "0123456789abcdef0123456789abcdef0123456789abcdef01234567";

    static JSONObject file(String path, String sha, long size) throws Exception {
        return new JSONObject().put("path", path).put("sha256", sha).put("size", size);
    }

    static JSONObject good() throws Exception {
        return new JSONObject().put("id", "DuneNight").put("kind", "wallpaper.static").put("title", "Dune night")
                .put("author", "Eclipse Mods").put("licence", "Eclipse Mods original")
                .put("tags", new JSONArray().put("dark").put("calm")).put("min_module", "1.0.0").put("added", "2026-12-23")
                .put("files", new JSONObject()
                        .put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", SHA_MAIN, 482113))
                        .put("preview", file("preview/DuneNight-5e6f7a8b.webp", SHA_PREV, 40211)))
                .put("params", new JSONObject().put("dim_light", 0.1).put("dim_dark", 0.4));
    }

    static JSONObject ring() throws Exception {
        return new JSONObject().put("id", "Halo").put("kind", "ring").put("title", "Halo")
                .put("author", "Eclipse Mods").put("licence", "CC BY 4.0").put("licence_file", "licence/Halo-12345678.txt")
                .put("min_module", "1.0.0")
                .put("files", new JSONObject()
                        .put("main", file("shader/Halo-1a2b3c4d.agsl", SHA_MAIN, 2000))
                        .put("preview", file("preview/Halo-5e6f7a8b.png", SHA_PREV, 4000))
                        .put("small", file("shader/Halo-99aa88bb-small.agsl", SHA_SMALL, 1000))
                        .put("tex0", file("shader/Halo-0badf00d-tex.png", SHA_TEX, 5000)))
                .put("params", new JSONObject().put("fps", 24).put("small", "shader/Halo-99aa88bb-small.agsl")
                        .put("uniforms", new JSONObject().put("iImage0", new JSONObject().put("file", "shader/Halo-0badf00d-tex.png"))));
    }

    static CosmeticCatalog.Catalog parse(int version, JSONObject... items) throws Exception {
        JSONArray a = new JSONArray();
        for (JSONObject o : items) a.put(o);
        return CosmeticCatalog.parse(new JSONObject().put("version", version).put("updated", "2026-12-23T10:30:00Z")
                .put("items", a).toString());
    }

    static boolean ok(JSONObject o) { return CosmeticCatalog.parseItem(o) != null; }

    static JSONObject files(JSONObject o) throws Exception { return o.getJSONObject("files"); }

    @Test public void readsAGoodItem() throws Exception {
        CosmeticCatalog.Catalog c = parse(1, good());
        assertEquals("2026-12-23T10:30:00Z", c.updated);
        assertEquals(1, c.items.size());
        CosmeticCatalog.Item it = c.items.get(0);
        assertEquals("DuneNight", it.id);
        assertTrue(it.isWallpaper());
        assertFalse(it.isShaderKind());
        assertEquals(482113 + 40211, it.downloadSize());
        assertEquals(0.4f, it.dim(true), 1e-4);
        assertEquals(0.1f, it.dim(false), 1e-4);
        assertEquals(20, it.fps());
        assertEquals("wallpaper", it.main().folder());
        assertNotNull(c.find("DuneNight"));
        assertTrue(new JSONObject(it.raw).has("files"));
    }

    @Test public void readsARingWithSmallAndTexture() throws Exception {
        CosmeticCatalog.Item it = CosmeticCatalog.parseItem(ring());
        assertNotNull(it);
        assertTrue(it.isShaderKind());
        assertEquals(24, it.fps());
        assertEquals("shader/Halo-99aa88bb-small.agsl", it.smallPath());
        assertEquals("shader/Halo-0badf00d-tex.png", it.textures().get("iImage0"));
        // the list form of uniforms too
        JSONObject r = ring();
        r.getJSONObject("params").put("uniforms", new JSONArray()
                .put(new JSONObject().put("name", "iImage0").put("file", "shader/Halo-0badf00d-tex.png")));
        assertTrue(ok(r));
    }

    @Test public void versionChangesWithAnyFile() throws Exception {
        CosmeticCatalog.Item a = CosmeticCatalog.parseItem(ring());
        JSONObject r = ring();
        String sha = "99aa88bb" + "f".repeat(56);
        files(r).put("small", file("shader/Halo-99aa88bb-small.agsl", sha, 1000));
        CosmeticCatalog.Item b = CosmeticCatalog.parseItem(r);
        assertNotNull(a);
        assertNotNull(b);
        assertTrue(a.version().startsWith(SHA_MAIN));
        assertNotEquals(a.version(), b.version());
    }

    @Test public void refusesBadPaths() throws Exception {
        JSONObject o = good();
        files(o).put("main", file("wallpaper/../DuneNight-1a2b3c4d.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("wallpaper/DuneNight-1A2B3C4D.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("https://evil.example/x.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("wallpaper/sub/DuneNight-1a2b3c4d.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
        // the 8 hex must be the start of the sha256
        o = good();
        files(o).put("main", file("wallpaper/DuneNight-deadbeef.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
    }

    @Test public void refusesAPathOfAnotherId() throws Exception {
        JSONObject o = good();
        files(o).put("main", file("wallpaper/OtherOne-1a2b3c4d.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("wallpaper/DuneNightX-1a2b3c4d.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
    }

    @Test public void refusesWrongFoldersAndExtensions() throws Exception {
        JSONObject o = good();
        files(o).put("main", file("shader/DuneNight-1a2b3c4d.webp", SHA_MAIN, 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.gif", SHA_MAIN, 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("preview", file("preview/DuneNight-5e6f7a8b.jpg", SHA_PREV, 1));
        assertFalse(ok(o));
        o = good().put("kind", "wallpaper.moving");
        assertFalse(ok(o)); // a webp is not a video
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.mp4", SHA_MAIN, 20_000_000));
        assertTrue(ok(o));
        JSONObject r = ring();
        files(r).put("tex0", file("wallpaper/Halo-0badf00d-tex.png", SHA_TEX, 5000));
        r.getJSONObject("params").put("uniforms", new JSONObject().put("iImage0", new JSONObject().put("file", "wallpaper/Halo-0badf00d-tex.png")));
        assertFalse(ok(r));
    }

    @Test public void refusesOversizeFiles() throws Exception {
        JSONObject o = good();
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", SHA_MAIN, CosmeticCatalog.STATIC_MAX + 1));
        assertFalse(ok(o));
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", SHA_MAIN, CosmeticCatalog.STATIC_MAX));
        assertTrue(ok(o));
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", SHA_MAIN, 0));
        assertFalse(ok(o));
        o = good();
        files(o).put("preview", file("preview/DuneNight-5e6f7a8b.webp", SHA_PREV, CosmeticCatalog.PREVIEW_MAX + 1));
        assertFalse(ok(o));
        JSONObject r = ring();
        files(r).put("main", file("shader/Halo-1a2b3c4d.agsl", SHA_MAIN, CosmeticCatalog.SHADER_MAX + 1));
        assertFalse(ok(r));
        r = ring();
        files(r).put("tex0", file("shader/Halo-0badf00d-tex.png", SHA_TEX, CosmeticCatalog.TEXTURE_MAX + 1));
        assertFalse(ok(r));
    }

    @Test public void refusesWrongShaFormat() throws Exception {
        JSONObject o = good();
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", "1a2b3c4d", 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", SHA_MAIN.toUpperCase(java.util.Locale.ROOT), 1));
        assertFalse(ok(o));
        o = good();
        files(o).put("main", file("wallpaper/DuneNight-1a2b3c4d.webp", SHA_MAIN.replace('a', 'z'), 1));
        assertFalse(ok(o));
    }

    @Test public void refusesBannedNames() throws Exception {
        assertFalse(ok(good().put("title", "Apple glass")));
        assertFalse(ok(good().put("author", "Samsung fan")));
        assertFalse(ok(good().put("tags", new JSONArray().put("iphone"))));
        assertTrue(CosmeticCatalog.banned("One UI clock"));
        assertTrue(CosmeticCatalog.banned("made by Apple Inc"));
        assertFalse(CosmeticCatalog.banned("Pineapple studios"));
        assertTrue(ok(good().put("title", "Pineapple studios")));
    }

    @Test public void refusesBadFields() throws Exception {
        assertFalse(ok(good().put("kind", "sticker")));
        assertFalse(ok(good().put("id", "Dune_Night")));
        assertFalse(ok(good().put("title", "")));
        assertFalse(ok(good().put("title", "x".repeat(61))));
        assertFalse(ok(good().put("title", "Dune\nnight")));
        assertFalse(ok(good().put("licence", "All rights reserved")));
        assertFalse(ok(good().put("licence", "CC BY 4.0"))); // needs a licence_file
        assertTrue(ok(good().put("licence", "CC BY 4.0").put("licence_file", "licence/DuneNight-12345678.txt")));
        assertFalse(ok(good().put("licence", "CC BY 4.0").put("licence_file", "licence/Other-12345678.txt")));
        assertFalse(ok(good().put("min_module", "1.0")));
        assertFalse(ok(good().put("tags", new JSONArray().put("Dark"))));
        JSONArray many = new JSONArray();
        for (int i = 0; i < 9; i++) many.put("t" + i);
        assertFalse(ok(good().put("tags", many)));
        assertFalse(ok(good().put("params", new JSONObject().put("dim_dark", 1.5))));
        assertFalse(ok(ring().put("params", ring().getJSONObject("params").put("fps", 60))));
        JSONObject o = good();
        files(o).remove("preview");
        assertFalse(ok(o));
    }

    @Test public void paramsPathsMustBeFiles() throws Exception {
        JSONObject r = ring();
        r.getJSONObject("params").put("small", "shader/Halo-77777777-small.agsl");
        assertFalse(ok(r));
        r = ring();
        r.getJSONObject("params").put("uniforms", new JSONObject().put("iImage0", new JSONObject().put("file", "shader/Halo-77777777-tex.png")));
        assertFalse(ok(r));
        // a file nothing points at is refused too
        r = ring();
        r.getJSONObject("params").remove("small");
        assertFalse(ok(r));
        // texture names are iImage0..3
        r = ring();
        r.getJSONObject("params").put("uniforms", new JSONObject().put("iImage4", new JSONObject().put("file", "shader/Halo-0badf00d-tex.png")));
        assertFalse(ok(r));
        // a texture may not be the preview
        r = ring();
        r.getJSONObject("params").put("uniforms", new JSONObject().put("iImage0", new JSONObject().put("file", "preview/Halo-5e6f7a8b.png")));
        assertFalse(ok(r));
    }

    @Test public void duplicateIdFirstWins() throws Exception {
        CosmeticCatalog.Catalog c = parse(1, good(), good().put("title", "Second"));
        assertEquals(1, c.items.size());
        assertEquals("Dune night", c.items.get(0).title);
    }

    @Test public void brokenItemIsSkippedRestShows() throws Exception {
        CosmeticCatalog.Catalog c = parse(1, good().put("kind", "nope"), ring());
        assertEquals(1, c.items.size());
        assertEquals("Halo", c.items.get(0).id);
    }

    @Test public void otherVersionGivesNothing() throws Exception {
        CosmeticCatalog.Catalog c = parse(2, good());
        assertEquals(2, c.version);
        assertEquals(0, c.items.size());
    }

    @Test public void tooBigCatalogGivesNothing() throws Exception {
        String pad = "x".repeat(CosmeticCatalog.CATALOG_MAX);
        assertEquals(0, CosmeticCatalog.parse("{\"version\":1,\"pad\":\"" + pad + "\",\"items\":[]}").items.size());
    }

    @Test public void minModuleCompare() {
        assertFalse(CosmeticCatalog.needsNewerModule("1.0.0", "1.0.0"));
        assertFalse(CosmeticCatalog.needsNewerModule("1.0.0", "1.0.0 Debug"));
        assertFalse(CosmeticCatalog.needsNewerModule("0.9.12", "1.0.0"));
        assertTrue(CosmeticCatalog.needsNewerModule("1.0.1", "1.0.0 Debug"));
        assertTrue(CosmeticCatalog.needsNewerModule("1.10.0", "1.9.9"));
        assertFalse(CosmeticCatalog.needsNewerModule("1.9.0", "1.10.0"));
        assertTrue(CosmeticCatalog.needsNewerModule("2.0.0", "1.99.99"));
        assertTrue(CosmeticCatalog.needsNewerModule("x", "1.0.0"));
        assertFalse(CosmeticCatalog.needsNewerModule("1.0.0", "1.0.0-beta1"));
    }

    @Test public void versionIgnoresANewPreview() throws Exception {
        CosmeticCatalog.Item a = CosmeticCatalog.parseItem(ring());
        JSONObject r = ring();
        files(r).put("preview", file("preview/Halo-99aa88bb.webp", "99aa88bb" + "e".repeat(56), 12000));
        CosmeticCatalog.Item b = CosmeticCatalog.parseItem(r);
        assertNotNull(a);
        assertNotNull(b);
        assertEquals(a.version(), b.version());
    }

    @Test public void cachedPreviewIsKeptWhileThePathStays() {
        assertTrue(CosmeticCatalog.usableCached(true, 12000, 12000));
        assertFalse(CosmeticCatalog.usableCached(false, 0, 12000));
        assertFalse(CosmeticCatalog.usableCached(true, 11999, 12000));   // cut short
        assertFalse(CosmeticCatalog.usableCached(true, 0, 0));
        assertFalse(CosmeticCatalog.usableCached(true, CosmeticCatalog.PREVIEW_MAX + 1, CosmeticCatalog.PREVIEW_MAX + 1));
    }

    @Test public void stalePreviewsAreTheOnesNotNamed() {
        java.util.Set<String> keep = new java.util.HashSet<>(java.util.Arrays.asList("preview_A-1a2b3c4d.webp"));
        assertEquals(java.util.Arrays.asList("preview_A-00000000.png", "preview_A-1a2b3c4d.webp.1.tmp"),
                CosmeticCatalog.stalePreviews(new String[]{"preview_A-00000000.png", "preview_A-1a2b3c4d.webp",
                        "preview_A-1a2b3c4d.webp.1.tmp"}, keep));
    }

    @Test public void thumbSampleKeepsTheShortSideBigEnough() {
        assertEquals(1, CosmeticCatalog.thumbSample(270, 480, 168));
        assertEquals(4, CosmeticCatalog.thumbSample(1080, 1920, 270));
        assertEquals(4, CosmeticCatalog.thumbSample(1080, 1920, 168));
        assertEquals(1, CosmeticCatalog.thumbSample(100, 100, 0));
    }
}
