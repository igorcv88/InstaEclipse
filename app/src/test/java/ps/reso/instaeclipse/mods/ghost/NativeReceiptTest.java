package ps.reso.instaeclipse.mods.ghost;

import org.junit.Test;
import static org.junit.Assert.*;

public class NativeReceiptTest {
    @Test public void nativeModePassesEveryVisualGuardWithoutReleasingOtherTraffic() {
        for (String tail : new String[]{"visual_threads/1/item_seen/", "visual_threads/1/seen/",
                "visual_threads/1/item_replayed/", "threads/1/item_replayed/"}) {
            String path = "/api/v1/direct_v2/" + tail;
            assertTrue(ViewOnceReadPolicy.nativeReceipt(path, true));
            assertFalse(ViewOnceReadPolicy.nativeReceipt(path, false));
        }
        assertFalse(ViewOnceReadPolicy.blocksPath("/api/v1/direct_v2/threads/1/item_seen/"));
        assertFalse(ViewOnceReadPolicy.nativeReceipt(null, true));
    }
}
