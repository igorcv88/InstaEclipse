package ps.reso.instaeclipse.mods.ghost;

import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

import ps.reso.instaeclipse.utils.feature.FeatureFlags;

/**
 * Regression (pr.82 → pr.100): turning on Seen After Keep disabled the once/twice → permanent
 * rewrite, so new view-once/twice models arrived without media versions and nothing was saved.
 * The rewrite must follow only its own toggle, for all four receipt combinations.
 */
public class PermanentRewriteIndependenceTest {
    private final boolean permanent = FeatureFlags.permanentViewMode, afterKeep = FeatureFlags.viewOnceSeenAfterKeep,
            ghostSeen = FeatureFlags.isGhostSeen, ghostVisual = FeatureFlags.isGhostViewOnce;

    @After public void restore() {
        FeatureFlags.permanentViewMode = permanent;
        FeatureFlags.viewOnceSeenAfterKeep = afterKeep;
        FeatureFlags.isGhostSeen = ghostSeen;
        FeatureFlags.isGhostViewOnce = ghostVisual;
    }

    @Test public void receiptSettingsNeverDisableTheRewrite() {
        for (boolean keep : new boolean[]{false, true})
            for (boolean dm : new boolean[]{false, true})
                for (boolean visual : new boolean[]{false, true}) {
                    FeatureFlags.viewOnceSeenAfterKeep = keep;
                    FeatureFlags.isGhostSeen = dm;
                    FeatureFlags.isGhostViewOnce = visual;
                    FeatureFlags.permanentViewMode = true;
                    assertTrue("keep=" + keep + " dm=" + dm + " visual=" + visual, GhostPermanentViewHook.rewriteActive());
                    FeatureFlags.permanentViewMode = false;
                    assertFalse(GhostPermanentViewHook.rewriteActive());
                }
    }
}
