# Fish / Koi (id 9, Cartoons)

Status: 3D rebuild pending.

## What it is
Koi seen from above. Seek bar reference (`SeekBarShaders.KOI`): a white koi with red patches and scales, fins
and a swaying tail, gliding through a stream seen from above; rings from the fish bend the water, a lotus
leaf and petals drift where the video has yet to go.

## Reference notes
- Koi varieties (https://en.wikipedia.org/wiki/Koi): Kohaku = white with large red markings on top of the
  body; Taisho Sanke = Kohaku plus small black (sumi) markings; Showa = black with red and white; Tancho =
  a single red patch on the head; Ogon = one metallic colour (gold, platinum, orange).
- The current "black-and-gold" fish is closest to a Showa-like black koi with gold/orange; name it loosely.
- Koi have two pairs of barbels at the mouth and a long dorsal fin:
  https://en.wikipedia.org/wiki/Amur_carp

## Palette
- Koi white `#FFF7ED`, red `#FF4C17` / ring `#E6421F`
- Black `#1A171F`, gold `#FABD38`
- Pond teal `#124547` / `#297066`, deep `#081F1F`
- Lily green `#298042` / `#75CC61`

## Defining shapes
1. Torpedo body from above, wide at the shoulders.
2. Red patches (kohaku) / single red crown (tancho).
3. Long flowing tail and pectoral fins.

## Ring (full)
Now (`ScenesB.FISH_RING`): a green-teal koi pond from above, sunlight dancing; three koi glide in a loose line,
tails swaying: kohaku, tancho, black-and-gold. Rebuild: water band with depth (darker inside, caustics), koi
as a 3D body (flattened SDF, scale sheen, glossy specular from above) with a soft shadow on the pond floor
offset from the fish; one lap in 12 s.

## Small ring
Now (`ScenesSmallA.FISH`): one kohaku swimming round a teal band, tail swaying. Rebuild: same, sticker
shading (white body gradient, one highlight), red patch clear.

## Chat scene
Now (`ScenesB.FISH_CHAT`): calm koi pond from above, dappled light, lily pads in two corners, three koi glide
round the edges with shadows on the floor. Rebuild: same; lily pads with lift and shadow, koi modelled.

## Own effects
- Ring: a koi pond strip where three koi glide in sunlight
- Chat background: koi pond from above with lily pads and dappled light
- Like: the koi leaps, the heart bursts into little fish, bubbles and lotus petals
- Typing dots: a fish, a bubble and a lotus petal hop
- Story bar: a fish rides the tip, bubbles and petals drift behind
- Pull to refresh: fish, bubbles and petals swirl round the koi

## Do not
- No Nemo/clownfish, no Magikarp/Gyarados or any game fish; no specific famous koi photos traced.
- Don't put the tancho red spot anywhere but the head.
