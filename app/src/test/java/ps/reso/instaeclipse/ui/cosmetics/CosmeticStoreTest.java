package ps.reso.instaeclipse.ui.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.graphics.Bitmap;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Downloads are checked before use; packs follow the zip rules of docs/COSMETICS-APP.md. */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class CosmeticStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final String SHADER = String.join("\n",
            "uniform float2 iResolution;",
            "uniform float iTime;",
            "uniform float iInner;",
            "uniform float iOuter;",
            "half4 main(float2 p) { float r = length(p - iResolution * 0.5);",
            "  return half4(smoothstep(iInner, iOuter, r) * (0.5 + 0.5 * sin(iTime))); }");

    private Context ctx;

    @Before public void setUp() {
        ctx = RuntimeEnvironment.getApplication();
        CosmeticStore.delete(CosmeticStore.root(ctx));
    }

    private static String sha(byte[] b) throws Exception {
        return CosmeticCatalog.hex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    private static byte[] png(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, bos);
        return bos.toByteArray();
    }

    private static byte[] zip(Map<String, byte[]> entries) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                if (e.getValue() != null) z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    private static Map<String, byte[]> goodPack() throws Exception {
        Map<String, byte[]> m = new LinkedHashMap<>();
        m.put("pack.json", new JSONObject()
                .put("ring", "ring.agsl")
                .put("ring_small", new JSONObject().put("file", "small.agsl").put("fps", 15)
                        .put("uniforms", new JSONObject().put("iImage0", new JSONObject().put("file", "tex.png"))))
                .put("wallpaper", "wall.png")
                .toString().getBytes(StandardCharsets.UTF_8));
        m.put("ring.agsl", SHADER.getBytes(StandardCharsets.UTF_8));
        m.put("small.agsl", ("uniform shader iImage0;\n" + SHADER).getBytes(StandardCharsets.UTF_8));
        m.put("tex.png", png(8, 8));
        m.put("wall.png", png(16, 32));
        return m;
    }

    private String unzipError(Map<String, byte[]> entries) throws Exception {
        File dest = new File(tmp.getRoot(), "d" + System.nanoTime());
        try {
            CosmeticStore.unzipPack(new ByteArrayInputStream(zip(entries)), dest);
            return null;
        } catch (SecurityException e) {
            return e.getMessage();
        }
    }

    // ------------------------------------------------------------------------------------ copy

    @Test public void copyVerifiedAcceptsTheRightBytes() throws Exception {
        byte[] body = "hello cosmetics".getBytes(StandardCharsets.UTF_8);
        File out = tmp.newFile();
        long[] seen = {0};
        CosmeticStore.copyVerified(new ByteArrayInputStream(body), out, body.length, sha(body), null, n -> seen[0] = n);
        assertEquals(body.length, out.length());
        assertEquals(body.length, seen[0]);
    }

    @Test public void copyVerifiedRefusesAMismatchAndDeletes() throws Exception {
        byte[] body = "hello cosmetics".getBytes(StandardCharsets.UTF_8);
        File out = tmp.newFile();
        SecurityException e = assertThrows(SecurityException.class, () -> CosmeticStore.copyVerified(
                new ByteArrayInputStream(body), out, body.length, sha("other".getBytes(StandardCharsets.UTF_8)), null, null));
        assertEquals("sha256 mismatch", e.getMessage());
        assertFalse(out.exists());
        // shorter than the catalog says
        File out2 = tmp.newFile();
        assertThrows(SecurityException.class, () -> CosmeticStore.copyVerified(
                new ByteArrayInputStream(body), out2, body.length + 1, sha(body), null, null));
        assertFalse(out2.exists());
        // longer than the catalog says: stops early
        File out3 = tmp.newFile();
        assertThrows(SecurityException.class, () -> CosmeticStore.copyVerified(
                new ByteArrayInputStream(body), out3, body.length - 1, sha(body), null, null));
        assertFalse(out3.exists());
    }

    @Test public void copyVerifiedStopsOnCancel() throws Exception {
        byte[] body = new byte[1000];
        File out = tmp.newFile();
        assertThrows(java.io.InterruptedIOException.class, () -> CosmeticStore.copyVerified(
                new ByteArrayInputStream(body), out, body.length, sha(body),
                new java.util.concurrent.atomic.AtomicBoolean(true), null));
        assertFalse(out.exists());
    }

    // ------------------------------------------------------------------------------------ zip

    @Test public void unzipsAGoodPack() throws Exception {
        File dest = new File(tmp.getRoot(), "good");
        Map<String, CosmeticStore.PackSpec> specs = CosmeticStore.unzipPack(new ByteArrayInputStream(zip(goodPack())), dest);
        assertEquals(Set.of("ring", "ring_small", "wallpaper"), specs.keySet());
        assertEquals(15, specs.get("ring_small").fps);
        assertEquals(20, specs.get("ring").fps);
        assertEquals("tex.png", specs.get("ring_small").textures.get("iImage0"));
        assertTrue(new File(dest, "wall.png").isFile());
    }

    @Test public void refusesFoldersAndBadNames() throws Exception {
        Map<String, byte[]> m = goodPack();
        m.put("sub/", null);
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("sub/x.png", png(2, 2));
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("evil.so", new byte[]{1});
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("has space.png", png(2, 2));
        assertNotNull(unzipError(m));
    }

    @Test public void refusesTooManyEntries() throws Exception {
        Map<String, byte[]> m = goodPack();
        byte[] p = png(2, 2);
        for (int i = 0; m.size() <= CosmeticStore.ZIP_ENTRIES_MAX; i++) m.put("x" + i + ".png", p);
        assertEquals(CosmeticStore.ZIP_ENTRIES_MAX + 1, m.size());
        assertNotNull(unzipError(m));
        m.remove("x0.png");
        assertNull(unzipError(m));
    }

    @Test public void refusesMissingOrBadPackJson() throws Exception {
        Map<String, byte[]> m = goodPack();
        m.remove("pack.json");
        assertTrue(unzipError(m).contains("pack.json missing"));
        m = goodPack();
        m.put("pack.json", "{}".getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("pack.json", "not json".getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("pack.json", "{\"ring\": \"missing.agsl\"}".getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("pack.json", "{\"wallpaper\": \"ring.agsl\"}".getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        m = goodPack();
        m.put("pack.json", "{\"ring\": {\"file\": \"ring.agsl\", \"fps\": 99}}".getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        m = goodPack();
        byte[] big = new byte[CosmeticStore.PACK_JSON_MAX + 1];
        java.util.Arrays.fill(big, (byte) ' ');
        m.put("pack.json", big);
        assertNotNull(unzipError(m));
    }

    @Test public void refusesOversizeOrBadShaders() throws Exception {
        Map<String, byte[]> m = goodPack();
        byte[] big = new byte[(int) CosmeticCatalog.SHADER_MAX + 1];
        java.util.Arrays.fill(big, (byte) ' ');
        m.put("ring.agsl", big);
        assertTrue(unzipError(m).contains("too large"));
        m = goodPack();
        m.put("ring.agsl", ("#define X 1\n" + SHADER).getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        // ring_small names iImage0 in uniforms; without that it is refused
        m = goodPack();
        m.put("pack.json", "{\"ring_small\": \"small.agsl\"}".getBytes(StandardCharsets.UTF_8));
        assertNotNull(unzipError(m));
        // a broken image
        m = goodPack();
        m.put("wall.png", new byte[]{1, 2, 3});
        assertNotNull(unzipError(m));
    }

    // ------------------------------------------------------------------------------------ installed

    @Test public void recordsFindsAndRemoves() throws Exception {
        CosmeticCatalog.Item it = CosmeticCatalog.parseItem(CosmeticCatalogTest.good());
        assertNotNull(it);
        assertFalse(CosmeticStore.isInstalled(ctx, it.id));
        CosmeticStore.recordForTest(ctx, it);
        assertTrue(CosmeticStore.isInstalled(ctx, it.id));
        assertEquals(1, CosmeticStore.installedItems(ctx).size());
        assertTrue(new JSONObject(CosmeticStore.installedJsonForTest(ctx)).getJSONObject("items").has("DuneNight"));
        assertFalse(CosmeticStore.hasUpdate(ctx, it));

        // the file only counts when it is there at the catalog's size
        File main = CosmeticStore.localFile(ctx, it.main().path);
        assertNull(CosmeticStore.file(ctx, it, "main"));
        main.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(main)) { o.write(new byte[(int) it.main().size]); }
        assertEquals(main, CosmeticStore.file(ctx, it, "main"));
        assertNull(CosmeticStore.fileForPath(ctx, it, "wallpaper/Other-1a2b3c4d.webp"));

        JSONObject newer = CosmeticCatalogTest.good();
        newer.getJSONObject("files").put("preview", CosmeticCatalogTest.file("preview/DuneNight-5e6f7a8b.webp",
                "5e6f7a8b" + "e".repeat(56), 40211));
        // a new list picture alone is not an update of the look (small stills, 2026-12-24)
        assertFalse(CosmeticStore.hasUpdate(ctx, CosmeticCatalog.parseItem(newer)));
        newer.getJSONObject("files").put("main", CosmeticCatalogTest.file("wallpaper/DuneNight-99aa88bb.webp",
                "99aa88bb" + "e".repeat(56), it.main().size));
        assertTrue(CosmeticStore.hasUpdate(ctx, CosmeticCatalog.parseItem(newer)));

        CosmeticStore.remove(ctx, it.id);
        assertFalse(CosmeticStore.isInstalled(ctx, it.id));
        assertFalse(main.exists());
    }

    @Test public void refusesItemsForANewerModule() throws Exception {
        CosmeticCatalog.Item it = CosmeticCatalog.parseItem(CosmeticCatalogTest.good().put("min_module", "99.0.0"));
        assertNotNull(it);
        try {
            CosmeticStore.download(ctx, it, null, null);
            fail();
        } catch (CosmeticStore.NeedsNewerModuleException expected) {
            // fine
        }
        assertFalse(CosmeticStore.isInstalled(ctx, it.id));
    }
}
