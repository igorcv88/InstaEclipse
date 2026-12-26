package ps.reso.instaeclipse.mods.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ReelResumeStoreTest {

    @Test
    public void keepsPositionsAndForgetsShortOnes() {
        ReelResumeStore s = new ReelResumeStore(4);
        s.save("a", 5000);
        assertEquals(5000, s.get("a"));
        assertEquals(5000, s.get("a")); // kept for the second prepare
        s.save("a", 200);
        assertEquals(-1, s.get("a"));
        assertEquals(-1, s.get(null));
        s.save(null, 4000);
        assertEquals(0, s.size());
    }

    @Test
    public void dropsTheOldestPastCapacity() {
        ReelResumeStore s = new ReelResumeStore(2);
        s.save("a", 2000);
        s.save("b", 2000);
        s.save("c", 2000);
        assertEquals(-1, s.get("a"));
        assertEquals(2, s.size());
    }
}
