# Needle and thread (id 13, Effects)

Status: 3D rebuild pending.

## What it is
A steel needle sewing. Seek bar reference (`SeekBarScenes.THREAD`): a needle sewing a red running stitch
along a strip of denim (indigo twill, faint diagonal), dipping above and under the cloth.

## Reference notes
- Denim: warp-faced twill, indigo warp + white weft, diagonal ribs: https://en.wikipedia.org/wiki/Denim
- Running stitch (evenly spaced, in and out): https://en.wikipedia.org/wiki/Running_stitch
- Topstitching (decorative visible seam, typically mustard/gold on jeans):
  https://en.wikipedia.org/wiki/Topstitch

## Palette
- Denim `#29406B` / `#3D5C8F`, dark `#121726`
- Mustard thread `#EBA838`, red thread `#D92E29`
- Steel `#737A8A` -> highlight `#F7FAFF`

## Defining shapes
1. A long thin needle with an eye.
2. Dashed stitch line.
3. Diagonal twill texture.

## Ring (full)
Now (`ScenesB.THREAD_RING`): a denim strip; a steel needle sews round every 12 s leaving a running stitch,
each lap in the other colour (mustard, then red) over the last so the ring is always stitched. Rebuild:
denim band with a fabric bevel and twill relief, stitches as raised 3D thread capsules with shadows, the
needle a marched polished steel hero diving in and out.

## Small ring
Now (`ScenesSmallA.THREAD`): a steel needle sewing round a denim band, mustard thread trailing along a bold
running stitch. Rebuild: same, needle with one specular line, thick outline.

## Chat scene
Now (`ScenesB.THREAD_CHAT`): close-up of denim, a double row of mustard topstitching along the top seam; at the
bottom the fabric feeds past a needle sewing a running stitch. Rebuild: same, with lit seam fold and thread
relief; keep the middle plain twill.

## Own effects
- Ring: a denim strip sewn round by a steel needle
- Chat background: close-up denim with topstitching and a sewn heart
- Like: the needle stitches, the heart bursts into buttons, cross stitches and stitched hearts
- Typing dots: a button, a cross stitch and a heart hop
- Story bar: the needle sews the bar, buttons and stitches drift behind
- Pull to refresh: buttons, stitches and hearts circle the needle

## Do not
- No Levi's arcuate stitch, red tab or leather patch, no brand rivets; no sewing-machine brand look.
