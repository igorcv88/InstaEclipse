package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class FontCatalogTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static String entry(String id, String kind, long bytes) {
        return "{\"id\":\"" + id + "\",\"kind\":\"" + kind + "\",\"file\":\"" + kind + "/" + id
                + ".ttf\",\"sha256\":\"" + SHA + "\",\"bytes\":" + bytes + "}";
    }

    @Test
    public void acceptsUpTo64MbAndDropsLarger() throws Exception {
        long mb = 1024L * 1024;
        String json = "{\"version\":1,\"emoji\":["
                + entry("e35", "emoji", 35 * mb) + ","
                + entry("e64", "emoji", 64 * mb) + ","
                + entry("e65", "emoji", 64 * mb + 1) + "],\"text\":["
                + entry("t1", "text", 200_000) + ","
                + entry("t0", "text", 0) + ","
                + entry("tbig", "text", 100 * mb) + "]}";
        FontCatalog.Catalog c = FontCatalog.parse(json);
        assertEquals(2, c.emoji.size());
        assertEquals("e35", c.emoji.get(0).id);
        assertEquals("e64", c.emoji.get(1).id);
        assertEquals(1, c.text.size());
        assertEquals("t1", c.text.get(0).id);
        assertEquals(64 * mb, FontCatalog.FILE_MAX);
    }

    @Test
    public void largeNoteStartsAbove20Mb() {
        assertEquals(20L * 1024 * 1024, FontCatalog.LARGE_BYTES);
    }

    @Test
    public void wrongVersionGivesEmptyCatalog() throws Exception {
        FontCatalog.Catalog c = FontCatalog.parse("{\"version\":2,\"emoji\":[" + entry("e", "emoji", 10) + "]}");
        assertEquals(0, c.emoji.size());
    }
}
