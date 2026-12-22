---
type: feature
status: draft
tags: [tab-generators, audio]
updated: 2026-12-22
---
# A pulse layer on the translation table for music-driven flow

## Goal

Make the translation table's flow respond to the music. For example, the flame could be kicked outwards on every beat or swirl harder when the bass comes in, while the table you've chosen and its morph stay exactly as they are.

Today the flow is flat: one table applies until it changes. ct#28 gave the translate pass two resident map slots, A and B. The shader reads both for every pixel, takes each one's displacement the shorter way round the wrapping buffer, and mixes them by the `mixAmount` uniform (`display/MorphTranslateRenderer.java:60-68`). In-between states are never computed on the CPU or uploaded; the CPU only moves `TableMorph.mix` (`tab/TableMorph.java:173-178`). Binding `Mix` to a beat helper already sways between the two most recent tables, but that takes over the morph: it is a second scene, not an effect laid over the current one.

The proposal is a **pulse layer**, a separate option on the Tab tab:

- **Its own table**, chosen independently of the main one (a generator with its own parameters, or a saved preset from `tabs/`). It lives in its own RG16UI texture, so the A/B slots, the spare and `TableMorph` are untouched.
- **An animatable `Amount` (0–1).** The translate pass first works out the A/B morph as it does today, then applies the pulse table on top, weighted by `Amount`. At `Amount` 0 the output is exactly what it is today, so the layer is off by default and existing screen configs look the same.
- **Music drives it through bindings**, not a built-in mode: bind `Amount` to `beatPulse()`, `beatSine(2)`, `music.bassLevel()`, `Math.exp(-2 * music.sinceDrop())` and so on, so every script helper (`ScriptHelpers`, `MusicHelpers`) is available.

Why a separate table rather than animating generator parameters: each generator parameter change regenerates the whole table on the CPU (`TranslationRegenerator`), which is why those parameters can't be animated (ct#6). Weighting a resident table costs one more `texelFetch` per pixel per simulation step and one more RG16UI texture at render size.

Displacement blending is a straight line, so in a partial state two pixels' sources can land on the same texel, causing small folds or holes. That is fine in a fast morph. A pulse spends much of its time partway in, so check how it looks under a strong pulse.

## Control surface: REST API and remote UI

**How it works today.**

- **The REST API is generic over the parameter tree.** `GET`/`PATCH /api/v1/params/{path}`, `POST …/execute` and `POST …/randomise` work on any node, and any animatable leaf gets Animate (`…/animation`) and triggers (`…/triggers`) (`docs/REMOTE_CONTROL.md`, "REST API"). Anything built as `ParamNode`s therefore reaches the API, SSE updates, screen configs and ct#18's planned MCP interface with no new endpoints. `Amount` as a `DoubleParameter` gets its Animate control this way.
- **The SPA renders by node type and `UiHint`s.** Special layouts are a hint plus a component (`GENERATOR_TAB` → `GeneratorTab.tsx`, `ADD_LIST` → `AddListTab.tsx`). Mode-specific controls use `visible-when`. A change of tree structure (e.g. a generator swapped) broadcasts `treeChanged`, and the SPA re-fetches the whole tree (`display/CthughaWindow.java:368-377`).
- **The Tab tab is built around one active generator.** `Tab` holds `Translate Source` (`GeneratorRegistry`): a `Generator` picker (`LIST`), the selected generator's parameter node (swapped on change), `Presets`, `Save Name` and `Save`, plus `Randomise`, `Morph`, `Random Source` and hidden `Next`/`Previous` for key bindings (`ActionTreeBuilder.java:111-131`, `tab/GeneratorRegistry.java:24-31`). `GeneratorTab.tsx` lays out that single generator. Only the selected generator's parameters exist in the tree.

**What the pulse layer needs on top of that.**

- **A second table source**: a generator picker with its parameters and/or a preset picker. `GeneratorRegistry` and `GeneratorTab.tsx` handle one; a second one needs its own node, its own path (e.g. `Tab/Pulse/…`) and a layout.
- **Room on the Tab tab**, which already holds the generator, presets, save and Morph. On a phone the pulse group should probably start collapsed (`DEFAULT_OPEN`) and show at a glance whether it is on.

## Dependencies

_None._

## Related

- [28 Morph between translation maps: two slots and an animatable Mix](28-blend-between-two-translation-maps-over-time.md)
- [37 Music state in scripts: intensity, sections, drops and key](37-music-state-in-scripts-intensity-sections-drops-and-key.md)
- [30 Save both morph slots in screen configs](30-save-both-morph-slots-in-screen-configs.md)

## Open questions

- **Q1** How does the pulse combine with the main (morphed) table? Blend, `mix(base, pulse, amount)`, pulls the flow towards the pulse table's shape, and at 1 the main table is gone. Add, `base + amount × pulse displacement`, lays the pulse table's motion on top of whatever the main table does (e.g. a gentle zoom-out table kicks any base outwards on each beat), and follows the stacking rule transform animations use (`TransformOffsets`). Is it one of these (leaning Add), or a per-layer `Mode` offering both?
- **Q2** One pulse layer, or a list you add to like waves and animations (`DynamicChildList`)? A list costs one RG16UI texture and one `texelFetch` per pixel per step for each layer, and the shader needs a fixed maximum or one pass per layer.
- **Q3** Where does the pulse table come from: its own generator picker and parameters (a second `GeneratorRegistry`-style node; today only the selected generator's parameters live in the tree), a saved preset from `tabs/` only, or both?
- **Q4** When the pulse table changes, does it morph in like the main table (its own spare and slots), or swap instantly, given that `Amount` usually sits near 0 between beats?
- **Q5** Where on the remote UI does the layer go: a "Pulse" group on the Tab tab beside "Morph", or a tab of its own?
- **Q6** (implementation) Does pulse-table regeneration share the main table's `TranslationRegenerator` (one job at a time, so a pulse change can delay a main-table change) or have its own instance and spare `TabBuffer`?
- **Q7** Is the pulse layer built entirely in the generic parameter tree (e.g. `Tab/Pulse/Amount`, `Tab/Pulse/Mode` and its table source), with layout only through `UiHint`s and SPA components, so that REST, SSE, screen configs and ct#18's MCP get it with no new endpoints?
- **Q8** How does the pulse group lay out its table source on the phone, given that `GeneratorTab.tsx` handles one generator: reuse that layout for a second generator, a compact preset-only picker, or something else? And does the group start collapsed, with its header showing whether the layer is on?

## Acceptance criteria

- With the pulse layer at `Amount` 0 (the default), the translate output is identical to today's, with single table and A/B morph unchanged.
- A pulse table can be chosen independently of the main table, and changing it does not disturb the main table or a morph in flight.
- `Amount` can be animated; a binding such as `beatPulse()` on it visibly moves the flow in time with the beat.
- The pulse layer's settings round-trip through screen configs and the auto-saved current state.
