# Cute (id 5, Cartoons)

Status: 3D rebuild pending.

## What it is
A soft mochi-like blob creature of our own. Seek bar reference (`SeekBarShaders.CUTE`): a squat rounded body
(peach-cream `#FAD6CC` to `#FFF7ED`), two short stubby ears, small arms and feet, big glossy dark eyes or
happy arc eyes, a tiny smile, blush cheeks, a straw of strawberry milk; it hops (gather, stretch, float,
land, settle) and wobbles when touched.

## Reference notes
Invented creature, no real subject. Squash and stretch timing from the 12 principles of animation:
https://en.wikipedia.org/wiki/Twelve_basic_principles_of_animation

## Palette
- Body peach-cream `#FAD6CC` -> `#FFF7ED`
- Blush `#FA8075`, mouth `#9E2442`
- Eye/ink `#2B1726`
- Ring beads: pink `#FFADC7`, mint `#99E0C2`, lemon `#FFE080`, heart red `#F24561`

## Defining shapes
1. Round squashy body with two nub ears.
2. Big eyes + blush ovals.
3. A heart (ring hero).

## Ring (full)
Now (`ScenesA.CUTE_RING`): a candy bead bracelet, glossy pastel beads (pink, mint, lemon) turning slowly, one
red heart bead beating with a soft double beat. Rebuild: real 3D beads (spheres on a string, glossy
specular, soft contact shadows between them) and a pillow-shaped 3D heart bead beating; optionally the blob
creature sitting on the bracelet as the hero.

## Small ring
Now (`ScenesSmallA.CUTE`): the red heart bead beating on a pink and mint bead band. Rebuild: same, heart as a
shaded sticker with one window highlight.

## Chat scene
Now (`ScenesA.CUTE_CHAT`): pastel sky baby blue to peach, puffy clouds drifting, once a minute a heart balloon
floats up on its string. Rebuild: clouds with soft volumetric shading, a 3D glossy heart balloon rising once
per 60 s.

## Own effects
- Ring: a candy bead bracelet of glossy pastel beads
- Chat background: pastel sky with puffy clouds and a heart balloon
- Like: the blob squishes and bounces, the heart bursts into hearts, stars and sparkles
- Typing dots: a heart, a star and a sparkle hop
- Story bar: a heart rides the tip, stars and sparkles drift behind
- Pull to refresh: hearts, stars and sparkles circle the bouncing blob

## Do not
- No Kirby, Molang, Sanrio, Pusheen, Jigglypuff or any kawaii brand character; no bunny that reads as one of
  them (keep the ears stubby).
