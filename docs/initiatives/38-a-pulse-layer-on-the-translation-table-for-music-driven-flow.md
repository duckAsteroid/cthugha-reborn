---
type: feature
status: done
tags: [tab-generators, audio]
updated: 2026-12-26
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md]
docs_impact:
  - CLAUDE.md
  - docs/RENDERING_PIPELINE.md
---
# A pulse layer on the translation table for music-driven flow

## Goal

Make the translation table's flow respond to the music. For example, the flame can be kicked outwards on every beat or swirl harder when the bass comes in, while the chosen table and its morph stay exactly as they are.

The translate pass already blends two resident map slots, A and B, on the GPU by `TableMorph`'s Mix (ct#28). The **pulse layer** adds a third resident map on top:

- **Its own table**, chosen independently of the main one: a generator with its own parameters, or a saved preset from `tabs/`. It lives in its own RG16UI textures (live + spare), so the A/B slots, their spare and `TableMorph` are untouched.
- **An animatable `Amount` (0–1, default 0).** The translate pass works out the A/B morph, then adds the pulse table's displacement weighted by `Amount`. At `Amount` 0 the output is exactly the morph's, so existing screen configs look the same.
- **Music drives it through bindings**, not a built-in mode: `beatPulse()`, `beatSine(2)`, `music.bassLevel()`, `Math.exp(-2 * music.sinceDrop())` and every other script helper.

A separate resident table is used rather than animating generator parameters, because every generator parameter change regenerates the whole table on the CPU (`TranslationRegenerator`), which is why those parameters aren't animatable (ct#6). Weighting a resident table costs one more `texelFetch` per pixel per simulation step and two more RG16UI textures at render size.

## Control surface: REST API and remote UI

The layer is built entirely from `ParamNode`s, so the generic parameter API (`GET`/`PATCH /api/v1/params/{path}`, `…/execute`, Animate, triggers), SSE, screen configs, the auto-saved current state and ct#18's planned MCP interface reach it with no new endpoints. It is `Tab/Translate Source/Pulse`, a collapsible group beside Morph holding `Amount` and `Source` (a second `GeneratorRegistry`), rendered by the SPA's generic `ParamContainer` with no layout changes.

## Built

- `PulseLayer` (`tab/`): the "Pulse" node, `Amount`, the `Source` registry (started on `NoDistortion`), its CPU table, and the quiet-moment swap logic over a `Slots` interface.
- `TranslationTable` (`tab/`): one table's CPU side (buffer, spare, epoch, registry), used by `JCthugha.mainTable` and `PulseLayer.table`.
- `MorphTranslateRenderer`: the shader computes `src = dst + mix(dA, dB, Mix) + Amount × dPulse`; `Bake` still bakes only the A/B blend.
- `GeneratorRegistry` takes a name and default generator. Preset Load and Save act on their own registry's table through `TabActionContext.tableFor(registry)`. `TabStore` notifies listeners on save and delete, so every registry's `Presets` refreshes and sends `treeChanged`.
- `CthughaWindow`: pulse textures and texture unit, a second `TranslationRegenerator`, the per-frame swap check, resize and restore handling.
- Checked in the running app: `Pulse` appears at `Tab/Translate Source/Pulse` over the API; switching its generator to Spiral swaps the tree; `Amount` 1 visibly changes the flow; a `sine(1)` animation drives `Amount`. A `beatPulse()` binding with music playing was not tried in that run.

## Dependencies

_None._

## Related

- [28 Morph between translation maps: two slots and an animatable Mix](28-blend-between-two-translation-maps-over-time.md)
- [37 Music state in scripts: intensity, sections, drops and key](37-music-state-in-scripts-intensity-sections-drops-and-key.md)
- [30 Save both morph slots in screen configs](30-save-both-morph-slots-in-screen-configs.md)

## Decisions

- **Q1.1** **Add.** The translate pass computes `src = dst + dMain + amount × dPulse`, where `dMain` is the A/B mixed displacement (`MorphTranslateRenderer.morphedDisplacement`) and `dPulse` is the pulse table's displacement, taken the shorter way round the wrapping buffer in the same way. The pulse lays its motion on top of whatever the main table does, like transform animations stacking on a transform's values (`TransformOffsets`). The main table and its morph are unaffected, and at `Amount` 0 the result is exactly the morph's. Add suits small, local flows as pulse tables (e.g. a gentle zoom-out, or Spiral with `Delta R` 2 px per step); a whole-buffer remap such as Kaleidoscope or Mandelbrot tears the image when added. The rounding to whole texels (`ivec2(round(...))`) makes a small displacement scaled by `Amount` move in whole-pixel steps. How a soft pulse with a small table looks under that rounding was not checked in the running app (only `Amount` 1 with a default Spiral, which tears as expected).
- **Q1.2** **Add only; no `Mode`.** Blend is already available through Morph: load the pulse-shaped table as the second slot and bind `Mix` (e.g. `beatPulse()`). A Blend `Mode` can be added later, defaulting to Add, without changing how saved configs look.
- **Q2** **One layer, at a fixed path** (`Tab/Translate Source/Pulse`, placed by Q5). Write the shader so another layer is easy to add. A list of layers, and a Blend mode, are left to ct#40; if a list is added later, the existing layer keeps its path, so bindings on it keep working.
- **Q3** **Both: a second `GeneratorRegistry` for the pulse, at `Tab/Translate Source/Pulse/Source`.** It has its own generator instances (each registry loads its own through `ServiceLoader`, `GeneratorRegistry.java:89-90`), so tuning the pulse never touches the main generator. It also has its own `Presets`, `Save Name` and `Save`, and defaults to `NoDistortion`, whose displacement is zero, so a fresh layer does nothing at any `Amount`. Preset Load and Save act on the registry they are listed under and that registry's table (`TabActionContext.tableFor(registry)`), so a preset loaded from the pulse's `Presets` lands in the pulse layer; ct#39's slots use the same mechanism. Saving from the pulse writes to the same shared `tabs/` library. Key bindings (`Next`, `Previous`, `Save`) stay on the main registry.
- **Q4** **Swap at the next quiet moment.** The pulse layer has two RG16UI textures: the live table and a spare. A new pulse table (from a generator, preset or parameter change) is uploaded into the spare, and becomes live once `Amount ≤ 0.05` or after a 1 s timeout. This is the same rule and the same constants as `TableMorph`'s binding-owned swap (`SWAP_VISIBILITY`, `DEFAULT_OWNED_SWAP_TIMEOUT_SECONDS`, `TableMorph.java:32-35, 153-165`). A table that arrives while another is waiting replaces it, so a slider drag lands as one swap. With a beat-driven `Amount`, a change lands in the trough between beats; with an `Amount` held high it waits up to 1 s and then jumps.
- **Q5** **A "Pulse" group beside Morph, at `Tab/Translate Source/Pulse`.** It is a child of `Translate Source` added after `Morph` (`ActionTreeBuilder.java:121`), so the layer's `Amount` is at `Tab/Translate Source/Pulse/Amount` and its generator registry at `Tab/Translate Source/Pulse/Source`. It renders as a collapsible group, like Morph. No SPA layout change is needed: "Tab" keeps its single child, so `flattenSoleContainer` (`remote-ui/src/nodeUtils.ts:27`) still unwraps it, and `GeneratorTab.tsx:56` still takes the first container child (the generator) as the active one. `GeneratorRegistry` swaps only its generator node in place and keeps the extra children (`GeneratorRegistry.java:255-259`).
- **Q7** **Entirely in the generic parameter tree; no new endpoints.** The layer is `Tab/Translate Source/Pulse`, which holds `Amount` (a `DoubleParameter`, 0–1, default 0, animatable) and `Source` (a second `GeneratorRegistry`). The REST API, SSE, Animate and triggers, screen configs and the auto-saved current state reach it through the existing mechanisms. `ScreenConfigParams` captures every leaf and restores every `RestoreAware` node in the tree (`ScreenConfigParams.java:194-204, 218`), and nothing in `remote/` or `screenconfig/` refers to the main registry by name; ct#18's MCP inherits the layer the same way. The pulse registry broadcasts `treeChanged` when its generator changes, as the main registry does (`CthughaWindow.java:368-369`).
- **Q8.1** **Generic rendering; no SPA layout work.** `ParamContainer` renders `…/Pulse/Source` as it does any container: `Generator` as the searchable list (`SearchListControl.tsx`, scrolling within `max-h-64`), the selected generator's parameters as a collapsible group, `Presets` as a collapsible group grouped by generator, and `Save Name`/`Save` as rows below. Unlike the main table (`GeneratorTab.tsx:21-22, 82-83`), Save Name and Save aren't folded into the generator's group. If that is clumsy on the phone, a follow-up can let a nested container ask for `GeneratorTab`'s folding through a hint. The two registries' `AllPresetsNode`s both refresh after a save or delete from either, so a preset saved from one appears in the other.
- **Q8.2** **Collapsed, with the header "Pulse", like Morph.** There is no `default-open` hint (`ParamContainer.tsx:36`), so the group starts collapsed. The header shows only its icon and name; whether the layer is on is seen inside the group, through `Amount`'s slider and its lock/animated state when a binding owns it. A general header status badge for any group is left to ct#41.
- **Q6** **Its own `TranslationRegenerator` and its own spare `TabBuffer`.** The pulse layer keeps its own CPU table state (live buffer, spare, epoch) in a `TranslationTable`, and `CthughaWindow` drives it with a second regenerator, so tuning the pulse never queues behind, or delays, a main-table regeneration.

## Open questions

_None._

## Acceptance criteria

- With the pulse layer at `Amount` 0 (the default), the translate output is identical to today's, with single table and A/B morph unchanged.
- A pulse table can be chosen independently of the main table, and changing it does not disturb the main table or a morph in flight.
- `Amount` can be animated; a binding such as `beatPulse()` on it visibly moves the flow in time with the beat.
- The pulse layer's settings round-trip through screen configs and the auto-saved current state.
- A preset loaded from the pulse's `Presets` lands in the pulse layer, not the main table.
- Changing the pulse generator sends `treeChanged`, so the remote UI shows the new generator's parameters.
- No new REST endpoints: the layer is reached through the existing parameter API.
- A preset saved or deleted from either the main table or the pulse appears in, or disappears from, both `Presets` lists straight away.

## Appendix: Rejected alternatives

- **A Blend mode beside Add.** Blend is already available through Morph (load the pulse-shaped table as the second slot and bind `Mix`); a `Mode` defaulting to Add is left to ct#40.
- **A list of pulse layers.** Left to ct#40; the single layer keeps its path if a list is added.
- **The pulse group as a sibling at `Tab/Pulse`.** It would give "Tab" a second child, so `flattenSoleContainer` would stop unwrapping it and `GeneratorTab` would lose its layout.
- **Sharing the main table's `TranslationRegenerator`.** One job at a time would let a pulse change delay a main-table change; each table has its own.
- **Animating generator parameters instead of a resident table.** Each change regenerates the whole table on the CPU.
