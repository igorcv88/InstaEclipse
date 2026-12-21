package ps.reso.instaeclipse.library.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Locale;

public class LostMediaPlaceholderTest {
    private static final Locale PT = new Locale("pt", "BR");

    private static String raven(int mediaType, String mode) {
        return "{\"item_id\":\"100\",\"user_id\":2,\"timestamp\":1700000000000000,\"client_context\":\"c1\","
                + "\"item_type\":\"raven_media\",\"visual_media\":{\"view_mode\":\"" + mode + "\","
                + "\"media\":{\"media_type\":" + mediaType + ",\"image_versions2\":{}}}}";
    }

    @Test public void keepsIdentityAndBecomesPlainText() throws Exception {
        JSONObject out = new JSONObject(LostMediaPlaceholder.of(raven(1, "once"), PT));
        assertEquals("100", out.getString("item_id"));
        assertEquals(2, out.getInt("user_id"));
        assertEquals(1700000000000000L, out.getLong("timestamp"));
        assertEquals("c1", out.getString("client_context"));
        assertEquals("text", out.getString("item_type"));
        assertFalse(out.has("visual_media"));
        assertEquals("📷 Foto de visualização única desenviada antes de ser salva", out.getString("text"));
    }

    @Test public void namesVideoAndReplayable() throws Exception {
        assertEquals("🎥 Vídeo de visualização dupla desenviado antes de ser salvo",
                new JSONObject(LostMediaPlaceholder.of(raven(2, "replayable"), PT)).getString("text"));
        assertEquals("🎥 Video (view twice) unsent before it could be saved",
                new JSONObject(LostMediaPlaceholder.of(raven(2, "replayable"), Locale.US)).getString("text"));
    }

    @Test public void refusesOtherTypesAndMissingIdentity() {
        assertNull(LostMediaPlaceholder.of("{\"item_id\":\"1\",\"user_id\":2,\"timestamp\":3,\"item_type\":\"text\"}", PT));
        assertNull(LostMediaPlaceholder.of("{\"user_id\":2,\"timestamp\":3,\"item_type\":\"raven_media\"}", PT));
        assertNull(LostMediaPlaceholder.of("{\"item_id\":\"1\",\"timestamp\":3,\"item_type\":\"raven_media\"}", PT));
        assertNull(LostMediaPlaceholder.of("not json", PT));
        assertNull(LostMediaPlaceholder.of(null, PT));
    }
}
