package ps.reso.instaeclipse.utils.feature;

import androidx.annotation.Nullable;

/**
 * What the status block on Home says. Silence from Instagram mostly means it isn't running, so
 * a problem is only named when the phone itself shows it: Meta's Instagram with no framework and
 * no patched copy, or a framework that doesn't have Instagram ticked (or got no answer right
 * after Instagram was opened from Home). An Instagram that answered before never gets an alarm.
 */
public enum HomeStatus {
    CHECKING,
    NO_INSTAGRAM,
    FRAMEWORK_TOO_OLD,
    PAUSED_AFTER_CRASHES,
    SOME_FAILED,
    WORKING,
    /** Meta's Instagram, no framework, nothing patched: InstaEclipse isn't in it at all. */
    NOT_SET_UP,
    /** The framework is there but InstaEclipse isn't running in Instagram. */
    NOT_ACTIVE,
    /** No answer yet, and nothing says why: "Open Instagram to check". */
    NOT_SEEN;

    /** What Home knows about the phone and the chosen Instagram. */
    public static final class Facts {
        public boolean checked, hasInstagram, frameworkTooOld, confirmed;
        @Nullable public DiagnosticReport health;
        /** The Xposed framework's service connected to the app. */
        public boolean framework;
        /** The framework's scope has this Instagram; null when it couldn't be read. */
        @Nullable public Boolean inScope;
        /** The chosen Instagram is Meta's own, not patched or changed. */
        public boolean metaInstagram;
        /** Another Instagram that may carry InstaEclipse is installed: patched here, or not Meta's own. */
        public boolean patchedCopy;
        /** This Instagram has reported to the app since it was last installed or updated. */
        public boolean answeredBefore;
        /** It was opened from Home a moment ago and still didn't answer. */
        public boolean openedNoAnswer;
    }

    public static HomeStatus of(Facts f) {
        if (!f.checked) return CHECKING;
        if (!f.hasInstagram) return NO_INSTAGRAM;
        if (f.frameworkTooOld) return FRAMEWORK_TOO_OLD;
        if (f.confirmed) {
            if (f.health != null && f.health.pausedAfterCrashes) return PAUSED_AFTER_CRASHES;
            if (f.health != null && !f.health.failed.isEmpty()) return SOME_FAILED;
            return WORKING;
        }
        if (f.metaInstagram) {
            // The framework itself says Instagram isn't ticked: that holds whatever happened before.
            if (f.framework && Boolean.FALSE.equals(f.inScope)) return NOT_ACTIVE;
            if (f.answeredBefore) return NOT_SEEN;
            if (f.framework && f.openedNoAnswer) return NOT_ACTIVE;
            if (!f.framework && !f.patchedCopy) return NOT_SET_UP;
        }
        return NOT_SEEN;
    }
}
