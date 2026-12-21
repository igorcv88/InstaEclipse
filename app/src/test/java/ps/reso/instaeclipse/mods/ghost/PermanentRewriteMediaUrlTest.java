package ps.reso.instaeclipse.mods.ghost;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;

import org.junit.Test;

public class PermanentRewriteMediaUrlTest {
    static final class ImageCandidate { final String url; ImageCandidate(String url) { this.url = url; } }
    static final class Versions { final List<ImageCandidate> candidates; Versions(List<ImageCandidate> c) { candidates = c; } }
    static final class Media { final String id = "123456789"; final Versions versions; Media(Versions v) { versions = v; } }
    static final class Visual { final String viewMode = "once"; final Media media; Visual(Media m) { media = m; } }

    private static boolean walk(Object root) {
        return GhostPermanentViewHook.carriesMediaUrl(root, 0,
                Collections.newSetFromMap(new IdentityHashMap<>()), new int[]{0});
    }

    @Test public void receivedItemWithVersionsCarriesAUrl() {
        assertTrue(walk(new Visual(new Media(new Versions(List.of(new ImageCandidate("https://cdn.example/a.jpg")))))));
    }

    @Test public void ownSentItemWithoutVersionsHasNoUrl() {
        assertFalse(walk(new Visual(new Media(null))));
        assertFalse(walk(new Visual(new Media(new Versions(List.of())))));
        assertFalse(walk(new Visual(null)));
    }
}
