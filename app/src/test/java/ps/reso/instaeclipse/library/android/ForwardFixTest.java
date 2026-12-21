package ps.reso.instaeclipse.library.android;

import org.junit.Test;
import static org.junit.Assert.*;
import ps.reso.instaeclipse.utils.ghost.HistoryBody;

public class ForwardFixTest {
    @Test public void conventionalCopyIsNotLostBecauseOfTileLayout() {
        assertEquals(PreviewRoute.COPY, PreviewRoute.choose(true, true, false));
        // A kept copy of a once/twice item is exactly what the row must show.
        assertEquals(PreviewRoute.COPY, PreviewRoute.choose(true, true, true));
        assertEquals(PreviewRoute.ABSENT, PreviewRoute.choose(true, false, false));
        assertEquals(PreviewRoute.STALE, PreviewRoute.choose(false, true, false));
        assertEquals(PreviewRoute.STALE, PreviewRoute.choose(false, false, false));
    }

    @Test public void expiringRowsRespectOwnershipInBothRenderers() {
        assertEquals(PreviewRoute.COPY, PreviewRoute.choose(true, true, false, false));
        // Received view-once and view-twice copies render inline, the same as sent ones.
        assertEquals(PreviewRoute.COPY, PreviewRoute.choose(true, true, true, false));
        assertEquals(PreviewRoute.COPY, PreviewRoute.choose(true, true, true, true));
        assertEquals(PreviewRoute.STALE, PreviewRoute.choose(false, true, true, true));
        assertEquals(PreviewRoute.ABSENT, PreviewRoute.choose(true, false, true, true));
        assertEquals("[Shared Reel]", HistoryBody.describe("xma_clips_share", null));
        assertEquals("[Shared post]", HistoryBody.describe("xma_media_share", null));
    }

    @Test public void metadataNeverBecomesBody() {
        for (String body : new String[]{"A","OK","😀"}) assertEquals(body, HistoryBody.describe("text",body));
        for (String type : new String[]{"raven_media","visual_media","media_share","clip","media"}) {
            String result = HistoryBody.describe(type, "opaque");
            assertNotNull(result);
            assertFalse(result.contains("opaque"));
        }
        // An unrecognized type still gets a row (and its tag), never the raw payload.
        for (String type : new String[]{"unknown", "voice_media", "animated_media", "xma_story_share", "placeholder"}) {
            String result = HistoryBody.describe(type, "opaque");
            assertNotNull(type, result);
            assertFalse(type, result.contains("opaque"));
        }
        assertEquals("[Message unavailable]", HistoryBody.describe(HistoryBody.UNAVAILABLE, null));
        assertNull(HistoryBody.describe(null, "opaque"));
        assertNull(HistoryBody.describe("text",null));
    }
}
