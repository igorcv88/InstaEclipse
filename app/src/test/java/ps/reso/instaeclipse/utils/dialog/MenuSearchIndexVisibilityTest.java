package ps.reso.instaeclipse.utils.dialog;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * "Reset paused features" now lives inside Fix problems (shown there only while something is
 * paused), so no page of its own is in the search index, and every indexed page stays
 * searchable whether or not something is paused.
 */
public class MenuSearchIndexVisibilityTest {

    private static List<String> sectionNames() {
        List<String> names = new ArrayList<>();
        for (Object[] sec : MenuSearchIndex.SECTIONS) names.add((String) sec[0]);
        return names;
    }

    @Test public void resetHasNoPageOfItsOwn() {
        assertFalse(sectionNames().contains("showSafetyPauseSection"));
        assertTrue(sectionNames().contains("showFixProblems"));
    }

    @Test public void everyPageStaysSearchable() {
        for (String name : sectionNames()) {
            assertTrue(name + " must stay searchable",
                    MenuSearch.sectionVisible(name, false) && MenuSearch.sectionVisible(name, true));
        }
    }
}
