package ps.reso.instaeclipse.mods.media;

import org.junit.Test;

import static org.junit.Assert.*;

public class StoryBindingTest {
    private static final class Holder {
        public Object current = new String("item");
    }

    @Test public void oldClickCannotResolveAnEqualReplacementOrClearedHolder() throws Exception {
        Holder holder = new Holder();
        var field = Holder.class.getDeclaredField("current");
        field.setAccessible(true);
        Object first = holder.current;
        var binding = new InlineDownloadButtons.StoryBinding(holder, field, first);
        assertSame(first, binding.resolve());
        holder.current = new String("item");
        assertNull(binding.resolve());
        var replacement = new InlineDownloadButtons.StoryBinding(holder, field, holder.current);
        assertSame(holder.current, replacement.resolve());
        replacement.holder.clear();
        assertNull(replacement.resolve());
    }
}
