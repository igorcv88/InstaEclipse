package ps.reso.instaeclipse.mods.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Map;

public class CloneSelfHookTest {

    private static final String COPY = "com.example.gram";

    @Test
    public void renamedAuthoritiesPointBackFromTheirOldNames() {
        Map<String, String> m = CloneSelfHook.authorityMap(COPY, Arrays.asList(
                "com.instagram.fileprovider." + COPY,
                COPY + ".baselcontext",
                COPY + ".securefileprovider",
                "com.instagram.quicksnap.seenstate." + COPY,
                "com.other.untouched"));
        assertEquals("com.instagram.fileprovider." + COPY, m.get("com.instagram.fileprovider"));
        assertEquals(COPY + ".baselcontext", m.get("com.instagram.android.baselcontext"));
        assertEquals(COPY + ".securefileprovider", m.get("com.instagram.android.securefileprovider"));
        assertEquals("com.instagram.quicksnap.seenstate." + COPY, m.get("com.instagram.quicksnap.seenstate"));
        assertEquals(4, m.size());
    }

    @Test
    public void theOfficialAppMapsNothing() {
        assertTrue(CloneSelfHook.authorityMap("com.instagram.android",
                Arrays.asList("com.instagram.android.securefileprovider", "com.instagram.fileprovider")).isEmpty());
    }

    @Test
    public void onlyTheOfficialNameBecomesTheCopy() {
        assertEquals(COPY, CloneSelfHook.mapPackage(COPY, "com.instagram.android"));
        assertEquals("com.whatsapp", CloneSelfHook.mapPackage(COPY, "com.whatsapp"));
        assertFalse(CloneSelfHook.authorityMap(COPY, Arrays.asList("." + COPY, COPY)).containsKey(""));
    }
}
