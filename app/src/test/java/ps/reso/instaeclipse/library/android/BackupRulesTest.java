package ps.reso.instaeclipse.library.android;

import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Private stores of the module (the media library and the offline Direct mirror) must never leave
 * the device through Android's automatic cloud backup or device-to-device transfer.
 */
public class BackupRulesTest {
    private static final String[] PRIVATE_DATABASES = {"media_library.db", "direct_mirror.db"};
    private static final String[] SQLITE_SIDE_FILES = {"", "-wal", "-shm", "-journal"};

    private static File res(String name) {
        File inModule = new File("src/main/res/xml/" + name);
        return inModule.exists() ? inModule : new File("app/src/main/res/xml/" + name);
    }

    private static Set<String> excludedDatabases(File xml, String section) throws Exception {
        Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml).getDocumentElement();
        List<Element> scopes = new ArrayList<>();
        if (section == null) {
            scopes.add(root);
        } else {
            NodeList sections = root.getElementsByTagName(section);
            for (int i = 0; i < sections.getLength(); i++) scopes.add((Element) sections.item(i));
        }
        Set<String> paths = new HashSet<>();
        for (Element scope : scopes) {
            NodeList excludes = scope.getElementsByTagName("exclude");
            for (int i = 0; i < excludes.getLength(); i++) {
                Element e = (Element) excludes.item(i);
                if ("database".equals(e.getAttribute("domain"))) paths.add(e.getAttribute("path"));
            }
        }
        return paths;
    }

    private static void assertAllExcluded(Set<String> excluded, String where) {
        for (String db : PRIVATE_DATABASES) {
            for (String side : SQLITE_SIDE_FILES) {
                assertTrue(where + " must exclude " + db + side, excluded.contains(db + side));
            }
        }
    }

    @Test public void fullBackupExcludesEveryPrivateDatabase() throws Exception {
        assertAllExcluded(excludedDatabases(res("backup_rules.xml"), null), "full-backup-content");
    }

    @Test public void cloudBackupAndDeviceTransferExcludeEveryPrivateDatabase() throws Exception {
        File rules = res("data_extraction_rules.xml");
        assertAllExcluded(excludedDatabases(rules, "cloud-backup"), "cloud-backup");
        assertAllExcluded(excludedDatabases(rules, "device-transfer"), "device-transfer");
    }
}
