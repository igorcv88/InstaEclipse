package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

public class PatchedCopyTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void placeShowsFolderAndName() {
        assertEquals("Download/InstaEclipse/a.apk", PatchedCopy.place(PatchedCopy.RELATIVE_PATH, "a.apk"));
        assertEquals("a.apk", PatchedCopy.place(null, "a.apk"));
    }

    @Test
    public void bundlesAreNotCalledApks() {
        assertEquals("application/octet-stream", PatchedCopy.mimeFor("x-InstaEclipse.apks"));
        assertEquals("application/vnd.android.package-archive", PatchedCopy.mimeFor("x-InstaEclipse.apk"));
    }

    @Test
    public void bundleKeepsItsPatchedName() {
        File f = new File("instagram-460.0.0.1-lspatch-InstaEclipse.apks");
        assertEquals(f.getName(), PatchedCopy.nameFor(f, "whatever.apkm"));
    }

    @Test
    public void takenNamesGetANumber() throws IOException {
        File dir = tmp.newFolder("dl");
        assertEquals("a.apk", PatchedCopy.free(dir, "a.apk").getName());
        assertTrue(new File(dir, "a.apk").createNewFile());
        assertEquals("a (1).apk", PatchedCopy.free(dir, "a.apk").getName());
        assertTrue(new File(dir, "a (1).apk").createNewFile());
        assertEquals("a (2).apk", PatchedCopy.free(dir, "a.apk").getName());
    }

    @Test
    public void numberedKeepsTheExtension() {
        assertEquals("ig-lspatch (1).apks", PatchedCopy.numbered("ig-lspatch.apks", 1));
        assertEquals("a.b (3).apk", PatchedCopy.numbered("a.b.apk", 3));
        assertEquals("noext (2)", PatchedCopy.numbered("noext", 2));
    }
}
