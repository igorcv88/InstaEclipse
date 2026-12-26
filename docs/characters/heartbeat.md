# Heartbeat (id 11, Effects)

Status: 3D rebuild pending.

## What it is
A pulse line and a heart. Seek bar reference (`SeekBarShaders.HEARTBEAT`): a glossy red heart marched and lit
(`#CC141C` / `#F23838`), beating lub-dub; the ECG trace is written at the heart and drifts away cooling,
spikes kept sharp with a true curve distance, each beat sends light down the line.

## Reference notes
- ECG complex: P wave (small bump), QRS (sharp spike, R upward), T wave (broad bump); paper grid of 1 mm
  small squares and 5 mm big squares: https://en.wikipedia.org/wiki/Electrocardiography
- Heart sounds "lub" (S1) and "dub" (S2): https://en.wikipedia.org/wiki/Heart_sounds

## Palette
- Heart red `#CC141C` / `#F23838`, dark `#59141A`
- ECG paper `#FCEBE6`, grid `#ED8C8C`
- Trace dark red `#9E0A1A`, highlight `#FFD9D9`

## Defining shapes
1. Pillow-shaped heart.
2. PQRST trace with a tall R spike.
3. Grid paper.

## Ring (full)
Now (`ScenesB.HEART_RING`): ECG paper strip (pink grid), the trace drawn round with a pen lapping every 3 s, R
spikes leaning in over the photo, a heart at the top thumps lub-dub as the pen passes. Rebuild: paper band
with a slight curl and paper texture lit, trace as a glowing raised ink line, heart as the 3D hero (marched,
glossy, window highlight, soft shadow on the paper) beating on the 3 s cycle.

## Small ring
Now (`ScenesSmallA.HEART`): a dark red heart with a white ECG spike across it, lub-dub every 3 s, on a pink
paper band. Rebuild: same, heart shaded with one highlight.

## Chat scene
Now (`ScenesB.HEART_CHAT`): deep wine-red room of soft pulses, a heart at the bottom beating every 4 s, rings
opening from it, a faint ECG trace along the top. Rebuild: the heart modelled at the bottom, rings as soft
light ripples on a floor, trace unchanged.

## Own effects
- Ring: ECG paper strip with the trace drawn round, R peaks pulsing
- Chat background: wine-red room of soft pulses with a beating heart
- Like: the heart beats big, then hearts and a pulse line burst out
- Typing dots: a heart, a pulse line and a heart hop on the beat
- Story bar: a heart rides the tip, pulse lines and hearts drift behind
- Pull to refresh: hearts and pulse lines circle the beating heart

## Do not
- No anatomical heart gore, no medical-device brand screens (Philips, GE), no Red Cross symbol.
