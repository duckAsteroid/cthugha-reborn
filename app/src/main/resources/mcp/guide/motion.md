# Motion
> Transforms, animation packages, animations and triggers, and the beat and music helpers.

## Transforms

Waves, flashes, video and quotes each have a `Transform`, e.g. `Wave/Oscilloscope 1/Transform`:
`Zoom` (0.25 to 4, 1 normal), `Rotation` (degrees), `Spin` (turns per second), `Stretch`,
`Pivot`, `Translation`, `Shear` and `Perspective` (3-D turn and tip). `Reset` puts it back.

## Animation packages

A transform's `Animations` stacks ready-made movements: set e.g.
`Wave/Oscilloscope 1/Transform/Animations/Animation` to an index, then run
`Wave/Oscilloscope 1/Transform/Animations/Add animation`. Types include Breathe, Spin, Orbit,
Drift, Jelly, Beat Pulse, Tumble, Coin Spin, Flip, Swing, Fly Through and Tumble 3D (the
`animation` template in `describe` lists them with their settings). Each has an `Intensity`;
they add to the transform's own settings and never overwrite them.

## Animations (continuous bindings)

`set_animation(path, script)` drives any animatable number from a script, every frame, e.g.
`set_animation(path: "Render/Blur/Softening", script: "range(0.96, 0.995, music.intensity())")`.
The script returns 0 to 1, mapped onto the parameter's range; `range(min, max, x)` narrows that
to part of the range. While it runs, the parameter shows as controlled; `remove_animation` hands
it back at the value it had before.

## Triggers

`add_trigger(path, condition, cooldown?, value?)` fires when its condition turns true: it runs an
action (e.g. `Images/Random`) or sets a value. E.g. flash on a drop:
`add_trigger(path: "Images/Random", condition: "music.drop()", cooldown: 4)`.

Triggers and animations run inside the app, so they react on the beat, which you cannot do by
calling tools. Prefer them for anything that should follow the music moment to moment.

## Script helpers

- Time and waves: `t` (seconds), `sine(hz)`, `cosine(hz)`, `saw(hz)`, `tri(hz)`, `pulse(hz, duty)`.
- Beat (locked to the predicted beat): `bpm()`, `beatConfidence()`, `beatPhase()` (0 to 1 through
  the beat), `beatPulse()` (a spike on each beat), `beatRamp(beats)`, `beatSine(beats)`, `kick()`.
- Music levels (0 to 1): `music.intensity()`, `music.bassLevel()`, `music.brightness()`,
  `music.noisiness()`, `music.busyness()`, `music.arousal()`, `music.valence()`.
- Sections: `music.groove()`, `music.breakdown()`, `music.buildup()`, `music.silent()`,
  `music.sectionTime()`.
- Events, true for one tick (for triggers): `music.drop()`, `music.breakdownStart()`,
  `music.buildupStart()`, `music.trackChange()`; and seconds since each, for animations, e.g.
  `Math.exp(-2 * music.sinceDrop())` (a burst that dies away after a drop).
- Randomness and memory: `random()`, `random(min, max)`, `state.get/set`, `global.get/set`.

A script is one Java expression. A compile error is reported and the last good script keeps running.

## Examples

- Breathe zoom with the bass: `0.5 + 0.3 * music.bassLevel()` on a wave's `Transform/Zoom`.
- Spin faster as the music gets intense: `range(0.5, 0.9, music.intensity())` on `Transform/Spin`.
- Surging flow: `beatPulse() * 0.6` on `Tab/Translate Source/Pulse/Amount`.
- Calmer in breakdowns: `music.breakdown() ? 0.3 : 0.6` on `Render/Speed`.
