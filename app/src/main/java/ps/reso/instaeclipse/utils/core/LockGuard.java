package ps.reso.instaeclipse.utils.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Who may turn a passcode lock off. The passcode hash never leaves Instagram, so Instagram (the
 * module) is the authority: a lock switched off from outside its own menu (the companion app, a
 * settings restore, a sync) only takes effect after the passcode was entered in Instagram.
 *
 * <p>Pure Java (no Android) so it can be unit tested.
 */
public final class LockGuard {

    /** Switches that keep something behind the passcode; turning one off needs the passcode. */
    public static final Set<String> GUARDED = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "lockWholeApp", "lockDirectMessages", "lockSavedCollections", "unsent_lock", "history_lock")));

    /**
     * Non-secret flag Instagram keeps next to its settings: true when a passcode is set. Shared with
     * the companion so it can say a lock isn't active yet; never taken from the companion.
     */
    public static final String PASSCODE_SET = "lockPasscodeSet";

    /**
     * Companion settings key carrying "please ask for the passcode to turn this lock off" for an
     * Instagram that wasn't running when the companion asked (read by the sync on the next resume).
     */
    public static final String ASK_KEY = "lockOffAsk";

    /**
     * An ask older than this is dropped: the user has moved on. Long enough for a cold start and
     * the whole-app lock screen before the prompt can show.
     */
    public static final long ASK_TTL_MS = 10 * 60_000L;

    /** Companion settings key naming the Instagram whose settings the companion shows. */
    public static final String SHOWN_KEY = PrefsMerge.SHOWN;

    private LockGuard() {}

    public static boolean isGuarded(String key) {
        return key != null && GUARDED.contains(key);
    }

    /** True when writing {@code newValue} would switch the guarded lock {@code key} off. */
    public static boolean isLockOff(String key, Object newValue, boolean currentOn) {
        return isGuarded(key) && currentOn && Boolean.FALSE.equals(newValue);
    }

    /**
     * Module side: may a value that came from outside Instagram's own menu be written? Everything
     * may, except switching a lock off while a passcode is set.
     */
    public static boolean moduleAccepts(String key, Object newValue, boolean currentOn, boolean passcodeSet) {
        return !(passcodeSet && isLockOff(key, newValue, currentOn));
    }

    /** What the companion does with a switch change. */
    public enum Companion { APPLY, ASK_INSTAGRAM }

    /**
     * Companion side: turning a lock off goes through Instagram's passcode prompt only when
     * Instagram is installed and said a passcode is set. {@code passcodeSet} null = Instagram never
     * said: an older InstaEclipse (every current one publishes it), which has no guard and doesn't
     * know the command, so the change is applied as before instead of waiting for an answer.
     */
    public static Companion companion(String key, boolean turnOn, boolean currentOn,
                                      boolean instagramInstalled, Boolean passcodeSet) {
        if (!isLockOff(key, turnOn, currentOn)) return Companion.APPLY;
        if (!instagramInstalled) return Companion.APPLY;
        return Boolean.TRUE.equals(passcodeSet) ? Companion.ASK_INSTAGRAM : Companion.APPLY;
    }

    /** A lock that is on but protects nothing, because Instagram has no passcode set. */
    public static boolean notActive(String key, boolean on, Boolean passcodeSet) {
        return isGuarded(key) && on && Boolean.FALSE.equals(passcodeSet);
    }

    /** True for an ask stamped {@code ts} that is still worth showing at {@code now}. */
    public static boolean isFresh(long ts, long now) {
        return ts > 0 && Math.abs(now - ts) <= ASK_TTL_MS;
    }

    /**
     * {@code restored} without the entries that would switch a lock off ({@code keepLocks}: a
     * passcode is set, or may be). The others are kept in order.
     */
    public static Map<String, Object> keepLocksOn(Map<String, Object> restored, Predicate<String> currentOn,
                                                  boolean keepLocks) {
        Map<String, Object> out = new LinkedHashMap<>(restored);
        if (!keepLocks) return out;
        // Only a lock's current state is asked for: other keys may hold numbers or text.
        out.entrySet().removeIf(e -> isGuarded(e.getKey()) && isLockOff(e.getKey(), e.getValue(), currentOn.test(e.getKey())));
        return out;
    }
}
