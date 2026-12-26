package ps.reso.instaeclipse.utils.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/** Wallpapers come only from the wallpapers folder of the hosted source, over https. */
public class WallpapersHttpTest {
    @After public void reset() { UpdateSource.setContentForTest(null); }

    @Test public void onlyTheWallpapersFolderIsAllowed() {
        UpdateSource.setContentForTest("https://get.example.com/app");
        assertEquals("https://get.example.com/app/wallpapers/", WallpapersHttp.base());
        assertTrue(WallpapersHttp.isAllowed("https://get.example.com/app/wallpapers/catalog.json"));
        assertTrue(WallpapersHttp.isAllowed("https://get.example.com/app/wallpapers/img/dark/a.webp"));
        assertFalse(WallpapersHttp.isAllowed("https://get.example.com/app/fonts/catalog.json"));
        assertFalse(WallpapersHttp.isAllowed("http://get.example.com/app/wallpapers/catalog.json"));
        assertFalse(WallpapersHttp.isAllowed("https://get.example.com/app/wallpapers/../releases.json"));
        assertFalse(WallpapersHttp.isAllowed("https://get.example.com/app/wallpapers/%2e%2e/x.apk"));
        assertFalse(WallpapersHttp.isAllowed("https://other.example.com/app/wallpapers/catalog.json"));
        assertFalse(WallpapersHttp.isAllowed("https://get.example.com/app/wallpapers/catalog.json?x=1"));
    }

    @Test public void offWithoutAHostedSource() {
        UpdateSource.setContentForTest("");
        assertFalse(WallpapersHttp.available());
        assertFalse(WallpapersHttp.isAllowed("https://get.example.com/app/wallpapers/catalog.json"));
    }
}
