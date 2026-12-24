package ps.reso.instaeclipse.utils.patcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.android.tools.build.apkzlib.zip.StoredEntry;
import com.android.tools.build.apkzlib.zip.ZFile;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;

public class CloneRenameTest {

    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static final String NS = CloneRename.ANDROID_NS;
    private static final String IG = "com.instagram.android";
    private static final String NEW = "com.eclipse.instagram";
    private static final int STR = NodeVisitor.TYPE_STRING;
    private static final int REF = NodeVisitor.TYPE_REFERENCE;
    private static final int APP_LABEL = 0x7f130009;
    private static final int OTHER_LABEL = 0x7f130010;

    // ---- a tiny tree to build and read binary manifests ----------------------------

    static final class Attr {
        final String ns, name; final int id, type; final Object value;
        Attr(String ns, String name, int id, int type, Object value) {
            this.ns = ns; this.name = name; this.id = id; this.type = type; this.value = value;
        }
    }

    static final class Node {
        final String name;
        final List<Attr> attrs = new ArrayList<>();
        final List<Node> children = new ArrayList<>();
        Node(String name) { this.name = name; }

        Node a(String name, int id, Object value) {
            attrs.add(new Attr(NS, name, id, value instanceof Integer ? REF : STR, value));
            return this;
        }
        Node plain(String name, String value) {
            attrs.add(new Attr(null, name, 0, STR, value));
            return this;
        }
        Node attrsByName(String name, String value) {
            attrs.add(new Attr(NS, name, 0, STR, value));
            return this;
        }
        Node add(Node child) { children.add(child); return this; }

        Attr attr(String name) {
            for (Attr a : attrs) if (a.name.equals(name)) return a;
            return null;
        }
        Object get(String name) {
            Attr a = attr(name);
            return a == null ? null : a.value;
        }
        /** Every element named {@code element} below (and including) this one. */
        List<Node> all(String element) {
            List<Node> out = new ArrayList<>();
            if (name.equals(element)) out.add(this);
            for (Node c : children) out.addAll(c.all(element));
            return out;
        }
        Node one(String element, String attr, Object value) {
            for (Node n : all(element)) if (value.equals(n.get(attr))) return n;
            throw new AssertionError("no " + element + " with " + attr + "=" + value);
        }
    }

    private static byte[] write(Node root) throws IOException {
        AxmlWriter w = new AxmlWriter();
        w.ns("android", NS, -1);
        emit(w.child(null, root.name), root);
        return w.toByteArray();
    }

    private static void emit(NodeVisitor v, Node n) {
        for (Attr a : n.attrs) v.attr(a.ns, a.name, a.id, a.type, a.value);
        for (Node c : n.children) emit(v.child(null, c.name), c);
        v.end();
    }

    private static Node read(byte[] axml) throws IOException {
        Node[] root = new Node[1];
        new AxmlReader(axml).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                root[0] = new Node(name);
                return reader(root[0]);
            }
        });
        return root[0];
    }

    private static NodeVisitor reader(Node into) {
        return new NodeVisitor() {
            @Override public void attr(String ns, String name, int id, int type, Object obj) {
                into.attrs.add(new Attr(ns, name, id, type, obj));
            }
            @Override public NodeVisitor child(String ns, String name) {
                Node c = new Node(name);
                into.children.add(c);
                return reader(c);
            }
        };
    }

    private static Node elem(String name) { return new Node(name); }

    private static Node instagram() {
        return elem("manifest").plain("package", IG)
                .add(elem("permission").a("name", CloneRename.ATTR_NAME, IG + ".permission.X"))
                .add(elem("permission").a("name", CloneRename.ATTR_NAME, ".permission.RELATIVE"))
                .add(elem("permission").a("name", CloneRename.ATTR_NAME, "com.facebook.permission.prod.FB_APP"))
                .add(elem("uses-permission").a("name", CloneRename.ATTR_NAME, IG + ".permission.X"))
                .add(elem("uses-permission").a("name", CloneRename.ATTR_NAME, "com.facebook.permission.prod.FB_APP"))
                .add(elem("uses-permission").a("name", CloneRename.ATTR_NAME, "com.google.android.c2dm.permission.RECEIVE"))
                .add(elem("uses-permission").a("name", CloneRename.ATTR_NAME, "android.permission.INTERNET"))
                .add(elem("application")
                        .a("label", CloneRename.ATTR_LABEL, APP_LABEL)
                        .a("name", CloneRename.ATTR_NAME, ".InstagramApplication")
                        .a("taskAffinity", CloneRename.ATTR_TASK_AFFINITY, "")
                        .a("backupAgent", CloneRename.ATTR_BACKUP_AGENT, "Backup")
                        .add(elem("activity")
                                .a("name", CloneRename.ATTR_NAME, ".Foo")
                                .a("taskAffinity", CloneRename.ATTR_TASK_AFFINITY, IG + ".foo")
                                .a("process", CloneRename.ATTR_PROCESS, ":mqtt")
                                .a("permission", CloneRename.ATTR_PERMISSION, IG + ".permission.X"))
                        .add(elem("activity")
                                .a("name", CloneRename.ATTR_NAME, "com.instagram.mainactivity.MainActivity")
                                .a("label", CloneRename.ATTR_LABEL, OTHER_LABEL)
                                .a("taskAffinity", CloneRename.ATTR_TASK_AFFINITY, "com.instagram.direct")
                                .a("process", CloneRename.ATTR_PROCESS, IG + ":browser")
                                .a("parentActivityName", CloneRename.ATTR_PARENT_ACTIVITY_NAME, ".Foo"))
                        .add(elem("activity-alias")
                                .a("name", CloneRename.ATTR_NAME, "com.instagram.android.activity.MainTabActivity")
                                .a("label", CloneRename.ATTR_LABEL, APP_LABEL)
                                .a("targetActivity", CloneRename.ATTR_TARGET_ACTIVITY, ".Foo"))
                        .add(elem("service")
                                .a("name", CloneRename.ATTR_NAME, "Svc")
                                .a("process", CloneRename.ATTR_PROCESS, IG)
                                .a("permission", CloneRename.ATTR_PERMISSION, "com.google.android.c2dm.permission.SEND"))
                        .add(elem("receiver")
                                .a("name", CloneRename.ATTR_NAME, ".Recv")
                                .a("permission", CloneRename.ATTR_PERMISSION, "com.facebook.permission.prod.FB_APP")
                                .add(elem("intent-filter")
                                        .add(elem("action").a("name", CloneRename.ATTR_NAME, IG + ".ACTION"))
                                        .add(elem("category").a("name", CloneRename.ATTR_NAME, IG))))
                        .add(elem("provider")
                                .a("name", CloneRename.ATTR_NAME, "androidx.core.content.FileProvider")
                                .a("authorities", CloneRename.ATTR_AUTHORITIES,
                                        IG + ".fileprovider;com.instagram.fileprovider")
                                .a("readPermission", CloneRename.ATTR_READ_PERMISSION, IG + ".permission.X")
                                .a("writePermission", CloneRename.ATTR_WRITE_PERMISSION, "android.permission.WRITE_X")
                                .add(elem("path-permission")
                                        .a("permission", CloneRename.ATTR_PERMISSION, IG + ".permission.X")))
                        .add(elem("meta-data")
                                .a("name", CloneRename.ATTR_NAME, "com.facebook.sdk.ApplicationId")
                                .a("value", CloneRename.ATTR_VALUE, IG + ".keep")));
    }

    // ---- manifest rules ----------------------------------------------------------------

    @Test public void renamesEveryRuleAndLeavesTheRest() throws IOException {
        CloneRename.Result r = CloneRename.rename(write(instagram()), IG, NEW, "IG Two");
        Node m = read(r.manifest);
        assertEquals(NEW, m.get("package"));

        // Permissions the app owns move; relative ones and foreign uses stay.
        assertNotNull(m.one("permission", "name", NEW + ".permission.X"));
        assertNotNull(m.one("permission", "name", ".permission.RELATIVE"));
        assertNotNull(m.one("uses-permission", "name", NEW + ".permission.X"));
        assertNotNull(m.one("uses-permission", "name", "com.google.android.c2dm.permission.RECEIVE"));
        assertNotNull(m.one("uses-permission", "name", "android.permission.INTERNET"));
        // Defined under someone else's name: own copy per clone, and its uses follow.
        assertEquals(Arrays.asList("com.facebook.permission.prod.FB_APP"), r.foreignPermissions);
        String fb = "com.facebook.permission.prod.FB_APP." + NEW;
        assertNotNull(m.one("permission", "name", fb));
        assertNotNull(m.one("uses-permission", "name", fb));

        Node app = m.all("application").get(0);
        assertEquals("IG Two", app.get("label"));
        assertEquals(STR, app.attr("label").type);
        assertEquals(IG + ".InstagramApplication", app.get("name"));
        assertEquals("", app.get("taskAffinity"));
        assertEquals(IG + ".Backup", app.get("backupAgent"));

        Node foo = m.one("activity", "name", IG + ".Foo");
        assertEquals(NEW + ".foo", foo.get("taskAffinity"));
        assertEquals(":mqtt", foo.get("process"));
        assertEquals(NEW + ".permission.X", foo.get("permission"));

        Node main = m.one("activity", "name", "com.instagram.mainactivity.MainActivity");
        assertEquals(OTHER_LABEL, main.get("label"));
        assertEquals(REF, main.attr("label").type);
        assertEquals("com.instagram.direct." + NEW, main.get("taskAffinity"));
        assertEquals(NEW + ":browser", main.get("process"));
        assertEquals(IG + ".Foo", main.get("parentActivityName"));

        // Class names stay in the old Java package, even when they start with it.
        Node alias = m.one("activity-alias", "name", "com.instagram.android.activity.MainTabActivity");
        assertEquals("IG Two", alias.get("label"));
        assertEquals(STR, alias.attr("label").type);
        assertEquals(IG + ".Foo", alias.get("targetActivity"));

        Node svc = m.one("service", "name", IG + ".Svc");
        assertEquals(NEW, svc.get("process"));
        assertEquals("com.google.android.c2dm.permission.SEND", svc.get("permission"));
        assertEquals(fb, m.one("receiver", "name", IG + ".Recv").get("permission"));

        assertEquals(IG + ".ACTION", m.all("action").get(0).get("name"));
        assertEquals(NEW, m.all("category").get(0).get("name"));

        Node provider = m.all("provider").get(0);
        assertEquals(NEW + ".fileprovider;com.instagram.fileprovider." + NEW, provider.get("authorities"));
        assertEquals(NEW + ".permission.X", provider.get("readPermission"));
        assertEquals("android.permission.WRITE_X", provider.get("writePermission"));
        assertEquals(NEW + ".permission.X", m.all("path-permission").get(0).get("permission"));

        assertEquals(IG + ".keep", m.all("meta-data").get(0).get("value"));
        assertFalse(r.changes.isEmpty());
    }

    @Test public void noLabelKeepsTheReference() throws IOException {
        Node m = read(CloneRename.renameManifest(write(instagram()), IG, NEW, "  "));
        Node app = m.all("application").get(0);
        assertEquals(APP_LABEL, app.get("label"));
        assertEquals(REF, app.attr("label").type);
        assertEquals(APP_LABEL, m.all("activity-alias").get(0).get("label"));
        assertEquals(NEW, m.get("package"));
    }

    @Test public void splitManifestRenames() throws IOException {
        Node split = elem("manifest").plain("package", IG).plain("split", "config.arm64_v8a")
                .add(elem("application").a("hasCode", 0x0101000c, "false"));
        Node m = read(CloneRename.renameManifest(write(split), IG, NEW, "IG Two"));
        assertEquals(NEW, m.get("package"));
        assertEquals("config.arm64_v8a", m.get("split"));
    }

    @Test public void sharedUserIdFollows() throws IOException {
        Node own = elem("manifest").plain("package", IG).a("sharedUserId", CloneRename.ATTR_SHARED_USER_ID, IG + ".uid");
        assertEquals(NEW + ".uid", read(CloneRename.renameManifest(write(own), IG, NEW, null)).get("sharedUserId"));
        Node other = elem("manifest").plain("package", IG).a("sharedUserId", CloneRename.ATTR_SHARED_USER_ID, "com.facebook.uid");
        assertEquals("com.facebook.uid." + NEW, read(CloneRename.renameManifest(write(other), IG, NEW, null)).get("sharedUserId"));
    }

    @Test public void matchesByNameWhenThereIsNoResourceId() throws IOException {
        Node m = elem("manifest").plain("package", IG)
                .add(elem("application").add(elem("provider")
                        .attrsByName("authorities", IG + ".x")));
        Node out = read(CloneRename.renameManifest(write(m), IG, NEW, null));
        assertEquals(NEW + ".x", out.all("provider").get(0).get("authorities"));
    }

    @Test public void sameInputGivesTheSameBytes() throws IOException {
        byte[] in = write(instagram());
        assertArrayEquals(CloneRename.renameManifest(in, IG, NEW, "IG Two"),
                CloneRename.renameManifest(in, IG, NEW, "IG Two"));
    }

    @Test public void wrongOldPackageThrows() throws IOException {
        byte[] in = write(instagram());
        try {
            CloneRename.renameManifest(in, "com.other.app", NEW, null);
            fail();
        } catch (IllegalArgumentException expected) { }
    }

    // ---- names -------------------------------------------------------------------------

    @Test public void nameRules() {
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName("com.eclipse.instagram"));
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName("  a.b  "));
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName("A1.b_2.C"));
        assertEquals(CloneRename.Problem.EMPTY, CloneRename.checkName(null));
        assertEquals(CloneRename.Problem.EMPTY, CloneRename.checkName("   "));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("instagram"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com..x"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName(".com.x"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com.x."));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com.1x"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com._x"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com.my-app"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com.new.app"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com.ïg"));
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName("com.a b"));
        StringBuilder longName = new StringBuilder("a");
        while (longName.length() < 224) longName.append(".a");
        assertEquals(CloneRename.Problem.INVALID, CloneRename.checkName(longName.toString()));
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName(longName.substring(0, 223)));
        assertEquals(CloneRename.Problem.OFFICIAL, CloneRename.checkName("com.instagram.android"));
        assertEquals(CloneRename.Problem.OFFICIAL, CloneRename.checkName(" com.instagram.android "));
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName("com.instagram.Android"));
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName("com.instagram.android2"));
        assertEquals(CloneRename.Problem.OURS, CloneRename.checkName("ps.reso.instaeclipse"));
        assertEquals(CloneRename.Problem.OURS, CloneRename.checkName("ps.reso.instaeclipse.ig"));
        assertEquals(CloneRename.Problem.NONE, CloneRename.checkName("ps.reso.instaeclipse2"));
    }

    @Test public void suggestSkipsTakenNames() {
        assertEquals("com.eclipse.instagram", CloneRename.suggest(n -> false));
        Set<String> taken = new HashSet<>(Arrays.asList("com.eclipse.instagram", "com.eclipse.instagram2"));
        assertEquals("com.eclipse.instagram3", CloneRename.suggest(taken::contains));
    }

    @Test public void certCompare() {
        byte[] ours = {1, 2, 3};
        assertTrue(CloneRename.signedBy(new byte[][]{{9}, {1, 2, 3}}, ours));
        assertFalse(CloneRename.signedBy(new byte[][]{{1, 2}}, ours));
        assertFalse(CloneRename.signedBy(new byte[0][], ours));
        assertFalse(CloneRename.signedBy(new byte[][]{null}, ours));
        assertFalse(CloneRename.signedBy(new byte[][]{{}}, new byte[0]));
        assertFalse(CloneRename.signedBy(null, ours));
        assertFalse(CloneRename.signedBy(new byte[][]{{1}}, null));
    }

    @Test public void v1SignatureNames() {
        assertTrue(CloneRename.isV1Signature("META-INF/CERT.SF"));
        assertTrue(CloneRename.isV1Signature("META-INF/cert.rsa"));
        assertTrue(CloneRename.isV1Signature("META-INF/X.EC"));
        assertTrue(CloneRename.isV1Signature("META-INF/X.DSA"));
        assertTrue(CloneRename.isV1Signature("META-INF/MANIFEST.MF"));
        assertFalse(CloneRename.isV1Signature("META-INF/services/a.SF"));
        assertFalse(CloneRename.isV1Signature("META-INF/version.properties"));
        assertFalse(CloneRename.isV1Signature("assets/CERT.SF"));
    }

    // ---- apk ---------------------------------------------------------------------------

    @Test public void renameApkReplacesManifestAndDropsV1Signature() throws IOException {
        File apk = folder.newFile("base.apk");
        byte[] so = new byte[10000];
        Arrays.fill(so, (byte) 7);
        byte[] arsc = "arsc".getBytes(StandardCharsets.UTF_8);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(apk))) {
            put(out, "AndroidManifest.xml", write(instagram()), false);
            put(out, "classes.dex", "dex".getBytes(StandardCharsets.UTF_8), false);
            put(out, "resources.arsc", arsc, true);
            put(out, "lib/arm64-v8a/libx.so", so, true);
            put(out, "META-INF/MANIFEST.MF", "m".getBytes(StandardCharsets.UTF_8), false);
            put(out, "META-INF/CERT.SF", "s".getBytes(StandardCharsets.UTF_8), false);
            put(out, "META-INF/CERT.RSA", "r".getBytes(StandardCharsets.UTF_8), false);
            put(out, "META-INF/services/keep", "k".getBytes(StandardCharsets.UTF_8), false);
        }

        CloneRename.Result r = CloneRename.renameApk(apk, IG, NEW, "IG Two");
        assertFalse(r.changes.isEmpty());

        try (ZipFile zip = new ZipFile(apk)) {
            assertNull(zip.getEntry("META-INF/CERT.SF"));
            assertNull(zip.getEntry("META-INF/CERT.RSA"));
            assertNull(zip.getEntry("META-INF/MANIFEST.MF"));
            assertNotNull(zip.getEntry("META-INF/services/keep"));
            assertNotNull(zip.getEntry("classes.dex"));
            assertEquals(ZipEntry.STORED, zip.getEntry("lib/arm64-v8a/libx.so").getMethod());
            assertEquals(ZipEntry.STORED, zip.getEntry("resources.arsc").getMethod());
            assertArrayEquals(so, readAll(zip, "lib/arm64-v8a/libx.so"));
            assertArrayEquals(arsc, readAll(zip, "resources.arsc"));
            Node m = read(readAll(zip, "AndroidManifest.xml"));
            assertEquals(NEW, m.get("package"));
        }
        try (ZFile z = ZFile.openReadOnly(apk)) {
            assertEquals(0, dataOffset(z.get("lib/arm64-v8a/libx.so")) % 16384);
            assertEquals(0, dataOffset(z.get("resources.arsc")) % 4);
        }
    }

    @Test public void renameApkOfAnotherAppThrowsAndKeepsIt() throws IOException {
        File apk = folder.newFile("other.apk");
        byte[] manifest = write(elem("manifest").plain("package", "com.other.app"));
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(apk))) {
            put(out, "AndroidManifest.xml", manifest, false);
        }
        try {
            CloneRename.renameApk(apk, IG, NEW, null);
            fail();
        } catch (IllegalArgumentException expected) { }
        try (ZipFile zip = new ZipFile(apk)) {
            assertArrayEquals(manifest, readAll(zip, "AndroidManifest.xml"));
        }
    }

    private static long dataOffset(StoredEntry e) {
        return e.getCentralDirectoryHeader().getOffset() + e.getLocalHeaderSize();
    }

    private static void put(ZipOutputStream out, String name, byte[] data, boolean stored) throws IOException {
        ZipEntry e = new ZipEntry(name);
        if (stored) {
            CRC32 crc = new CRC32();
            crc.update(data);
            e.setMethod(ZipEntry.STORED);
            e.setSize(data.length);
            e.setCompressedSize(data.length);
            e.setCrc(crc.getValue());
        }
        out.putNextEntry(e);
        out.write(data);
        out.closeEntry();
    }

    private static byte[] readAll(ZipFile zip, String name) throws IOException {
        try (java.io.InputStream in = zip.getInputStream(zip.getEntry(name))) {
            return in.readAllBytes();
        }
    }
}
