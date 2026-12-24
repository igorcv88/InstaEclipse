package ps.reso.instaeclipse.utils.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public class LockGuardTest {

    @Test public void theModuleRefusesALockOffOnlyWhileAPasscodeIsSet() {
        assertFalse(LockGuard.moduleAccepts("lockWholeApp", false, true, true));
        assertFalse(LockGuard.moduleAccepts("lockDirectMessages", false, true, true));
        assertFalse(LockGuard.moduleAccepts("unsent_lock", false, true, true));
        assertTrue(LockGuard.moduleAccepts("lockWholeApp", false, true, false));
    }

    @Test public void turningALockOnOrAnOtherSwitchOffIsAlwaysAccepted() {
        assertTrue(LockGuard.moduleAccepts("lockWholeApp", true, false, true));
        assertTrue(LockGuard.moduleAccepts("lockWholeApp", false, false, true)); // already off
        assertTrue(LockGuard.moduleAccepts("isGhostSeen", false, true, true));
        assertTrue(LockGuard.moduleAccepts("lockDirectAlways", false, true, true));
        assertTrue(LockGuard.moduleAccepts("lockWholeApp", "false", true, true)); // wrong type, not a lock-off
    }

    @Test public void theCompanionAsksInstagramUnlessNothingIsLeftToProtect() {
        assertEquals(LockGuard.Companion.ASK_INSTAGRAM, LockGuard.companion("lockWholeApp", false, true, true, true));
        // Never said (an older InstaEclipse in Instagram): applied as before, it would never answer.
        assertEquals(LockGuard.Companion.APPLY, LockGuard.companion("lockWholeApp", false, true, true, null));
        assertEquals(LockGuard.Companion.APPLY, LockGuard.companion("lockWholeApp", false, true, true, false));
        assertEquals(LockGuard.Companion.APPLY, LockGuard.companion("lockWholeApp", false, true, false, true));
        assertEquals(LockGuard.Companion.APPLY, LockGuard.companion("lockWholeApp", true, false, true, true));
        assertEquals(LockGuard.Companion.APPLY, LockGuard.companion("hideSpecificChats", false, true, true, true));
    }

    @Test public void aLockIsNotActiveOnlyWhenInstagramSaidThereIsNoPasscode() {
        assertTrue(LockGuard.notActive("lockDirectMessages", true, false));
        assertFalse(LockGuard.notActive("lockDirectMessages", true, null));
        assertFalse(LockGuard.notActive("lockDirectMessages", true, true));
        assertFalse(LockGuard.notActive("lockDirectMessages", false, false));
        assertFalse(LockGuard.notActive("lockDirectAlways", true, false));
    }

    @Test public void anAskIsOnlyFreshForAFewMinutes() {
        assertTrue(LockGuard.isFresh(1_000_000, 1_000_000 + LockGuard.ASK_TTL_MS));
        assertFalse(LockGuard.isFresh(1_000_000, 1_000_001 + LockGuard.ASK_TTL_MS));
        assertTrue(LockGuard.isFresh(1_000_000, 999_000)); // small clock difference
        assertFalse(LockGuard.isFresh(0, 0));
    }

    @Test public void aRestoreKeepsLocksOnWhileAPasscodeMayBeSet() {
        Map<String, Object> restored = new LinkedHashMap<>();
        restored.put("lockWholeApp", false);
        restored.put("lockDirectMessages", true);
        restored.put("lockSavedCollections", false);
        restored.put("isGhostSeen", false);
        // lockSavedCollections is off already: writing false changes nothing, so it may stay.
        Map<String, Object> kept = LockGuard.keepLocksOn(restored,
                k -> !"lockSavedCollections".equals(k), true);
        assertEquals(Arrays.asList("lockDirectMessages", "lockSavedCollections", "isGhostSeen"),
                Arrays.asList(kept.keySet().toArray()));
        assertEquals(restored, LockGuard.keepLocksOn(restored, k -> true, false));
    }

    @Test
    public void keepLocksOn_asksOnlyForLockStates() {
        Map<String, Object> restored = new LinkedHashMap<>();
        restored.put("unsent_limit", 1500);
        restored.put("lockDirectMessages", false);
        restored.put("customFont", "poppins");
        // The companion reads a lock's state with getBoolean: a number or text key must never get there.
        Map<String, Object> kept = LockGuard.keepLocksOn(restored, k -> {
            if (!LockGuard.isGuarded(k)) throw new ClassCastException(k);
            return true;
        }, true);
        assertEquals(Arrays.asList("unsent_limit", "customFont"), Arrays.asList(kept.keySet().toArray()));
    }
}
