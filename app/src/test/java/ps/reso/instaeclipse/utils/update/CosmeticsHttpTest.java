package ps.reso.instaeclipse.utils.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/** Cosmetics come only from the cosmetics folder of the hosted source, over https. */
public class CosmeticsHttpTest {
    @After public void reset() { UpdateSource.setContentForTest(null); }

    @Test public void onlyTheCosmeticsFolderIsAllowed() {
        UpdateSource.setContentForTest("https://get.example.com/app");
        assertEquals("https://get.example.com/app/cosmetics/", CosmeticsHttp.base());
        assertTrue(CosmeticsHttp.isAllowed("https://get.example.com/app/cosmetics/catalog.json"));
        assertTrue(CosmeticsHttp.isAllowed("https://get.example.com/app/cosmetics/shader/Halo-1a2b3c4d.agsl"));
        assertFalse(CosmeticsHttp.isAllowed("http://get.example.com/app/cosmetics/catalog.json"));
        assertFalse(CosmeticsHttp.isAllowed("https://get.example.com/app/releases.json"));
        assertFalse(CosmeticsHttp.isAllowed("https://get.example.com/app/cosmetics/../releases.json"));
        assertFalse(CosmeticsHttp.isAllowed("https://get.example.com/app/cosmetics/%2e%2e/x.apk"));
        assertFalse(CosmeticsHttp.isAllowed("https://other.example.com/app/cosmetics/catalog.json"));
        assertFalse(CosmeticsHttp.isAllowed("https://get.example.com:8443/app/cosmetics/catalog.json"));
        assertFalse(CosmeticsHttp.isAllowed("https://u@get.example.com/app/cosmetics/catalog.json"));
        assertFalse(CosmeticsHttp.isAllowed("https://get.example.com/app/cosmetics/catalog.json?x=1"));
    }

    @Test public void offWithoutAHostedSource() {
        UpdateSource.setContentForTest("");
        assertFalse(CosmeticsHttp.available());
        assertFalse(CosmeticsHttp.isAllowed("https://get.example.com/app/cosmetics/catalog.json"));
    }
}
