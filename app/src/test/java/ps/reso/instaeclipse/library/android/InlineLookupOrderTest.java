package ps.reso.instaeclipse.library.android;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InlineLookupOrderTest {
    @Test public void olderPositiveOrNegativeAnswerCannotReplaceANewerQuery() {
        InlineLookupOrder<String> order = new InlineLookupOrder<>(4);
        long old = order.begin("photo", 1);
        long latest = order.begin("photo", 1);
        assertFalse(order.accepts("photo", 1, old));
        assertTrue(order.accepts("photo", 1, latest));
        assertFalse(order.canWarm("photo", 1));
        assertTrue(order.canWarm("other-photo", 1));
    }

    @Test public void aToBToARejectsBothEarlierOpensEvenWithTheSameKey() {
        InlineLookupOrder<String> order = new InlineLookupOrder<>(4);
        long first = order.begin("account-a/thread/photo", 1);
        long second = order.begin("account-b/thread/photo", 2);
        long reopened = order.begin("account-a/thread/photo", 3);
        assertFalse(order.accepts("account-a/thread/photo", 1, first));
        assertFalse(order.accepts("account-b/thread/photo", 2, second));
        assertFalse(order.canWarm("account-a/thread/another", 1));
        assertFalse(order.enter(2));
        assertTrue(order.accepts("account-a/thread/photo", 3, reopened));
    }

    @Test public void evictionCannotResurrectAWarmCopyAfterAQuery() {
        InlineLookupOrder<String> order = new InlineLookupOrder<>(1);
        long old = order.begin("photo", 1);
        order.begin("next-photo", 1);
        assertFalse(order.canWarm("photo", 1));
        assertFalse(order.accepts("photo", 1, old));
        assertTrue(order.enter(2));
        assertTrue(order.canWarm("photo", 2));
    }
}
