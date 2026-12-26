# Stretchy label (id 18, Effects)

Status: 3D rebuild pending.

## What it is
An effect. Seek bar reference (`SeekBarScenes.STRETCH`): a soft coral label with the percentage; held, a
second one is pulled out of it like dough (SeekBarGpu draws the numbers).

## Reference notes
Invented. Rubber/elastic motion = damped spring: https://en.wikipedia.org/wiki/Damping

## Palette
- Coral `#ED6B52` / `#ED3D6B` (seek bar)
- Dark coral `#B2382B`, shadow `#47120D`
- Highlight `#FFCCB8`
- Chat cream `#FAE6D6`

## Defining shapes
1. A thick round rubber band.
2. A V where a fingertip hooks it.
3. Damped wobble running off.

## Ring (full)
Now (`ScenesC.STRETCH_RING`): a coral rubber band; every 3 s an unseen finger hooks it at a new spot, pulls it
in towards the photo and lets go: it boings, the wobble spreading and dying. Rebuild: the band as a real
round rubber tube (analytic normal, satin specular, soft shadow on the photo edge), the hooked V with
stretch thinning.

## Small ring
Now (`ScenesSmallB.STRETCH`): the coral band hooked by a fingertip, pulled in and let go. Rebuild: same,
with a tube gradient and one highlight line.

## Chat scene
Now (`ScenesC.STRETCH_CHAT`): an elastic grid of soft coral lines on cream, slowly breathing; every 30 s
something drops near an edge and the grid boings out in rings. Rebuild: grid as raised soft cords with
shading, the dropped thing a small 3D ball.

## Own effects
- Ring: a coral rubber band pulled and snapping back
- Chat background: an elastic coral grid that breathes and wobbles
- Like: the label stretches and snaps, the heart bursts into name tags and stars
- Typing dots: a tag, a star and a tag hop
- Story bar: a tag rides the tip, stars and tags drift behind
- Pull to refresh: tags and stars circle the label

## Do not
- No hands (keep the finger unseen), no brand rubber-band/eraser looks.
