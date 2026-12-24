# Charge (id 19, Effects)

Status: 3D rebuild pending.

## What it is
An effect. Seek bar reference (`SeekBarScenes.CHARGE`): a glowing charging capsule on a black pill, throwing
its light on the way ahead (SeekBarGpu draws the numbers).

## Reference notes
Invented. Printed-circuit look for the chat: copper traces, solder mask green:
https://en.wikipedia.org/wiki/Printed_circuit_board

## Palette
- Casing `#121214` / `#33363B`
- Charge yellow `#FFC729`, bright `#FFF2B2`
- Bolt `#FFDB40`
- PCB green `#0D3326`, copper `#B89952`

## Defining shapes
1. Segmented battery cells.
2. A bold lightning bolt.
3. Copper traces (chat).

## Ring (full)
Now (`ScenesC.CHARGE_RING`): a battery of segments in a dark casing lighting one by one round the ring, a bolt
riding the charge front with a flickering spark; full, it flashes. Rebuild: casing as a bevelled glossy
tube, cells as inset glowing glass segments, bolt as an extruded 3D hero with emissive core.

## Small ring
Now (`ScenesSmallB.CHARGE`): battery charging cell by cell behind one bold yellow bolt. Rebuild: same, bolt
shaded with one highlight and thick outline.

## Chat scene
Now (`ScenesC.CHARGE_CHAT`): dark green circuit board, copper traces along the edges, pulses of current flowing;
middle quiet. Rebuild: traces raised with copper specular, a few 3D chips at the edges, soft shadows.

## Own effects
- Ring: a battery ring lighting segment by segment with a bolt
- Chat background: circuit board with current pulses along copper traces
- Like: the battery zaps, the heart bursts into bolts and electric sparks
- Typing dots: a bolt, a spark and a bolt hop
- Story bar: a bolt rides the tip, sparks drift behind
- Pull to refresh: bolts and sparks circle the battery

## Do not
- No phone OS battery icons, no Pikachu/Flash bolt emblems, no Tesla or energy-drink logos.
