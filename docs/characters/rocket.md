# Rocket (id 8, Cartoons)

Status: 3D rebuild pending.

## What it is
A toy rocket of our own. Seek bar reference (`SeekBarShaders.ROCKET`): a rounded red-and-white body with a
nozzle, a window with a blue glint, fins; a flickering orange flame; the played part of the bar is smoke,
thick and lit by the engine near it, thin and cold far away, puffs that swell and roll; space ahead in two
star layers.

## Reference notes
- Real rocket stacks: nose cone, body, fins, nozzle; exhaust brightest just behind the nozzle:
  https://en.wikipedia.org/wiki/Rocket
- Ringed planets (ring plane, shadow of planet on ring): https://science.nasa.gov/saturn/

## Palette
- Body red `#D62924`, white `#FFFCFA`, metal `#BDC2CC`
- Window blue `#59A6D9` / `#73D9FF`
- Flame orange `#FF802E`, flame core `#FFE073`
- Night `#120F1A`, sky blue-violet `#141F52` / `#293D85`

## Defining shapes
1. Bullet body with three fins and a round window.
2. Flame cone.
3. A small ringed planet.

## Ring (full)
Now (`ScenesB.ROCKET_RING`): strip of night sky with stars, a red-and-white rocket flies round on its orbit,
flame flickering, fading exhaust trail, passes a small ringed planet at 8 o'clock. Rebuild: night band with
depth (stars at two depths, a soft nebula sheen), 3D rocket (lit metal, specular, window glint), additive
flame, 3D planet with a ring that casts a shadow; three laps in 24 s.

## Small ring
Now (`ScenesSmallA.ROCKET`): red and white rocket with flame round a night sky band. Rebuild: same as a
shaded sticker (one highlight along the body), flame clear at 40 dp.

## Chat scene
Now (`ScenesB.ROCKET_CHAT`): deep space, drifting stars, a big ringed planet bottom corner, a small moon crossing
the top, a tiny rocket flying over every 60 s. Rebuild: planet as a lit sphere with banding and ring shadow,
moon with terminator shading, rocket cross unchanged.

## Own effects
- Ring: night strip where the rocket flies its orbit with a flame trail
- Chat background: deep space with a ringed planet and a crossing moon
- Like: the rocket lifts off, the heart bursts into flames, stars and a little planet
- Typing dots: a flame, a star and a planet hop
- Story bar: a flame rides the tip, stars and planets drift behind
- Pull to refresh: flames, stars and a planet orbit the rocket

## Do not
- No NASA/SpaceX/agency logos or flags, no real launch vehicles (Saturn V, Falcon), no Tintin red-white
  chequered rocket pattern.
