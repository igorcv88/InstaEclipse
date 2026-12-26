package ps.reso.instaeclipse.utils.feature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** What the companion needs from the report a running Instagram sends: how many are on, which failed. */
public final class DiagnosticReport {
    /** Names of the features that failed, as shown in the menu. */
    public final List<String> failed;
    /** Features that are switched on in Instagram. */
    public final int total;
    /**
     * The startup guard stopped the feature sweep after repeated crashes (safe mode, or the
     * DexKit segment quarantined): most features are off in Instagram right now.
     */
    public final boolean pausedAfterCrashes;

    /** The guard's name for the feature sweep (Module.DEXKIT_SEGMENT). */
    static final String SWEEP_SEGMENT = "DexKitInit";

    private DiagnosticReport(List<String> failed, int total, boolean pausedAfterCrashes) {
        this.failed = Collections.unmodifiableList(failed);
        this.total = total;
        this.pausedAfterCrashes = pausedAfterCrashes;
    }

    /**
     * Reads the "FEATURE HEALTH" lines, {@code STATE | name | reason}, and the "STARTUP GUARD"
     * lines. Null when there is nothing to show.
     */
    public static DiagnosticReport parse(String report) {
        if (report == null) return null;
        List<String> failed = new ArrayList<>();
        int total = 0;
        boolean inHealth = false, inGuard = false, paused = false;
        for (String line : report.split("\n")) {
            if (line.startsWith("FEATURE HEALTH")) {
                inHealth = true;
                continue;
            }
            if (line.startsWith("STARTUP GUARD")) {
                inGuard = true;
                continue;
            }
            if (inGuard) {
                if (line.trim().isEmpty()) inGuard = false;
                else if (line.startsWith("Safe mode: on") || line.startsWith(SWEEP_SEGMENT + ":")) paused = true;
                continue;
            }
            if (line.startsWith("summary:")) {
                inHealth = false;
                continue;
            }
            if (!inHealth) continue;
            String[] parts = line.split(" \\| ");
            if (parts.length < 2) continue;
            total++;
            if (FeatureStatusTracker.HealthState.FAILED.name().equals(parts[0].trim())) failed.add(parts[1].trim());
        }
        return total == 0 && !paused ? null : new DiagnosticReport(failed, total, paused);
    }
}
