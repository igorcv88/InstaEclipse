package ps.reso.instaeclipse.library.core;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static ps.reso.instaeclipse.library.core.LibraryFixture.*;

/**
 * Rows shaped like Instagram 454's {@code direct.db} {@code messages} table (keys confirmed in
 * {@code X.01hN} / {@code X.01gX}; exact nesting still needs a device row dump).
 */
public final class DirectConsolidationTest {
    private static final String ME = "1001";
    private static final String PEER = "2002";
    private static final String THREAD = "340282366841710300949128000000001";

    private static String cdn(String name) {
        return "https://scontent-gru1-1.cdninstagram.com/v/t51/" + name + ".jpg?oh=sig&oe=ABC";
    }

    private static JSONObject imageMedia(String name) throws Exception {
        JSONArray candidates = new JSONArray()
                .put(new JSONObject().put("url", cdn(name + "_small")).put("width", 320).put("height", 320))
                .put(new JSONObject().put("url", cdn(name)).put("width", 1080).put("height", 1350));
        return new JSONObject().put("media_type", 1).put("image_versions2", new JSONObject().put("candidates", candidates));
    }

    private static String row(String id, String sender, String type, JSONObject body) throws Exception {
        JSONObject message = new JSONObject().put("item_id", id).put("item_type", type).put("user_id", sender)
                .put("timestamp", "1700000000000000");
        if ("media".equals(type)) message.put("media", body);
        else message.put("visual_media", body);
        return message.toString();
    }

    /** Fake CDN: serves bytes per URL, counts every request, and can fail or expire on demand. */
    private static final class FakeCdn implements DirectConsolidation.Fetcher {
        final Map<String, byte[]> objects = new HashMap<>();
        final List<String> requested = new ArrayList<>();
        final List<String> failing = new ArrayList<>();

        @Override public InputStream open(String url) throws IOException {
            assertTrue("non-CDN request " + url, DirectStoreRow.isCdnUrl(url));
            requested.add(url);
            if (failing.remove(url)) throw new IOException("reset");
            byte[] bytes = objects.get(url);
            return bytes == null ? null : new ByteArrayInputStream(bytes);
        }
    }

    private static List<DirectConsolidation.Offer> offers(DirectStoreRow... rows) {
        List<DirectConsolidation.Offer> out = new ArrayList<>();
        for (DirectStoreRow row : rows) {
            for (DirectStoreRow.Part part : row.parts) {
                out.add(new DirectConsolidation.Offer(row.accountId, row.threadId, part.identity,
                        part.fetchAllowed ? part.best.url : null, part.fetchAllowed));
            }
        }
        return out;
    }

    @Test public void replyPreviewIsNotUsedAsTheSentPhotosCandidate() throws Exception {
        String own = row("29001", ME, "media", imageMedia("photo"));
        String withReply = own.substring(0, own.length() - 1) + ",\"replied_to_message\":"
                + row("29000", PEER, "media", imageMedia("story")) + "}";
        DirectStoreRow parsed = DirectStoreRow.parse(ME, THREAD, "29001", "media", 1, withReply);
        assertNotNull(parsed);
        assertEquals(1, parsed.parts.size());
        assertEquals("29001", parsed.parts.get(0).identity.messageKey);
        assertTrue(parsed.parts.get(0).best.url.contains("photo"));
    }

    @Test public void clientContextIsNotCapturedAsAConfirmedItemId() throws Exception {
        String own = row("29001", ME, "media", imageMedia("photo"));
        String pending = own.substring(0, own.length() - 1) + ",\"client_context\":\"29001\"}";
        String confirmed = own.substring(0, own.length() - 1) + ",\"client_context\":\"29000\"}";
        assertNull(DirectStoreRow.parse(ME, THREAD, "29001", "media", 1, pending));
        assertNotNull(DirectStoreRow.parse(ME, THREAD, "29001", "media", 1, confirmed));
    }

    @Test public void parsesIdentityDirectionBestCandidateAndCarouselSlides() throws Exception {
        DirectStoreRow photo = DirectStoreRow.parse(ME, THREAD, "29001", "media", 1_700_000_123_456_000L,
                row("29001", PEER, "media", imageMedia("p")));
        assertNotNull(photo);
        assertFalse(photo.parts.get(0).identity.fromMe);
        assertEquals(1_700_000_123_456L, photo.timestampMs);
        assertEquals(cdn("p"), photo.parts.get(0).best.url);
        assertEquals("image", photo.parts.get(0).identity.mediaKind);

        JSONObject video = new JSONObject().put("media_type", 2).put("video_versions", new JSONArray()
                .put(new JSONObject().put("url", "https://instagram.fgru1-1.fna.fbcdn.net/v.mp4").put("width", 720).put("height", 1280)));
        DirectStoreRow mine = DirectStoreRow.parse(ME, THREAD, "29002", "media", 1, row("29002", ME, "media", video));
        assertTrue(mine.parts.get(0).identity.fromMe);
        assertEquals("video", mine.parts.get(0).identity.mediaKind);

        JSONObject carousel = new JSONObject().put("media_type", 8).put("carousel_media",
                new JSONArray().put(imageMedia("c0")).put(imageMedia("c1")));
        DirectStoreRow album = DirectStoreRow.parse(ME, THREAD, "29003", "media", 1, row("29003", PEER, "media", carousel));
        assertEquals(2, album.parts.size());
        assertEquals("29003:1", album.parts.get(1).identity.messageKey);
    }

    @Test public void refusesRowsWhoseJsonContradictsTheColumnsOrLacksASender() throws Exception {
        assertNull(DirectStoreRow.parse(ME, THREAD, "29001", "media", 1, row("29999", PEER, "media", imageMedia("x"))));
        assertNull(DirectStoreRow.parse(ME, THREAD, "29001", "media", 1, row("29001", PEER, "raven_media", imageMedia("x"))));
        assertNull(DirectStoreRow.parse(ME, THREAD, "29001", "media", 1,
                new JSONObject().put("item_id", "29001").put("media", imageMedia("x")).toString()));
        assertNull(DirectStoreRow.parse(ME, THREAD, "29001", "text", 1, row("29001", PEER, "media", imageMedia("x"))));
        assertNull(DirectStoreRow.parse(ME, "", "29001", "media", 1, row("29001", PEER, "media", imageMedia("x"))));
        assertNull(DirectStoreRow.parse(ME, THREAD, "29001", "media", 1, "{not json"));
    }

    @Test public void onlyMediaCdnHostsAreEverAccepted() {
        assertTrue(DirectStoreRow.isCdnUrl("https://scontent.cdninstagram.com/a.jpg"));
        assertTrue(DirectStoreRow.isCdnUrl("https://instagram.fgru1-1.fna.fbcdn.net/a.mp4"));
        assertFalse(DirectStoreRow.isCdnUrl("http://scontent.cdninstagram.com/a.jpg"));
        assertFalse(DirectStoreRow.isCdnUrl("https://i.instagram.com/api/v1/direct_v2/threads/1/items/2/seen/"));
        assertFalse(DirectStoreRow.isCdnUrl("https://evil.example/x.cdninstagram.com/a.jpg"));
        assertFalse(DirectStoreRow.isCdnUrl("https://cdninstagram.com.evil.example/a.jpg"));
        assertFalse(DirectStoreRow.isCdnUrl("https://user@scontent.cdninstagram.com/a.jpg"));
        assertFalse(DirectStoreRow.isCdnUrl(null));
    }

    @Test public void viewOnceAndReplayableItemsAreKeptWithTheirMode() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            DirectConsolidation consolidation = new DirectConsolidation(library);
            JSONObject once = new JSONObject().put("view_mode", "once").put("media", imageMedia("once"));
            JSONObject replay = new JSONObject().put("view_mode", "replayable").put("media", imageMedia("replay"));
            JSONObject unknownMode = new JSONObject().put("media", imageMedia("unknown"));
            DirectStoreRow a = DirectStoreRow.parse(ME, THREAD, "30001", "visual_media", 1, row("30001", PEER, "visual_media", once));
            DirectStoreRow b = DirectStoreRow.parse(ME, THREAD, "30002", "visual_media", 2, row("30002", PEER, "visual_media", replay));
            DirectStoreRow c = DirectStoreRow.parse(ME, THREAD, "30003", "visual_media", 3, row("30003", PEER, "visual_media", unknownMode));
            assertTrue(a.viewOnce && b.viewOnce && c.viewOnce);
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(a, b, c), false);
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("once"), jpeg(1));
            cdn.objects.put(cdn("replay"), jpeg(2));
            cdn.objects.put(cdn("unknown"), jpeg(3));
            DirectConsolidation.RunReport report = consolidation.run(INSTAGRAM, cdn, 50, () -> false);
            assertEquals(3, report.imported);
            assertEquals(3, library.listAll(false).size());
            for (String id : new String[] {"30001", "30002", "30003"}) {
                LibraryItem kept = library.lookup(INSTAGRAM, ME, THREAD, id, false);
                assertTrue(kept.viewOnce);
                assertEquals("captured", kept.origin);
            }
            assertEquals(3, consolidation.coverage().report(INSTAGRAM, ME, null).threads.get(0).viewOnce);
        }
    }

    @Test public void aViewOnceWithoutAnyUrlIsRecordedWithTheGap() throws Exception {
        DirectStoreRow noMedia = DirectStoreRow.parse(ME, THREAD, "30010", "visual_media", 1,
                row("30010", PEER, "visual_media", new JSONObject().put("view_mode", "once")));
        assertNull(noMedia.parts.get(0).best);
        assertFalse(noMedia.parts.get(0).fetchAllowed);
        assertEquals("no_media", noMedia.parts.get(0).sourceGap);
        DirectStoreRow noVersions = DirectStoreRow.parse(ME, THREAD, "30011", "visual_media", 1,
                row("30011", PEER, "visual_media", new JSONObject().put("view_mode", "once")
                        .put("media", new JSONObject().put("media_type", 1))));
        assertEquals("no_versions", noVersions.parts.get(0).sourceGap);
        JSONObject foreign = new JSONObject().put("media_type", 1).put("image_versions2", new JSONObject()
                .put("candidates", new JSONArray().put(new JSONObject().put("url", "https://lookaside.example.net/x?sig=secret"))));
        DirectStoreRow foreignHost = DirectStoreRow.parse(ME, THREAD, "30012", "visual_media", 1,
                row("30012", PEER, "visual_media", new JSONObject().put("view_mode", "once").put("media", foreign)));
        assertEquals("host=lookaside.example.net", foreignHost.parts.get(0).sourceGap);
    }

    @Test public void conventionalItemsAreFetchedOnceAndReofferingIsIdempotent() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            DirectConsolidation consolidation = new DirectConsolidation(library);
            FakeCdn cdn = new FakeCdn();
            List<DirectStoreRow> rows = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                String id = "3100" + i;
                rows.add(DirectStoreRow.parse(ME, THREAD, id, "media", i * 1000L,
                        row(id, i % 2 == 0 ? PEER : ME, "media", imageMedia("m" + i))));
                cdn.objects.put(cdn("m" + i), jpeg(100 + i));
            }
            for (int round = 0; round < 3; round++) {
                consolidation.offer(INSTAGRAM, ME, THREAD, offers(rows.toArray(new DirectStoreRow[0])), false);
                fixture.clock.addAndGet(1000);
                consolidation.run(INSTAGRAM, cdn, 50, () -> false);
            }
            assertEquals(6, cdn.requested.size());
            assertEquals(6, library.listChat(INSTAGRAM, ME, THREAD).size());
            assertNotNull(library.lookup(INSTAGRAM, ME, THREAD, "31001", true));
            assertNotNull(library.lookup(INSTAGRAM, ME, THREAD, "31000", false));
            assertEquals("captured", library.lookup(INSTAGRAM, ME, THREAD, "31000", false).origin);
        }
    }

    @Test public void interruptionAndTransientFailureResumeWithoutLossOrDuplicates() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            FakeCdn cdn = new FakeCdn();
            List<DirectStoreRow> rows = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                String id = "3200" + i;
                rows.add(DirectStoreRow.parse(ME, THREAD, id, "media", i * 1000L, row(id, PEER, "media", imageMedia("r" + i))));
                cdn.objects.put(cdn("r" + i), jpeg(200 + i));
            }
            MediaLibrary first = fixture.open();
            new DirectConsolidation(first).offer(INSTAGRAM, ME, THREAD, offers(rows.toArray(new DirectStoreRow[0])), true);
            // Paused after three items.
            // The pause is checked between items and on every read; it trips once three are kept.
            DirectConsolidation.RunReport paused = new DirectConsolidation(first).run(INSTAGRAM, cdn, 50,
                    () -> first.listAll(false).size() >= 3);
            assertTrue(paused.cancelled);
            assertEquals(3, paused.imported);
            // A fresh process; the fifth object resets mid-run.
            cdn.failing.add(cdn("r4"));
            MediaLibrary second = fixture.open();
            DirectConsolidation.RunReport broken = new DirectConsolidation(second).run(INSTAGRAM, cdn, 50, () -> false);
            assertEquals(1, broken.failed);
            assertEquals(6, broken.imported);
            assertFalse(broken.drained);
            DirectCoverage.Report mid = new DirectConsolidation(second).coverage().report(INSTAGRAM, ME, null);
            assertEquals(9, mid.processed);
            assertFalse(mid.complete());
            // Another process finishes; everything is stored exactly once.
            MediaLibrary third = fixture.open();
            DirectConsolidation.RunReport rest = new DirectConsolidation(third).run(INSTAGRAM, cdn, 50, () -> false);
            assertTrue(rest.drained);
            assertEquals(1, rest.imported);
            assertEquals(10, third.listChat(INSTAGRAM, ME, THREAD).size());
            assertTrue(new DirectConsolidation(third).coverage().report(INSTAGRAM, ME, null).complete());
            assertEquals(11, cdn.requested.size());
        }
    }

    @Test public void expiredUrlsAreUnavailableUntilAFreshUrlIsOffered() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            DirectConsolidation consolidation = new DirectConsolidation(library);
            FakeCdn cdn = new FakeCdn();
            DirectStoreRow stale = DirectStoreRow.parse(ME, THREAD, "33001", "media", 1, row("33001", PEER, "media", imageMedia("old")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(stale), true);
            DirectConsolidation.RunReport gone = consolidation.run(INSTAGRAM, cdn, 50, () -> false);
            assertEquals(1, gone.unavailable);
            assertTrue(gone.drained);
            assertFalse(consolidation.coverage().report(INSTAGRAM, ME, null).complete());
            // Running again does not hammer the CDN with the same expired URL.
            consolidation.run(INSTAGRAM, cdn, 50, () -> false);
            assertEquals(1, cdn.requested.size());
            // An automatic offer may refresh the source in the same clock tick.
            DirectStoreRow fresh = DirectStoreRow.parse(ME, THREAD, "33001", "media", 1, row("33001", PEER, "media", imageMedia("new")));
            cdn.objects.put(cdn("new"), jpeg(33001));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(fresh), true);
            assertEquals(1, consolidation.run(INSTAGRAM, cdn, 50, () -> false).imported);
            assertTrue(consolidation.coverage().report(INSTAGRAM, ME, null).complete());
        }
    }

    @Test public void rowsMissingFromALaterScanKeepTheirCopies() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            DirectConsolidation consolidation = new DirectConsolidation(library);
            FakeCdn cdn = new FakeCdn();
            DirectStoreRow kept = DirectStoreRow.parse(ME, THREAD, "34001", "media", 1, row("34001", PEER, "media", imageMedia("k")));
            cdn.objects.put(cdn("k"), jpeg(34001));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(kept), false);
            consolidation.run(INSTAGRAM, cdn, 50, () -> false);
            // Instagram evicts or deletes its own cached row (the store deletes direct.db on errors).
            for (int i = 0; i < 3; i++) {
                consolidation.offer(INSTAGRAM, ME, THREAD, new ArrayList<>(), false);
                consolidation.run(INSTAGRAM, cdn, 50, () -> false);
                library.reconcile(true);
            }
            assertArrayEquals(jpeg(34001), java.nio.file.Files.readAllBytes(
                    library.fileOf(library.lookup(INSTAGRAM, ME, THREAD, "34001", false)).toPath()));
        }
    }

    @Test public void offersOutsideThePageScopeAreRejected() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            DirectConsolidation consolidation = new DirectConsolidation(fixture.open());
            DirectStoreRow other = DirectStoreRow.parse(ME, "999", "35001", "media", 1, row("35001", PEER, "media", imageMedia("o")));
            assertThrows(IllegalArgumentException.class,
                    () -> consolidation.offer(INSTAGRAM, ME, THREAD, offers(other), false));
            assertThrows(IllegalArgumentException.class,
                    () -> consolidation.offer(INSTAGRAM, "1002", "999", offers(other), false));
        }
    }

    @Test public void ipcPagesAreRefusedWholeWhenMalformed() {
        List<String> keys = java.util.Arrays.asList("41001", "41002");
        List<String> kinds = java.util.Arrays.asList("image", "video");
        List<String> urls = java.util.Arrays.asList(cdn("a"), "");
        List<String> flags = java.util.Arrays.asList("001", "110");
        long[] ts = {1, 2};
        List<DirectConsolidation.Offer> ok = DirectConsolidation.decode(ME, THREAD, keys, kinds, urls, flags, ts);
        assertEquals(2, ok.size());
        assertNull(ok.get(1).url);
        assertTrue(ok.get(1).identity.fromMe && ok.get(1).identity.viewOnce);
        assertNull(DirectConsolidation.decode(ME, THREAD, keys, kinds, urls, flags, new long[] {1}));
        assertNull(DirectConsolidation.decode(ME, THREAD, keys, kinds, urls, java.util.Arrays.asList("001", "2x1"), ts));
        assertNull(DirectConsolidation.decode(ME, THREAD, keys, java.util.Arrays.asList("image", "audio"), urls, flags, ts));
        assertNull(DirectConsolidation.decode(ME, THREAD, java.util.Arrays.asList("41001", "41001"), kinds, urls,
                java.util.Arrays.asList("001", "011"), ts));
        assertNull(DirectConsolidation.decode(ME, THREAD, java.util.Arrays.asList("41001", "bad key"), kinds, urls, flags, ts));
        assertNull(DirectConsolidation.decode("", THREAD, keys, kinds, urls, flags, ts));
        List<String> many = new ArrayList<>();
        for (int i = 0; i <= DirectConsolidation.MAX_OFFER_PARTS; i++) many.add("5" + i);
        List<String> image = new ArrayList<>(), none = new ArrayList<>(), zero = new ArrayList<>();
        for (int i = 0; i < many.size(); i++) { image.add("image"); none.add(""); zero.add("001"); }
        assertNull(DirectConsolidation.decode(ME, THREAD, many, image, none, zero, new long[many.size()]));
    }

    @Test public void aVersionOneCatalogMigratesWithoutLosingItems() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            JdbcSql sql = fixture.connection();
            List<LibrarySchema.Step> v1 = new ArrayList<>(LibrarySchema.defaultSteps().subList(0, 1));
            new LibrarySchema(v1, 1).migrate(sql);
            sql.inTransaction(() -> {
                sql.insert("INSERT INTO accounts (package_name, account_key, created_at) VALUES (?,?,?)", INSTAGRAM, ME, 1);
                sql.insert("INSERT INTO blobs (sha256, size_bytes, mime_type, created_at, verified_at) VALUES (?,?,?,?,?)",
                        "a".repeat(64), 10, "image/jpeg", 1, 1);
                sql.insert("INSERT INTO items (uuid, account_id, thread_key, message_key, from_me, media_kind, mime_type, "
                        + "sha256, imported_at, origin) VALUES ('u1', 1, ?, '42001', 0, 'image', 'image/jpeg', ?, 1, 'normal')",
                        THREAD, "a".repeat(64));
                return null;
            });
            assertEquals(1, sql.userVersion());
            MediaLibrary upgraded = fixture.open();
            assertEquals(LibrarySchema.CURRENT_VERSION, sql.userVersion());
            LibraryItem item = upgraded.get("u1");
            assertNotNull(item);
            assertFalse(item.viewOnce);
            assertEquals("normal", item.origin);
            assertTrue(new DirectCoverage(upgraded).report(INSTAGRAM, ME, null).threads.isEmpty());
        }
    }

    private static JSONObject visual(String mode, String name, String... seenBy) throws Exception {
        JSONObject visual = new JSONObject().put("view_mode", mode).put("media", imageMedia(name));
        if (seenBy.length > 0) visual.put("seen_user_ids", new JSONArray(java.util.Arrays.asList(seenBy)));
        return visual;
    }

    @Test public void everyViewOnceWithASourceIsFetchableAndKeepsItsMode() throws Exception {
        DirectStoreRow unseen = DirectStoreRow.parse(ME, THREAD, "60001", "raven_media", 1,
                row("60001", PEER, "visual_media", visual("once", "u")).replace("\"item_type\":\"visual_media\"", "\"item_type\":\"raven_media\""));
        DirectStoreRow seenByOther = DirectStoreRow.parse(ME, THREAD, "60002", "visual_media", 1,
                row("60002", PEER, "visual_media", visual("replayable", "o", PEER)));
        DirectStoreRow opened = DirectStoreRow.parse(ME, THREAD, "60003", "visual_media", 1,
                row("60003", PEER, "visual_media", visual("once", "s", PEER, ME)));
        DirectStoreRow own = DirectStoreRow.parse(ME, THREAD, "60004", "visual_media", 1,
                row("60004", ME, "visual_media", visual("once", "m")));
        DirectStoreRow permanent = DirectStoreRow.parse(ME, THREAD, "60005", "raven_media", 1,
                row("60005", PEER, "visual_media", visual("permanent", "p")).replace("\"item_type\":\"visual_media\"", "\"item_type\":\"raven_media\""));
        assertTrue(unseen.parts.get(0).fetchAllowed);
        assertTrue(unseen.viewOnce);
        assertTrue(seenByOther.parts.get(0).fetchAllowed);
        assertTrue(seenByOther.viewOnce);
        assertTrue(opened.parts.get(0).fetchAllowed);
        assertTrue(opened.seenByViewer);
        assertTrue(own.parts.get(0).fetchAllowed);
        assertTrue(permanent.parts.get(0).fetchAllowed);
        assertFalse(permanent.viewOnce);
    }

    @Test public void aViewOnceIsKeptBeforeAndAfterTheUserOpensItAndKeepsItsFlag() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            DirectConsolidation consolidation = new DirectConsolidation(library);
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("vo"), jpeg(61001));
            DirectStoreRow before = DirectStoreRow.parse(ME, THREAD, "61001", "visual_media", 1,
                    row("61001", PEER, "visual_media", visual("once", "vo")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(before), false);
            assertEquals("kept while still unopened", 1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);
            fixture.clock.addAndGet(60_000);
            DirectStoreRow after = DirectStoreRow.parse(ME, THREAD, "61001", "visual_media", 1,
                    row("61001", PEER, "visual_media", visual("once", "vo", ME)));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(after), false);
            assertEquals("opening it later does not fetch it again", 0,
                    consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);
            assertEquals(1, cdn.requested.size());
            LibraryItem kept = library.lookup(INSTAGRAM, ME, THREAD, "61001", false);
            assertTrue(kept.viewOnce);
            assertEquals("captured", kept.origin);
        }
    }

    @Test public void aModeRewrittenByUnlimitedViewOnceIsClassifiedByItsOriginalMode() throws Exception {
        String json = row("62001", PEER, "visual_media", visual("permanent", "rw"));
        DirectStoreRow asStored = DirectStoreRow.parse(ME, THREAD, "62001", "visual_media", 1, json);
        assertFalse("without the original, the rewritten row reads as permanent", asStored.viewOnce);
        DirectStoreRow restored = DirectStoreRow.parse(ME, THREAD, "62001", "visual_media", 1, json, "once");
        assertTrue(restored.viewOnce);
        assertTrue(restored.parts.get(0).identity.viewOnce);
        assertTrue("view-once media are kept as permanent copies", restored.parts.get(0).fetchAllowed);
        DirectStoreRow replay = DirectStoreRow.parse(ME, THREAD, "62002", "visual_media", 1,
                row("62002", PEER, "visual_media", visual("permanent", "rp")), "replayable");
        assertTrue(replay.viewOnce);
        assertTrue(replay.parts.get(0).fetchAllowed);
        DirectStoreRow opened = DirectStoreRow.parse(ME, THREAD, "62003", "visual_media", 1,
                row("62003", PEER, "visual_media", visual("permanent", "opened", ME)), "replayable");
        assertTrue(opened.parts.get(0).fetchAllowed);
    }
    @Test public void conventionalProjectionRespectsKnownOriginalMode() throws Exception {
        String projection = row("62004", PEER, "media", imageMedia("projection"));
        DirectStoreRow converted = DirectStoreRow.parse(ME, THREAD, "62004", "media", 1,
                projection, "replayable");
        assertTrue(converted.viewOnce);
        assertNotNull(converted.parts.get(0).best);
        assertTrue(converted.parts.get(0).fetchAllowed);

        DirectStoreRow conventional = DirectStoreRow.parse(ME, THREAD, "62004", "media", 1, projection);
        assertFalse(conventional.viewOnce);
        assertTrue(conventional.parts.get(0).fetchAllowed);

        JSONObject openedProjection = new JSONObject(projection);
        openedProjection.put("visual_media", visual("permanent", "opened-projection", ME));
        DirectStoreRow opened = DirectStoreRow.parse(ME, THREAD, "62004", "media", 1,
                openedProjection.toString(), "replayable");
        assertTrue(opened.viewOnce);
        assertTrue(opened.seenByViewer);
        assertTrue(opened.parts.get(0).fetchAllowed);
    }

    @Test public void aConventionalProjectionSuppliesTheUrlOfAKnownViewOnce() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            DirectConsolidation consolidation = new DirectConsolidation(fixture.open());
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("cache-projection"), jpeg(62005));
            DirectStoreRow original = DirectStoreRow.parse(ME, THREAD, "62005", "visual_media", 1,
                    row("62005", PEER, "visual_media", visual("once", "original")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(original), false);

            DirectStoreRow projected = DirectStoreRow.parse(ME, THREAD, "62005", "media", 1,
                    row("62005", PEER, "media", imageMedia("cache-projection")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(projected), false);
            assertEquals(1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);
            assertTrue("the catalog keeps the known view-once mode",
                    consolidation.coverage().report(INSTAGRAM, ME, null).threads.get(0).viewOnce == 1);
        }
    }

    @Test public void aLaterPageWithoutASourceDoesNotCancelAnEligibleOffer() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            DirectConsolidation consolidation = new DirectConsolidation(fixture.open());
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("eligible-page"), jpeg(62006));
            DirectStoreRow eligible = DirectStoreRow.parse(ME, THREAD, "62006", "media", 1,
                    row("62006", PEER, "media", imageMedia("eligible-page")));
            DirectStoreRow placeholder = DirectStoreRow.parse(ME, THREAD, "62006", "media", 1,
                    new JSONObject().put("item_id", "62006").put("item_type", "media")
                            .put("user_id", PEER).toString());
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(eligible), false);
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(placeholder), false);

            assertEquals(DirectCoverage.State.PENDING,
                    consolidation.coverage().stateOf(INSTAGRAM, ME, THREAD, "62006", false));
            assertEquals(1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);
        }
    }

    @Test public void manualOfferReportsQueuedStoredAndSkippedSeparately() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            DirectConsolidation consolidation = new DirectConsolidation(fixture.open());
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("saved"), jpeg(62007));
            DirectStoreRow saved = DirectStoreRow.parse(ME, THREAD, "62007", "media", 1,
                    row("62007", PEER, "media", imageMedia("saved")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(saved), false);
            assertEquals(1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);

            DirectStoreRow eligible = DirectStoreRow.parse(ME, THREAD, "62008", "media", 1,
                    row("62008", PEER, "media", imageMedia("eligible")));
            DirectStoreRow blocked = DirectStoreRow.parse(ME, THREAD, "62009", "visual_media", 1,
                    row("62009", PEER, "visual_media", visual("once", "blocked")));
            List<DirectConsolidation.Offer> scan = new ArrayList<>();
            scan.addAll(offers(saved));
            scan.addAll(offers(eligible));
            scan.addAll(offers(blocked));
            DirectConsolidation.OfferReport report = consolidation.offerWithReport(INSTAGRAM, ME, THREAD, scan);
            assertEquals(1, report.alreadyStored);
            assertEquals("the conventional and the view-once item are both queued", 2, report.queued);
            assertEquals(0, report.skipped);
        }
    }

    @Test public void refreshedEligibleSourceReopensExhaustedRetries() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            DirectConsolidation consolidation = new DirectConsolidation(fixture.open());
            FakeCdn cdn = new FakeCdn();
            DirectStoreRow failed = DirectStoreRow.parse(ME, THREAD, "62010", "media", 1,
                    row("62010", PEER, "media", imageMedia("bad-source")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(failed), false);
            for (int i = 0; i < DirectCoverage.MAX_ATTEMPTS; i++) {
                cdn.failing.add(cdn("bad-source"));
                assertEquals(1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).failed);
            }
            assertEquals(0, consolidation.run(INSTAGRAM, cdn, 10, () -> false).attempted);

            cdn.objects.put(cdn("fresh-source"), jpeg(62010));
            DirectStoreRow refreshed = DirectStoreRow.parse(ME, THREAD, "62010", "media", 1,
                    row("62010", PEER, "media", imageMedia("fresh-source")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(refreshed), false);
            assertEquals(1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);
        }
    }

    @Test public void anExpiredInFlightSourceDoesNotSettleItsReplacement() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            DirectConsolidation consolidation = new DirectConsolidation(library);
            String id = "63001";
            DirectStoreRow old = DirectStoreRow.parse(ME, THREAD, id, "media", 1,
                    row(id, PEER, "media", imageMedia("old-in-flight")));
            DirectStoreRow fresh = DirectStoreRow.parse(ME, THREAD, id, "media", 1,
                    row(id, PEER, "media", imageMedia("fresh-in-flight")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(old), false);
            consolidation.run(INSTAGRAM, url -> {
                assertEquals(cdn("old-in-flight"), url);
                fixture.clock.incrementAndGet();
                consolidation.offer(INSTAGRAM, ME, THREAD, offers(fresh), false);
                fixture.clock.incrementAndGet();
                return null;
            }, 10, () -> false);
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("fresh-in-flight"), jpeg(63001));
            assertEquals(1, consolidation.run(INSTAGRAM, cdn, 10, () -> false).imported);
        }
    }

    @Test public void aTransientFailureDoesNotBlockLaterWorkInTheSamePass() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            DirectConsolidation consolidation = new DirectConsolidation(fixture.open());
            DirectStoreRow old = DirectStoreRow.parse(ME, THREAD, "63002", "media", 1_000,
                    row("63002", PEER, "media", imageMedia("reset")));
            DirectStoreRow good = DirectStoreRow.parse(ME, THREAD, "63003", "media", 2_000,
                    row("63003", PEER, "media", imageMedia("valid")));
            consolidation.offer(INSTAGRAM, ME, THREAD, offers(old, good), false);
            FakeCdn cdn = new FakeCdn();
            cdn.failing.add(cdn("reset"));
            cdn.objects.put(cdn("valid"), jpeg(63003));
            DirectConsolidation.RunReport report = consolidation.run(INSTAGRAM, cdn, 10, () -> false);
            assertEquals(1, report.failed);
            assertEquals(1, report.imported);
        }
    }

    @Test public void aParentResolvesEachUnambiguousCarouselPartInItsOwnScope() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            String parent = "63100";
            for (String key : List.of(parent + ":1", parent + ":0", parent + ":20", parent + "9:0")) {
                library.importMedia(ImportRequest.captured(INSTAGRAM, ME, THREAD, key, false, 1, false),
                        () -> new ByteArrayInputStream(jpeg(101)));
            }
            library.importMedia(ImportRequest.captured(INSTAGRAM, ME, THREAD, parent + ":1", true, 1, false),
                    () -> new ByteArrayInputStream(jpeg(102)));
            ImportRequest scope = ImportRequest.forMessage(INSTAGRAM, ME, THREAD, parent, false);
            assertEquals(List.of(parent + ":0", parent + ":1"),
                    library.listMessage(scope).stream().map(item -> item.messageKey).toList());
            library.importMedia(ImportRequest.captured(INSTAGRAM, ME, THREAD, parent + ":1", false, 1, false),
                    () -> new ByteArrayInputStream(jpeg(103)));
            assertEquals(List.of(parent + ":0"),
                    library.listMessage(scope).stream().map(item -> item.messageKey).toList());
            assertNull(library.inlineCopy(scope));
        }
    }

    @Test public void offerDownloadValidationAndPersistenceAreDifferentEvents() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            List<String> events = new ArrayList<>();
            DirectConsolidation consolidation = new DirectConsolidation(library,
                    (account, thread, part, stage, detail) -> {
                        assertEquals(ME, account);
                        assertEquals(THREAD, thread);
                        events.add(part + ":" + stage);
                        if ("persisted".equals(stage)) {
                            assertNotNull(library.lookup(INSTAGRAM, ME, THREAD, part, false));
                        }
                    });
            DirectStoreRow bad = DirectStoreRow.parse(ME, THREAD, "63101", "media", 1,
                    row("63101", PEER, "media", imageMedia("unsupported")));
            DirectStoreRow good = DirectStoreRow.parse(ME, THREAD, "63102", "media", 2,
                    row("63102", PEER, "media", imageMedia("complete")));
            DirectConsolidation.OfferReport offered = consolidation.offerWithReport(INSTAGRAM, ME, THREAD,
                    offers(bad, good));
            assertEquals(2, offered.discovered);
            assertEquals(2, offered.queued);
            assertEquals(2, events.size());
            assertTrue(library.listAll(false).isEmpty());
            FakeCdn cdn = new FakeCdn();
            cdn.objects.put(cdn("unsupported"), new byte[] {10, 20, 30});
            cdn.objects.put(cdn("complete"), jpeg(63102));
            DirectConsolidation.RunReport report = consolidation.run(INSTAGRAM, cdn, 10, () -> false);
            assertEquals(2, report.transferred);
            assertEquals(1, report.validated);
            assertEquals(1, report.persisted);
            assertEquals(List.of("63101:catalog_offer", "63102:catalog_offer",
                    "63101:transfer_start", "63101:transfer_response", "63101:transfer_complete", "63101:outcome",
                    "63102:transfer_start", "63102:transfer_response", "63102:transfer_complete",
                    "63102:validated", "63102:persisted", "63102:outcome"), events);
        }
    }

    @Test public void inlineShowsTheExactCopyOfAMessageWhateverItsOriginOrMode() throws Exception {
        try (LibraryFixture fixture = new LibraryFixture()) {
            MediaLibrary library = fixture.open();
            ImportRequest received = ImportRequest.forMessage(INSTAGRAM, ME, THREAD, "63103", false);
            library.importMedia(ImportRequest.captured(INSTAGRAM, ME, THREAD, "63103", false, 1, false),
                    () -> new ByteArrayInputStream(jpeg(105)));
            assertNotNull("a captured received copy is shown", library.inlineCopy(received));
            ImportRequest viewOnce = ImportRequest.forMessage(INSTAGRAM, ME, THREAD, "63106", false);
            library.importMedia(ImportRequest.captured(INSTAGRAM, ME, THREAD, "63106", false, 1, true),
                    () -> new ByteArrayInputStream(jpeg(109)));
            LibraryItem permanent = library.inlineCopy(viewOnce);
            assertNotNull("a captured view-once copy replaces the ephemeral bubble", permanent);
            assertTrue(permanent.viewOnce);
            library.importMedia(received, () -> new ByteArrayInputStream(jpeg(105)));
            assertNotNull(library.inlineCopy(received));
            library.importMedia(received, () -> new ByteArrayInputStream(jpeg(106)));
            assertNull(library.inlineCopy(received)); // Two conflicting copies.
            ImportRequest manual = ImportRequest.forMessage(INSTAGRAM, ME, THREAD, "63104", false);
            library.importMedia(manual, () -> new ByteArrayInputStream(jpeg(107)));
            assertNotNull(library.inlineCopy(manual));
            assertNull(library.inlineCopy(ImportRequest.forMessage(INSTAGRAM, ME, "other", "63104", false)));
            assertNull(library.inlineCopy(ImportRequest.forMessage(INSTAGRAM, ME, THREAD, "63104", true)));
            ImportRequest own = ImportRequest.forMessage(INSTAGRAM, ME, THREAD, "63105", true);
            library.importMedia(ImportRequest.captured(INSTAGRAM, ME, THREAD, "63105", true, 1, false),
                    () -> new ByteArrayInputStream(jpeg(108)));
            assertNotNull(library.inlineCopy(own));
        }
    }

}
