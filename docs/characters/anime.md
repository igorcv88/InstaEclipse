# Anime (id 3, Effects)

Status: 3D rebuild pending.

## What it is
An effect, not a figure. Seek bar reference (`SeekBarShaders.ANIME`): drawn "on twos" with a boiling line, a
vermilion loaded-brush stroke, ink speed lines, cherry petals in two flat tones, and a spinning five-faceted
star with a determined little face, smear when fast, one hard highlight, heavy line.

## Reference notes
- Cherry blossom (sakura) petals: five petals, each with a small notch at the tip, pale pink to white:
  https://en.wikipedia.org/wiki/Cherry_blossom
- Screentone and speed lines as manga techniques: https://en.wikipedia.org/wiki/Screentone

## Palette
- Paper `#F7F2E6` / `#FFF7E8`, ink `#141217`
- Vermilion `#E0402B` / `#B82921`
- Petal pink `#F27399`, petal light `#FFD6E0`
- Star yellow `#FCCC40` -> `#ED8C29`

## Defining shapes
1. Notched sakura petal.
2. Tapered speed lines.
3. Faceted spinning star.

## Ring (full)
Now (`ScenesA.ANIME_RING`): a manga panel strip, paper band with screen-tone darkening outwards and inked edges,
ink speed lines streaming round, three sakura petals tumbling in the rush. Rebuild: keep the stylised ink look
(this one may stay partly cel-shaded), but give the paper band a slight curl/bevel and make the hero a 3D
petal (thin curved SDF sheet) tumbling with a lit front and a translucent back, plus the star as an optional
second hero.

## Small ring
Now (`ScenesSmallA.ANIME`): one big sakura petal tumbling round a manga paper band. Rebuild: same petal as a
shaded sticker (pink gradient, one highlight, notch clear at 40 dp), thick ink outline.

## Chat scene
Now (`ScenesA.ANIME_CHAT`): school rooftop at dusk, warm sky with lit clouds, water tank and railing in
silhouette, power lines sagging across the top, petals drifting. Rebuild: same, with the water tank and
railing modelled and back-lit (warm rim from the low sun), haze between layers, petals drifting slowly.

## Own effects
- Ring: manga panel strip with screen tone and speed lines
- Chat background: school rooftop at dusk with drifting sakura
- Like: the hero strikes a pose, the heart bursts into sakura petals, sparkles and stars
- Typing dots: a sakura petal, a sparkle and a star hop
- Story bar: a petal rides the tip, sparkles and stars drift behind
- Pull to refresh: petals, sparkles and a star swirl round the hero

## Do not
- No characters, uniforms, hairstyles or poses from any anime/manga franchise; no recognisable school,
  no Japanese text or logos.
- No "Sailor" star, shuriken-star or any franchise emblem for the star; keep our faceted star.
