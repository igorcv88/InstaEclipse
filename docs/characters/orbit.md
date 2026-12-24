# Orbit (id 40, Music vibes)

Status: 3D rebuild pending.

## What it is
A chibi astronaut with a gold chain, in the "Space" mood. Seek bar reference (`VibeShaders.ORBIT` on
`MoodShaders.SPACE`): white suit, helmet with a deep-space visor reflection and gold rim, an antenna with
a light, a gold chain with a star, orange patch and knee bands; ribbon = starfield deep blue to violet;
like scene: a spiral galaxy turns, a rocket takes off past the planets.

## Reference notes
- Spacesuit (EMU): white thermal layer, gold-coated sun visor, backpack (PLSS), patches on the arm:
  https://en.wikipedia.org/wiki/Extravehicular_Mobility_Unit
- Spiral galaxy look (bright bulge, arms with blue young stars): https://en.wikipedia.org/wiki/Spiral_galaxy

## Palette
- Suit white `#F2F2F5`, grey `#D1D4DB`
- Visor deep `#1A144C`, visor rim gold `#FACC66`
- Patch orange `#F27340`
- Space blue `#3B4FD8` -> violet `#7A35B8`, glow `#D98CF2`

## Defining shapes
1. Round helmet with a big reflective visor.
2. Gold chain with a star pendant.
3. Ringed planet / spiral galaxy.

## Ring (full)
Now: no AGSL program yet. `MusicArt` (Canvas) draws the ring as a tube in the mood colours (deep space blue to violet) with turning star dots. Rebuild: starfield band
with depth (parallax stars, nebula sheen); the helmeted head as an SDF hero with a reflective visor
(reflect the band), gold chain glint; a small planet orbiting once per 24 s.

## Small ring
Now: Canvas tube and dots. Rebuild: helmet sticker (white shell, dark visor with one bright reflection, gold
rim) on a blue/violet band.

## Chat scene
Now: backdrop + outline of a rocket, a ringed planet and a moon. Rebuild: lit planet with ring shadow in a
bottom corner, a slowly turning galaxy at the top, a small rocket crossing once per 120 s.

## Own effects
- Ring: space tube with planets, stars and comets riding round it
- Chat background: a ringed planet, a rocket and a moon in space
- Like: the astronaut floats, the heart bursts into planets, stars and comets
- Typing dots: a planet, a star and a comet hop
- Story bar: the helmet rides the tip, stars and comets drift behind
- Pull to refresh: planets, stars and comets orbit the astronaut

## Do not
- No Travis Scott/Astroworld imagery, no real rapper likeness, no NASA meatball/agency patches or flags,
  no Among Us crewmate shape.
