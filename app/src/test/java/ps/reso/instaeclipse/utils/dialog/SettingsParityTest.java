package ps.reso.instaeclipse.utils.dialog;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.BeforeClass;
import org.junit.Test;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/**
 * Every setting is in both settings menus, the app's (FeaturesFragment) and the one inside
 * Instagram (DialogUtils): on the same page, in the same group, with the same label string and the
 * same default. Both menus are read from their source (see {@link SettingsParitySource}); the
 * table of what each has is docs/settings-parity.md.
 *
 * <p>A setting that can only work in one of them goes in an allowlist below with its reason.
 * An allowlist entry that is no longer needed fails too, so the lists stay honest.
 */
public class SettingsParityTest {

    /** Pages only one menu has: page key to reason. */
    private static final Map<String, String> ONE_SIDED_PAGES = new LinkedHashMap<>();
    /** Switches only one menu has: "side:page:key" to reason. */
    private static final Map<String, String> ONE_SIDED_SWITCHES = new LinkedHashMap<>();
    /** Number, text and list settings only one menu changes: "side:page:key" to reason. */
    private static final Map<String, String> ONE_SIDED_VALUES = new LinkedHashMap<>();

    static {
        ONE_SIDED_PAGES.put("app:appstyle", "the app's own look (theme, glass of the app itself), nothing in Instagram");
        ONE_SIDED_PAGES.put("app:shortcuts", "search-only rows for Backup, Restart and About, which the app's main list shows itself");
        ONE_SIDED_PAGES.put("ig:backup", "the app shows Backup as a main-list row, not a sub-menu");
        ONE_SIDED_PAGES.put("ig:restart", "the app shows Restart Instagram as a main-list row");
        ONE_SIDED_PAGES.put("ig:about", "the app has its own About screen");
        ONE_SIDED_SWITCHES.put("app:stories:storyViewerDiagnostics", "a tester's log probe of this fork, only offered in the app");
        ONE_SIDED_SWITCHES.put("app:stories:storyPreviewDiagnostics", "a tester's log probe of this fork, only offered in the app");

        ONE_SIDED_VALUES.put("ig:app:mutedNotificationChannels", "lists Instagram's own notification channels, which only Instagram can read");
        ONE_SIDED_VALUES.put("app:downloader:downloaderCustomPath", "the folder is chosen with the system folder picker, which only the app can run; Instagram's menu shows it");
        ONE_SIDED_VALUES.put("app:downloader:downloaderCustomUri", "same folder choice as downloaderCustomPath");
        ONE_SIDED_VALUES.put("ig:downloader:pinnedStoryLimit", "pinned stories are kept and managed inside Instagram");
        ONE_SIDED_VALUES.put("ig:downloader:pinnedStoryUsers", "pinned stories are kept and managed inside Instagram");
        ONE_SIDED_VALUES.put("ig:lock:lockDirectPasscode", "the passcode is set and checked inside Instagram; the app's row opens Instagram for it");
        ONE_SIDED_VALUES.put("ig:lock:lockDirectSalt", "stored with the passcode, inside Instagram");
    }

    private static SettingsParitySource src;

    @BeforeClass public static void read() throws Exception {
        src = new SettingsParitySource();
    }

    /** The reader still understands both files (a refactor that breaks it must not pass silently). */
    @Test public void readerFindsBothMenus() {
        int app = 0, ig = 0;
        for (SettingsParitySource.Page p : src.app.values()) app += p.rows.size();
        for (SettingsParitySource.Page p : src.ig.values()) ig += p.rows.size();
        assertTrue("app pages read: " + src.app.keySet(), src.app.size() >= 20);
        assertTrue("Instagram menu pages read: " + src.ig.keySet(), src.ig.size() >= 20);
        assertTrue("app switches read: " + app, app >= 250);
        assertTrue("Instagram menu switches read: " + ig, ig >= 250);
        assertTrue("defaults read", src.igDefault.size() >= 250);
    }

    @Test public void samePagesInTheSameGroupsWithTheSameTitles() {
        List<String> problems = new ArrayList<>();
        Set<String> pages = new TreeSet<>(src.app.keySet());
        pages.addAll(src.ig.keySet());
        Set<String> used = new TreeSet<>();
        for (String page : pages) {
            SettingsParitySource.Page a = src.app.get(page), b = src.ig.get(page);
            if (a == null || b == null) {
                String id = (a == null ? "ig:" : "app:") + page;
                if (ONE_SIDED_PAGES.containsKey(id)) used.add(id);
                else problems.add("page " + page + " is only in the " + (a == null ? "Instagram menu" : "app"));
                continue;
            }
            if (!a.group.equals(b.group)) problems.add("page " + page + ": group " + a.group + " in the app, " + b.group + " in Instagram");
            if (!a.title.equals(b.title)) problems.add("page " + page + ": title R.string." + a.title + " in the app, R.string." + b.title + " in Instagram");
        }
        stale(ONE_SIDED_PAGES, used, problems);
        report(problems);
    }

    @Test public void everySwitchIsOnTheSamePageWithTheSameLabel() {
        List<String> problems = new ArrayList<>();
        Map<String, Set<String>> appPages = where(src.app), igPages = where(src.ig);
        Set<String> keys = new TreeSet<>(appPages.keySet());
        keys.addAll(igPages.keySet());
        Set<String> used = new TreeSet<>();
        for (String key : keys) {
            Set<String> a = appPages.getOrDefault(key, new TreeSet<>()), b = igPages.getOrDefault(key, new TreeSet<>());
            for (String page : a) {
                if (b.contains(page)) continue;
                String id = "app:" + page + ":" + key;
                if (ONE_SIDED_SWITCHES.containsKey(id)) { used.add(id); continue; }
                problems.add(b.isEmpty() ? "switch " + key + " is on the app's " + page + " page but not in Instagram's menu"
                        : "switch " + key + " is on the app's " + page + " page but on " + b + " in Instagram's menu");
            }
            for (String page : b) {
                if (a.contains(page)) continue;
                String id = "ig:" + page + ":" + key;
                if (ONE_SIDED_SWITCHES.containsKey(id)) { used.add(id); continue; }
                if (a.isEmpty()) problems.add("switch " + key + " is on Instagram's " + page + " page but not in the app");
                // a switch on different pages was reported from the app's side already
            }
            for (String page : a) {
                if (!b.contains(page)) continue;
                String la = src.app.get(page).rows.get(key).label, lb = src.ig.get(page).rows.get(key).label;
                if (la == null || lb == null) problems.add("switch " + key + " on " + page + ": label not readable (app "
                        + la + ", Instagram " + lb + "); use a string resource in the call");
                else if (!la.equals(lb)) problems.add("switch " + key + " on " + page + ": label R.string." + la
                        + " in the app, R.string." + lb + " in Instagram");
            }
        }
        stale(ONE_SIDED_SWITCHES, used, problems);
        report(problems);
    }

    /** The app shows a switch's default from FeatureFlags.defaultOn; it must be what the hooks get. */
    @Test public void everySwitchHasTheSameDefault() {
        List<String> problems = new ArrayList<>();
        for (String key : new TreeSet<>(src.boolKeys)) {
            Boolean ig = src.igDefault.get(key);
            if (ig == null) continue; // loaded by a helper with its own default (checked by its tests)
            if (FeatureFlags.defaultOn(key) != ig) problems.add("switch " + key + ": default " + ig
                    + " inside Instagram, " + FeatureFlags.defaultOn(key) + " in the app (FeatureFlags.defaultOn)");
            Boolean field = src.fieldDefault.get(key);
            if (field != null && !field.equals(ig)) problems.add("switch " + key + ": FeatureFlags starts it " + field
                    + " but SettingsManager loads " + ig);
        }
        report(problems);
    }

    @Test public void everyValueSettingIsOnTheSamePage() {
        List<String> problems = new ArrayList<>();
        Set<String> used = new TreeSet<>();
        Set<String> pages = new TreeSet<>(src.app.keySet());
        pages.retainAll(src.ig.keySet());
        for (String page : pages) {
            Set<String> a = src.app.get(page).values, b = src.ig.get(page).values;
            for (String key : a) {
                if (b.contains(key)) continue;
                String id = "app:" + page + ":" + key;
                if (ONE_SIDED_VALUES.containsKey(id)) used.add(id);
                else problems.add("setting " + key + " is changed on the app's " + page + " page but not on Instagram's");
            }
            for (String key : b) {
                if (a.contains(key)) continue;
                String id = "ig:" + page + ":" + key;
                if (ONE_SIDED_VALUES.containsKey(id)) used.add(id);
                else problems.add("setting " + key + " is changed on Instagram's " + page + " page but not in the app");
            }
        }
        stale(ONE_SIDED_VALUES, used, problems);
        report(problems);
    }

    /** Where the app reads a number or text setting with a literal default, it is SettingsManager's. */
    @Test public void everyValueSettingHasTheSameDefault() throws Exception {
        List<String> problems = new ArrayList<>();
        String fragment = SettingsParitySource.read("fragments/FeaturesFragment.java");
        Matcher m = Pattern.compile("localCache\\.get(?:Int|String|Long|Float)\\(\"(\\w+)\",\\s*([^(),]+)\\)").matcher(fragment);
        int checked = 0;
        while (m.find()) {
            String ig = src.valueDefault.get(m.group(1)), app = m.group(2).trim();
            if (ig == null || !literal(app) || !literal(ig)) continue;
            checked++;
            if (!Objects.equals(number(app), number(ig))) problems.add("setting " + m.group(1) + ": default " + ig
                    + " inside Instagram, " + app + " in the app");
        }
        assertTrue("value defaults read: " + checked, checked >= 20);
        report(problems);
    }

    private static boolean literal(String s) {
        return s.matches("\"[^\"]*\"|-?(0x[0-9A-Fa-f]+|\\d+)[LlFf]?");
    }

    private static String number(String s) {
        if (s.startsWith("\"")) return s;
        String t = s.replaceAll("[LlFf]$", "");
        return t.startsWith("0x") ? String.valueOf((int) Long.parseLong(t.substring(2), 16)) : t;
    }

    /** Key to the pages it is a switch on. */
    private static Map<String, Set<String>> where(Map<String, SettingsParitySource.Page> menu) {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (SettingsParitySource.Page p : menu.values()) {
            for (String key : p.rows.keySet()) out.computeIfAbsent(key, k -> new TreeSet<>()).add(p.key);
        }
        return out;
    }

    private static void stale(Map<String, String> allow, Set<String> used, List<String> problems) {
        for (String id : allow.keySet()) {
            if (!used.contains(id)) problems.add("allowlist entry " + id + " is not needed any more: remove it");
        }
    }

    private static void report(List<String> problems) {
        if (problems.isEmpty()) return;
        fail(problems.size() + " settings menu mismatch(es):\n  " + String.join("\n  ", problems)
                + "\nAdd the row to the other menu (same string, same page), or allowlist it in SettingsParityTest with a reason.");
    }

    @Test public void allowlistsGiveReasons() {
        for (Map<String, String> m : java.util.Arrays.asList(ONE_SIDED_PAGES, ONE_SIDED_SWITCHES, ONE_SIDED_VALUES)) {
            for (Map.Entry<String, String> e : m.entrySet()) assertTrue(e.getKey() + " needs a reason", e.getValue().length() > 10);
        }
    }
}
