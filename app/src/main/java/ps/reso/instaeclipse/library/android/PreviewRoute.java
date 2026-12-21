package ps.reso.instaeclipse.library.android;

enum PreviewRoute {
    STALE("stale"), ABSENT("source_unavailable"), COPY("lookup_confirmed");
    final String label;
    PreviewRoute(String label) { this.label = label; }

    // A confirmed copy is shown whatever its mode or direction: keeping view-once and view-twice
    // media visible in the conversation is the point of the library. Eligibility comes from the
    // exact scoped catalog match (account, thread, message, direction), never from the tile layout.
    static PreviewRoute choose(boolean current, boolean found, boolean restricted, boolean fromMe) {
        return choose(current, found, restricted);
    }

    static PreviewRoute choose(boolean current, boolean found, boolean restricted) {
        if (!current) return STALE;
        return found ? COPY : ABSENT;
    }
}
