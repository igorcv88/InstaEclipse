package ps.reso.instaeclipse.library.core;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static ps.reso.instaeclipse.library.core.LibraryFixture.*;

public final class InlineIndexTest {
    private static List<String> keys(List<MediaLibrary.InlineKey> index) {
        List<String> keys = new ArrayList<>();
        for (MediaLibrary.InlineKey key : index) keys.add(key.messageKey + (key.fromMe ? ":me" : ":them"));
        return keys;
    }

    @Test public void listsExactlyWhatInlineCopyAnswersForTheConversation() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            library.importMedia(request("thread-1", "1").build(), source(jpeg(1)));
            library.importMedia(request("thread-1", "2").fromMe(true).build(), source(jpeg(2)));
            // Two different copies for one identity: inlineCopy answers none, so neither does the index.
            library.importMedia(request("thread-1", "3").build(), source(jpeg(3)));
            library.importMedia(request("thread-1", "3").build(), source(jpeg(4)));
            LibraryItem trashed = library.importMedia(request("thread-1", "4").build(), source(jpeg(5))).item;
            assertTrue(library.trash(trashed.uuid));
            library.importMedia(request("thread-2", "5").build(), source(jpeg(6)));
            library.importMedia(request("thread-1", "6").account(OTHER).build(), source(jpeg(7)));

            List<String> index = keys(library.inlineIndex(INSTAGRAM, ME, "thread-1", 100));
            assertEquals(2, index.size());
            assertTrue(index.contains("1:them"));
            assertTrue(index.contains("2:me"));
            for (String entry : index) {
                String[] parts = entry.split(":");
                assertNotNull(library.inlineCopy(ImportRequest.forMessage(INSTAGRAM, ME, "thread-1", parts[0],
                        parts[1].equals("me"))));
            }
            assertTrue(library.inlineIndex(INSTAGRAM, "nobody", "thread-1", 100).isEmpty());
            assertTrue(library.inlineIndex(INSTAGRAM, ME, "", 100).isEmpty());
            assertEquals(1, library.inlineIndex(INSTAGRAM, ME, "thread-1", 1).size());
        }
    }

    @Test public void aCopyLeavingTheTrashReturnsToTheIndex() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            LibraryItem item = library.importMedia(request("thread-1", "7").build(), source(jpeg(8))).item;
            assertTrue(library.trash(item.uuid));
            assertTrue(library.inlineIndex(INSTAGRAM, ME, "thread-1", 10).isEmpty());
            assertTrue(library.restoreFromTrash(item.uuid));
            assertEquals(List.of("7:them"), keys(library.inlineIndex(INSTAGRAM, ME, "thread-1", 10)));
        }
    }
}
