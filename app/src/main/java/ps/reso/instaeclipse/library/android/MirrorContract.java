package ps.reso.instaeclipse.library.android;

/** IPC between Instagram's process and the module's offline message mirror. */
public final class MirrorContract {
    /** One page of one thread: {@link #ITEMS} (message JSON), optional {@link #TITLE}, {@link #PARTICIPANTS}. */
    public static final String METHOD = "mirror_offer";
    public static final String ITEMS = "mirror_items";
    public static final String TITLE = "mirror_title";
    /** JSON object: user id → username. */
    public static final String PARTICIPANTS = "mirror_participants";
    public static final String ACCEPTED = "mirror_accepted";
    public static final String INSERTED = "mirror_inserted";
    public static final String UPDATED = "mirror_updated";
    /** Module-side switch, mirrored into the companion cache. */
    public static final String ENABLED = "directMessageMirror";
    /** Intent extra on the gallery trampoline: open the saved conversation instead of the grid. */
    public static final String OPEN_MIRROR = "open_mirror";

    private MirrorContract() {}
}
