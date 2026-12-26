# England (style 25): the King's Life Guard

Subjects
- A Life Guards trooper of the Household Cavalry on a black horse (full ring hero, riding round).
- A Foot Guards sentry in bearskin cap and scarlet tunic (small ring bust).
- Horse Guards, Whitehall: Palladian front, clock turret over the arch, mounted sentry boxes (chat).

## Reference notes
- Life Guards: scarlet tunic, white helmet plume; Blues and Royals are the inverse (blue tunic, red
  plume). We draw only the Life Guards so the colours never mix.
  https://en.wikipedia.org/wiki/Household_Cavalry , https://www.forcesnews.com/services/army/who-are-household-cavalry-and-why-are-they-trusted-guardians-monarch
- Mounted dress: polished steel cuirass (breast and back plate) over the tunic, steel helmet with a
  long horsehair plume falling to the back, white buckskin breeches, tall black jacked boots, white
  gauntlets; the horses are black ("Household Cavalry blacks"), saddle cloth dark blue.
  https://householdcavalrymuseum.co.uk/blog/dressed-for-duty-the-history-of-the-household-cavalry-uniforms/
- Foot Guards bearskin: about 18 in (46 cm) tall, roughly 1.5x the head-and-neck height, black fur,
  brass chin chain; scarlet tunic with dark blue collar, white belt, buttons grouped by regiment
  (Grenadier singly, Coldstream 2s, Scots 3s, Irish 4s, Welsh 5s); dark trousers with a red stripe.
  We show no plume (Scots Guards wear none), so no regiment is misdrawn.
  https://en.wikipedia.org/wiki/Bearskin , https://www.forcesnews.com/king-charles-iii-coronation/know-your-coronation-uniforms-seven-regiments-household-division
- Horse Guards: built 1750s to William Kent's Palladian design, pale stone, a central arch under a
  clock turret with cupola, two wings; two mounted sentries in sentry boxes on the Whitehall side,
  10:00-16:00, changed hourly. https://en.wikipedia.org/wiki/Horse_Guards_(building) ,
  https://www.royalparks.org.uk/visit/parks/st-jamess-park/horse-guards-parade
- Tudor rose (England's floral emblem): five red outer petals, five white inner, gold seed centre.
  https://en.wikipedia.org/wiki/Tudor_rose

## Palette
- Guards scarlet #B3121D
- Cuirass steel #C9CED6
- Household black (horse) #1A1517
- Plume / gauntlet white #F4F2EE
- Braid gold #D4A43A
- Portland stone #DCD5C4 (chat), saddle-cloth navy #1C2547

## Defining shapes (read at 40 dp)
1. The horse's arched neck and head in front of a tall upright rider: horse + rider silhouette.
2. Steel helmet with the white plume falling back; the shining cuirass catching the key light.
3. Small ring: the tall black bearskin above a scarlet chest with a white cross belt.

## Full ring
Band = scarlet cloth tube with raised gold braid at both edges and small enamelled Tudor roses,
lit (bevel, top-left key, specular on braid). The hero: a 3D raymarched Life Guard on a black horse
patrolling the bottom arc, 4 o'clock to 8 o'clock and back on a 24 s loop, always upright on screen
(leaning only a little with the slope), slowing at each end and turning round in 3D through a
front view; trot cycle 1 s while moving, plume swaying, soft ground shadow on the band. About 6.6
strokes tall (hooves at rv +1.1, helmet at rv -5.5 over the photo edge); on the slopes it is lifted
so the downhill hoof stays on the band, and its shadow falls only on the band. Thin ink outline.

## Small ring
Two-colour scarlet/gold band, a Foot Guard bust sticker pacing the bottom arc (5 to 7 o'clock and back
in 24 s, always upright on screen): black bearskin (shaded with a
key-light gradient and one sheen), face, scarlet chest with white belt; thick ink outline.

## Chat
Grey-blue London sky with slow clouds on a 120 s loop; Horse Guards' stone front at the bottom with
the clock turret and cupola (sun from the left, cornice shadows, dark arches, depth haze); a
mounted Life Guard in each stone sentry box either side of the arches, modelled in 3D (one march,
mirrored), facing out. Light mode darkens the stone, arches and boxes before the scrim so the
front keeps its contrast. Quiet middle. Slow events: the minute hand turns, the horses nod (40 s).

## What NOT to do
- No Union Jack, Big Ben, red buses or phone boxes (those belong to the UK character).
- Don't mix Life Guards (red/white) and Blues and Royals (blue/red) on one rider.
- No real person or face likeness, no crown/royal cypher (official insignia), no regimental badges.
- No caricature (guard pulling faces, tourists poking him).

## Own effects
- Ring: band and guardsman hero
- Chat background: London sky over Horse Guards
- Like: the flag heart bursts into St George flags, red roses and crowns
- Typing dots: a flag, a rose and a crown hop
- Story bar: the country icon rides the tip, roses and crowns drift behind
- Pull to refresh: a flag, roses and crowns circle the scene

