package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public class PatcherFilesTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static File write(File f, int bytes) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(new byte[bytes]);
        }
        return f;
    }

    @Test
    public void sizeCountsNestedFiles() throws IOException {
        File dir = tmp.newFolder("patcher");
        write(new File(dir, "a.apk"), 100);
        write(new File(dir, "parts/base.apk"), 50);
        write(new File(dir, "parts/deep/split.apk"), 25);
        assertEquals(175, PatcherFiles.sizeOf(dir));
        assertEquals(0, PatcherFiles.sizeOf(new File(dir, "missing")));
    }

    @Test
    public void clearDeletesEverythingAndReportsFreedBytes() throws IOException {
        File dir = tmp.newFolder("patcher");
        write(new File(dir, "a.apk"), 100);
        write(new File(dir, "parts/base.apk"), 50);
        assertEquals(150, PatcherFiles.deleteInside(dir, null));
        assertTrue(dir.isDirectory());
        assertEquals(0, PatcherFiles.sizeOf(dir));
        assertFalse(new File(dir, "parts").exists());
    }

    @Test
    public void clearKeepsTheFileAskedFor() throws IOException {
        File dir = tmp.newFolder("patched");
        File keep = write(new File(dir, "keep.apks"), 70);
        write(new File(dir, "old.apk"), 30);
        assertEquals(30, PatcherFiles.deleteInside(dir, keep));
        assertTrue(keep.isFile());
        assertEquals(70, PatcherFiles.sizeOf(dir));
    }

    @Test
    public void emptyOrMissingFolderFreesNothing() {
        assertEquals(0, PatcherFiles.deleteInside(new File(tmp.getRoot(), "nope"), null));
    }
}
