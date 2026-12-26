---
type: feature
status: designed
tags: [tab-generators, audio]
updated: 2026-12-26
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md]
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

- **A second table source**: a generator picker with its parameters and/or a preset picker. `GeneratorRegistry` and `GeneratorTab.tsx` handle one; a second one needs its own node, its own path (`Tab/Translate Source/Pulse/…`) and a layout.
- **Room on the Tab tab**, which already holds the generator, presets, save and Morph. On a phone the pulse group should probably start collapsed (`DEFAULT_OPEN`) and show at a glance whether it is on.

## Dependencies

_None._

## Related

- [28 Morph between translation maps: two slots and an animatable Mix](28-blend-between-two-translation-maps-over-time.md)
- [37 Music state in scripts: intensity, sections, drops and key](37-music-state-in-scripts-intensity-sections-drops-and-key.md)
- [30 Save both morph slots in screen configs](30-save-both-morph-slots-in-screen-configs.md)

## Decisions

- **Q1.1** **Add.** The translate pass computes `src = dst + dMain + amount × dPulse`, where `dMain` is today's A/B mixed displacement (`MorphTranslateRenderer.morphedSource`) and `dPulse` is the pulse table's displacement, taken the shorter way round the wrapping buffer in the same way. The pulse lays its motion on top of whatever the main table does, like transform animations stacking on a transform's values (`TransformOffsets`). The main table and its morph are unaffected, and at `Amount` 0 the result is exactly today's. Add suits small, local flows as pulse tables (e.g. a gentle zoom-out, or Spiral with `Delta R` 2 px per step); a whole-buffer remap such as Kaleidoscope or Mandelbrot tears the image when added. The rounding to whole texels (`ivec2(round(...))`) makes a small displacement scaled by `Amount` move in whole-pixel steps; check during implementation whether a soft pulse looks stepped.
- **Q1.2** **Add only; no `Mode`.** Blend is already available through Morph: load the pulse-shaped table as the second slot and bind `Mix` (e.g. `beatPulse()`). A Blend `Mode` can be added later, defaulting to Add, without changing how saved configs look.
- **Q2** **One layer, at a fixed path** (`Tab/Translate Source/Pulse`, placed by Q5). Write the shader so another layer is easy to add. A list of layers, and a Blend mode, are left to ct#40; if a list is added later, the existing layer keeps its path, so bindings on it keep working.
- **Q3** **Both: a second `GeneratorRegistry` for the pulse, at `Tab/Translate Source/Pulse/Source`.** It has its own generator instances (each registry loads its own through `ServiceLoader`, `GeneratorRegistry.java:89-90`), so tuning the pulse never touches the main generator. It also has its own `Presets`, `Save Name` and `Save`, and defaults to `NoDistortion`, whose displacement is zero, so a fresh layer does nothing at any `Amount`. Preset Load currently always targets the main registry and main table (`TabConfigNode.java:29-40`, via `tctx.registry()` and `tctx.loadTabBuffer`). It gets an explicit target (a registry and the table to load into) so that a preset loaded from the pulse's `Presets` lands in the pulse layer; ct#39's slots need the same fix. Saving from the pulse writes to the same shared `tabs/` library. Key bindings (`Next`, `Previous`, `Save`) stay on the main registry.
- **Q4** **Swap at the next quiet moment.** The pulse layer has two RG16UI textures: the live table and a spare. A new pulse table (from a generator, preset or parameter change) is uploaded into the spare, and becomes live once `Amount ≤ 0.05` or after a 1 s timeout. This is the same rule and the same constants as `TableMorph`'s binding-owned swap (`SWAP_VISIBILITY`, `DEFAULT_OWNED_SWAP_TIMEOUT_SECONDS`, `TableMorph.java:32-35, 153-165`). A table that arrives while another is waiting replaces it, so a slider drag lands as one swap. With a beat-driven `Amount`, a change lands in the trough between beats; with an `Amount` held high it waits up to 1 s and then jumps.
- **Q5** **A "Pulse" group beside Morph, at `Tab/Translate Source/Pulse`.** It is a child of `Translate Source` added after `Morph` (`ActionTreeBuilder.java:121`), so the layer's `Amount` is at `Tab/Translate Source/Pulse/Amount` and its generator registry at `Tab/Translate Source/Pulse/Source`. It renders as a collapsible group, like Morph. No SPA layout change is needed: "Tab" keeps its single child, so `flattenSoleContainer` (`remote-ui/src/nodeUtils.ts:27`) still unwraps it, and `GeneratorTab.tsx:56` still takes the first container child (the generator) as the active one. `GeneratorRegistry` swaps only its generator node in place and keeps the extra children (`GeneratorRegistry.java:255-259`). A sibling at `Tab/Pulse` was ruled out because it would give "Tab" a second child and break the Tab tab's current layout.
- **Q7** **Entirely in the generic parameter tree; no new endpoints.** The layer is `Tab/Translate Source/Pulse`, which holds `Amount` (a `DoubleParameter`, 0–1, default 0, animatable) and `Source` (a second `GeneratorRegistry`). The REST API, SSE, Animate and triggers, screen configs and the auto-saved current state reach it through the existing mechanisms. `ScreenConfigParams` captures every leaf and restores every `RestoreAware` node in the tree (`ScreenConfigParams.java:194-204, 218`), and nothing in `remote/` or `screenconfig/` refers to the main registry by name; ct#18's MCP inherits the layer the same way. The pulse registry broadcasts `treeChanged` when its generator changes, as the main registry does (`CthughaWindow.java:368-369`).
- **Q8.1** **Generic rendering; no SPA layout work.** `ParamContainer` renders `…/Pulse/Source` as it does any container: `Generator` as the searchable list (`SearchListControl.tsx`, scrolling within `max-h-64`), the selected generator's parameters as a collapsible group, `Presets` as a collapsible group grouped by generator, and `Save Name`/`Save` as rows below. Unlike the main table (`GeneratorTab.tsx:21-22, 82-83`), Save Name and Save aren't folded into the generator's group. If that is clumsy on the phone, a follow-up can let a nested container ask for `GeneratorTab`'s folding through a hint. The two registries' `AllPresetsNode`s both refresh after a save or delete from either, so a preset saved from one appears in the other.
- **Q8.2** **Collapsed, with the header "Pulse", like Morph.** There is no `default-open` hint (`ParamContainer.tsx:36`), so the group starts collapsed. The header shows only its icon and name; whether the layer is on is seen inside the group, through `Amount`'s slider and its lock/animated state when a binding owns it. A general header status badge for any group is left to ct#41.

## Open questions

- **Q6** (implementation) Does pulse-table regeneration share the main table's `TranslationRegenerator` (one job at a time, so a pulse change can delay a main-table change) or have its own instance and spare `TabBuffer`?

## Acceptance criteria

- With the pulse layer at `Amount` 0 (the default), the translate output is identical to today's, with single table and A/B morph unchanged.
- A pulse table can be chosen independently of the main table, and changing it does not disturb the main table or a morph in flight.
- `Amount` can be animated; a binding such as `beatPulse()` on it visibly moves the flow in time with the beat.
- The pulse layer's settings round-trip through screen configs and the auto-saved current state.
- A preset loaded from the pulse's `Presets` lands in the pulse layer, not the main table.
- Changing the pulse generator sends `treeChanged`, so the remote UI shows the new generator's parameters.
- No new REST endpoints: the layer is reached through the existing parameter API.
- A preset saved or deleted from either the main table or the pulse appears in, or disappears from, both `Presets` lists straight away.
