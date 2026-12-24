# Aurora (id 10, Effects)

Status: 3D rebuild pending.

## What it is
Northern lights. Seek bar reference (`SeekBarShaders.AURORA`): curtains of green light with violet-red
upper edges rising from the bar, the stars stay put while the aurora passes over them, everything is
mirrored in still water below; the playhead is a small moon lit by its own aurora.

## Reference notes
- Colours: green from oxygen at ~100-250 km (557.7 nm), red from oxygen higher up, blue/purple from
  nitrogen at the lower edge: https://www.swpc.noaa.gov/phenomena/aurora
- Curtains (arcs) with vertical rays, folds travelling along them: https://en.wikipedia.org/wiki/Aurora

## Palette
- Aurora green `#38F26B` / ring `#73FF9E`, teal `#4CCCB2`
- Upper red-violet `#BF6B94` / `#9E295C`
- Night `#080A14` / `#0F1F3D`
- Snow `#E6F0FF`, pine `#050F0F`

## Defining shapes
1. A hanging curtain: sharp lower edge, rays fading upwards.
2. Pine silhouettes on snow.
3. A travelling fold.

## Ring (full)
Now (`ScenesB.AURORA_RING`): a strip of northern night over snowy pine forest, a green curtain hanging from it,
rays leaning in over the photo, a bright fold travelling round. Rebuild: snow band with soft relief and lit
crust, pines as small 3D cones with snow caps and moonlight rim, only along the lower arc (about 4:30 to
7:30) and upright on screen (downhill side sunk in the drift), snow and curtain all round; the curtain stays volumetric/additive (no
march) with proper colour stratification (red top, green middle, faint violet lower edge).

## Small ring
Now (`ScenesSmallA.AURORA`): a bold green curtain over a dark pine on a night band. Rebuild: same, pine shaded
with one snow highlight; curtain stays a glow. The scene drifts along the bottom arc (5 to 7 o'clock and
back in 24 s), the pine always upright on screen.

## Chat scene
Now (`ScenesB.AURORA_CHAT`): still night over snowy hills, two curtains folding slowly across the top, faint
stars, dark pines on the ridge. Rebuild: hills lit by the aurora (green bounce on snow), depth haze, a still
lake reflection optional.

## Own effects
- Ring: northern night strip with a green curtain over snowy pines
- Chat background: night over snowy hills, aurora curtains folding
- Like: the light ribbon flares, the heart bursts into aurora sparkles, snowflakes and stars
- Typing dots: a sparkle, a snowflake and a star hop
- Story bar: a sparkle rides the tip, snowflakes and stars drift behind
- Pull to refresh: sparkles, snowflakes and stars circle the ribbon

## Do not
- No Windows/macOS aurora wallpapers traced, no national flags or tourism logos.
- Avoid rainbow aurora; stick to real emission colours.
