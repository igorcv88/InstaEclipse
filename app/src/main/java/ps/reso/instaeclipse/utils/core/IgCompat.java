package ps.reso.instaeclipse.utils.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classifies the installed Instagram version against the builds this release was checked on.
 * Pure Java so the rules are unit-tested; the Home screen only maps the result to a row.
 *
 * <p>Two kinds of evidence are kept apart on purpose:
 * <ul>
 *   <li>{@link #DEVICE_TESTED}: a maintainer ran this release on a phone with that exact build.</li>
 *   <li>{@link #CHECKED_OFFLINE}: every hook lookup was run against that exact APK with
 *   tools/hook-verify (reports in docs/hook-verify/). Lookups resolve, but nothing was clicked.</li>
 * </ul>
 * Keep both lists in sync with docs/COMPATIBILITY_MATRIX.md.
 */
public final class IgCompat {

    public enum Status {
        /** Exactly a version this release was tested on with a device. */
        TESTED,
        /** Exactly a version the hooks were checked on offline (hook-verify), not on a device. */
        CHECKED_OFFLINE,
        /** Same major as a checked version, different build: most hooks usually still resolve. */
        UNTESTED_BUILD,
        /** Newer major than anything checked. Lookups may miss until the module is updated. */
        NEWER,
        /** Newer major and an alpha (x.0.0.0.y) build from the Play testing channel. */
        NEWER_ALPHA,
        /** Older than the oldest checked major. */
        OLDER,
        /** Version name couldn't be read or parsed. */
        UNKNOWN
    }

    /**
     * Builds this release was run on with a phone. Empty until the merged 1.0.0 code has really been
     * run on one; upstream's own phone tests (460, 459) were made without this fork's code.
     */
    public static final String[] DEVICE_TESTED = {};

    /**
     * Builds the hook lookups were checked on with tools/hook-verify. Only those whose names
     * {@link IgNames} knows: the Direct media library and the mirror stay off on any other.
     */
    public static final String[] CHECKED_OFFLINE = {ExportBrand.TARGET_INSTAGRAM, "460.0.0.30.74"};

    /** What the rules below go by: the two lists above, or a test's. */
    private static String[] device = DEVICE_TESTED, offline = CHECKED_OFFLINE;

    /** Tests only: the rules on other lists. Null goes back to this build's. */
    static void setListsForTest(String[] deviceTested, String[] checkedOffline) {
        device = deviceTested == null ? DEVICE_TESTED : deviceTested;
        offline = checkedOffline == null ? CHECKED_OFFLINE : checkedOffline;
    }

    /** Versions an over-the-air update added, as Instagram reported them. Empty while none runs. */
    private static volatile String[] fromUpdate = {};

    /** @param list version names with commas between them; anything else in it is ignored */
    public static void setFromUpdate(String list) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (list != null && list.length() <= 2000)
            for (String v : list.split(",")) if (v.matches("\\d+(\\.\\d+){1,6}")) out.add(v);
        fromUpdate = out.toArray(new String[0]);
    }

    /** Checked builds from the hosted list (get.eclipsemods.com/instaeclipse/instagram.json): phone-tested and offline-only. */
    private static volatile String[] hostedDevice = {}, hostedOffline = {};
    /** Newest Instagram builds out there, from the same list: stable, beta and alpha; null when unknown. */
    private static volatile String releasedStable, releasedBeta, releasedAlpha;
    /** The list's own pick, used when nothing else fits; null when unknown. */
    private static volatile String hostedRecommended;

    /** Takes the hosted list's contents (already checked by {@link IgSupportList#parse}); null clears it. */
    public static void setHosted(IgSupportList.Data d) {
        hostedDevice = d == null ? new String[0] : d.device.toArray(new String[0]);
        hostedOffline = d == null ? new String[0] : d.offline.toArray(new String[0]);
        releasedStable = d == null ? null : d.stable;
        releasedBeta = d == null ? null : d.beta;
        releasedAlpha = d == null ? null : d.alpha;
        hostedRecommended = d == null ? null : d.recommended;
    }

    /** Test builds only (Home's debug.ie.igreleased): this as the newest released build of its channel. */
    public static void setReleasedForTest(String v) {
        if (major(v) < 0) return;
        if (isAlpha(v)) releasedAlpha = v; else releasedBeta = v;
    }

    private static String[][] tested() { return new String[][]{device, hostedDevice}; }

    private static String[][] all() { return new String[][]{device, hostedDevice, offline, hostedOffline, fromUpdate}; }

    // Instagram alpha builds look like 458.0.0.0.67: three zero segments after the major.
    private static final Pattern ALPHA = Pattern.compile("^\\d+\\.0\\.0\\.0\\.\\d+$");
    private static final Pattern MAJOR = Pattern.compile("^(\\d+)\\.");

    private IgCompat() {}

    public static Status classify(String versionName) {
        if (versionName == null) return Status.UNKNOWN;
        String v = versionName.trim();
        int major = major(v);
        if (major < 0) return Status.UNKNOWN;
        for (String[] list : tested()) for (String t : list) if (t.equals(v)) return Status.TESTED;
        for (String[] list : all()) for (String t : list) if (t.equals(v)) return Status.CHECKED_OFFLINE;
        int min = Integer.MAX_VALUE, max = -1;
        for (String[] list : all()) {
            for (String t : list) {
                int m = major(t);
                if (m < 0) continue;
                min = Math.min(min, m);
                max = Math.max(max, m);
            }
        }
        if (max < 0) return Status.UNKNOWN;
        if (major > max) return isAlpha(v) ? Status.NEWER_ALPHA : Status.NEWER;
        if (major < min) return Status.OLDER;
        return Status.UNTESTED_BUILD;
    }

    /** True when {@code status} is an exact match with recorded evidence (device or offline). */
    public static boolean isVerified(Status status) {
        return status == Status.TESTED || status == Status.CHECKED_OFFLINE;
    }

    /**
     * The checked build to offer someone on {@code versionName}. Preference order: same major and
     * same channel, same major, same channel, then the main target. "Channel" is alpha
     * (x.0.0.0.y) vs everything else, so an alpha user is never told to leave the testing
     * programme just to get a checked build. Within each rule device-tested builds win over
     * offline-checked ones, then the newest version wins.
     */
    public static String recommendedFor(String versionName) {
        String v = versionName == null ? "" : versionName.trim();
        boolean alpha = isAlpha(v);
        int major = major(v);
        for (int rule = 0; rule < 3; rule++) {
            for (String[] list : new String[][]{device, hostedDevice, offline, hostedOffline}) {
                String best = null;
                for (String t : list) {
                    boolean sameMajor = major >= 0 && major(t) == major;
                    boolean sameChannel = isAlpha(t) == alpha;
                    boolean fits = rule == 0 ? sameMajor && sameChannel : rule == 1 ? sameMajor : sameChannel;
                    if (fits && (best == null || compare(t, best) > 0)) best = t;
                }
                if (best != null) return best;
            }
        }
        String r = hostedRecommended;
        return r != null ? r : ExportBrand.TARGET_INSTAGRAM;
    }

    /**
     * The newest checked build (device-tested, offline-checked or added by an over-the-air update)
     * that is newer than {@code versionName} and on the same channel, or null when there is none.
     * Alpha (x.0.0.0.y) and stable users are never pointed at the other channel.
     */
    public static String newerSupported(String versionName) {
        if (versionName == null) return null;
        String v = versionName.trim();
        if (major(v) < 0) return null;
        boolean alpha = isAlpha(v);
        String best = newestSupported(alpha);
        return best != null && compare(best, v) > 0 ? best : null;
    }

    /** The newest checked build on the alpha channel or on the other one (stable and beta), or null. */
    public static String newestSupported(boolean alpha) {
        String best = null;
        for (String[] list : all()) {
            for (String t : list) {
                if (major(t) < 0 || isAlpha(t) != alpha) continue;
                if (best == null || compare(t, best) > 0) best = t;
            }
        }
        return best;
    }

    /**
     * The newest Instagram released on the channel of {@code versionName} (alpha users: the alpha;
     * everyone else: the newer of stable and beta), from the hosted list. Null when unknown.
     */
    public static String newestReleased(String versionName) {
        if (isAlpha(versionName)) {
            String a = releasedAlpha;
            return a != null && isAlpha(a) ? a : null;
        }
        String best = null;
        for (String t : new String[]{releasedStable, releasedBeta}) {
            if (t == null || isAlpha(t) || major(t) < 0) continue;
            if (best == null || compare(t, best) > 0) best = t;
        }
        return best;
    }

    /**
     * A released Instagram that nothing supports yet, worth a word to someone on {@code versionName}:
     * newer than the newest supported build of that channel, while they are on that build or newer
     * (on it, or likely to update to it). Null when there is nothing to say. Someone older than the
     * newest supported build gets {@link #newerSupported} instead.
     */
    public static String releasedUnsupported(String versionName) {
        if (versionName == null || major(versionName.trim()) < 0) return null;
        String v = versionName.trim();
        String out = newestReleased(v);
        String supported = newestSupported(isAlpha(v));
        if (out == null || supported == null || compare(out, supported) <= 0) return null;
        return compare(v, supported) >= 0 ? out : null;
    }

    /** One-line summary for log exports, e.g. "458.0.0.0.67, 457.0.0.55.73 (offline hook check; no device test)". */
    public static String evidenceSummary() {
        StringBuilder sb = new StringBuilder();
        if (device.length > 0) sb.append(String.join(", ", device)).append(" (device-tested)");
        if (offline.length > 0) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(String.join(", ", offline)).append(" (offline hook check");
            if (device.length == 0) sb.append("; no device test");
            sb.append(')');
        }
        return sb.toString();
    }

    public static boolean isAlpha(String versionName) {
        return versionName != null && ALPHA.matcher(versionName.trim()).matches();
    }

    /** Numeric, segment-by-segment comparison of two version names; non-numeric segments count as 0. */
    public static int compare(String a, String b) {
        String[] x = a.trim().split("\\."), y = b.trim().split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static long num(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static int major(String v) {
        Matcher m = MAJOR.matcher(v);
        if (!m.find()) return -1;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
