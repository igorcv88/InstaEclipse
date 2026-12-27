package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ps.reso.instaeclipse.BuildConfig;

public class ReleaseVersionTest {

    /** The release workflow counts up from 1.0.0 (102): 1.0.N has code 102 + N, and so must every build it makes. */
    @Test
    public void versionNameAndCodeCountUpTogetherFrom1_0_0() {
        java.util.regex.Matcher name = java.util.regex.Pattern.compile("1\\.0\\.(\\d+)(-(?:pr|ci)\\.\\d+)?( Debug)?")
                .matcher(BuildConfig.VERSION_NAME);
        assertTrue(BuildConfig.VERSION_NAME, name.matches());
        assertEquals(BuildConfig.VERBOSE_LOG, name.group(3) != null);
        int code = 102 + Integer.parseInt(name.group(1));
        if (name.group(2) != null) code--; // a preview sits one below its release
        // 100 was online for a day and OTA 1 belongs to it; the tester build is one below its release.
        if (BuildConfig.VERBOSE_LOG && !BuildConfig.DEBUG) code--;
        assertEquals(code, BuildConfig.VERSION_CODE);
        assertTrue("must update over the original 0.8.3 beta (code 21)", BuildConfig.VERSION_CODE > 21);
    }

    @Test
    public void targetsMatchTheCompatibilityLists() {
        assertEquals("454.0.0.0.55", ExportBrand.TARGET_INSTAGRAM);
        assertEquals(ExportBrand.TARGET_INSTAGRAM, IgCompat.CHECKED_OFFLINE[0]);
        // This fork's build has not run on a phone yet: a version is added here only after it has.
        assertEquals(0, IgCompat.DEVICE_TESTED.length);
        assertEquals("https://www.apkmirror.com/apk/instagram/instagram-instagram/instagram-454-0-0-0-55-release/",
                ExportBrand.apkMirrorUrl(ExportBrand.TARGET_INSTAGRAM));
    }

    @Test
    public void releaseHeadingIsVersionedOrHasVerifiedInstagramTarget() throws Exception {
        java.nio.file.Path p = java.nio.file.Paths.get("CHANGELOG.md");
        if (!java.nio.file.Files.exists(p)) p = java.nio.file.Paths.get("..", "CHANGELOG.md");
        String first = null;
        for (String l : java.nio.file.Files.readAllLines(p, java.nio.charset.StandardCharsets.UTF_8)) {
            // Keep a Changelog's "## Unreleased" section names no target build; check the first release.
            if (l.startsWith("## ") && !l.trim().equalsIgnoreCase("## Unreleased")) { first = l; break; }
        }
        assertTrue("no release heading", first != null);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("for Instagram (\\S+)").matcher(first);
        if (m.find()) {
            assertTrue("CHANGELOG target " + m.group(1) + " must be in IgCompat.CHECKED_OFFLINE or DEVICE_TESTED",
                    IgCompat.isVerified(IgCompat.classify(m.group(1))));
        } else {
            assertTrue("release heading must identify a verified Instagram target or use the exact dated format",
                    first.matches("## \\d+\\.\\d+\\.\\d+ - \\d{4}-\\d{2}-\\d{2}"));
        }
    }

    @Test
    public void compatibilityMatrixListsEveryCheckedBuild() throws Exception {
        java.nio.file.Path p = java.nio.file.Paths.get("docs", "COMPATIBILITY_MATRIX.md");
        if (!java.nio.file.Files.exists(p)) p = java.nio.file.Paths.get("..", "docs", "COMPATIBILITY_MATRIX.md");
        String doc = new String(java.nio.file.Files.readAllBytes(p), java.nio.charset.StandardCharsets.UTF_8);
        for (String v : IgCompat.CHECKED_OFFLINE) assertTrue(v + " missing from the matrix", doc.contains(v));
        for (String v : IgCompat.DEVICE_TESTED) assertTrue(v + " missing from the matrix", doc.contains(v));
    }
}
