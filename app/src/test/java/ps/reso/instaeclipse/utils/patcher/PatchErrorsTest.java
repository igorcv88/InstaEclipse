package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.FileNotFoundException;
import java.io.IOException;

import ps.reso.instaeclipse.utils.patcher.PatchErrors.Cause;

/** The real reason behind an exception, not "no space" for everything. */
public class PatchErrorsTest {

    @Test public void fullStorage() {
        assertEquals(Cause.NO_SPACE, PatchErrors.of(new IOException("write failed: ENOSPC (No space left on device)")));
        assertEquals(Cause.NO_SPACE, PatchErrors.of(new RuntimeException("wrap",
                new IOException("No space left on device"))));
    }

    @Test public void outOfMemory() {
        assertEquals(Cause.NO_MEMORY, PatchErrors.of(new OutOfMemoryError("Failed to allocate")));
        assertEquals(Cause.NO_MEMORY, PatchErrors.of(new IOException("zip", new OutOfMemoryError())));
        IOException withSuppressed = new IOException("close");
        withSuppressed.addSuppressed(new OutOfMemoryError());
        assertEquals(Cause.NO_MEMORY, PatchErrors.of(withSuppressed));
    }

    @Test public void fileGone() {
        assertEquals(Cause.FILE_GONE, PatchErrors.of(new FileNotFoundException("open failed: ENOENT")));
        assertEquals(Cause.FILE_GONE, PatchErrors.of(new SecurityException("Permission Denial")));
    }

    @Test public void anythingElseIsOther() {
        assertEquals(Cause.OTHER, PatchErrors.of(new IOException("Session was abandoned")));
        assertEquals(Cause.OTHER, PatchErrors.of(new IllegalStateException()));
        assertEquals(Cause.OTHER, PatchErrors.of(null));
    }

    @Test public void handOverKeepsTheRealKind() {
        assertEquals(InstallProblem.Kind.NO_SPACE,
                InstallProblem.ofHandOver(new IOException("write failed: ENOSPC (No space left on device)")).kind);
        assertEquals(InstallProblem.Kind.NO_MEMORY, InstallProblem.ofHandOver(new OutOfMemoryError()).kind);
        InstallProblem other = InstallProblem.ofHandOver(new IllegalStateException("Session 12 is sealed"));
        assertEquals(InstallProblem.Kind.OTHER, other.kind);
        assertEquals("IllegalStateException: Session 12 is sealed", other.detail);
    }
}
