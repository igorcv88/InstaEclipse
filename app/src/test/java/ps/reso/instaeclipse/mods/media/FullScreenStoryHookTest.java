package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FullScreenStoryHookTest {
    @Test public void aTallScreenIsCoveredByItsHeight() {
        assertEquals(2340 / 1920f, FullScreenStoryHook.cover(1080, 1920, 1080, 2340), 0.0001f);
    }

    @Test public void portraitPlaybackRetainsBothEdges() {
        assertEquals(1f, FullScreenStoryHook.fitScale(1440, 2560, 1440, 3120), 0f);
        assertEquals(1f, FullScreenStoryHook.fitScale(1080, 1920, 1080, 2340), 0f);
        assertEquals(1.2f, FullScreenStoryHook.fitScale(900, 1600, 1080, 2160), 0.001f);
    }

    @Test public void overlayUsesTheMediaEdgeWithoutMovingAnAlreadyInsetBar() {
        assertEquals(-216, FullScreenStoryHook.toolbarOffset(2808, 3000, 24));
        assertEquals(0, FullScreenStoryHook.toolbarOffset(2808, 2700, 24));
    }

    @Test public void commentClearsFooterAndKeepsExistingGap() {
        assertEquals(-192, FullScreenStoryHook.commentOffset(2760, 2592, 24));
        assertEquals(0, FullScreenStoryHook.commentOffset(2500, 2592, 24));
    }

    @Test public void openingFadesInBlackInsteadOfGrey() {
        assertEquals(0x00000000, FullScreenStoryHook.blackened(0x000E0F15));
        assertEquals(0x80000000, FullScreenStoryHook.blackened(0x800E0F15));
        assertEquals(0xFF000000, FullScreenStoryHook.blackened(0xFF0E0F15));
    }

    @Test public void otherScreensAreLeftAlone() {
        assertEquals("already full", 1f, FullScreenStoryHook.cover(1080, 1920, 1080, 1920), 0f);
        assertEquals("on its side", 1f, FullScreenStoryHook.cover(1080, 1920, 2340, 1080), 0f);
        assertEquals("not laid out", 1f, FullScreenStoryHook.cover(0, 0, 1080, 2340), 0f);
        assertEquals("too much would be cut", 1f, FullScreenStoryHook.cover(600, 1066, 1600, 2560), 0f);
    }
}
