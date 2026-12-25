package ps.reso.instaeclipse.regression;

import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Every translatable text in values/ must exist in every language, with the same placeholders,
 * and values-he and values-iw (two names for Hebrew) must say the same thing.
 */
public class TranslationsCompleteTest {

    private static final Pattern PLACEHOLDER = Pattern.compile("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[sdfxXc%]");

    /** name -> "kind|text" (plurals: the "other" item, arrays: item count). */
    private static Map<String, String> read(File dir) throws Exception {
        Map<String, String> out = new TreeMap<>();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".xml"));
        if (files == null) return out;
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        for (File file : files) {
            Document doc = f.newDocumentBuilder().parse(file);
            NodeList list = doc.getDocumentElement().getChildNodes();
            for (int i = 0; i < list.getLength(); i++) {
                if (!(list.item(i) instanceof Element e)) continue;
                String tag = e.getTagName();
                if ("false".equals(e.getAttribute("translatable"))) continue;
                String name = e.getAttribute("name");
                switch (tag) {
                    case "string" -> out.put(name, "string|" + e.getTextContent());
                    case "plurals" -> out.put(name, "plurals|" + pluralOther(e));
                    case "string-array" -> out.put(name, "array|" + e.getElementsByTagName("item").getLength());
                    default -> { }
                }
            }
        }
        return out;
    }

    private static String pluralOther(Element plurals) {
        NodeList items = plurals.getElementsByTagName("item");
        for (int i = 0; i < items.getLength(); i++) {
            Node n = items.item(i);
            if (n instanceof Element e && "other".equals(e.getAttribute("quantity"))) return e.getTextContent();
        }
        return "";
    }

    static TreeSet<String> placeholders(String text) {
        TreeSet<String> out = new TreeSet<>();
        Matcher m = PLACEHOLDER.matcher(text);
        int plain = 0;
        while (m.find()) {
            String p = m.group();
            if (p.equals("%%")) continue;
            char type = p.charAt(p.length() - 1);
            // %s and %1$s are the same argument when it is the only one
            out.add((m.group(1) != null ? m.group(1) : (++plain) + "$") + type);
        }
        return out;
    }

    private static List<File> languages(File res) {
        List<File> out = new ArrayList<>();
        File[] dirs = res.listFiles((d, n) -> n.startsWith("values-") && new File(d, n + "/strings.xml").isFile());
        if (dirs != null) for (File d : dirs) out.add(d);
        return out;
    }

    private static File resDir() {
        File r = new File("src/main/res");
        if (!r.isDirectory()) r = new File("app/src/main/res");
        return r;
    }

    /**
     * This fork's own screens (media library, offline mirror, full backup, its patcher, story diagnostics) are
     * written in English and Portuguese only; the other languages show the English text.
     */
    private static final List<String> FORK_FILES =
            List.of("media_library.xml", "strings_full_backup.xml", "strings_patch_instagram.xml", "story_plus_diagnostics.xml");

    private static java.util.Set<String> forkTexts(File res) throws Exception {
        java.util.Set<String> out = new TreeSet<>();
        for (String file : FORK_FILES) {
            NodeList list = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File(res, "values/" + file)).getElementsByTagName("*");
            for (int i = 0; i < list.getLength(); i++) {
                String name = ((Element) list.item(i)).getAttribute("name");
                if (!name.isEmpty()) out.add(name);
            }
        }
        return out;
    }

    @Test
    public void everyTextIsInEveryLanguage() throws Exception {
        File res = resDir();
        Map<String, String> english = read(new File(res, "values"));
        List<File> langs = languages(res);
        assertTrue("no language folders found", langs.size() >= 17);
        java.util.Set<String> fork = forkTexts(res);
        List<String> problems = new ArrayList<>();
        for (File lang : langs) {
            Map<String, String> tr = read(lang);
            int missing = 0;
            for (Map.Entry<String, String> en : english.entrySet()) {
                String t = tr.get(en.getKey());
                if (t == null) {
                    if (fork.contains(en.getKey()) && !lang.getName().equals("values-pt")) continue;
                    if (missing++ < 5) problems.add(lang.getName() + ": missing " + en.getKey());
                    continue;
                }
                String kind = en.getValue().substring(0, en.getValue().indexOf('|'));
                if (!t.startsWith(kind + "|")) {
                    problems.add(lang.getName() + ": " + en.getKey() + " is not a " + kind);
                } else if (kind.equals("array")) {
                    if (!t.equals(en.getValue())) problems.add(lang.getName() + ": " + en.getKey() + " has a different item count");
                } else if (!placeholders(en.getValue()).equals(placeholders(t))) {
                    problems.add(lang.getName() + ": " + en.getKey() + " placeholders " + placeholders(t)
                            + " but English has " + placeholders(en.getValue()));
                }
            }
            if (missing > 5) problems.add(lang.getName() + ": ... " + missing + " missing in total");
        }
        assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    @Test
    public void hebrewFoldersMatch() throws Exception {
        File res = resDir();
        Map<String, String> he = read(new File(res, "values-he"));
        Map<String, String> iw = read(new File(res, "values-iw"));
        List<String> problems = new ArrayList<>();
        for (String k : he.keySet()) if (!he.get(k).equals(iw.get(k))) problems.add(k);
        for (String k : iw.keySet()) if (!he.containsKey(k)) problems.add(k);
        assertTrue("values-he and values-iw differ: " + problems, problems.isEmpty());
    }

    @Test
    public void placeholderParsing() {
        assertTrue(placeholders("%1$d files · %2$s").equals(new TreeSet<>(List.of("1$d", "2$s"))));
        assertTrue(placeholders("%s").equals(placeholders("%1$s")));
        assertTrue(placeholders("100%% done").isEmpty());
    }
}
