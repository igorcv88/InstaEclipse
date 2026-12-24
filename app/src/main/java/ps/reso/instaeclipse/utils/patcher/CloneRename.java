package ps.reso.instaeclipse.utils.patcher;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import com.android.tools.build.apkzlib.zip.AlignmentRule;
import com.android.tools.build.apkzlib.zip.AlignmentRules;
import com.android.tools.build.apkzlib.zip.StoredEntry;
import com.android.tools.build.apkzlib.zip.ZFile;
import com.android.tools.build.apkzlib.zip.ZFileOptions;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;

/**
 * Turns Instagram into a separate app under another package name, so it installs next to the
 * real one. Only the manifest changes: the code stays in its own Java packages, so relative
 * class names are written out in full, and everything Android keeps unique per phone
 * (provider authorities, permissions the app defines, task affinities, process names) gets
 * the new name so the two copies never clash.
 */
public final class CloneRename {

    public enum Problem { NONE, EMPTY, INVALID, OFFICIAL, OURS, TAKEN }

    /** The name offered first; the next ones get 2, 3, ... on the end. */
    public static final String DEFAULT_NAME = "com.eclipse.instagram";

    static final String OFFICIAL = "com.instagram.android";
    static final String OURS = "ps.reso.instaeclipse";
    static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String MANIFEST = "AndroidManifest.xml";

    // android:* attribute resource ids (android.R.attr).
    static final int ATTR_LABEL = 0x01010001;
    static final int ATTR_NAME = 0x01010003;
    static final int ATTR_MANAGE_SPACE_ACTIVITY = 0x01010004;
    static final int ATTR_PERMISSION = 0x01010006;
    static final int ATTR_READ_PERMISSION = 0x01010007;
    static final int ATTR_WRITE_PERMISSION = 0x01010008;
    static final int ATTR_SHARED_USER_ID = 0x0101000b;
    static final int ATTR_PROCESS = 0x01010011;
    static final int ATTR_TASK_AFFINITY = 0x01010012;
    static final int ATTR_AUTHORITIES = 0x01010018;
    static final int ATTR_VALUE = 0x01010024;
    static final int ATTR_TARGET_ACTIVITY = 0x01010202;
    static final int ATTR_BACKUP_AGENT = 0x0101027f;
    static final int ATTR_PARENT_ACTIVITY_NAME = 0x010103a7;
    static final int ATTR_APP_COMPONENT_FACTORY = 0x0101057a;
    static final int ATTR_ZYGOTE_PRELOAD_NAME = 0x0101059d;

    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");
    private static final Set<String> KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "false",
            "final", "finally", "float", "for", "goto", "if", "implements", "import",
            "instanceof", "int", "interface", "long", "native", "new", "null", "package",
            "private", "protected", "public", "return", "short", "static", "strictfp", "super",
            "switch", "synchronized", "this", "throw", "throws", "transient", "true", "try",
            "void", "volatile", "while"));
    private static final Set<String> COMPONENTS = new HashSet<>(Arrays.asList(
            "activity", "activity-alias", "service", "receiver", "provider", "application",
            "instrumentation"));
    private static final Set<String> PERMISSION_DEFS = new HashSet<>(Arrays.asList(
            "permission", "permission-group", "permission-tree"));
    private static final Set<String> LABELLED = new HashSet<>(Arrays.asList(
            "activity", "activity-alias", "intent-filter"));

    private CloneRename() { }

    /** What one rename did: the new manifest and a line per change, for the patch log. */
    public static final class Result {
        public final byte[] manifest;
        public final List<String> changes;
        /** Permissions the app defines outside its own package name (given the new name too). */
        public final List<String> foreignPermissions;

        Result(byte[] manifest, List<String> changes, List<String> foreignPermissions) {
            this.manifest = manifest;
            this.changes = Collections.unmodifiableList(changes);
            this.foreignPermissions = Collections.unmodifiableList(foreignPermissions);
        }
    }

    // ---- names -------------------------------------------------------------------------

    /** Whether {@code pkg} can be the clone's package name, without asking the phone. */
    public static Problem checkName(String pkg) {
        if (pkg == null) return Problem.EMPTY;
        String name = pkg.trim();
        if (name.isEmpty()) return Problem.EMPTY;
        if (name.length() > 223) return Problem.INVALID;
        String[] parts = name.split("\\.", -1);
        if (parts.length < 2) return Problem.INVALID;
        for (String part : parts) {
            if (!SEGMENT.matcher(part).matches() || KEYWORDS.contains(part)) return Problem.INVALID;
        }
        if (OFFICIAL.equals(name)) return Problem.OFFICIAL;
        if (name.equals(OURS) || name.startsWith(OURS + ".")) return Problem.OURS;
        return Problem.NONE;
    }

    /**
     * TAKEN when another app already has the name; NONE when it is free or is an earlier
     * clone signed with {@code ourCertDer} (installing again updates it).
     */
    public static Problem checkOnPhone(Context ctx, String pkg, byte[] ourCertDer) {
        PackageInfo info;
        try {
            info = ctx.getPackageManager().getPackageInfo(pkg.trim(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (PackageManager.NameNotFoundException e) {
            return Problem.NONE;
        }
        return signedBy(signers(info), ourCertDer) ? Problem.NONE : Problem.TAKEN;
    }

    private static byte[][] signers(PackageInfo info) {
        SigningInfo signing = info == null ? null : info.signingInfo;
        if (signing == null) return new byte[0][];
        Signature[] sigs = signing.hasMultipleSigners()
                ? signing.getApkContentsSigners() : signing.getSigningCertificateHistory();
        if (sigs == null) return new byte[0][];
        byte[][] out = new byte[sigs.length][];
        for (int i = 0; i < sigs.length; i++) out[i] = sigs[i] == null ? null : sigs[i].toByteArray();
        return out;
    }

    /** True when one of {@code signers} is exactly {@code cert} (DER bytes). */
    static boolean signedBy(byte[][] signers, byte[] cert) {
        if (signers == null || cert == null || cert.length == 0) return false;
        for (byte[] s : signers) if (s != null && Arrays.equals(s, cert)) return true;
        return false;
    }

    /** {@link #DEFAULT_NAME}, else the first of ...2, ...3 that {@code taken} says is free. */
    public static String suggest(Predicate<String> taken) {
        if (!taken.test(DEFAULT_NAME)) return DEFAULT_NAME;
        for (int i = 2; ; i++) {
            String name = DEFAULT_NAME + i;
            if (!taken.test(name)) return name;
        }
    }

    // ---- manifest ----------------------------------------------------------------------

    /** The binary manifest {@code axml} under {@code newPkg}; see {@link #rename}. */
    public static byte[] renameManifest(byte[] axml, String oldPkg, String newPkg, String label)
            throws IOException {
        return rename(axml, oldPkg, newPkg, label).manifest;
    }

    /**
     * Rewrites a binary AndroidManifest.xml (base or split) from {@code oldPkg} to
     * {@code newPkg}. {@code label}, when not blank, becomes the app's name on the launcher.
     * Throws IllegalArgumentException when the manifest isn't {@code oldPkg}'s.
     */
    public static Result rename(byte[] axml, String oldPkg, String newPkg, String label)
            throws IOException {
        if (checkName(newPkg) == Problem.INVALID || checkName(newPkg) == Problem.EMPTY) {
            throw new IllegalArgumentException("bad package name " + newPkg);
        }
        Scan scan = new Scan();
        new AxmlReader(axml).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                return scan.node(name);
            }
        });
        if (!oldPkg.equals(scan.pkg)) {
            throw new IllegalArgumentException("manifest package is " + scan.pkg + ", not " + oldPkg);
        }
        Rewriter r = new Rewriter(oldPkg, newPkg.trim(),
                label == null || label.trim().isEmpty() ? null : label.trim(), scan);
        AxmlWriter writer = new AxmlWriter();
        new AxmlReader(axml).accept(new AxmlVisitor(writer) {
            @Override public NodeVisitor child(String ns, String name) {
                return r.wrap(super.child(ns, name), name);
            }
        });
        return new Result(writer.toByteArray(), r.changes, r.foreign);
    }

    /** First pass: the package, the permissions the app defines and the app's label. */
    private static final class Scan {
        String pkg;
        final Set<String> definedPermissions = new HashSet<>();
        int appLabelType = -1;
        Object appLabel;

        NodeVisitor node(String element) {
            return new NodeVisitor() {
                @Override public NodeVisitor child(String ns, String name) {
                    return node(name);
                }

                @Override public void attr(String ns, String name, int resId, int type, Object obj) {
                    if ("manifest".equals(element) && ns == null && "package".equals(name)
                            && obj instanceof String) {
                        pkg = (String) obj;
                    } else if (PERMISSION_DEFS.contains(element) && is(ns, name, resId, ATTR_NAME, "name")
                            && obj instanceof String) {
                        definedPermissions.add((String) obj);
                    } else if ("application".equals(element) && is(ns, name, resId, ATTR_LABEL, "label")) {
                        appLabelType = type;
                        appLabel = obj;
                    }
                }
            };
        }
    }

    /** Second pass: copies every node, changing only the attributes listed in the rules. */
    private static final class Rewriter {
        final String oldPkg, newPkg, label;
        final Scan scan;
        final List<String> changes = new ArrayList<>();
        final List<String> foreign = new ArrayList<>();

        Rewriter(String oldPkg, String newPkg, String label, Scan scan) {
            this.oldPkg = oldPkg;
            this.newPkg = newPkg;
            this.label = label;
            this.scan = scan;
            List<String> defined = new ArrayList<>(scan.definedPermissions);
            Collections.sort(defined);
            for (String p : defined) {
                if (!p.startsWith(".") && !p.startsWith(oldPkg + ".") && !p.startsWith("android.")) {
                    foreign.add(p);
                }
            }
        }

        NodeVisitor wrap(NodeVisitor out, String element) {
            if (out == null) return null;
            return new NodeVisitor(out) {
                /** meta-data android:name, read before its value (attributes come sorted by id). */
                String metaName;

                @Override public NodeVisitor child(String ns, String name) {
                    return wrap(super.child(ns, name), name);
                }

                @Override public void attr(String ns, String name, int resId, int type, Object obj) {
                    if ("meta-data".equals(element) && is(ns, name, resId, ATTR_NAME, "name")
                            && obj instanceof String) {
                        metaName = (String) obj;
                    }
                    if (label != null && isLabel(element, ns, name, resId, type, obj)
                            && !(type == NodeVisitor.TYPE_STRING && label.equals(obj))) {
                        change(element, "label", type == NodeVisitor.TYPE_REFERENCE && obj instanceof Integer
                                ? String.format(Locale.ROOT, "@0x%08x", (Integer) obj) : String.valueOf(obj), label);
                        super.attr(ns, name, resId, NodeVisitor.TYPE_STRING, label);
                        return;
                    }
                    if (obj instanceof String) {
                        String before = (String) obj;
                        String after = rewrite(element, ns, name, resId, before, metaName);
                        if (!before.equals(after)) {
                            change(element, name, before, after);
                            obj = after;
                        }
                    }
                    super.attr(ns, name, resId, type, obj);
                }
            };
        }

        private boolean isLabel(String element, String ns, String name, int resId, int type, Object obj) {
            if (!is(ns, name, resId, ATTR_LABEL, "label")) return false;
            if ("application".equals(element)) return true;
            return LABELLED.contains(element) && scan.appLabel != null
                    && type == scan.appLabelType && scan.appLabel.equals(obj);
        }

        private void change(String element, String attr, String before, String after) {
            changes.add(element + " " + attr + ": " + before + " -> " + after);
        }

        String rewrite(String element, String ns, String name, int resId, String v, String metaName) {
            if ("manifest".equals(element) && ns == null && "package".equals(name)) return newPkg;
            if ("manifest".equals(element) && is(ns, name, resId, ATTR_SHARED_USER_ID, "sharedUserId")) {
                return own(v) ? swap(v) : v + "." + newPkg;
            }
            if (is(ns, name, resId, ATTR_AUTHORITIES, "authorities")) {
                String[] items = v.split(";", -1);
                for (int i = 0; i < items.length; i++) {
                    String item = items[i].trim();
                    if (item.isEmpty()) continue;
                    items[i] = own(item) ? swap(item) : item + "." + newPkg;
                }
                return String.join(";", items);
            }
            if (is(ns, name, resId, ATTR_PERMISSION, "permission")
                    || is(ns, name, resId, ATTR_READ_PERMISSION, "readPermission")
                    || is(ns, name, resId, ATTR_WRITE_PERMISSION, "writePermission")
                    || ((PERMISSION_DEFS.contains(element) || "uses-permission".equals(element)
                    || "uses-permission-sdk-23".equals(element))
                    && is(ns, name, resId, ATTR_NAME, "name"))) {
                return permission(v);
            }
            if (is(ns, name, resId, ATTR_TASK_AFFINITY, "taskAffinity")) {
                if (v.isEmpty()) return v;
                return own(v) ? swap(v) : v + "." + newPkg;
            }
            if (is(ns, name, resId, ATTR_PROCESS, "process")) {
                return own(v) ? swap(v) : v;
            }
            if (COMPONENTS.contains(element) && isClassAttr(element, ns, name, resId)) {
                return className(v);
            }
            // Push intent filters name the app itself as their category.
            if ("category".equals(element) && is(ns, name, resId, ATTR_NAME, "name") && v.equals(oldPkg)) {
                return newPkg;
            }
            if ("meta-data".equals(element) && is(ns, name, resId, ATTR_VALUE, "value")
                    && ("android.support.PARENT_ACTIVITY".equals(metaName)) && v.startsWith(".")) {
                return oldPkg + v;
            }
            return v;
        }

        private static boolean isClassAttr(String element, String ns, String name, int resId) {
            return is(ns, name, resId, ATTR_NAME, "name")
                    || is(ns, name, resId, ATTR_TARGET_ACTIVITY, "targetActivity")
                    || is(ns, name, resId, ATTR_PARENT_ACTIVITY_NAME, "parentActivityName")
                    || ("application".equals(element)
                    && (is(ns, name, resId, ATTR_BACKUP_AGENT, "backupAgent")
                    || is(ns, name, resId, ATTR_MANAGE_SPACE_ACTIVITY, "manageSpaceActivity")
                    || is(ns, name, resId, ATTR_APP_COMPONENT_FACTORY, "appComponentFactory")
                    || is(ns, name, resId, ATTR_ZYGOTE_PRELOAD_NAME, "zygotePreloadName")));
        }

        /** Relative class names keep pointing at the code, which stays in the old package. */
        private String className(String v) {
            if (v.isEmpty()) return v;
            if (v.startsWith(".")) return oldPkg + v;
            if (v.indexOf('.') < 0) return oldPkg + "." + v;
            return v;
        }

        private String permission(String v) {
            if (v.startsWith(oldPkg + ".")) return swap(v);
            // Defined here under someone else's name: Android refuses a second app with
            // another key defining it, so the clone's copy gets its own name.
            if (foreign.contains(v)) return v + "." + newPkg;
            return v;
        }

        /** The old package itself, or a name under it (".", ":" or "/" after it). */
        private boolean own(String v) {
            if (!v.startsWith(oldPkg)) return false;
            if (v.length() == oldPkg.length()) return true;
            char c = v.charAt(oldPkg.length());
            return c == '.' || c == ':' || c == '/';
        }

        private String swap(String v) {
            return newPkg + v.substring(oldPkg.length());
        }
    }

    /** android:{@code want}: by resource id when the file has one, else by name. */
    static boolean is(String ns, String name, int resId, int wantId, String wantName) {
        if (resId != 0) return resId == wantId;
        return ANDROID_NS.equals(ns) && wantName.equals(name);
    }

    // ---- apk ---------------------------------------------------------------------------

    private static ZFileOptions zipOptions() {
        return new ZFileOptions().setAlignmentRule(AlignmentRules.compose(new AlignmentRule[]{
                AlignmentRules.constantForSuffix(".so", 16384),
                AlignmentRules.constantForSuffix("resources.arsc", 4)}));
    }

    /**
     * Renames the apk in place: its manifest goes through {@link #rename} and the old v1
     * signature files go (the file gets signed again later). Other entries stay as they were.
     */
    public static Result renameApk(File apk, String oldPkg, String newPkg, String label)
            throws IOException {
        Result result;
        try (ZFile zip = ZFile.openReadWrite(apk, zipOptions())) {
            StoredEntry manifest = zip.get(MANIFEST);
            if (manifest == null) throw new IOException("no " + MANIFEST + " in " + apk.getName());
            result = rename(manifest.read(), oldPkg, newPkg, label);
            List<StoredEntry> drop = new ArrayList<>();
            for (StoredEntry e : zip.entries()) {
                if (isV1Signature(e.getCentralDirectoryHeader().getName())) drop.add(e);
            }
            for (StoredEntry e : drop) e.delete();
            zip.add(MANIFEST, new ByteArrayInputStream(result.manifest));
            zip.realign();
        }
        try (ZFile check = ZFile.openReadOnly(apk)) {
            StoredEntry back = check.get(MANIFEST);
            if (back == null || !Arrays.equals(back.read(), result.manifest)) {
                throw new IOException("renamed manifest did not read back in " + apk.getName());
            }
        }
        return result;
    }

    /** META-INF/MANIFEST.MF and the .SF/.RSA/.DSA/.EC files right under META-INF. */
    static boolean isV1Signature(String entry) {
        if (!entry.startsWith("META-INF/")) return false;
        String rest = entry.substring("META-INF/".length());
        if (rest.isEmpty() || rest.indexOf('/') >= 0) return false;
        String upper = rest.toUpperCase(Locale.ROOT);
        return upper.equals("MANIFEST.MF") || upper.endsWith(".SF") || upper.endsWith(".RSA")
                || upper.endsWith(".DSA") || upper.endsWith(".EC");
    }
}
