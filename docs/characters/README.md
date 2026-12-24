# Characters: art sheets

One sheet per character: what it is, reference notes with sources, palette, defining shapes, what its
story ring, small ring and chat scene draw now and what the 3D rebuild should draw, and the traps to avoid.
Code lives in `app/src/main/java/ps/reso/instaeclipse/ui/seekbar/` (names in `SeekBarArt.NAMES`, packs in
`SeekBarStudioActivity.PACKS`). Id 20 (Your picture) has no sheet.

Each character's own effect in every place (ring, chat, like, typing dots, story bar, pull to refresh): [EFFECTS.md](EFFECTS.md).

## Index

| id | name | pack | sheet | status |
|---:|------|------|-------|--------|
| 1 | Duck | Cartoons | [duck.md](duck.md) | 3D, see [STATUS.md](STATUS.md) |
| 2 | Cat | Cartoons | [cat.md](cat.md) | 3D, see [STATUS.md](STATUS.md) |
| 3 | Anime | Effects | [anime.md](anime.md) | 3D, see [STATUS.md](STATUS.md) |
| 4 | Snail | Cartoons | [snail.md](snail.md) | 3D, see [STATUS.md](STATUS.md) |
| 5 | Cute | Cartoons | [cute.md](cute.md) | 3D, see [STATUS.md](STATUS.md) |
| 6 | Liquid glass | Effects | [glass.md](glass.md) | 3D, see [STATUS.md](STATUS.md) |
| 7 | Arcade | Cartoons | [arcade.md](arcade.md) | 3D, see [STATUS.md](STATUS.md) |
| 8 | Rocket | Cartoons | [rocket.md](rocket.md) | 3D, see [STATUS.md](STATUS.md) |
| 9 | Fish (koi) | Cartoons | [koi.md](koi.md) | 3D, see [STATUS.md](STATUS.md) |
| 10 | Aurora | Effects | [aurora.md](aurora.md) | 3D, see [STATUS.md](STATUS.md) |
| 11 | Heartbeat | Effects | [heartbeat.md](heartbeat.md) | 3D, see [STATUS.md](STATUS.md) |
| 12 | Comet | Effects | [comet.md](comet.md) | 3D, see [STATUS.md](STATUS.md) |
| 13 | Needle and thread | Effects | [thread.md](thread.md) | 3D, see [STATUS.md](STATUS.md) |
| 14 | Web | Cartoons | [web.md](web.md) | 3D, see [STATUS.md](STATUS.md) |
| 15 | Black ooze | Cartoons | [ooze.md](ooze.md) | 3D, see [STATUS.md](STATUS.md) |
| 16 | Katana | Effects | [katana.md](katana.md) | 3D, see [STATUS.md](STATUS.md) |
| 17 | Reaper | Cartoons | [chase.md](chase.md) | 3D, see [STATUS.md](STATUS.md) |
| 18 | Stretchy label | Effects | [stretch.md](stretch.md) | 3D, see [STATUS.md](STATUS.md) |
| 19 | Charge | Effects | [charge.md](charge.md) | 3D, see [STATUS.md](STATUS.md) |
| 21 | Jordan | Countries | [jordan.md](jordan.md) | 3D, see [STATUS.md](STATUS.md) |
| 22 | Palestine | Countries | [palestine.md](palestine.md) | 3D, see [STATUS.md](STATUS.md) |
| 23 | France | Countries | [france.md](france.md) | 3D, see [STATUS.md](STATUS.md) |
| 24 | United Kingdom | Countries | [uk.md](uk.md) | 3D, see [STATUS.md](STATUS.md) |
| 25 | England | Countries | [england.md](england.md) | 3D, see [STATUS.md](STATUS.md) |
| 26 | Russia | Countries | [russia.md](russia.md) | 3D, see [STATUS.md](STATUS.md) |
| 27 | India | Countries | [india.md](india.md) | 3D, see [STATUS.md](STATUS.md) |
| 28 | Ninja | Cartoons | [ninja.md](ninja.md) | 3D, see [STATUS.md](STATUS.md) |
| 29 | Sea friend | Cartoons | [sea.md](sea.md) | 3D, see [STATUS.md](STATUS.md) |
| 38 | Mic Drop | Music vibes | [mic-drop.md](mic-drop.md) | 3D, see [STATUS.md](STATUS.md) |
| 39 | Storm Keys | Music vibes | [storm-keys.md](storm-keys.md) | 3D, see [STATUS.md](STATUS.md) |
| 40 | Orbit | Music vibes | [orbit.md](orbit.md) | 3D, see [STATUS.md](STATUS.md) |
| 41 | Paper Plane | Music vibes | [paper-plane.md](paper-plane.md) | 3D, see [STATUS.md](STATUS.md) |
| 42 | Lowrider | Music vibes | [lowrider.md](lowrider.md) | 3D, see [STATUS.md](STATUS.md) |
| 43 | Cairo Rock | Music vibes | [cairo-rock.md](cairo-rock.md) | 3D, see [STATUS.md](STATUS.md) |
| 44 | Black Rose | Music vibes | [black-rose.md](black-rose.md) | 3D, see [STATUS.md](STATUS.md) |
| 45 | Phoenix | Music vibes | [phoenix.md](phoenix.md) | 3D, see [STATUS.md](STATUS.md) |

Packs follow `SeekBarStudioActivity.PACKS`. Ids 30-37 are the removed artist pack and stay empty.

Where the current art lives: rings and chats for 1-19 and 28-29 in `ScenesA/B/C.java` (`*_RING`, `*_CHAT`),
small rings in `ScenesSmallA/B.java`, countries in `<Country>Scene.java`, music vibes 38-41 in `ScenesE.java` +
`ScenesSmallC.java` and 42-45 in `ScenesF.java` + `ScenesSmallD.java` (since 2026-12-23 the vibes draw on the GPU
like the others; `MusicArt` only stays as the Canvas fallback below Android 13). Where each one stands against the
new standard: [STATUS.md](STATUS.md). The seek bar designs (the reference look for every character) are in
`SeekBarShaders.java` (1-12), `SeekBarScenes.java` (13-19), `ExtraShaders.java` (28-29) and
`VibeShaders.java` + `MoodShaders.java` (38-45).

## Shared rules

### Look: 3D like the seek bar characters
- SDF-modelled hero, marched only inside its own small bounding box (early-out everywhere else), lit like
  `SeekBarShaders.STUDIO`: one key light from the top left, wrap light (soft material lets light bleed),
  cool sky fill from above, rim light, a sharp specular (plus a window/box reflection on glossy parts),
  a cheap soft shadow / AO, and the `light()`-style tone map. Thin dark outline so it reads on light,
  dark and any photo.
- Bands are the character's own material (water, fur, denim, steel, glass, paper...), shaded as 3D
  (bevel, highlight, shadow), never a flat pattern tube.
- One idea per character and 3-4 main colours (take them from the sheet).

### Originality
- Original art only: nothing copied or traced from other apps, games, films, shows or album covers.
- No logos, trademarks, brand names, mascots, flags (outside the Countries pack), real people or real
  artists' likenesses. Each sheet lists its own traps.

### Ring contract (`ring(p)`, full size, tray 56-80 dp)
`float4 ring(float2 p)`, p in px from the ring centre, returns PREMULTIPLIED colour (use `over()`).
Uniforms: `uR` centre-line radius, `uW` stroke width (5-15 px), `uA` avatar radius, `uT` 0..24 s, `uDark`.
Drawn over the profile photo: band = rv -0.5..0.5, gap to the photo about 1.2-1.5 strokes, the hero may use
the gap and lean a little over the photo edge; nothing inside rv < -2.2 or past rv > +1.1. Every motion loops
in 24 s (periods 1, 1.5, 2, 3, 4, 6, 8, 12, 24; repeats round the ring fit a whole number: `fit()`/`cells()`).

### Small ring contract (`SMALL`, feed avatars < 48 dp, uses `ScenesSmall.LIB`)
Same `ring(p)` signature. One bold sticker hero with a thick dark outline on a simple two-colour band; same
hero as the full ring, simplified, still shaded (key-light gradient + one specular highlight), no fine detail.

### Chat contract (`scene(uv)`, living chat background)
`float3 scene(float2 uv)`, uv in width units (x 0..1, y 0..uH() ~2.0-2.2 from the top), `uT` 0..120 s
(periods 10, 12, 15, 20, 24, 30, 40, 60, 120). `main()` applies a scrim, so check light and dark. Calm and
slow: the subject modelled and lit (sun/moon direction, soft shadow, depth haze), detail at the edges and
bottom, a quiet middle where messages sit, at most one slow event.

### Performance budget (S20 FE)
- Ring: raymarch only in the hero box, <= 32 steps, one `map()`.
- Chat: rendered at 1/3 resolution at ~30 fps; march only inside the landmark box, <= 40 steps; <= ~6
  `vnoise` calls per pixel elsewhere; no nested loops.
- SkSL (Android 13 rejects big programs, loops are unrolled): ONE marched `map()` per program, each program
  < ~200 lines, loops <= 40 iterations, no recursion, explicit floats, guard `pow()` against negatives.
  Each RING/SMALL/CHAT string is a complete single text block (the preview tools do not parse concatenation).

### Preview
`~/sbdev/sc/prev.py <id> -w <worktree> -o <dir>` (rings + chat) and `~/sbdev/sc/small.py <id> ...` (small ring);
check loop seams (ring t=0 vs 24, chat 0 vs 120).
