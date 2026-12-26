# Arcade (id 7, Cartoons)

Status: 3D rebuild pending.

## What it is
An arcade hero of our own. Seek bar reference (`SeekBarShaders.ARCADE`): a round magenta/pink ball
(`#660D33` -> `#FA5770`) with a chomping jaw wedge, two big eyes on top, a teal-mint head cap with pink cheek
spots and a lagging antenna with a coral ball; it bites cream dots set in a painted-wood groove, square
sparks fly from each bite, and a cream dome "ghost" with a wavy hem and big eyes chases it.

## Reference notes
Invented. The "eat dots, get chased" idea is generic, but the classic look is protected; we keep ours
clearly different (see Do not). Pixel art basics: https://en.wikipedia.org/wiki/Pixel_art

## Palette
- Hero magenta `#FA5770`, dark `#660D33`
- Cap teal `#298F85` -> mint `#80D6B2`, cheeks `#FF809E`, antenna ball `#ED6B54`
- Dots cream `#FFEDCC`, power dot gold `#FAC247`
- Chaser cream `#FAE6C7`, chaser eye blue `#1A1F73`
- Ring LCD: dark `#26332B`, snake green `#9EF559`, apple red `#EB3833`

## Defining shapes
1. Sphere with an antenna and a mint cap (not a plain pie wedge).
2. Cream dots in a row.
3. Pixel cells (ring and chat).

## Ring (full)
Now (`ScenesA.GAMING_RING`): a dark LCD strip of pixel cells; a green pixel snake steps round cell by cell, one
lap per 6 s, eats a red pixel apple each lap and grows; level restarts every 24 s. Rebuild: an LCD band with
a glass cover (bevel, reflection streak) and slightly raised lit pixels; hero = our 3D magenta ball with
antenna eating cream dots round the band (replace the snake, which is too close to a known phone game).

## Small ring
Now (`ScenesSmallA.GAMING`): the green pixel snake on a dark LCD band. Rebuild: the magenta hero as a shaded
sticker (antenna + mint cap readable at 40 dp) on a two-tone LCD band with dots.

## Chat scene
Now (`ScenesA.GAMING_CHAT`): pixel-art night level, blinking pixel stars, pixel moon, two parallax layers of
blocky hills, pixel clouds. Rebuild: voxel-like extruded blocks lit from the moon, soft shadow, depth haze;
the hero hops across once per 60 s.

## Own effects
- Ring: a dark LCD strip where a pixel snake steps round
- Chat background: pixel night level with blinking stars
- Like: the pixel hero jumps, the heart bursts into pixel hearts, coins and stars
- Typing dots: a pixel heart, a coin and a star hop
- Story bar: a pixel heart rides the tip, coins and stars drift behind
- Pull to refresh: pixel hearts, coins and stars circle the hero

## Do not
- No Pac-Man: no yellow pie-wedge hero, no four coloured ghosts with skirts and side-glancing eyes, no maze.
- No Snake/Nokia look, no Space Invaders aliens, no Mario blocks/pipes/coins, no console logos or controllers.
