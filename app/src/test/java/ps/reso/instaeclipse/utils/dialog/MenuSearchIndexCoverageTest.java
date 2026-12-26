package ps.reso.instaeclipse.utils.dialog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

import ps.reso.instaeclipse.R;

/**
 * The in-Instagram menu search only listed flagSwitch rows, so the switches and buttons a page
 * builds by hand (Distraction-free, Lock and hidden chats, Call blocker, Location, Custom theme,
 * Reels quality, Developer options, Backup and restore) were missing. Each must be in the index
 * under the page that shows it, and a search in English or in German must find it through its
 * translated label.
 */
public class MenuSearchIndexCoverageTest {

    /** Rows the menu builds without flagSwitch: {section, flag or R.string name}. */
    private static final String[][] REQUIRED = {
            {"showDistractionOptions", "disableStories"},
            {"showDistractionOptions", "isExtremeMode"},
            {"showLockOptions", "lockWholeApp"},
            {"showLockOptions", "lockDirectMessages"},
            {"showLockOptions", "@ig_dialog_misc_lock_dms_set"},
            {"showLockOptions", "hideSpecificChats"},
            {"showLockOptions", "@ig_hide_chats_manage"},
            {"showMessagesOptions", "@ig_call_block_title"},
            {"showLocationOptions", "spoofLocation"},
            {"showLocationOptions", "@ig_dialog_location_pick"},
            {"showThemeOptions", "customThemeEnabled"},
            {"showThemeOptions", "@theme_customize"},
            {"showReelsOptions", "forceReelQuality"},
            {"showDevOptions", "isDevEnabled"},
            {"showDevOptions", "@ig_dialog_dev_import"},
            {"showBackupRestoreOptions", "@ig_dialog_backup_settings"},
            {"showBackupRestoreOptions", "@ig_dialog_restore_settings"},
            // 0.8.3 switches kept as "older switch" rows (legacySwitch), missed until 1.0.0
            {"showMessagesOptions", "hideChatCallButtons"},
            {"showFeedOptions", "hideFeedSaveButton"},
            {"showFeedOptions", "hideFeedRepostButton"},
            {"showProfilesOptions", "disableHighlights"},
    };

    private static Map<Integer, String> stringNames() throws Exception {
        Map<Integer, String> names = new HashMap<>();
        for (Field f : R.string.class.getFields()) names.put(f.getInt(null), f.getName());
        return names;
    }

    private static Object[] row(String section, String key, Map<Integer, String> names) {
        for (Object[] r : MenuSearchIndex.ROWS) {
            if (!section.equals(r[2])) continue;
            if (key.startsWith("@") ? key.substring(1).equals(names.get((Integer) r[0])) : key.equals(r[1])) return r;
        }
        return null;
    }

    @Test public void handBuiltRowsAreIndexedUnderTheirPage() throws Exception {
        Map<Integer, String> names = stringNames();
        for (String[] req : REQUIRED) {
            assertNotNull(req[1] + " missing from " + req[0], row(req[0], req[1], names));
        }
    }

    @Test public void rowsThatOpenSomethingHaveNoSwitchState() throws Exception {
        Map<Integer, String> names = stringNames();
        assertEquals("", row("showMessagesOptions", "@ig_call_block_title", names)[1]);
        assertEquals("", row("showBackupRestoreOptions", "@ig_dialog_backup_settings", names)[1]);
    }

    /** All {@code <string>} values of one res/values* folder, by name. */
    private static Map<String, String> strings(String folder) throws Exception {
        File dir = new File("src/main/res/" + folder);
        if (!dir.exists()) dir = new File("app/" + dir.getPath());
        Map<String, String> out = new HashMap<>();
        Pattern p = Pattern.compile("<string name=\"(\\w+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);
        File[] files = dir.listFiles((d, n) -> n.startsWith("strings") && n.endsWith(".xml"));
        assertNotNull(folder + " not found", files);
        for (File f : files) {
            Matcher m = p.matcher(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            while (m.find()) out.put(m.group(1), m.group(2).replace("\\'", "'"));
        }
        return out;
    }

    /** Runs the menu search over the index rows with labels from {@code folder}; returns hit keys. */
    private static List<String> search(String query, String folder) throws Exception {
        Map<Integer, String> names = stringNames();
        Map<String, String> local = strings(folder), english = strings("values");
        List<String> labels = new ArrayList<>(), sections = new ArrayList<>(), en = new ArrayList<>(), keys = new ArrayList<>();
        for (Object[] r : MenuSearchIndex.ROWS) {
            int res = (Integer) r[0];
            if (res == 0) continue; // Extras labels come from ExtrasFeatures at runtime
            String name = names.get(res);
            labels.add(local.getOrDefault(name, english.getOrDefault(name, "")));
            en.add(english.getOrDefault(name, ""));
            sections.add("");
            keys.add(r[2] + "/" + (((String) r[1]).isEmpty() ? "@" + name : r[1]));
        }
        List<String> hits = new ArrayList<>();
        for (int i : MenuSearch.search(query, labels, sections, en)) hits.add(keys.get(i));
        return hits;
    }

    @Test public void searchFindsThemInEnglish() throws Exception {
        assertTrue(search("disable stories", "values").contains("showDistractionOptions/disableStories"));
        assertTrue(search("lock whole", "values").contains("showLockOptions/lockWholeApp"));
        assertTrue(search("incoming calls", "values").contains("showMessagesOptions/@ig_call_block_title"));
        assertTrue(search("hide specific chats", "values").contains("showLockOptions/hideSpecificChats"));
        assertTrue(search("spoof gps", "values").contains("showLocationOptions/spoofLocation"));
        assertTrue(search("custom theme", "values").contains("showThemeOptions/customThemeEnabled"));
        assertTrue(search("reels quality", "values").contains("showReelsOptions/forceReelQuality"));
        assertTrue(search("developer mode", "values").contains("showDevOptions/isDevEnabled"));
        assertTrue(search("backup settings", "values").contains("showBackupRestoreOptions/@ig_dialog_backup_settings"));
        assertTrue(search("highlights", "values").contains("showProfilesOptions/disableHighlights"));
        assertTrue(search("hide save", "values").contains("showFeedOptions/hideFeedSaveButton"));
    }

    @Test public void searchFindsThemByTheTranslatedLabel() throws Exception {
        assertTrue(search("stories deaktivieren", "values-de").contains("showDistractionOptions/disableStories"));
        assertTrue(search("anrufe", "values-de").contains("showMessagesOptions/@ig_call_block_title"));
        assertTrue(search("gesamte app", "values-de").contains("showLockOptions/lockWholeApp"));
        assertTrue(search("standort", "values-de").contains("showLocationOptions/spoofLocation"));
        assertTrue(search("design aktivieren", "values-de").contains("showThemeOptions/customThemeEnabled"));
        assertTrue(search("reels qualitat", "values-de").contains("showReelsOptions/forceReelQuality"));
        assertTrue(search("entwicklermodus", "values-de").contains("showDevOptions/isDevEnabled"));
        assertTrue(search("einstellungen sichern", "values-de").contains("showBackupRestoreOptions/@ig_dialog_backup_settings"));
        assertTrue(search("alterer schalter", "values-de").contains("showProfilesOptions/disableHighlights"));
        assertTrue(search("مفتاح قديم", "values-ar").contains("showMessagesOptions/hideChatCallButtons"));
        // the English name works in any language
        assertTrue(search("older switch", "values-ar").contains("showProfilesOptions/disableHighlights"));
    }

    /**
     * Switches that are not on a menu page but inside a small dialog a page row opens; that row
     * is found instead. Everything else must be searchable.
     */
    private static boolean inSubDialog(String flag) {
        return flag.startsWith("quickToggle"); // Ghost mode > Customize quick toggle
    }

    private static String source(String path) throws Exception {
        File f = new File("src/main/java/" + path);
        if (!f.exists()) f = new File("app/" + f.getPath());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * Every switch the in-Instagram menu builds for a saved setting is in the search index, however
     * the row is made: any DialogUtils method returning a ToggleRow counts, so a new kind of switch
     * row (as the "older switch" rows were) fails here until the generator lists it. Run
     * tools/menu/gen_menu_index.py after adding rows.
     */
    @Test public void everyMenuSwitchIsSearchable() throws Exception {
        String s = source("ps/reso/instaeclipse/utils/dialog/DialogUtils.java");
        java.util.Set<String> flags = new java.util.HashSet<>();
        Matcher fm = Pattern.compile("public static volatile boolean (\\w+)")
                .matcher(source("ps/reso/instaeclipse/utils/feature/FeatureFlags.java"));
        while (fm.find()) flags.add(fm.group(1));
        java.util.Set<String> helpers = new java.util.HashSet<>();
        Matcher hm = Pattern.compile("static ToggleRow (\\w+)\\(").matcher(s);
        while (hm.find()) helpers.add(hm.group(1));
        assertTrue("no switch helpers found, DialogUtils changed", helpers.contains("createSwitch"));
        java.util.Set<String> indexed = new java.util.HashSet<>();
        for (Object[] r : MenuSearchIndex.ROWS) indexed.add((String) r[1]);

        List<String> missing = new ArrayList<>();
        int checked = 0;
        Matcher call = Pattern.compile("\\b(" + String.join("|", helpers) + ")\\(context,").matcher(s);
        Pattern flag = Pattern.compile("\"(\\w+)\"|FeatureFlags\\.(\\w+)\\b(?!\\s*=[^=])");
        while (call.find()) {
            int i = call.end(), depth = 1;
            while (depth > 0 && i < s.length()) {
                char c = s.charAt(i++);
                if (c == '(') depth++;
                else if (c == ')') depth--;
            }
            Matcher m = flag.matcher(s.substring(call.start(), i));
            while (m.find()) {
                String f = m.group(1) != null ? m.group(1) : m.group(2);
                if (!flags.contains(f) || inSubDialog(f)) continue;
                checked++;
                if (!indexed.contains(f) && !missing.contains(f)) missing.add(f);
            }
        }
        assertTrue("found too few switches (" + checked + "), the scan broke", checked > 150);
        assertEquals("menu switches search can't find", new ArrayList<String>(), missing);
    }

    @Test public void rowsShowingTheirValueStillMatchTheirLabel() {
        assertTrue(MenuSearch.matchesRowLabel("Dark mode: Midnight", "Dark mode", "New"));
        assertTrue(MenuSearch.matchesRowLabel("Mode sombre : Minuit", "Mode sombre", "New"));
        assertTrue(MenuSearch.matchesRowLabel("Story ring colour  ·  Blue", "Story ring colour", "New"));
        assertFalse(MenuSearch.matchesRowLabel("Dark modes", "Dark mode", "New"));
    }
}
