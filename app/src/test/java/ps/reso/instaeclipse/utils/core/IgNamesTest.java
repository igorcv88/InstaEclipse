package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.HashSet;
import java.util.Map;

/** Each known Instagram gets its own names; any other gets none that could exist there. */
public class IgNamesTest {
    @After
    public void forget() { IgNames.select(null, 0); }

    @Test
    public void keepsTheNamesOf454() {
        IgNames.select("454.0.0.0.55", 386005100L);
        assertTrue(IgNames.known());
        assertEquals("X.01hK", IgNames.c("X.01hK"));
        assertEquals("A0J", IgNames.m("01hK.A0J()"));
        assertEquals("A0y", IgNames.m("01Fo.A0y"));
    }

    @Test
    public void translatesFor460() {
        IgNames.select("460.0.0.30.74", 386612072L);
        assertTrue(IgNames.known());
        assertEquals("X.02Kl", IgNames.c("X.01hK"));
        assertEquals("A0K", IgNames.m("01hK.A0J()"));
        assertEquals("A10", IgNames.m("01Fo.A0y"));
        assertEquals("a name that didn't change", "A0z", IgNames.m("01hK.A0z"));
    }

    @Test
    public void givesNoUsableNameForAnotherBuild() {
        IgNames.select("454.0.0.0.55", 1L);
        assertFalse(IgNames.known());
        IgNames.select("461.0.0.1.1", 386612072L);
        assertFalse(IgNames.known());
        assertFalse(IgNames.c("X.01hK").startsWith("X."));
        assertEquals("ie_unknown_A0J", IgNames.m("01hK.A0J()"));
    }

    @Test
    public void mapsNoTwoClassesToTheSameOne() {
        HashSet<String> seen = new HashSet<>();
        for (Map.Entry<String, String> e : IgNames.names460().entrySet())
            if (e.getKey().startsWith("X.")) assertTrue(e.toString(), seen.add(e.getValue()));
    }
}
