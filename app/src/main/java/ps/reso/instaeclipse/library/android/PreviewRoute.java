package ps.reso.instaeclipse.library.android;

enum PreviewRoute {
    STALE("stale"), NATIVE("native_route"), ABSENT("source_unavailable"), COPY("lookup_confirmed");
    final String label;
    PreviewRoute(String label) { this.label = label; }
    // EXPIRING_MEDIA describes a shared layout for permanent and restricted items.
    // Eligibility comes from the exact scoped catalog match, never from that layout.
    static PreviewRoute choose(boolean current, boolean found, boolean restricted, boolean fromMe) {
        return choose(current, found, restricted && !fromMe);
    }

    static PreviewRoute choose(boolean current, boolean found, boolean restricted) {
        if (!current) return STALE;
        if (!found) return ABSENT;
        return restricted ? NATIVE : COPY;
    }
}
