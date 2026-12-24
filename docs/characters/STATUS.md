# Characters: status against the new standard

Last updated 2026-12-23 (case 8b04fd). "3D" = at the new standard: modelled and lit (key light from the top left of the
screen, specular, rim, soft contact shadow, thin outline), the character's own material and motifs, the shared light sweep
and tube depth on rings (`SceneShaders.RING_MAIN`), every motion looping without a seam, and inside the perf rules
(cached programs in `SceneGpu`, no per-frame paths, only the selected studio card animates, rings paused offscreen).

Like burst (double-tap like), typing dots, story bar tip/trail and pull to refresh all draw the character's own
lit motifs from `Motifs.java` (`SET`/`COL` per id, see [EFFECTS.md](EFFECTS.md)) since case 7ef8fc; the story bar and
typing dots also have the 3D look (`SolidShaders`, Look row in the studio).

| id | character | ring | small ring | chat | like burst | typing dots | story bar tip | pull to refresh | done in |
|---:|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|---|
| 1 | [Duck](duck.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | ring 7ef8fc; small + chat 8b04fd |
| 2 | [Cat](cat.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | ring 7ef8fc; small + chat 8b04fd |
| 3 | [Anime](anime.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 4 | [Snail](snail.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | ring 7ef8fc; small + chat 8b04fd |
| 5 | [Cute](cute.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 6 | [Liquid glass](glass.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 7 | [Arcade](arcade.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (pixel snake replaced by the ball hero, as the sheet asked) |
| 8 | [Rocket](rocket.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | ring 7ef8fc; small + chat 8b04fd |
| 9 | [Fish (koi)](koi.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | ring 7ef8fc; small + chat 8b04fd |
| 10 | [Aurora](aurora.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 11 | [Heartbeat](heartbeat.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 12 | [Comet](comet.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 13 | [Needle and thread](thread.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 14 | [Web](web.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 15 | [Black ooze](ooze.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 16 | [Katana](katana.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 17 | [Reaper](chase.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (small reaper stays upright on the bottom arc) |
| 18 | [Stretchy label](stretch.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 19 | [Charge](charge.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 21 | [Jordan](jordan.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2; Treasury rose sandstone 8b04fd |
| 22 | [Palestine](palestine.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2, keffiyeh ring 7ef8fc; Dome lifted inside the ring 8b04fd |
| 23 | [France](france.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2; tower no longer shows through far roofs 8b04fd |
| 24 | [United Kingdom](uk.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2; checked 8b04fd, no change |
| 25 | [England](england.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2; small sentry upright, rider kept on the band 8b04fd |
| 26 | [Russia](russia.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2; small doll upright 8b04fd |
| 27 | [India](india.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 4ff1c2; chat Taj lighting 8b04fd |
| 28 | [Ninja](ninja.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd |
| 29 | [Sea friend](sea.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | ring 7ef8fc; small + chat 8b04fd |
| 38 | [Mic Drop](mic-drop.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat; was a Canvas tube) |
| 39 | [Storm Keys](storm-keys.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |
| 40 | [Orbit](orbit.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |
| 41 | [Paper Plane](paper-plane.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |
| 42 | [Lowrider](lowrider.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |
| 43 | [Cairo Rock](cairo-rock.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |
| 44 | [Black Rose](black-rose.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |
| 45 | [Phoenix](phoenix.md) | 3D | 3D | 3D | 3D | 3D | 3D | 3D | 8b04fd (first GPU ring/small/chat) |

Since 2026-12-23 only Duck (1), Cat (2), Koi (9), Reaper (17) and the countries (21-27) have their ring, small ring
and chat scene built in. The others are hosted catalog packs (see docs/COSMETICS-APP.md, "Hosted character packs"):
to change one, edit its program in the pack sources made by `tools/cosmetics-repo/tools/convert_characters.py`
(or restore it from commit cb3e9a27), then publish a new pack.

Id 20 (Your picture) uses the shared ring and the companion picture, it has no scene of its own. Ids 30-37 are the
removed artist pack and stay empty.

Case ids: 4ff1c2 = country 3D rebuild, 7ef8fc = motifs everywhere + first lit cartoon rings, 8b04fd = this round.
Before/after CPU previews (dark and light rows) of this round: worker case folder `before/` and `after/`.

## Known soft spots (judgement calls, not bugs)
- Light-mode chats of night scenes (Arcade, Charge, Ninja, Reaper) look washed grey: that is the shared scrim in `CHAT_MAIN`.
- The shared light sweep crosses heroes that sit on the band (faint lighter strip on the Heartbeat heart).
- Country heroes reach 4-6 strokes over the photo, as their sheets design it (wider than the general -2.2 rule).
- Most cartoon heroes are lit with analytic normals (ellipsoids, facets), not raymarched; countries are raymarched.
