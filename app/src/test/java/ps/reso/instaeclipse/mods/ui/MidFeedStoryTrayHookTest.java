package ps.reso.instaeclipse.mods.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Test;

/** Only methods whose call can be dropped (void, the known shape) may be blocked. */
public class MidFeedStoryTrayHookTest {
    @SuppressWarnings("unused")
    static class Helper {
        void show(View page, View tray, String reason, int position) {}
        boolean asks(View page, View tray, String reason, int position) { return true; }
        void other(View page, String reason) {}
        public void run() {}
    }

    static class Task implements Runnable {
        @Override public void run() {}
    }

    @Test public void onlyTheShowMethod() throws Exception {
        Class<?>[] shape = {View.class, View.class, String.class, int.class};
        assertTrue(MidFeedStoryTrayHook.isShow(Helper.class.getDeclaredMethod("show", shape)));
        assertFalse(MidFeedStoryTrayHook.isShow(Helper.class.getDeclaredMethod("asks", shape)));
        assertFalse(MidFeedStoryTrayHook.isShow(Helper.class.getDeclaredMethod("other", View.class, String.class)));
    }

    @Test public void onlyThePostedTask() throws Exception {
        assertTrue(MidFeedStoryTrayHook.isReturn(Task.class.getDeclaredMethod("run")));
        assertFalse(MidFeedStoryTrayHook.isReturn(Helper.class.getDeclaredMethod("run")));
    }
}
