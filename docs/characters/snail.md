# Snail (id 4, Cartoons)

Status: 3D rebuild pending.

## What it is
A small garden snail of our own. Seek bar reference (`SeekBarShaders.SNAIL`): seen from above like a toy
pushed along a groove cut in the picture; soft green body (tail behind, neck and head in front), two
feelers, a dome shell with two ribs winding into the middle, and a bead of green gel left in the groove.

## Reference notes
- Garden snail (Cornu aspersum): brown shell with darker spiral bands, grey-brown body, two pairs of
  tentacles, the upper (longer) pair carry the eyes: https://en.wikipedia.org/wiki/Cornu_aspersum
- Snails move on a muscular foot over a mucus trail that dries silvery:
  https://en.wikipedia.org/wiki/Snail

## Palette
- Leaf green `#387A26` / `#73B242`, vein `#A8D66B`
- Shell brown `#9E5724`, shell light `#E69E52`, shell dark `#52290F`
- Body cream `#DBCCB2` (seek bar body green `#73E038`)
- Slime silver `#EBF5FF`, ink `#14240D`

## Defining shapes
1. Spiral shell (a coil, not a plain dome).
2. Long low foot with two eye stalks.
3. The shiny trail behind it.

## Ring (full)
Now (`ScenesA.SNAIL_RING`): the ring is a leaf with veins; a snail crawls round once in 24 s, stretching and
gathering, leaving a silver trail that glistens and fades. Rebuild: leaf band with raised veins (bevel,
waxy specular), snail hero modelled in 3D (spiral shell with banding and a strong specular, soft body with
wrap light, eye stalks), contact shadow; the trail a wet glossy line.

## Small ring
Now (`ScenesSmallA.SNAIL`): a snail with a big brown shell crawling round a green leaf band. Rebuild: same,
shell as a shaded sticker with a clear spiral and one highlight.

## Chat scene
Now (`ScenesA.SNAIL_CHAT`): big leaves after rain in soft green mist, dew drops glint in turn, a drop falls from
a leaf tip every 20 s, a small snail crosses the bottom leaf. Rebuild: same; leaves lit with soft key and
translucency, dew drops as tiny refracting spheres, snail modelled on the bottom leaf.

## Own effects
- Ring: a veined leaf band; the snail crawls round leaving a shiny trail
- Chat background: rain-wet leaves in green mist, dew drops glint and fall
- Like: the snail stretches out, the heart bursts into a spiral shell, leaves and dew drops
- Typing dots: a shell, a leaf and a dew drop hop
- Story bar: a shell rides the tip, leaves and dew drops drift behind
- Pull to refresh: shells, leaves and dew drops circle the crawling snail

## Do not
- No Turbo or other film snails, no racing numbers or helmets, no faces copied from mascots.
