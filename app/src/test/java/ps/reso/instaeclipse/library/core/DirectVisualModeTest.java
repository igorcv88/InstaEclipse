package ps.reso.instaeclipse.library.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class DirectVisualModeTest {
    private DirectStoreRow row(String mode) {
        return DirectStoreRow.parse("a", "thread", "item", "visual_media", 1000,
                "{\"user_id\":\"sender\",\"visual_media\":{\"view_mode\":\"" + mode + "\"}}", null);
    }

    @Test public void distinguishVisualModesWithoutInferringOpens() {
        assertEquals(DirectStoreRow.Mode.ONCE, row("once").mode);
        for (String value : new String[]{"allow_replay", "replayable"}) {
            DirectStoreRow replay = row(value);
            assertEquals(DirectStoreRow.Mode.REPLAYABLE, replay.mode);
            assertFalse(replay.seenByViewer);
            assertEquals(replay.mode, replay.mergeObservation(row("permanent")).mode);
            assertEquals(replay.mode, replay.mergeObservation(row("unknown")).mode);
        }
        assertEquals(DirectStoreRow.Mode.UNKNOWN, row("once").mergeObservation(row("replayable")).mode);
        assertFalse(row("permanent").viewOnce);
    }

    @Test public void shortTextComesFromDesignatedField() {
        for (String value : new String[]{"A", "OK", "😀", "7"}) {
            MirrorMessage m = MirrorMessage.parse("a", "thread",
                    "{\"item_id\":\"item\",\"user_id\":\"sender\",\"item_type\":\"text\","
                    + "\"text\":\"" + value + "\",\"metadata\":\"a long and unrelated value\"}");
            assertEquals(value, m.text);
        }
    }

    @Test public void permanentRavenIsNotOnceAndExplicitRestrictionsWin() {
        String json = "{\"user_id\":\"sender\",\"raven_media\":{\"view_mode\":\"permanent\"}}";
        assertEquals(DirectStoreRow.Mode.PERMANENT, DirectStoreRow.parse(
                "a", "thread", "item", "raven_media", 1000, json, null).mode);
        assertEquals(DirectStoreRow.Mode.REPLAYABLE, DirectStoreRow.parse(
                "a", "thread", "item", "raven_media", 1000, json, "replayable").mode);
        assertEquals(DirectStoreRow.Mode.UNKNOWN, row("").mode);
    }
}
