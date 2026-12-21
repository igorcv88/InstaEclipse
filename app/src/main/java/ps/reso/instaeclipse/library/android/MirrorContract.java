package ps.reso.instaeclipse.library.android;

/** IPC between Instagram's process and the module's offline message mirror. */
public final class MirrorContract {
    /** One page of one thread: {@link #ITEMS} (message JSON), optional {@link #TITLE}, {@link #PARTICIPANTS}. */
    public static final String METHOD = "mirror_offer";
    public static final String ITEMS = "mirror_items";
    public static final String TITLE = "mirror_title";
    /** JSON object: user id → username. */
    public static final String PARTICIPANTS = "mirror_participants";
    /** True only when no item of the offer was rejected. Kept for older hosts; see {@link #STATUS}. */
    public static final String ACCEPTED = "mirror_accepted";
    /** byte[] with one MirrorOfferQueue.Ack status per offered item, in offer order. */
    public static final String STATUS = "mirror_status";
    public static final String INSERTED = "mirror_inserted";
    public static final String UPDATED = "mirror_updated";
    /** Module-side switch, mirrored into the companion cache. */
    public static final String ENABLED = "directMessageMirror";
    /** Intent extra on the gallery trampoline: open the saved conversation instead of the grid. */
    public static final String OPEN_MIRROR = "open_mirror";

    /** The other side unsent {@link #ITEM} in (ACCOUNT, THREAD): the mirror marks it, never deletes it. */
    public static final String UNSENT_SENDER = "unsent_sender";
    public static final String UNSENT_METHOD = "mirror_unsent";
    public static final String ITEM = "mirror_item";
    public static final String MARKED = "mirror_marked";

    /**
     * Stored messages older than {@link #ITEM} in (ACCOUNT, THREAD), newest first, as {@link #ITEMS};
     * {@link #BOUNDARY_KNOWN} false when that message is not stored, {@link #MORE} when older remain.
     */
    public static final String PAGE_METHOD = "mirror_page";
    public static final String LIMIT = "mirror_limit";
    public static final String BOUNDARY_KNOWN = "mirror_boundary_known";
    public static final String MORE = "mirror_more";

    /**
     * The newest stored JSON of each message in {@link #ITEMS} (item ids) of (ACCOUNT, THREAD),
     * answered positionally in {@link #ITEMS}; an empty string where nothing is stored. Used only
     * to rebuild rows the host history already verified as unsent by the other side.
     */
    public static final String LATEST_METHOD = "mirror_latest";
    public static final int LATEST_MAX = 50;

    private MirrorContract() {}
}
