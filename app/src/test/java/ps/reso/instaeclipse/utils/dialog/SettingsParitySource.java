package ps.reso.instaeclipse.utils.dialog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the two settings menus from their source: the app's FeaturesFragment and the menu inside
 * Instagram (DialogUtils). For each page it lists the switches (pref key, label string, section),
 * and it reads the default each side uses. Used by {@link SettingsParityTest}; plain Java, so it
 * can also run on its own ({@link #main}) to print the inventory.
 */
final class SettingsParitySource {

    static final String APP = "app", IG = "ig";

    /** One switch row. */
    static final class Row {
        final String key;
        /** R.string name of its label, or null when it could not be read. */
        final String label;
        Row(String key, String label) { this.key = key; this.label = label; }
    }

    /** One page (sub-menu) of a menu. */
    static final class Page {
        final String key, group, title;
        final Map<String, Row> rows = new LinkedHashMap<>();
        /** Non-switch settings (numbers, text, choices) changed from a row of this page. */
        final Set<String> values = new java.util.TreeSet<>();
        Page(String key, String group, String title) { this.key = key; this.group = group; this.title = title; }
    }

    final Map<String, Page> app = new LinkedHashMap<>();
    final Map<String, Page> ig = new LinkedHashMap<>();
    /** Every boolean setting: SettingsManager loads, catalog switches, Extras, Downloader table. */
    final Set<String> boolKeys = new HashSet<>();
    /** Default the in-Instagram menu (and the hooks) use: SettingsManager / catalog default. */
    final Map<String, Boolean> igDefault = new HashMap<>();
    /** Every non-switch setting SettingsManager loads (int, string, long, float), with its default. */
    final Map<String, String> valueDefault = new HashMap<>();
    /** FeatureFlags field initialisers, for fields loaded by SettingsManager. */
    final Map<String, Boolean> fieldDefault = new HashMap<>();
    final Map<String, String> catalogLabel = new HashMap<>();
    final Map<String, String> catalogSection = new HashMap<>();
    final Map<String, String> catalogType = new HashMap<>();
    final Map<String, String> extrasLabel = new HashMap<>();
    final Map<String, String> downloaderLabel = new LinkedHashMap<>();

    private final String fragment, dialog;

    SettingsParitySource() throws IOException {
        fragment = read("fragments/FeaturesFragment.java");
        dialog = read("utils/dialog/DialogUtils.java");
        readCatalog(read("utils/feature/CatalogEntries.java"));
        readExtras(read("utils/feature/ExtrasFeatures.java"));
        readDownloader(read("utils/feature/DownloaderLayout.java"));
        readDefaults(read("utils/core/SettingsManager.java"), read("utils/feature/FeatureFlags.java"));
        readAppPages();
        readIgPages();
    }

    static String read(String path) throws IOException {
        File f = new File("src/main/java/ps/reso/instaeclipse/" + path);
        if (!f.exists()) f = new File("app/" + f.getPath());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    // ---- shared tables ----

    private void readCatalog(String src) {
        Matcher m = Pattern.compile("\\b(bool|boolRestart|boolOn|sub|subOn|choice|number|text)\\(\"(\\w+)\",\\s*(?:(?:\"\\w+\"|null),\\s*)?(S_\\w+),\\s*R\\.string\\.(\\w+)").matcher(src);
        while (m.find()) {
            String kind = m.group(1), key = m.group(2);
            catalogLabel.put(key, m.group(4));
            catalogSection.put(key, m.group(3));
            catalogType.put(key, kind);
            if (kind.startsWith("bool") || kind.startsWith("sub")) {
                boolKeys.add(key);
                igDefault.put(key, kind.equals("boolOn") || kind.equals("subOn"));
            }
        }
    }

    private void readExtras(String src) {
        Matcher m = Pattern.compile("new Entry\\(\"(\\w+)\",\\s*R\\.string\\.(\\w+)").matcher(src);
        while (m.find()) {
            extrasLabel.put(m.group(1), m.group(2));
            boolKeys.add(m.group(1));
            igDefault.putIfAbsent(m.group(1), false); // SettingsManager loads every Extra with false
        }
    }

    private void readDownloader(String src) {
        Matcher m = Pattern.compile("new Row\\(\"(\\w+)\",\\s*R\\.string\\.(\\w+)").matcher(src);
        while (m.find()) downloaderLabel.put(m.group(1), m.group(2));
    }

    private void readDefaults(String settings, String flags) {
        Matcher m = Pattern.compile("FeatureFlags\\.(\\w+)\\s*=\\s*prefs\\.getBoolean\\(\"(\\w+)\",\\s*(true|false)\\)").matcher(settings);
        while (m.find()) {
            boolKeys.add(m.group(2));
            igDefault.put(m.group(2), Boolean.parseBoolean(m.group(3)));
        }
        Matcher v = Pattern.compile("FeatureFlags\\.(\\w+)\\s*=\\s*(?:\\(\\w+\\)\\s*)?prefs\\.get(?:Int|String|Long|Float)\\(\"(\\w+)\",\\s*([^;]*?)\\);").matcher(settings);
        while (v.find()) if (v.group(1).equals(v.group(2))) valueDefault.put(v.group(2), v.group(3).trim());
        // Loaded through a helper instead of a plain getBoolean.
        Matcher h = Pattern.compile("FeatureFlags\\.(\\w+)\\s*=\\s*FeatureFlags\\.\\w+\\(prefs\\)").matcher(settings);
        while (h.find()) boolKeys.add(h.group(1));
        Matcher f = Pattern.compile("public static volatile boolean\\s+(\\w+)\\s*=\\s*(true|false)").matcher(flags);
        while (f.find()) {
            fieldDefault.put(f.group(1), Boolean.parseBoolean(f.group(2)));
            if (boolKeys.contains(f.group(1))) igDefault.putIfAbsent(f.group(1), Boolean.parseBoolean(f.group(2)));
        }
    }

    // ---- pages ----

    private Map<String, List<String>> appMethods, igMethods;

    private void readAppPages() {
        Map<String, List<String>> methods = appMethods = methods(fragment);
        Matcher m = Pattern.compile("new Category\\(\"(\\w+)\",\\s*GROUP_(\\w+),\\s*R\\.drawable\\.\\w+,\\s*getString\\(R\\.string\\.(\\w+)\\),\\s*this::(\\w+),\\s*this::(\\w+)\\)").matcher(fragment);
        Matcher pm = Pattern.compile("this::(load\\w+Menu|build\\w+Defs)").matcher(fragment);
        while (pm.find()) pageMethods.add(pm.group(1));
        while (m.find()) {
            Page p = new Page(m.group(1), m.group(2), m.group(3));
            Set<String> seen = new HashSet<>();
            String body = expand(methods, m.group(4), seen, 0, APP) + "\n" + expand(methods, m.group(5), seen, 0, APP);
            appRows(p, body);
            appValues(p, body);
            app.put(p.key, p);
        }
    }

    private void readIgPages() {
        Map<String, List<String>> methods = igMethods = methods(dialog);
        String main = String.join("\n", methods.get("buildMainMenu"));
        Matcher m = Pattern.compile("(\\w+)\\.addView\\((?:withNew\\(context,\\s*)?menuRow\\(context,\\s*R\\.drawable\\.\\w+,\\s*R\\.string\\.(\\w+),\\s*\"(\\w+)\",\\s*\\(\\)\\s*->\\s*(\\w+)\\(context\\)").matcher(main);
        pageMethods.clear();
        Matcher pm = Pattern.compile("\\(\\)\\s*->\\s*(show\\w+)\\(context\\)").matcher(main);
        while (pm.find()) { pageMethods.add(pm.group(1)); pageMethods.add(pm.group(1) + "Impl"); }
        pageMethods.add("showGhostQuickToggleOptions");
        pageMethods.add("showEclipseOptionsDialog");
        while (m.find()) addIgPage(methods, m.group(3), m.group(1).toUpperCase(), m.group(2), m.group(4));
        // Opened from inside Ghost mode, not from the main list (the app's hidden "qt" page).
        addIgPage(methods, "qt", "HIDDEN", "ig_dialog_section_quick_toggle", "showGhostQuickToggleOptions");
    }

    private void addIgPage(Map<String, List<String>> methods, String key, String group, String title, String method) {
        Page p = new Page(key, group, title);
        Set<String> seen = new HashSet<>();
        String body = expand(methods, method, seen, 0, IG) + "\n" + expand(methods, method + "Impl", seen, 0, IG);
        igRows(p, body);
        igValues(p, body);
        ig.put(key, p);
    }

    /** The method's body plus the bodies of the helpers it calls (not other pages). */
    private static String expand(Map<String, List<String>> methods, String name, Set<String> seen, int depth, String side) {
        List<String> bodies = methods.get(name);
        if (bodies == null || !seen.add(name)) return "";
        StringBuilder out = new StringBuilder(String.join("\n", bodies));
        if (depth >= 4) return out.toString();
        Matcher c = Pattern.compile("(?:\\b|::)([a-z]\\w*)\\s*\\(|::([a-z]\\w*)\\b").matcher(String.join("\n", bodies));
        Set<String> called = new java.util.LinkedHashSet<>();
        while (c.find()) called.add(c.group(1) != null ? c.group(1) : c.group(2));
        for (String n : called) {
            if (otherPage(n, side)) continue;
            out.append('\n').append(expand(methods, n, seen, depth + 1, side));
        }
        return out.toString();
    }

    private static boolean otherPage(String name, String side) {
        if (name.startsWith("show") || name.startsWith("open") || name.startsWith("load")) return true;
        return APP.equals(side) && name.startsWith("build") && name.endsWith("Defs");
    }

    private static final Pattern CALL = Pattern.compile("\\b(\\w+)\\(");
    private static final Pattern LABEL = Pattern.compile("R\\.string\\.(\\w+)");
    private static final Pattern LITERAL = Pattern.compile("^\"(\\w+)\"$");

    private void appRows(Page p, String body) {
        Matcher m = CALL.matcher(body);
        while (m.find()) {
            String name = m.group(1);
            switch (name) {
                case "createSwitch": case "createSwitchWithDependency": case "createSwitchWithCascadeOff":
                case "ghostChildSwitch": case "limitSwitch": case "glassSurfaceSwitch": {
                    List<String> args = args(body, m.end() - 1);
                    String key = firstLiteral(args);
                    if (key != null) put(p, key, firstLabel(args));
                    break;
                }
                case "createExtrasSwitch": {
                    String key = firstLiteral(args(body, m.end() - 1));
                    if (key != null) put(p, key, extrasLabel.get(key));
                    break;
                }
                case "catalogSwitch": {
                    String key = firstLiteral(args(body, m.end() - 1));
                    if (key != null) put(p, key, catalogLabel.get(key));
                    break;
                }
                case "addCatalog": {
                    List<String> args = args(body, m.end() - 1);
                    if (args.size() == 2) addCatalogSection(p, args.get(1), true);
                    break;
                }
                default:
                    // Any other switch helper (createSwitchLockedByExtreme, safePacingSwitch, ...).
                    if (name.endsWith("Switch") || name.startsWith("createSwitch")) {
                        List<String> args = args(body, m.end() - 1);
                        String key = firstLiteral(args);
                        if (key != null) put(p, key, firstLabel(args));
                    }
            }
        }
        // The Downloader page renames its rows after the shared table.
        if (body.contains("DownloaderLayout.SECTIONS")) {
            for (Row r : new ArrayList<>(p.rows.values())) {
                String t = downloaderLabel.get(r.key);
                if (t != null) p.rows.put(r.key, new Row(r.key, t));
            }
        }
    }

    private void igRows(Page p, String body) {
        Matcher m = CALL.matcher(body);
        while (m.find()) {
            String name = m.group(1);
            switch (name) {
                case "flagSwitch": case "glassSurface": {
                    List<String> args = args(body, m.end() - 1);
                    String key = firstLiteral(args);
                    if (key != null) put(p, key, firstLabel(args));
                    break;
                }
                case "createSwitch": {
                    List<String> args = args(body, m.end() - 1);
                    if (args.isEmpty()) break;
                    Matcher f = Pattern.compile("^FeatureFlags\\.(\\w+)$").matcher(args.get(args.size() - 1));
                    if (f.find()) put(p, f.group(1), firstLabel(args));
                    break;
                }
                case "extraSwitch": {
                    String key = firstLiteral(args(body, m.end() - 1));
                    if (key != null) put(p, key, extrasLabel.get(key));
                    break;
                }
                case "catalogRows": case "feedCatalogRows":
                    for (String a : args(body, m.end() - 1)) {
                        Matcher l = LITERAL.matcher(a);
                        if (l.find() && catalogLabel.containsKey(l.group(1))) put(p, l.group(1), catalogLabel.get(l.group(1)));
                    }
                    break;
                case "addCatalogCard": {
                    List<String> args = args(body, m.end() - 1);
                    if (args.size() >= 3) addCatalogSection(p, args.get(2), false);
                    break;
                }
                default:
                    if (name.endsWith("Switch")) {
                        List<String> args = args(body, m.end() - 1);
                        String key = firstLiteral(args);
                        if (key != null) put(p, key, firstLabel(args));
                    }
            }
        }
        // The Downloader page is drawn from the shared table: every setting it lists, then the
        // catalog's Downloads entries the table doesn't place.
        if (body.contains("DownloaderLayout.SECTIONS")) {
            for (Map.Entry<String, String> e : downloaderLabel.entrySet()) {
                if (boolKeys.contains(e.getKey())) put(p, e.getKey(), e.getValue());
            }
            if (body.contains("FeatureCatalog.S_DOWNLOADS")) addCatalogSection(p, "FeatureCatalog.S_DOWNLOADS", false);
        }
    }

    /**
     * Settings the app's page writes: pref keys named in it or its handlers, except where a key is
     * only read (the first argument of a get... call).
     */
    private void appValues(Page p, String body) {
        String text = handlers(appMethods, body);
        Matcher l = Pattern.compile("(\\bget\\w*\\(\\s*|\\bcontains\\(\\s*)?\"(\\w+)\"").matcher(text);
        while (l.find()) if (l.group(1) == null && valueDefault.containsKey(l.group(2))) p.values.add(l.group(2));
    }

    /** Settings the page inside Instagram writes: FeatureFlags fields it or its handlers assign. */
    private void igValues(Page p, String body) {
        String text = handlers(igMethods, body);
        Matcher a = Pattern.compile("FeatureFlags\\.(\\w+)\\s*=[^=]").matcher(text);
        while (a.find()) if (valueDefault.containsKey(a.group(1))) p.values.add(a.group(1));
    }

    /**
     * {@code text} plus the bodies of the methods it calls, two levels deep, other pages left out.
     * Calls into the menu's helper classes (LikeAnimationPicker, LimitDialogs, ...) are followed too.
     */
    private String handlers(Map<String, List<String>> methods, String text) {
        StringBuilder out = new StringBuilder(text);
        Set<String> seen = new HashSet<>(pageMethods);
        String level = text;
        for (int depth = 0; depth < 2; depth++) {
            StringBuilder next = new StringBuilder();
            Matcher c = Pattern.compile("(?:\\b|::)([A-Z]\\w*\\.)?([a-z]\\w*)\\s*\\(|this::([a-z]\\w*)\\b").matcher(level);
            while (c.find()) {
                String cls = c.group(1), n = c.group(2) != null ? c.group(2) : c.group(3);
                Map<String, List<String>> in = cls == null ? methods : helperClass(cls.substring(0, cls.length() - 1));
                if (in == null) continue;
                List<String> bodies = in.get(n);
                if (bodies == null || !seen.add((cls == null ? "" : cls) + n)) continue;
                next.append('\n').append(String.join("\n", bodies));
            }
            out.append(next);
            level = next.toString();
        }
        return out.toString();
    }

    private final Map<String, Map<String, List<String>>> helperClasses = new HashMap<>();

    /** Methods of one of the app's own classes, found by its simple name (empty if none). */
    private Map<String, List<String>> helperClass(String name) {
        if (name.equals("DialogUtils")) return igMethods;
        if (name.equals("FeaturesFragment")) return appMethods;
        return helperClasses.computeIfAbsent(name, n -> {
            File root = new File("src/main/java");
            if (!root.exists()) root = new File("app/src/main/java");
            try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(root.toPath())) {
                java.util.Optional<java.nio.file.Path> f = files.filter(x -> x.getFileName().toString().equals(n + ".java")).findFirst();
                if (f.isPresent()) return methods(new String(Files.readAllBytes(f.get()), StandardCharsets.UTF_8));
            } catch (IOException ignored) {
                // no such class: nothing to follow
            }
            return new HashMap<>();
        });
    }

    /** Methods that draw a whole page: a value row that opens one is a link, not a setting. */
    private final Set<String> pageMethods = new HashSet<>();

    private void addCatalogSection(Page p, String arg, boolean skipText) {
        Matcher s = Pattern.compile("(S_\\w+)$").matcher(arg.trim());
        if (!s.find()) return;
        for (Map.Entry<String, String> e : catalogSection.entrySet()) {
            if (!e.getValue().equals(s.group(1))) continue;
            String key = e.getKey();
            if (skipText && "text".equals(catalogType.get(key))) continue;
            if (!boolKeys.contains(key)) continue; // number/choice rows are value rows
            if (!p.rows.containsKey(key)) put(p, key, catalogLabel.get(key));
        }
    }

    private void put(Page p, String key, String label) {
        if (!boolKeys.contains(key)) return; // a literal that isn't a switch setting
        Row old = p.rows.get(key);
        if (old == null || old.label == null) p.rows.put(key, new Row(key, label));
    }

    private static String firstLiteral(List<String> args) {
        for (String a : args) {
            Matcher l = LITERAL.matcher(a.trim());
            if (l.find()) return l.group(1);
        }
        return null;
    }

    private static String firstLabel(List<String> args) {
        for (String a : args) {
            Matcher l = LABEL.matcher(a);
            if (l.find()) return l.group(1);
        }
        return null;
    }

    // ---- tiny Java reader ----

    /** Top-level methods (4-space indent) of the file's class: name to bodies (all overloads). */
    static Map<String, List<String>> methods(String src) {
        Map<String, List<String>> out = new HashMap<>();
        Matcher m = Pattern.compile("\\n    (?:@\\w+\\s+)*(?:(?:private|public|protected|static|final|synchronized)\\s+)+[\\w<>\\[\\],.? ]+?\\s(\\w+)\\s*\\(").matcher(src);
        while (m.find()) {
            int close = skip(src, m.end() - 1, '(', ')');
            if (close < 0) continue;
            int i = close + 1;
            while (i < src.length() && src.charAt(i) != '{' && src.charAt(i) != ';' && src.charAt(i) != '=') i++;
            if (i >= src.length() || src.charAt(i) != '{') continue;
            int end = skip(src, i, '{', '}');
            if (end < 0) continue;
            out.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(src.substring(i, end + 1));
        }
        return out;
    }

    /** Index of the bracket closing the one at {@code open}, skipping strings, chars and comments. */
    static int skip(String s, int open, char o, char c) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\'') {
                for (i++; i < s.length() && s.charAt(i) != ch; i++) if (s.charAt(i) == '\\') i++;
            } else if (ch == '/' && i + 1 < s.length() && s.charAt(i + 1) == '/') {
                while (i < s.length() && s.charAt(i) != '\n') i++;
            } else if (ch == '/' && i + 1 < s.length() && s.charAt(i + 1) == '*') {
                i = s.indexOf("*/", i + 2);
                if (i < 0) return -1;
                i++;
            } else if (ch == o) {
                depth++;
            } else if (ch == c && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** Top-level arguments of the call whose '(' is at {@code open}. */
    static List<String> args(String s, int open) {
        List<String> out = new ArrayList<>();
        int end = skip(s, open, '(', ')');
        if (end < 0) return out;
        int depth = 0, start = open + 1;
        for (int i = open + 1; i < end; i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\'') {
                for (i++; i < end && s.charAt(i) != ch; i++) if (s.charAt(i) == '\\') i++;
            } else if (ch == '(' || ch == '{' || ch == '[') {
                depth++;
            } else if (ch == ')' || ch == '}' || ch == ']') {
                depth--;
            } else if (ch == ',' && depth == 0) {
                out.add(s.substring(start, i).trim());
                start = i + 1;
            }
        }
        String last = s.substring(start, end).trim();
        if (!last.isEmpty()) out.add(last);
        return out;
    }

    /** Prints every page of both menus (run from the app directory). */
    public static void main(String[] a) throws IOException {
        SettingsParitySource s = new SettingsParitySource();
        Set<String> pages = new java.util.TreeSet<>(s.app.keySet());
        pages.addAll(s.ig.keySet());
        for (String page : pages) {
            Page x = s.app.get(page), y = s.ig.get(page);
            System.out.println("== " + page + "  app=" + (x == null ? "-" : x.group + "/" + x.title)
                    + "  ig=" + (y == null ? "-" : y.group + "/" + y.title));
            Map<String, String> all = new TreeMap<>();
            if (x != null) for (Row r : x.rows.values()) all.put(r.key, "");
            if (y != null) for (Row r : y.rows.values()) all.put(r.key, "");
            Set<String> va = x == null ? new HashSet<>() : x.values, vb = y == null ? new HashSet<>() : y.values;
            Set<String> vall = new java.util.TreeSet<>(va); vall.addAll(vb);
            for (String k : vall) System.out.println("   value " + k + "  app=" + va.contains(k) + "  ig=" + vb.contains(k)
                    + (va.contains(k) && vb.contains(k) ? "" : "  MISSING"));
            for (String k : all.keySet()) {
                Row ra = x == null ? null : x.rows.get(k), rb = y == null ? null : y.rows.get(k);
                String mark = ra == null || rb == null ? "MISSING" : !java.util.Objects.equals(ra.label, rb.label) ? "LABEL" : "";
                System.out.println("   " + k + "  app=" + (ra == null ? "-" : ra.label) + "  ig=" + (rb == null ? "-" : rb.label)
                        + "  def=" + s.igDefault.get(k) + "  " + mark);
            }
        }
    }
}
