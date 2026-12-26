# Ninja (id 28, Cartoons)

Status: 3D rebuild pending.

## What it is
Our own little ninja. Seek bar reference (`ExtraShaders.NINJA`): a round hood with an eye slit (skin
showing), a plain metal headband plate, a red scarf whose tails fly behind, a quick run; held, it crouches.

## Reference notes
- Historical shinobi were spies/infiltrators; the all-black outfit is largely a later stage/kabuki
  convention, so a stylised suit is fine: https://en.wikipedia.org/wiki/Ninja
- Shuriken were small throwing blades of various shapes (star and straight spike types):
  https://en.wikipedia.org/wiki/Shuriken
- Japanese roofs with upturned eaves and clay tiles (kawara) for the chat:
  https://en.wikipedia.org/wiki/Japanese_architecture

## Palette
- Suit indigo `#29304F` / `#333B59`, band `#212640`
- Skin `#FAC9A3`
- Scarf/headband red `#C72921` / `#8C0F14`
- Plate steel `#8C8F9E` -> `#D9DEE6`, ink `#0A0A12`

## Defining shapes
1. Round hooded head with a single eye slit.
2. Two red headband/scarf tails flying back.
3. A spinning shuriken ahead.

## Ring (full)
Now (`ScenesC.NINJA_RING`): dark indigo band wrapped like cloth; the ninja dashes round, a spinning shuriken
ahead and smoke puffs behind. Rebuild: wrapped-cloth band with lit fold ridges; ninja SDF (head, body,
legs, scarf tails as capsule chains) with key light and rim; shuriken a small extruded steel star with
specular flash; smoke as soft lit puffs.

## Small ring
Now (`ScenesSmallB.NINJA`): indigo cloth band, one dashing ninja with eye slit and red tails. Rebuild: same,
head shaded with one highlight, red tails bold.

## Chat scene
Now (`ScenesC.NINJA_CHAT`): night over tiled roofs with upturned eaves, big pale moon, drifting cloud, warm
paper windows, once a minute a shadow leaps across. Rebuild: roofs modelled with tile ridges lit by the
moon, glowing shoji windows, haze between roof rows.

## Own effects
- Ring: indigo cloth band, the ninja dashes round with a shuriken
- Chat background: night over tiled roofs with a pale moon
- Like: the ninja vanishes and lands, the heart bursts into shuriken and leaves
- Typing dots: a shuriken, a leaf and a shuriken hop
- Story bar: a shuriken rides the tip, leaves drift behind
- Pull to refresh: shuriken and leaves spin round the ninja

## Do not
- No Naruto: no leaf (or any village) symbol on the headband plate, no orange suit, no whisker marks.
- No TMNT (no turtles, coloured bandanas over eyes), no Shinobi/Mortal Kombat/Ninjago looks; no katana on
  the back that copies a game sprite.
