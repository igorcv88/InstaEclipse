# Storm Keys (id 39, Music vibes)

Status: 3D rebuild pending.

## What it is
A chibi panda in a long charcoal coat, all black and white, in the "Keys" mood. Seek bar reference
(`VibeShaders.STORM_KEYS` on `MoodShaders.KEYS`): white fur, round black ears and eye patches, a long coat
with buttons; ribbon = piano keys; the like scene raises a keyboard behind (keys pressed in turn) under a
rain cloud.

## Reference notes
- Giant panda: white body with black ears, eye patches, legs and a black band over the shoulders:
  https://en.wikipedia.org/wiki/Giant_panda
- Piano keyboard: black keys alternate in groups of two and three per octave (the current ring dash is
  "black keys in twos" only, fix it): https://en.wikipedia.org/wiki/Musical_keyboard

## Palette
- White fur `#F5F5F2`, black `#17171A`
- Coat charcoal `#38383D` / `#575961`
- Key ivory `#F2F0E8`, key grey `#6B707A`
- Rain blue `#BFD1F2`

## Defining shapes
1. Round head with round black ears and tilted eye patches.
2. Piano keys (2 + 3 black-key groups).
3. A small rain cloud.

## Ring (full)
Now: no AGSL program yet. `MusicArt` (Canvas) draws the ring as a tube in the mood colours (piano white to black) with a dash motif of black keys. Rebuild: a real
keyboard band (ivory keys with bevels and gaps, raised glossy black keys in 2+3 groups), keys pressed in
turn round the ring; the panda head as the SDF hero, a small cloud with rain over it.

## Small ring
Now: same Canvas tube. Rebuild: panda head sticker (patches readable at 40 dp, one highlight) on a white/black
key band.

## Chat scene
Now: soft backdrop + outline of a grand piano under a rain cloud. Rebuild: a modelled grand piano at the
bottom (glossy black lacquer, lid open, key light from a window), rain streaks at the edges, a soft cloud
bank at the top; one lightning-free gentle rain loop.

## Own effects
- Ring: piano tube with raindrops, bolts and notes riding round it
- Chat background: grand piano under a rain cloud
- Like: the panda plays, the heart bursts into raindrops, bolts and notes
- Typing dots: a raindrop, a bolt and a note hop
- Story bar: the panda head rides the tip, bolts and notes drift behind
- Pull to refresh: raindrops, bolts and notes circle the panda

## Do not
- No Kung Fu Panda (Po), no WWF panda logo, no "We Bare Bears"; no real pianist likeness; no Steinway
  or Yamaha names on the piano.
