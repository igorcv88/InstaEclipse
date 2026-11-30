package ps.reso.instaeclipse.library.core;

/**
 * What "save the whole conversation now" may honestly report. Reaching the top of the list is not
 * persistence, and a list that stopped moving is not the top: both are checked separately.
 */
public final class SaveConversationOutcome {
    /** Why the scroll ended. */
    public enum Scroll {
        /** Nothing new for a while and the list cannot scroll further up: oldest loaded message shown. */
        TOP_REACHED,
        /** Nothing new for a while but the list could still scroll up: a page is slow or failed. */
        STALLED,
        TIMEOUT,
        DETACHED,
        NO_LIST,
        STOPPED_BY_USER
    }

    public enum Result {
        /** Top reached and every message seen in this run was answered for by the mirror. */
        SAVED,
        /** Top reached, but some messages could not be kept (queue overflow or rejected). */
        SAVED_WITH_GAPS,
        /** Top reached, but the mirror has not answered for everything yet. */
        PENDING,
        /** The scroll did not reach the top: the saved part is partial. */
        INTERRUPTED
    }

    public final Scroll scroll;
    public final Result result;
    public final int pending;
    public final long stored, rejected, overflow;

    private SaveConversationOutcome(Scroll scroll, Result result, MirrorOfferQueue.Stats stats) {
        this.scroll = scroll;
        this.result = result;
        this.pending = stats.pending;
        this.stored = stats.stored;
        this.rejected = stats.rejected;
        this.overflow = stats.overflow;
    }

    public static SaveConversationOutcome of(Scroll scroll, MirrorOfferQueue.Stats stats) {
        return of(scroll, stats, false);
    }

    /**
     * {@code serverSaidStart}: a native page of this conversation reported nothing older. That is
     * the server's own word, stronger than a list that stopped moving, so a stalled or timed-out
     * scroll still counts as having reached the start. A user stop never does.
     */
    public static SaveConversationOutcome of(Scroll scroll, MirrorOfferQueue.Stats stats, boolean serverSaidStart) {
        boolean start = scroll == Scroll.TOP_REACHED
                || (serverSaidStart && (scroll == Scroll.STALLED || scroll == Scroll.TIMEOUT));
        Result result;
        if (!start) result = Result.INTERRUPTED;
        else if (stats.pending > 0) result = Result.PENDING;
        else if (stats.overflow > 0 || stats.rejected > 0) result = Result.SAVED_WITH_GAPS;
        else result = Result.SAVED;
        return new SaveConversationOutcome(scroll, result, stats);
    }
}
