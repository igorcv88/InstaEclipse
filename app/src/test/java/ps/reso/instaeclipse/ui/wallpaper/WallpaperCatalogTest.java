package ps.reso.instaeclipse.ui.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Only safe, well-formed catalog entries get through. */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class WallpaperCatalogTest {
    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static JSONObject good() throws Exception {
        return new JSONObject().put("id", "dark-01-quiet-orbit").put("name", "Quiet orbit").put("category", "dark")
                .put("file", "img/dark/dark-01-quiet-orbit.webp").put("bytes", 312345).put("sha256", SHA)
                .put("width", 1080).put("height", 2400).put("preview", "preview/dark-01-quiet-orbit.webp")
                .put("preview_bytes", 23456).put("tone", "dark").put("luma", 0.14);
    }

    private static WallpaperCatalog.Catalog parse(int version, JSONObject... entries) throws Exception {
        JSONArray w = new JSONArray();
        for (JSONObject e : entries) w.put(e);
        JSONObject root = new JSONObject().put("version", version)
                .put("categories", new JSONArray().put(new JSONObject().put("id", "dark").put("name", "Dark")))
                .put("wallpapers", w);
        return WallpaperCatalog.parse(root.toString());
    }

    private static int count(JSONObject e) throws Exception { return parse(1, e).wallpapers.size(); }

    @Test public void readsAGoodEntry() throws Exception {
        WallpaperCatalog.Catalog c = parse(1, good());
        assertEquals(1, c.categories.size());
        assertEquals(1, c.wallpapers.size());
        WallpaperCatalog.Entry e = c.wallpapers.get(0);
        assertEquals(312345, e.bytes);
        assertEquals(1080, e.width);
        assertEquals(0.14f, e.luma, 1e-4);
        assertTrue(e.isDark());
        assertNotNull(WallpaperCatalog.find(c, "dark-01-quiet-orbit"));
        assertNull(WallpaperCatalog.find(c, "nope"));
    }

    @Test public void wrongVersionGivesNothing() throws Exception {
        assertEquals(0, parse(2, good()).wallpapers.size());
    }

    @Test public void rejectsBadPaths() throws Exception {
        assertEquals(0, count(good().put("file", "../secret.webp")));
        assertEquals(0, count(good().put("file", "/abs/x.webp")));
        assertEquals(0, count(good().put("file", "img/x")));
        assertEquals(0, count(good().put("file", "https://evil.example/x.webp")));
        assertEquals(0, count(good().put("preview", "preview/../x.webp")));
        assertEquals(0, count(good().put("id", "Bad_ID")));
        assertEquals(0, count(good().put("id", "../x")));
    }

    @Test public void rejectsBadShaAndSizes() throws Exception {
        assertEquals(0, count(good().put("sha256", "abc")));
        assertEquals(0, count(good().put("sha256", SHA.replace('a', 'z'))));
        assertEquals(0, count(good().put("bytes", 0)));
        assertEquals(0, count(good().put("bytes", 4L * 1024 * 1024 + 1)));
        assertEquals(1, count(good().put("bytes", 4L * 1024 * 1024)));
        assertEquals(0, count(good().put("preview_bytes", 96 * 1024 + 1)));
        assertEquals(0, count(good().put("width", 4097)));
        assertEquals(0, count(good().put("height", 5000)));
    }

    @Test public void dropsUnknownCategoriesAndDuplicates() throws Exception {
        assertEquals(0, count(good().put("category", "neon")));
        assertEquals(1, parse(1, good(), good()).wallpapers.size());
    }

    @Test public void ownNamesAndTypes() {
        assertEquals(WallpaperStore.TYPE_IMAGE, WallpaperStore.ownType("img-1.webp"));
        assertEquals(WallpaperStore.TYPE_GIF, WallpaperStore.ownType("gif-1.gif"));
        assertEquals(WallpaperStore.TYPE_VIDEO, WallpaperStore.ownType("vid-1.mp4"));
        assertEquals(WallpaperStore.TYPE_NONE, WallpaperStore.ownType("../x.webp"));
        assertEquals(WallpaperStore.TYPE_NONE, WallpaperStore.ownType("x.png"));
    }
}
