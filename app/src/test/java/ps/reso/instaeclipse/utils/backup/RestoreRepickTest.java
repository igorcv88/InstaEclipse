package ps.reso.instaeclipse.utils.backup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/** Robolectric only for org.json (wallpaper choices). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RestoreRepickTest {

    private static final String OWN_A = "{\"k\":4,\"id\":\"own_a.webp\"}";
    private static final String OWN_B = "{\"k\":4,\"id\":\"own_b.mp4\"}";
    private static final String LIVE = "{\"k\":1,\"id\":\"aurora\"}";

    /** Files present: font/emoji/picture flags and the own wallpaper names. */
    private static RestoreRepick.Files files(boolean font, boolean emoji, boolean picture, String... own) {
        Set<String> owns = new HashSet<>(Arrays.asList(own));
        return new RestoreRepick.Files() {
            @Override public boolean font() { return font; }
            @Override public boolean emoji() { return emoji; }
            @Override public boolean ownWallpaper(String name) { return owns.contains(name); }
            @Override public boolean picture() { return picture; }
        };
    }

    private static Map<String, Object> allOn() {
        Map<String, Object> m = new HashMap<>();
        m.put("customFontEnabled", true);
        m.put("customEmojiEnabled", true);
        m.put("chatWallpaper", OWN_A);
        m.put("characterPicture", 1734000000);
        return m;
    }

    @Test public void everyChoiceWithoutItsFileIsNamedInMenuOrder() {
        assertEquals(Arrays.asList(RestoreRepick.Item.FONT, RestoreRepick.Item.EMOJI,
                        RestoreRepick.Item.WALLPAPER, RestoreRepick.Item.PICTURE),
                RestoreRepick.missing(allOn(), files(false, false, false)));
    }

    @Test public void nothingWhenTheFilesAreHere() {
        assertTrue(RestoreRepick.missing(allOn(), files(true, true, true, "own_a.webp")).isEmpty());
    }

    @Test public void switchedOffOrUnsetChoicesNeedNoFile() {
        Map<String, Object> m = new HashMap<>();
        m.put("customFontEnabled", false);
        m.put("customEmojiEnabled", false);
        m.put("chatWallpaper", LIVE);
        m.put("chatWallpaperLight", "");
        m.put("characterPicture", 0);
        m.put("isGhostSeen", true);
        assertTrue(RestoreRepick.missing(m, files(false, false, false)).isEmpty());
        assertTrue(RestoreRepick.missing(Collections.emptyMap(), files(false, false, false)).isEmpty());
    }

    @Test public void onlyTheMissingOnesAreNamed() {
        List<RestoreRepick.Item> out = RestoreRepick.missing(allOn(), files(true, false, true, "own_a.webp"));
        assertEquals(Collections.singletonList(RestoreRepick.Item.EMOJI), out);
    }

    @Test public void ownWallpapersAreFoundInLightAndPerChatChoices() {
        Map<String, Object> m = new HashMap<>();
        m.put("chatWallpaper", LIVE);
        m.put("chatWallpaperLight", OWN_A);
        m.put("chatWallpaperChats", "{\"123\":{\"d\":" + quoted(OWN_B) + ",\"l\":" + quoted(LIVE) + "},\"456\":{}}");
        assertEquals(new HashSet<>(Arrays.asList("own_a.webp", "own_b.mp4")), RestoreRepick.ownWallpapers(m));
        // one per-chat own file missing is enough
        assertEquals(Collections.singletonList(RestoreRepick.Item.WALLPAPER),
                RestoreRepick.missing(m, files(true, true, true, "own_a.webp")));
        assertTrue(RestoreRepick.missing(m, files(true, true, true, "own_a.webp", "own_b.mp4")).isEmpty());
    }

    @Test public void brokenWallpaperTextIsIgnored() {
        Map<String, Object> m = new HashMap<>();
        m.put("chatWallpaper", "{not json");
        m.put("chatWallpaperChats", "[1,2]");
        m.put("chatWallpaperLight", 5);
        assertTrue(RestoreRepick.ownWallpapers(m).isEmpty());
    }

    @Test public void worksOnARealBackupFile() {
        Map<String, Object> restored = SettingsRestore.parse("{\"version\":1,\"settings\":{"
                + "\"customFontEnabled\":true,\"customFontPath\":\"/data/x.ttf\",\"customEmojiEnabled\":false,"
                + "\"chatWallpaper\":" + quoted(OWN_A) + ",\"characterPicture\":0}}");
        assertEquals(Arrays.asList(RestoreRepick.Item.FONT, RestoreRepick.Item.WALLPAPER),
                RestoreRepick.missing(restored, files(false, false, false)));
    }

    private static String quoted(String json) {
        return "\"" + json.replace("\"", "\\\"") + "\"";
    }
}
