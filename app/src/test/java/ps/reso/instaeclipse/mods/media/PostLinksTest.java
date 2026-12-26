package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PostLinksTest {

    @Test
    public void shortcodeFromPk() {
        // 2^6 + 1 = 65 -> "BB"; owner suffix is ignored
        assertEquals("BB", PostLinks.shortcode("65"));
        assertEquals("BB", PostLinks.shortcode("65_12345"));
        assertEquals("", PostLinks.shortcode("abc"));
        assertEquals("", PostLinks.shortcode(null));
        assertEquals("", PostLinks.shortcode("0"));
    }

    @Test
    public void permalinks() {
        assertEquals("https://www.instagram.com/p/ABC/", PostLinks.permalink("ABC", "feed", null, false));
        assertEquals("https://www.instagram.com/reel/ABC/", PostLinks.permalink("ABC", "clips", null, false));
        assertEquals("https://www.instagram.com/reel/ABC/", PostLinks.permalink(" ABC ", null, null, true));
        assertEquals("https://www.instagram.com/p/BB/", PostLinks.permalink(null, null, "65_1", false));
        assertNull(PostLinks.permalink("", null, null, false));
    }
}
