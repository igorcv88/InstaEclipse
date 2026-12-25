package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NotesTrayLambdaTest {

    static class Merged { int $t; Object A00; }

    static class Own { int A00; Object A01; }

    @Test public void onlyALambdaClassOfItsOwnMayBeSkipped() {
        assertTrue(HideNotesTrayHook.sharedLambda(Merged.class));
        assertFalse(HideNotesTrayHook.sharedLambda(Own.class));
    }
}
