---
type: feature
status: draft
tags: [tab-generators, audio]
updated: 2026-12-22
---
# A multi-slot tab mode that moves between tables in time with the music

## Goal

Make the translation table travel between several tables in time with the music. For example, the flow could hold a spiral for four beats, morph into a ripple on the next beat, then into a hurricane, and round again. This is a second Tab mode. Today's single table with its automatic morph stays as the default, Single.

**How it works today.** ct#28 keeps three RG16UI map textures whose roles rotate between slot A, slot B and a spare (`display/CthughaWindow.java:110-118`). `MorphTranslateRenderer` reads the A and B texture units for every pixel and blends their displacements by `mixAmount` (`display/MorphTranslateRenderer.java:60-68`). Promoting the spare already just rebinds a unit to another texture (`display/CthughaWindow.java:768-773`). The slots hold "the two most recent tables" rather than tables the user chose, and a screen config saves only the active generator (ct#30).

**The proposal: Multi-slot mode**

- **A list of slots.** The user adds tables to an ordered list, like waves (e.g. 1 Spiral, 2 Ripple, 3 Hurricane). Each slot has its own table source. As a `DynamicChildList`, the list round-trips through screen configs and the current state, which settles ct#30's problem for this mode.
- **Every slot's table stays on the GPU**, one RG16UI texture each, about 8 MB at 1920×1080, so 8 slots is about 66 MB. A slot's table is regenerated only when its source changes.
- **A `Position` that moves around the ring of slots.** It is normalised 0–1 over the whole ring and wraps, so the last slot blends back into the first. With 4 slots, 0 is slot 1 alone, 0.125 is halfway between slots 1 and 2, and so on.
- **The translate shader is unchanged.** Each frame the CPU binds the two slots either side of `Position` to the A/B texture units and sets `mixAmount` to the fraction between them. The per-step cost stays two map reads per pixel, whatever the number of slots.
- **Music moves `Position`**, in two ways:
  - **Bind it to a script.** Because the ring wraps, `beatRamp(16)` sweeps smoothly through every slot each 16 beats, and `music.intensity()` moves further round the ring as the track gets louder.
  - **A built-in stepper** for hold-then-move patterns, which are awkward to write as one script expression: hold each slot for some beats, then morph to the next over some beats, in some order, perhaps jumping on `music.drop()`.

A partly blended table is a straight-line blend of displacements, so where two pixels' sources land on the same texel it can show small folds or holes. Fast morphs hide this. A slow `Position` sweep spends much of its time between slots, so check how that looks.

This is separate from ct#38's pulse layer: that adds a beat effect on top of whatever table shows, and this moves between whole tables. Both could be on at once.

## Control surface: REST API and remote UI

**How it works today.**

- **The REST API is generic over the parameter tree.** `GET`/`PATCH /api/v1/params/{path}`, `POST …/execute` and `POST …/randomise` work on any node, and any animatable leaf gets Animate (`…/animation`) and triggers (`…/triggers`) (`docs/REMOTE_CONTROL.md`, "REST API"). Anything built as `ParamNode`s therefore reaches the API, SSE updates, screen configs and ct#18's planned MCP interface with no new endpoints.
- **The SPA renders by node type and `UiHint`s.** Special layouts are a hint plus a component: `ADD_LIST` → `AddListTab.tsx` (a picker leaf, a create action and items that each have a "Delete" action, as in `WaveSystem.java:96-146` and `AnimationList.java:41-68`), and `GENERATOR_TAB` → `GeneratorTab.tsx`. Mode-specific controls use `visible-when` (`UiHint.VISIBLE_WHEN`). A change of tree structure (a wave added, a generator swapped) broadcasts `treeChanged`, and the SPA re-fetches the whole tree (`display/CthughaWindow.java:368-377`).
- **The Tab tab is built around one active generator.** `Tab` holds `Translate Source` (`GeneratorRegistry`): a `Generator` picker (`LIST`), the selected generator's parameter node (swapped on change), `Presets`, `Save Name` and `Save`, plus `Randomise`, `Morph`, `Random Source` and hidden `Next`/`Previous` for key bindings (`ActionTreeBuilder.java:111-131`, `tab/GeneratorRegistry.java:24-31`). `GeneratorTab.tsx` lays out that single generator. Only the selected generator's parameters exist in the tree.

**What Multi-slot needs on top of that.**

- **A slot list.** `ADD_LIST` gives add and delete, but not reordering, and here the order is the ring order. Slot names are path segments (e.g. `Tab/Slots/Slot 2/…`), and bindings and triggers target paths.
- **A table source per slot**: a generator picker with that generator's parameters, and a way to load a preset into the slot. `GeneratorRegistry` is a single instance that also owns `Presets` and `Save`, and `GeneratorTab.tsx` expects exactly one.
- **A way to see where `Position` is** and which slots are showing. No hint does this today. The video's chapter timeline (`CHAPTER_CONTROL` + `POSITION_OF`, a strip of segments with a moving playhead, tap to select) is the closest precedent.
- **A way to see a slot while editing it**, when `Position`, perhaps under a binding, is showing a different one.
- **Phone length**: several slots, each with a generator's parameters, makes a long page.

## Dependencies

_None._

## Related

- [28 Morph between translation maps: two slots and an animatable Mix](28-blend-between-two-translation-maps-over-time.md)
- [38 A pulse layer on the translation table for music-driven flow](38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md)
- [37 Music state in scripts: intensity, sections, drops and key](37-music-state-in-scripts-intensity-sections-drops-and-key.md)
- [30 Save both morph slots in screen configs](30-save-both-morph-slots-in-screen-configs.md)

## Open questions

- **Q1** Where does each slot's table come from: its own generator picker and parameters (today `GeneratorRegistry` mounts only the selected generator's parameters in the tree), a saved preset from `tabs/` only, or either?
- **Q2.1** Does the mode offer a built-in stepper for hold-then-move patterns, or only an animatable `Position` driven by scripts?
- **Q2.2** If there is a stepper, what are its settings? For example: hold length and morph length in beats; order (in sequence, back and forth or random); jump on `music.drop()`.
- **Q2.3** If there is a stepper, does a continuous binding on `Position` override it, the way a binding on Mix owns Mix today (`TableMorph.java:140-165`)?
- **Q3** In Multi-slot mode, what do the existing table actions do: loading a preset, picking a generator, Randomise, or changing the selected generator's parameters? Act on the slot nearest `Position`, add a new slot, or are they unavailable?
- **Q4.1** On switching from Single to Multi-slot mode, does the current table become slot 1?
- **Q4.2** On switching from Multi-slot back to Single, does Single morph in from the table currently showing, baking it with the existing `MorphTranslateRenderer.Bake`?
- **Q5** Is there a maximum number of slots (e.g. 8, about 66 MB of map textures at 1920×1080), given that a slot's GPU memory scales with the render size?
- **Q6** (implementation) How are slot tables regenerated: one at a time through the existing `TranslationRegenerator`, or with their own queue? This also covers regenerating every slot when the render size changes (`CthughaWindow.followOutputSize()`).
- **Q7** Is the whole control surface built in the generic parameter tree, with layout only through `UiHint`s and SPA components, so that REST, SSE, screen configs and ct#18's MCP get it with no new endpoints? Or does something (e.g. reordering slots) need a dedicated endpoint?
- **Q8** Can slots be reordered, given that `ADD_LIST` has no reorder and the list order is the ring order?
- **Q9** How are slots named: auto-named "Slot N" like waves (names never renumber, so a binding's path stays valid), or user-named? A slot's name is the path segment that bindings and triggers target.
- **Q10** How does the remote UI show the ring and where `Position` is? For example, a new hint and component like the video's chapter timeline (`CHAPTER_CONTROL`/`POSITION_OF`): a strip of slots with a moving playhead, where a tap jumps to a slot. Or just the `Position` slider?
- **Q11** How does the user see a slot while editing it, when `Position` (perhaps binding-owned or stepped) shows another? For example, a per-slot "Show" that holds `Position` on that slot until released, or nothing (edits apply blind until the ring comes round).
- **Q12** How is the Tab tab laid out in each mode? In Multi-slot mode, are the Single mode's generator, presets, Save and Morph hidden (`visible-when` on the mode), and how does each slot lay out its generator picker, parameters and preset loading, given that `GeneratorTab.tsx` handles one generator?

## Acceptance criteria

- In Single mode (the default), the single table and its automatic morph behave exactly as they do now.
- In Multi-slot mode, the user can add, configure and remove slots, each holding its own table.
- `Position` can be animated, and binding it to a beat helper moves the flow through the slots in time with the beat.
- The per-step translate cost does not grow with the number of slots.
- The mode, its slots and their tables round-trip through screen configs and the auto-saved current state.
