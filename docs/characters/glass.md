# Liquid glass (id 6, Effects)

Status: 3D rebuild pending.

## What it is
An effect. Seek bar reference (`SeekBarShaders.GLASS`): the bar is a glass tube and a droplet that really
bends it; two drops pulled apart by speed joined by surface tension, a lens profile (flat middle, steep
rim) that magnifies what is behind it, a caustic under it, a little dispersion at the rim.

## Reference notes
- Refraction, caustics and dispersion are the physics we fake: https://en.wikipedia.org/wiki/Caustic_(optics)
- Fresnel: reflections get stronger at grazing angles (rim brighter than the middle):
  https://en.wikipedia.org/wiki/Fresnel_equations

## Palette
- Clear body `#F7FAFF`, rim `#D9EDFF`
- Slate edges `#293D52` / `#1F2B3D`, deep `#0D141F`
- Caustic warm `#FFEBB2`, cool tint `#739ED9`

## Defining shapes
1. A round lens drop with a bright Fresnel rim.
2. A light streak on the lit side, caustic on the far side.
3. The tube swelling as the drop passes.

## Ring (full)
Now (`ScenesA.GLASS_RING`): a liquid-glass tube round the photo, clear body with a bright rim, a light streak
on the lit side and a caustic on the far side; a drop swells the tube as it runs round. Rebuild: same, with
an analytic tube normal (no march needed for the band), refraction of the photo edge underneath, and the
drop as a marched metaball in its own box (Fresnel, specular, caustic spot), one lap in 6 s.

## Small ring
Now (`ScenesSmallA.GLASS`): one big liquid-glass drop with a light streak round a clear glass band. Rebuild:
same; drop shaded with a rim gradient and one highlight, a thin dark outline so it reads on white photos.

## Chat scene
Now (`ScenesA.GLASS_CHAT`): slow liquid-glass blobs over soft bands of colour, bending what is behind, bright
rims and highlights; they merge and part. Rebuild: same idea, blobs as 2D metaball lenses with proper
refraction offsets and Fresnel rims, very slow (60-120 s), middle kept quiet.

## Own effects
- Ring: a liquid-glass tube with a light streak running round
- Chat background: slow glass blobs bending soft colour bands
- Like: the glass drop wobbles, the heart bursts into glass bubbles, glints and droplets
- Typing dots: a bubble, a glint and a droplet hop
- Story bar: a bubble rides the tip, glints and droplets drift behind
- Pull to refresh: bubbles, glints and droplets circle the glass drop

## Do not
- Do not copy Apple's "Liquid Glass" UI assets or iOS wallpapers; no OS logos or app icons in the glass.
- Keep the glass neutral (no brand-coloured gradients).
