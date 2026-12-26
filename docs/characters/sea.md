# Sea friend (id 29, Cartoons)

Status: 3D rebuild pending.

## What it is
A cheerful coral octopus of our own. Seek bar reference (`ExtraShaders.SEA`): coral body, big glossy eyes,
eight tentacles that ripple as it swims over a strip of sea, puffs bubbles; held, it squishes.

## Reference notes
- Octopus: soft mantle, eight arms with suckers on the underside, siphon jet swimming, arms trail behind
  when jetting: https://en.wikipedia.org/wiki/Octopus
- Kelp forests (tall brown-green algae with gas bladders, swaying): https://en.wikipedia.org/wiki/Kelp_forest
- Reef light: sun rays (crepuscular "god rays") and caustics in shallow water:
  https://en.wikipedia.org/wiki/Caustic_(optics)

## Palette
- Octopus coral `#E65C4C` / `#FF8C73`, belly `#FFBFA6`, suckers `#FFC7B2`
- Eyes dark `#120F1F` with white glint
- Sea `#0D6175` / `#339EA8`, crest cream `#F7EDD1`
- Kelp `#408C59`

## Defining shapes
1. Round mantle with big eyes.
2. Eight curling arms trailing.
3. Bubbles.

## Ring (full)
Now (`ScenesC.SEA_RING`): a sea strip with a cream crest rolling round its outer edge and kelp swaying inside;
the octopus swims round with arms trailing. Rebuild: water band with depth and caustics, crest as a lit foam
roll, octopus marched (mantle + arms smooth-min, subsurface wrap, glossy eyes), bubbles as refracting spheres.

## Small ring
Now (`ScenesSmallB.SEA`): teal band with a cream crest, one big coral octopus, arms trailing. Rebuild: same,
mantle shaded with one highlight, arms simplified to 4 visible curls.

## Chat scene
Now (`ScenesC.SEA_CHAT`): reef from the side, light rays from the surface, kelp at the edges, coral on the sand,
rising bubbles, the octopus drifts past once in a while. Rebuild: coral and rocks modelled with blue depth
haze, kelp lit from above, octopus crossing once per 60 s.

## Own effects
- Ring: a sea strip with a rolling crest and swaying kelp
- Chat background: reef with light rays, kelp and coral
- Like: the octopus squishes, the heart bursts into starfish, bubbles and shells
- Typing dots: a starfish, a bubble and a shell hop
- Story bar: a starfish rides the tip, bubbles and shells drift behind
- Pull to refresh: starfish, bubbles and shells circle the octopus

## Do not
- No Hank (Finding Dory), Octodad, Squidward, Ursula, Splatoon inklings or Octorok.
- No real-reef photos traced; no brand aquarium/sea-life park logos.
