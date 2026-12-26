package ps.reso.instaeclipse.utils.ipc;

import android.os.Bundle;
import android.os.Parcel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Robolectric for Bundle and Parcel. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PrefBatchTest {

    private static Map<String, Object> sample() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("isGhostSeen", true);
        m.put("forceReelQuality", 1080);
        m.put("startupTab", "FEED");
        m.put("ringSpeed_7", 150);
        return m;
    }

    @Test public void smallSetIsOneBroadcastInOrder() {
        List<Map<String, Object>> parts = PrefBatch.chunks(sample());
        assertEquals(1, parts.size());
        assertEquals(new ArrayList<>(sample().keySet()), new ArrayList<>(parts.get(0).keySet()));
    }

    @Test public void bigSetIsSplitWithNothingLostOrDoubled() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < 400; i++) m.put("key" + i, i % 3 == 0 ? (Object) true : i % 3 == 1 ? (Object) i : "v" + i);
        m.put("spoofAvatar", new String(new char[90 * 1024]).replace('\0', 'A'));
        List<Map<String, Object>> parts = PrefBatch.chunks(m, 64 * 1024);
        assertTrue(parts.size() > 1);
        Map<String, Object> joined = new LinkedHashMap<>();
        for (Map<String, Object> p : parts) {
            int size = 0;
            for (Map.Entry<String, Object> e : p.entrySet()) {
                assertNull("doubled " + e.getKey(), joined.put(e.getKey(), e.getValue()));
                size += PrefBatch.sizeOf(e.getKey(), e.getValue());
            }
            // only an entry too big on its own may go over, and then alone
            assertTrue(size <= 64 * 1024 || p.size() == 1);
        }
        assertEquals(m, joined);
    }

    @Test public void defaultPartsStayFarBelowTheBinderLimit() {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < 60; i++) m.put("text" + i, new String(new char[16 * 1024]).replace('\0', 'x'));
        for (Map<String, Object> part : PrefBatch.chunks(m)) {
            Parcel p = Parcel.obtain();
            try {
                p.writeBundle(PrefBatch.pack(part));
                assertTrue("parcel " + p.dataSize(), p.dataSize() < 400 * 1024);
            } finally {
                p.recycle();
            }
        }
    }

    @Test public void otherValueTypesAreLeftOut() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("a", 1L);
        m.put("b", null);
        m.put("c", 2.5);
        m.put("isGhostSeen", false);
        List<Map<String, Object>> parts = PrefBatch.chunks(m);
        assertEquals(1, parts.size());
        assertEquals(Arrays.asList("isGhostSeen"), new ArrayList<>(parts.get(0).keySet()));
        assertTrue(PrefBatch.chunks(new LinkedHashMap<>()).isEmpty());
    }

    @Test public void packThenUnpackGivesTheSameSettings() {
        Bundle b = PrefBatch.pack(sample());
        // through a parcel, as the broadcast carries it
        Parcel p = Parcel.obtain();
        Bundle back;
        try {
            p.writeBundle(b);
            p.setDataPosition(0);
            back = p.readBundle(getClass().getClassLoader());
        } finally {
            p.recycle();
        }
        assertEquals(sample(), PrefBatch.unpack(back));
    }

    @Test public void unpackKeepsOnlyWhatASingleUpdateWouldAccept() {
        Bundle b = new Bundle();
        b.putBoolean("isGhostSeen", true);
        b.putString("isAdBlockEnabled", "yes");        // wrong type
        b.putBoolean("synthetic_unknown", true);        // unknown key
        b.putLong("forceReelQuality", 1080L);           // wrong type
        b.putInt("ringSpeed_x", 100);                   // not a design number
        b.putInt("ringSpeed_3", 5000);                  // out of range
        Map<String, Object> out = PrefBatch.unpack(b);
        assertEquals(1, out.size());
        assertEquals(Boolean.TRUE, out.get("isGhostSeen"));
        assertTrue(PrefBatch.unpack(null).isEmpty());
    }
}
