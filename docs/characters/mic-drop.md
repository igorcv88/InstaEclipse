# Mic Drop (id 38, Music vibes)

Status: 3D rebuild pending.

## What it is
A chibi fox in a red hoodie with a mic, set in the "Mic" mood. Seek bar reference
(`VibeShaders.MIC_DROP` on `MoodShaders.MIC`): orange fur, white cheeks and muzzle, pointed ears, a dark
red hoodie, a hand mic; ribbon = a ruled notebook page; the like scene drops the mic with a shockwave on
the ground while notebook pages fly up, under a spotlight.

## Reference notes
- Red fox: orange-red coat, white cheeks/throat and tail tip, black backs of the ears and black "stockings"
  on the legs: https://en.wikipedia.org/wiki/Red_fox
- Handheld dynamic mic shape (ball grille, tapered handle): https://en.wikipedia.org/wiki/Microphone

## Palette
- Fur orange `#F58529`, cream `#FCF5E8`
- Hoodie red `#DB2B38`, dark `#381F14`
- Mic `#8C9199` / `#CCD1D9`
- Notebook paper `#F2EFE6`, rule blue `#8FA6D8`, margin red `#EB5257`

## Defining shapes
1. Fox head: tall pointed ears with dark backs, white cheeks, slim muzzle.
2. Hand mic with a ball grille.
3. Ruled notebook lines.

## Ring (full)
Now: no AGSL program yet. `MusicArt` (Canvas) draws the ring as a tube in the mood colours (notebook paper to ruled blue) with a turning dot motif; the head icon rides the
story bar. Rebuild: a notebook-paper band (ruled lines, red margin, page curl bevel) and the fox head + mic as
an SDF hero (fur wrap light, mic specular), mic swinging on a 2 s cycle; one page flutter per 24 s.

## Small ring
Now: same Canvas tube and dots. Rebuild: fox head sticker (orange gradient, white cheeks, one highlight,
thick outline) on a paper/blue two-tone band.

## Chat scene
Now: the mood's soft two-colour backdrop + one filled outline (`MusicArt.landmark`: a mic on a stand and a
stack of notebooks). Rebuild: a small stage at the bottom: modelled mic stand under a soft spotlight cone,
notebooks with lit page edges, dust in the light; quiet middle; once per 120 s a page drifts across.

## Own effects
- Ring: mood tube with music notes and stars riding round it
- Chat background: notebook-paper backdrop with a mic on a stand
- Like: the fox drops the mic, the heart bursts into notes and stars
- Typing dots: a note, a star and a note hop
- Story bar: the fox head rides the tip, notes and stars drift behind
- Pull to refresh: notes and stars circle the fox

## Do not
- No real rapper's likeness or signature items (no 8 Mile/Eminem hoodie-and-beanie pose, no album covers),
  no label logos, no Fox (network) or Star Fox/Tails/Nick Wilde designs.
