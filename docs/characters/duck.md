# Duck (id 1, Cartoons)

Status: 3D rebuild pending.

## What it is
A round yellow duckling of our own. Seek bar reference (`SeekBarShaders.DUCK`): a fat ellipsoid body with a
lifted tail, a big round head, an orange two-part bill, glossy eyes; it paddles on a strip of water that
ripples and splashes, and dangles when held. Soft yellow material, warm orange bill, cool water around it.

## Reference notes
- Mallard ducklings: yellow-buff down with a darker crown and back, dark bill when tiny (we keep the cartoon
  orange bill, it reads better): https://en.wikipedia.org/wiki/Mallard
- Ducklings swim in a line behind the mother (imprinting), which drives the "three in a row" ring:
  https://en.wikipedia.org/wiki/Imprinting_(psychology)

## Palette
- Down yellow `#FFB81A` -> light `#FFDE4C`
- Bill orange `#FF9452` / ring bill `#FF801A`
- Pond teal `#21758C`, light water `#6BC7D6`
- Ink `#1A120D`

## Defining shapes
1. Two blobs: big round head on a pear body, tail tip up.
2. Flat orange bill sticking forward.
3. The V-shaped wake behind it on the water.

## Ring (full)
Now (`ScenesA.DUCK_RING`): a strip of pond water with ripples; three ducklings paddle round in a line, bobbing,
each pushing a V wake. Rebuild: water band with a bevelled, glossy surface and moving specular glints; one
SDF-modelled duckling hero (head + body + bill, key light, rim, soft shadow on the water) leading two
simpler followers, bobbing on a 1 s / 2 s cycle, one lap in 12 s.

## Small ring
Now (`ScenesSmallA.DUCK`): one yellow duckling bobbing round on pond water. Rebuild: same, as a shaded sticker
(yellow gradient lit top-left, one white highlight on the head, orange bill, thick dark outline) on a
two-tone teal band.

## Chat scene
Now (`ScenesA.DUCK_CHAT`): pond from above, drifting lily pads (one with a lotus), sun ripples, a mother duck
leads two ducklings across now and then. Rebuild: same calm pond, lily pads at the edges with depth and soft
shadows on the water, one 3D mother duck + ducklings crossing once per 60 s along the bottom.

## Own effects
- Ring: pond-water band with glints; three ducklings paddle round in a line, each pushing a V wake
- Chat background: pond from above: lily pads and a lotus drift, a mother duck leads ducklings across
- Like: the duck hops and flaps, its heart bursts into a yellow feather, a duckling and a quack bubble
- Typing dots: three hopping things: a feather, a duckling, a quack bubble
- Story bar: a feather rides the tip, ducklings and quack bubbles drift up behind
- Pull to refresh: a feather, a duckling and a quack bubble circle the paddling duck

## Do not
- No rubber-duck brand looks, no Donald/Daffy/any studio duck, no sailor caps or clothing.
- Do not make the bill a cartoon "smile" from a known mascot; keep it a plain flat bill.
