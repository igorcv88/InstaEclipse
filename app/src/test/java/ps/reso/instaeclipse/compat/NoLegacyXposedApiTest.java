package ps.reso.instaeclipse.compat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Modern frameworks do not ship {@code de.robv.android.xposed}. A hook class that extends it compiles
 * and is packaged, but fails to load on the phone, so only the legacy backend may use that API.
 */
public class NoLegacyXposedApiTest {

    @Test public void onlyTheLegacyBackendUsesTheOldApi() throws Exception {
        Path root = Paths.get("src/main/java");
        if (!Files.isDirectory(root)) root = Paths.get("app/src/main/java");
        assertTrue(Files.isDirectory(root));
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String name = file.getFileName().toString();
                if (name.equals("LegacyBackend.java") || name.equals("LegacyEntry.java")) continue;
                for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\n")) {
                    if (line.startsWith("import de.robv.")) found.add(name + ": " + line.trim());
                }
            }
        }
        assertEquals(new ArrayList<String>(), found);
    }
}
