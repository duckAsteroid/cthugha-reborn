# Flame
> How the translation table, blur, fade and speed shape motion and trails.

The flame is what's left as drawn elements are moved by the table, blurred and faded, step after
step. Four controls shape it, and they work together.

## The translation table: which way things flow

`Tab/Translate Source/Generator` picks one of about 30 generators. Each computes, for every pixel,
where its content moves to on the next step. Picking one swaps in its own settings, in a group
named after it under `Tab/Translate Source`; `describe(path: "Tab")` lists them for the active one,
and the `generator` template lists every generator with a description.

Broad families:

- **Rotation** (Spiral, Hurricane, DownSpiral, Pinwheel, SpiralGalaxyPlughole): swirls and plugholes.
- **Wave** (Smoke, Ripple, PlasmaFlow, WaveInterference, SineGridWarp): rising, rippling, melting.
- **Lens** (FisheyeLens, CircleInversion, EinsteinRingLensing, LogPolarZoom): zooms and warps.
- **Chaos and fractal** (Mandelbrot, CliffordAttractorFlow, MagneticPendulum, Shatter): busy, intricate.
- **NoDistortion**: nothing moves; trails just blur and fade in place.

A strong table makes the picture busy and fast-changing; a gentle one makes it calm.
`Tab/Translate Source/Randomise` randomises the active generator's settings; `Tab/Translate Source/Random Source`
picks a random generator. Saved tables are under `Tab/Translate Source/Presets`.

A generator's settings can't be animated: each change recomputes the whole table. To move between
two tables, use the morph.

## Morph: changing table smoothly

A new table doesn't switch in at once: it morphs in over `Tab/Translate Source/Morph/Duration`
(default 1 s; None switches instantly), so the flow bends from one shape to the other.
`Tab/Translate Source/Morph/Mix` blends the two most recent tables; animate it to breathe between
two shapes (load one table, then another, then animate Mix).

## Pulse: flow that moves with the music

`Tab/Translate Source/Pulse` adds a second table's movement on top of the main one, weighted by
`Tab/Translate Source/Pulse/Amount` (0 = off). Its table comes from
`Tab/Translate Source/Pulse/Source/Generator`. Animate Amount from the music, e.g.
`beatPulse()` or `music.bassLevel()`, to make the flow surge on the beat. Small, local flows
(a gentle zoom, a slow Spiral) suit it best.

## Blur: how far the flame spreads

`Render/Blur/Kernel Size` (3 to 65 pixels, default 5) is how far each step smears the picture.
Small keeps fine, sharp detail; large gives soft, smoky, blobby flames. `Render/Blur/Enabled`
off leaves hard-edged trails.

## Softening: how long trails last

After blurring, every index is multiplied by `Render/Blur/Softening` (0 to 1, default 0.99).
**Higher means longer trails**: at 0.99 a trail keeps about half its value after 70 steps (a
little over a second at 60 steps/s); at 0.95 it loses half in about 14 steps (a quarter of a
second) and is gone within a second; at 1.0
nothing ever fades and the screen fills up. Below about 0.9, only fresh drawing shows.

Because the multiplied value is a palette index, fading means walking *down the palette* to 0:
see topic `colour`.

## Speed: how fast all of it happens

`Render/Speed` (10 to 120 steps per second, default 60) runs the whole loop faster or slower.
Lower is slow motion: flow, spread and fade all slow down together. It doesn't change the shapes,
only their pace, so it is the simplest "calmer" or "busier" control.

## How they combine

- Long, slow, dreamy: gentle table, Softening 0.99 or more, a larger kernel, Speed 30 to 45.
- Short, sharp, energetic: strong table, Softening 0.95 to 0.97, small kernel, Speed 60 to 90.
- Trails cover the screen and it turns to mush: lower Softening, or fewer things drawn into the buffer.
- Nothing seems to move: the table is NoDistortion or very weak, or Speed is low.
