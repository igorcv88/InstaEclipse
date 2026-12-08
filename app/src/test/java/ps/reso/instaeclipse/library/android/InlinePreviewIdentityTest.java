package ps.reso.instaeclipse.library.android;

import org.junit.Test;

import ps.reso.instaeclipse.library.core.ImportRequest;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InlinePreviewIdentityTest {
    private static InlineCopyCache.Preview copy(String account, String part, boolean own, String revision) {
        var selection = ImportRequest.forMessage("com.instagram.android", account, "20", part, own);
        return new InlineCopyCache.Preview(new InlineCopyCache.Key(selection), null, revision, false);
    }

    @Test public void providerResponseMustConfirmTheDisplayedRevision() {
        var cached = copy("10", "30", true, "old");
        assertFalse(copy("10", "30", true, "new").matches(cached));
        assertTrue(copy("10", "30", true, "old").matches(cached));
        assertFalse(cached.matches(null));
    }

    @Test public void equalContentCannotConfirmAnotherAccountMessagePartOrDirection() {
        var cached = copy("10", "30:0", true, "same");
        assertFalse(copy("11", "30:0", true, "same").matches(cached));
        assertFalse(copy("10", "31:0", true, "same").matches(cached));
        assertFalse(copy("10", "30:1", true, "same").matches(cached));
        assertFalse(copy("10", "30:0", false, "same").matches(cached));
    }
}
