package ps.reso.instaeclipse.ui.cosmetics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import ps.reso.instaeclipse.ui.seekbar.SceneShadersAccess;

/** Hosted character packs: the table, what stays built in, and the pack files in tools/cosmetics-repo. */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 34)
public class CharacterPacksTest {

    private static final int[] BUILT_IN = {1, 2, 9, 17, 21, 22, 23, 24, 25, 26, 27};

    @Test
    public void studioListsHostedOnlyWhenHereOrInUse() {
        org.junit.Assert.assertTrue(CharacterPacks.listed(true, false));
        org.junit.Assert.assertTrue(CharacterPacks.listed(false, true));     // a design someone uses keeps its card
        org.junit.Assert.assertFalse(CharacterPacks.listed(false, false));   // the rest wait behind Get more
    }

    @Test
    public void builtInCharactersKeepTheirPrograms() {
        for (int st : BUILT_IN) {
            assertNull("built in " + st, CharacterPacks.id(st));
            assertNotNull("ring " + st, SceneShadersAccess.ring(st));
            assertNotNull("small " + st, SceneShadersAccess.ringSmall(st));
            assertNotNull("chat " + st, SceneShadersAccess.chat(st));
        }
    }

    @Test
    public void hostedCharactersHaveNoBuiltInProgramAndAPack() throws Exception {
        Set<String> ids = new HashSet<>();
        File items = items();
        int hosted = 0;
        for (int st = 1; st <= 45; st++) {
            String id = CharacterPacks.id(st);
            if (id == null) continue;
            hosted++;
            assertTrue(id, id.matches("^[A-Za-z0-9]{1,48}$"));
            assertTrue("unique " + id, ids.add(id));
            assertEquals(st, CharacterPacks.style(id));
            assertNull("ring " + st, SceneShadersAccess.ring(st));
            assertNull("small " + st, SceneShadersAccess.ringSmall(st));
            assertNull("chat " + st, SceneShadersAccess.chat(st));

            File folder = new File(items, id);
            JSONObject meta = new JSONObject(new String(java.nio.file.Files.readAllBytes(new File(folder, "item.json").toPath()),
                    StandardCharsets.UTF_8));
            assertEquals(id, meta.getString("id"));
            assertEquals(CosmeticCatalog.PACK, meta.getString("kind"));
            Map<String, String> parts = new HashMap<>();
            try (ZipFile z = new ZipFile(new File(folder, "main.zip"))) {
                for (java.util.Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                    ZipEntry ze = e.nextElement();
                    parts.put(ze.getName(), new String(z.getInputStream(ze).readAllBytes(), StandardCharsets.US_ASCII));
                }
            }
            for (String place : new String[]{Cosmetics.P_RING, Cosmetics.P_RING_SMALL, Cosmetics.P_CHAT}) {
                String src = parts.get(place + ".agsl");
                assertNotNull(id + " " + place, src);
                assertNull(id + " " + place, CosmeticShader.check(src, place, null));
            }
        }
        assertEquals(25, hosted);
    }

    private static File items() {
        for (String p : new String[]{"../tools/cosmetics-repo/items", "tools/cosmetics-repo/items"}) {
            File f = new File(p);
            if (f.isDirectory()) return f;
        }
        throw new AssertionError("tools/cosmetics-repo/items not found");
    }
}
