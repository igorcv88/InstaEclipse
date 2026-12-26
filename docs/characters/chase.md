# Reaper (id 17, Cartoons; code name "chase")

Status: 3D rebuild pending.

## What it is
A small cute reaper of our own racing an hourglass. Seek bar reference (`SeekBarScenes.CHASE`): two flat
colours (dark `#0F0D12`, red `#CC082B`); a small reaper walks the bar towards an hourglass whose sand runs
out as the reel does.

## Reference notes
- The Grim Reaper: hooded dark cloak, scythe, often an hourglass as symbol of time running out:
  https://en.wikipedia.org/wiki/Death_(personification)
- Hourglass: two glass bulbs, narrow neck, sand: https://en.wikipedia.org/wiki/Hourglass

## Palette
- Cloak `#242133` / `#4C4766`, hood inside `#050508`
- Eyes `#DBE3F0`
- Sand gold `#FAC74C`, hourglass wood `#996B3D`
- Mist slate `#333D54` / `#99A6B8`
- Seek bar accent red `#CC082B`

## Defining shapes
1. Hood with a dark opening and two round white eyes.
2. Small curved scythe.
3. Hourglass with flowing sand.

## Ring (full)
Now (`ScenesC.CHASE_RING`): moonlit mist strip; the hooded reaper floats round with his scythe chasing a golden
hourglass whose sand runs out with the 24 s loop (flips at the end); the gap opens and closes. Rebuild: mist
band with soft volume; reaper as a cloth SDF with moon rim light; hourglass glass with refraction/Fresnel
and lit sand.

## Small ring
Now (`ScenesSmallB.REAPER`): one bold hooded reaper with his scythe on the mist band. Rebuild: same, cloak
gradient + white eyes + one scythe highlight.

## Chat scene
Now (`ScenesC.CHASE_CHAT`): calm moonlit field at twilight, mist over rolling hills, a big soft hourglass in
the grass trickling over two minutes (turns over at the end), once a loop the reaper floats across.
Rebuild: hourglass modelled (glass + wood + sand), moon key, ground shadow.

## Own effects
- Ring: moonlit mist strip, the reaper floats round chasing a golden light
- Chat background: moonlit field in mist with a soft hourglass
- Like: the reaper swings, the heart bursts into little ghosts, moons and red glints
- Typing dots: a ghost, a moon and a glint hop
- Story bar: a ghost rides the tip, moons and glints drift behind
- Pull to refresh: ghosts, moons and glints circle the reaper

## Do not
- Keep it cute, never scary or gory: no skull face, no bones, no blood.
- No Death from Discworld/Puss in Boots, no Ryuk/Bleach/game reapers.
