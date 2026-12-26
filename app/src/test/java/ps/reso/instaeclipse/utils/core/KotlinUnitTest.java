package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertNull;

import org.junit.Test;

public class KotlinUnitTest {

    /** 454 renames kotlin.Unit: throwing here let an Instant go out before it was approved. */
    @Test public void renamedUnitIsNullInsteadOfAnException() {
        ClassLoader renamed = new ClassLoader(null) {
            @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                throw new ClassNotFoundException(name);
            }
        };
        assertNull(KotlinUnit.orNull(renamed));
    }
}
