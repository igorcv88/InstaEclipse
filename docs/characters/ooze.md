# Black ooze (id 15, Cartoons)

Status: 3D rebuild pending.

## What it is
A living blob of black goo, an original character. Seek bar reference (`SeekBarScenes.OOZE`): near-black
glossy goo crawling along the bar with tendrils feeling ahead, cool oily highlights, a faint violet sheen;
held, it grins.

## Reference notes
Invented. Glossy black materials read through highlights and rim, not their albedo: Fresnel reflection,
https://en.wikipedia.org/wiki/Fresnel_equations

## Palette
- Goo `#060609` / `#1C1A24`
- Violet sheen `#1A0F29` / `#33405C`
- Cool gloss `#D1DBF5`, grey rim (dark screens) `#6B6B80`
- Eyes/grin `#F7F2DB`

## Defining shapes
1. A drippy blob with drops stretching off it.
2. Two big white eyes and a grin.
3. Gloss line along a black band.

## Ring (full)
Now (`ScenesC.OOZE_RING`): a band of glossy black goo with oily highlights and violet sheen, drops swell,
stretch towards the photo and fall off, a goo blob with white eyes and a grin oozes round (12 s lap).
Rebuild: the band as a metaball tube (smooth-min of drops) marched only near drops/blob, strong Fresnel and
a sharp key specular, grey rim on dark screens; blob hero modelled with squash.

## Small ring
Now (`ScenesSmallB.OOZE`): one glossy goo blob with big white eyes on a black goo band. Rebuild: same,
one strong specular spot and a cool rim so black reads on dark.

## Chat scene
Now (`ScenesC.OOZE_CHAT`): slow lava lamp of black ink in a dim room, blobs rise and sink along the sides, an
ink pool sways at the bottom, a drip from the ceiling every 30 s. Rebuild: same, blobs with glossy 3D
shading and the lamp's back light as rim.

## Own effects
- Ring: glossy black goo with violet sheen, drops swell and fall
- Chat background: slow black ink lava lamp in a dim room
- Like: the ooze blob splats, the heart bursts into ink drops and violet bubbles
- Typing dots: an ink drop, a bubble and an ink drop hop
- Story bar: an ink drop rides the tip, bubbles drift behind
- Pull to refresh: ink drops and bubbles circle the blob

## Do not
- No Venom/symbiote: no fangs, long tongue, white spider emblem or human shape.
- No Slimer, Muk or game slime monsters; no Lava Lamp brand bottle shape.
