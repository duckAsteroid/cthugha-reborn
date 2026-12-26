---
type: feature
status: draft
tags: [tab-generators, audio]
updated: 2026-12-26
---
# More pulse layers and a Blend mode

## Goal

Extend ct#38's pulse layer in two ways that it deliberately left out.

- **More than one pulse layer.** ct#38 has one layer at the fixed path `Tab/Translate Source/Pulse`. With Add, layers stack cleanly: the translate pass would add `amount₁ × d₁ + amount₂ × d₂ + …`, and the order doesn't matter. This lets different parts of the music drive different flows, e.g. `kick()` on a zoom-out layer while `music.bassLevel()` drives a swirl layer. Each layer costs one RG16UI texture at render size (about 8 MB at 1920×1080) and one `texelFetch` per pixel per step. GLSL 330, which the translate shader uses, only indexes a sampler array by a constant, so the shader would have a fixed maximum, each layer on its own texture unit. That layer should keep its path, so bindings saved against ct#38's layer keep working; extra layers sit beside it, e.g. in an `ADD_LIST` as waves and animations do (`WaveSystem`, `AnimationList`).
- **A Blend mode** beside Add: `src = dst + mix(dMain, dPulse, amount)`, pulling the flow towards the pulse table's shape rather than adding to it. This is the only way to pulse with a whole-buffer remap such as Kaleidoscope, CircleInversion or Mandelbrot, which tear the image when added. It also works while a morph is running, which binding Morph's `Mix` can't do, because a binding on `Mix` owns the morph (`TableMorph`). The mode would be an `EnumParameter` defaulting to Add, so configs saved before it existed keep looking the same.

## Dependencies

- [38 A pulse layer on the translation table for music-driven flow](38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md) — builds on the single Add-only pulse layer

## Open questions

_None._

## Acceptance criteria

- More than one pulse layer can be on at once, each with its own table and `Amount`, and bindings on `Tab/Translate Source/Pulse` from before this change still drive the first layer.
- A pulse layer can be set to Blend; the default, Add, behaves exactly as in ct#38.
