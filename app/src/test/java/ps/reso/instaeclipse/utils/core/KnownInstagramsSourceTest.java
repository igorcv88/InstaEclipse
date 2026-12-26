package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The fixed Instagram names are repeated where Android and the frameworks read them: the legacy
 * scope, the static scope and the manifest's queries. All must equal {@link KnownInstagrams#FIXED}.
 */
public class KnownInstagramsSourceTest {
    /** Packages in the manifest's queries that aren't Instagram. */
    private static final List<String> NOT_INSTAGRAM = Arrays.asList("moe.shizuku.privileged.api", "com.android.vending");

    private static String read(String path) throws Exception {
        File f = new File(path);
        if (!f.exists()) f = new File("app/" + path);
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static List<String> all(Pattern p, String s) {
        List<String> out = new ArrayList<>();
        Matcher m = p.matcher(s);
        while (m.find()) out.add(m.group(1).trim());
        return out;
    }

    @Test
    public void legacyScopeArray() throws Exception {
        String xml = read("src/main/res/values/arrays.xml");
        Matcher m = Pattern.compile("<string-array name=\"target_app\"[^>]*>(.*?)</string-array>", Pattern.DOTALL).matcher(xml);
        if (!m.find()) throw new AssertionError("target_app missing");
        assertEquals(KnownInstagrams.FIXED, all(Pattern.compile("<item>([^<]*)</item>"), m.group(1)));
    }

    @Test
    public void staticScopeList() throws Exception {
        List<String> lines = new ArrayList<>();
        for (String l : read("src/main/resources/META-INF/xposed/scope.list").split("\n"))
            if (!l.trim().isEmpty()) lines.add(l.trim());
        assertEquals(KnownInstagrams.FIXED, lines);
    }

    @Test
    public void manifestQueries() throws Exception {
        String xml = read("src/main/AndroidManifest.xml");
        Matcher m = Pattern.compile("<queries>(.*?)</queries>", Pattern.DOTALL).matcher(xml);
        List<String> pkgs = new ArrayList<>();
        while (m.find()) pkgs.addAll(all(Pattern.compile("<package\\s+android:name=\"([^\"]+)\""),
                m.group(1).replaceAll("(?s)<!--.*?-->", "")));
        pkgs.removeAll(NOT_INSTAGRAM);
        assertEquals(KnownInstagrams.FIXED, pkgs);
    }
}
