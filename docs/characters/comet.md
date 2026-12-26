# Comet (id 12, Effects)

Status: 3D rebuild pending.

## What it is
A comet. Seek bar reference (`SeekBarShaders.COMET`): an icy core with a coma pushed back by the wind, one
clean flare, and two tails like a real one (straight blue ion tail, wide warm dust tail), plus sparks shed
by the head.

## Reference notes
- Two tails: the ion (gas) tail points straight away from the Sun and glows blue; the dust tail is wider,
  curved and yellow-white: https://en.wikipedia.org/wiki/Comet_tail
- Nucleus + coma structure: https://science.nasa.gov/solar-system/comets/

## Palette
- Head white `#FFFFF2`, core ice `#CCEBFF`
- Ion blue `#9ED6FF` / `#4C85DB`
- Dust warm `#FAB24C` / `#FFBF73`
- Night `#080A17` / `#1A2952`

## Defining shapes
1. Bright head with a soft coma.
2. Straight narrow blue tail.
3. Wide curved warm tail.

## Ring (full)
Now (`ScenesB.COMET_RING`): a night strip; a comet laps every 6 s, its icy head leading a long blue ion tail
along the band and a warm dust tail curving in towards the photo. Rebuild: the head as a small 3D rocky icy
nucleus (lit, rough, jets) inside a glowing coma; tails stay additive glows; band with layered stars.

## Small ring
Now (`ScenesSmallA.COMET`): comet head with blue ion tail and warm dust tail racing round a night band.
Rebuild: same; head as a shaded sphere with one highlight, outlined.

## Chat scene
Now (`ScenesB.COMET_CHAT`): clear night above dark hills, a great comet in the top corner with two tails, slow
twinkling, a meteor every 30 s. Rebuild: hills with faint rim light from the comet, horizon haze.

## Own effects
- Ring: a night strip where a comet laps with its ion tail
- Chat background: clear night above dark hills with a great comet
- Like: the comet streaks, the heart bursts into little comets, stars and glints
- Typing dots: a comet, a star and a glint hop
- Story bar: a comet rides the tip, stars and glints drift behind
- Pull to refresh: comets, stars and glints orbit the head

## Do not
- No Halley/Hale-Bopp photos traced; no space-agency logos; avoid a "shooting star" emoji look.
