# Cat (id 2, Cartoons)

Status: 3D rebuild pending.

## What it is
A cat of our own. Seek bar reference (`SeekBarShaders.CAT`): a black cat (fur `#16141A`) with a cream paper
cut-out edge so it reads on dark reels, walking with real leg phases, a jointed swinging tail, paw prints
pressed under the line; it arches its back when touched. Since 2026-12-23 the ring,
the small ring and the chat all use this same black cat (owner: one character, never a stretched body).

## Reference notes
- Tabby pattern (mackerel stripes, "M" on the forehead, lighter belly):
  https://en.wikipedia.org/wiki/Tabby_cat
- Cat anatomy and gait (digitigrade, tail used for balance): https://en.wikipedia.org/wiki/Cat

## Palette
- Ginger `#F29438`, stripes `#BD591A`, cream belly `#FFE0B8`, tail tip `#FFF7EB`
- Black fur `#16141A`, paper edge `#FFF0D9`
- Nose pink `#ED9E8C` / `#D95966`, ink `#331A0A`

## Defining shapes
1. Two pointed triangular ears.
2. Long curling tail with a light tip.
3. Arched back / stripes along the body.

## Ring (full)
Now (`ScenesA.CAT_RING` = `CAT_WALK` + body): the seek bar's black cat, same model, same four-leg walk cycle,
jointed tail and paper cut-out edge, walking round the inside of the ring with its paws on the band (one lap
per 24 s loop, a whole number of steps a lap so the paws land the same way each loop; it rests upright at
the bottom). It is a rigid model in its own frame on the ring, never bent along the path. The band is the
seek bar's paper line with a thin rim (holds on white pages) and paw prints that fade behind the cat. The
eye never shrinks under about a pixel and a half. Before: a ginger tabby whose body was the whole band.

## Small ring
Now (`ScenesSmallA.CAT` = `ScenesA.CAT_WALK` + body): the same black cat, a little bigger against the stroke,
walking to and fro along the bottom arc and turning at each end so it stays upright at feed size.

## Chat scene
Now (`ScenesA.CAT_CHAT`): a cosy window at night, moonlight and stars over rooftops, a black cat on the sill
swishing its tail, a red yarn ball rolling to and fro. Rebuild: same composition; the cat and yarn ball
modelled and moonlit (cool key from the window, warm room bounce), rooftops in haze, tail swish every 20 s.

## Own effects
- Ring: the seek bar's black cat walks round the ring, leaving paw prints on a paper band
- Chat background: a cosy window at night, a cat on the sill under the moon
- Like: the cat arches and pounces, the heart bursts into paw prints, a yarn ball and a fish bone
- Typing dots: a paw print, a yarn ball and a fish bone hop
- Story bar: a paw rides the tip, yarn and fish bones drift behind
- Pull to refresh: paw prints, yarn and a fish bone circle the stretching cat

## Do not
- No Hello Kitty, Garfield, Felix, Puss in Boots, Luna or any mascot cat; no bows or collars with tags.
- No "lucky cat" waving pose (a specific cultural/commercial figure).
