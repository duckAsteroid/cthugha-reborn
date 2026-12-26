---
type: feature
status: designed
tags: [tab-generators, audio]
updated: 2026-12-26
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md, docs/SCREEN_CONFIGS.md, docs/REMOTE_CONTROL.md]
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

- **A slot list.** `ADD_LIST` gives add and delete, but not reordering, and here the order is the ring order. Slot names are path segments (e.g. `Tab/Translate Source/Multi-slot/Slots/Slot 2/…`), and bindings and triggers target paths.
- **A table source per slot**: a generator picker with that generator's parameters, and a way to load a preset into the slot. `GeneratorRegistry` is a single instance that also owns `Presets` and `Save`, and `GeneratorTab.tsx` expects exactly one.
- **A way to see where `Position` is** and which slots are showing. No hint does this today. The video's chapter timeline (`CHAPTER_CONTROL` + `POSITION_OF`, a strip of segments with a moving playhead, tap to select) is the closest precedent.
- **A way to see a slot while editing it**, when `Position`, perhaps under a binding, is showing a different one.
- **Phone length**: several slots, each with a generator's parameters, makes a long page.

## Dependencies

- [38 A pulse layer on the translation table for music-driven flow](38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md) — brings the explicit preset load target and a named GeneratorRegistry, which every slot reuses

## Related

- [28 Morph between translation maps: two slots and an animatable Mix](28-blend-between-two-translation-maps-over-time.md)
- [37 Music state in scripts: intensity, sections, drops and key](37-music-state-in-scripts-intensity-sections-drops-and-key.md)
- [30 Save both morph slots in screen configs](30-save-both-morph-slots-in-screen-configs.md)

## Decisions

- **Q1** **A full `GeneratorRegistry` per slot**, the same class as the main table and ct#38's pulse. Each slot has its own generator instances (`ServiceLoader`, `GeneratorRegistry.java:88-91`), `Generator` picker, the selected generator's parameters, `Presets`, `Save Name` and `Save`. A slot's `Presets` Load uses ct#38's explicit load target, so it lands in that slot. A save or delete from any registry refreshes every registry's `Presets` list. The registry takes a node name, rather than the fixed `"Translate Source"` (`GeneratorRegistry.java:85`). Built after ct#38, which brings the load target and the named registry.
- **Q2.1** **A built-in stepper**, beside an animatable `Position`. It moves `Position` itself each frame, the way `TableMorph.frame()` moves `Mix` (`TableMorph.java:173-178`), and is timed by `BeatClock`. It always knows the current number of slots, so adding or removing a slot needs no change to its settings. Scripts are still available for continuous sweeps, e.g. `beatRamp(16)` on `Position`. A stepped pattern written as a script has to hard-code the slot count (e.g. `((Math.floor(beatCount() / 4) % 4) + Math.max(0, (beatCount() % 4) + beatPhase() - 3)) / 4` for 4 slots), and needs `state` tricks for random order or drop jumps.
- **Q2.2** **The stepper's settings**, all on the Multi-slot group and none animatable (`withNoAnimate()`, like Morph's Duration and Easing):
  
  | Setting | Values | Default | Meaning |
  |---|---|---|---|
  | `Step` | on / off | on | Whether the stepper moves `Position`; off leaves `Position` manual or bound. |
  | `Every` | 1, 2, 4, 8, 16, 32 beats | 4 | A step starts when `beatCount() % Every == 0`, so steps fall on beats. |
  | `Morph` | Cut, ¼, ½, 1, 2, 4 beats (at most `Every`) | 1 | How long the move to the next slot takes; it ends on the next step's beat. `Every` 4 with `Morph` 1 is "hold 3, morph 1". |
  | `Easing` | Linear, Smooth | Smooth | The same `TableMorph.Easing` (`TableMorph.java:66-78`). |
  | `Order` | Forward, Back and forth, Random | Forward | Random never repeats the current slot. |
  | `On drop` | on / off | off | On `music.drop()`, start the move to the next slot at once rather than waiting for the next step. |
  
  Timing comes from `BeatClock` (`beatCount()`, `beatPhase()`, after `TempoScale`). With no tempo lock (no BPM, or confidence below 0.3, `MusicClock.SNAP_MIN_CONFIDENCE`), the stepper holds the current slot, and it resumes at the next step boundary once the beat returns. The downbeat is not known (`beat.md:51`), so steps can't be aligned to the first beat of a bar. Jumps on other music events are left to triggers on `Position`.
- **Q2.3** **A continuous binding owns `Position`; one-off writes are jumps.** While a continuous binding controls `Position` (`isControlled()`), the stepper pauses, the way `TableMorph` leaves a binding-owned `Mix` alone (`TableMorph.java:140-145, 152-154`). When the binding lets go, `Position` returns to its rest value as for any binding, and the stepper resumes from the nearest slot. A one-off write (a trigger through `ParamValues.applyText`, or a manual `PATCH` from the phone) is a jump: the stepper takes the slot nearest the new `Position` as its current slot and carries on stepping from there at the next step boundary. For example, a trigger on `music.breakdownStart()` that sets `Position` to 0.5 with 4 slots shows slot 3, then the stepper continues to slot 4.
- **Q3.1** **Hidden in Multi-slot mode, and left as they were.** A `Mode` enum (Single, Multi-slot) sits inside `Translate Source`. Its siblings that belong to Single (`Generator`, the selected generator, `Presets`, `Save Name`, `Save`, `Randomise`, `Random Source` and `Morph`) carry `visible-when` `Mode` = Single (`UiHint.VISIBLE_WHEN`, which names a sibling enum by node name). `GeneratorTab.tsx` renders every child without checking `visible-when` (`GeneratorTab.tsx:57-90`; only `ParamContainer.tsx:46-48` checks it), so it is taught to honour it. Single's table, generator, parameters and morph slots are kept unchanged while Multi-slot runs. The API can still set them, which affects only the Single table, and switching back to Single returns to them. The pulse layer (ct#38) is not part of Single and stays visible in both modes.
- **Q3.2** **The key-bound actions follow the mode.** Their paths stay the same, so `[keys]` in `cthugha.ini` needs no change. In Multi-slot mode each acts on the **current slot**, the one nearest `Position`: `T` (`Tab/Translate Source/Randomise`) randomises that slot's parameters, `SHIFT+T` (`Random Source`) picks a random generator for it, and `SHIFT+S` (`Save`) saves it as a preset. `[` and `]` (`Previous`/`Next`) move to the previous or next slot in ring order, with the same move as a slot's "Go to" (Q10.2), rather than stepping through generators. Each shows a notification naming the slot through `JCthugha.notify()`, e.g. "Slot 2: randomised". In Single mode they behave exactly as now.
- **Q4.1** **Seed slot 1 when the list is empty.** Switching to Multi-slot with no slots creates `Slot 1` with a copy of the Single table's generator and parameters (`GeneratorRegistry.selectBySimpleName`, then `TabParams.apply` with the Single generator's values), so the picture does not change at the switch. Existing slots are never touched on later switches. If every slot has been deleted while in Multi-slot, the translate pass shows the Single table until a slot is added.
- **Q4.2** **Morph both ways.** On a mode switch, `MorphTranslateRenderer.Bake` writes the view currently on screen into Single's spare map texture, which nothing reads in Multi-slot mode. Bake reads whatever the A/B units hold, so this works in either mode (`MorphTranslateRenderer.java:130-200`, `CthughaWindow.java:760-765`). The translate pass then morphs from that snapshot to the incoming view over Morph's `Duration` with its `Easing` (`TableMorph.java:80-83`). Going to Single, the incoming view is Single's table. Going to Multi-slot, it is the slot nearest `Position` on its own: `Position` snaps to it for the switch, and the stepper waits until the morph ends. No new textures are needed. When `Duration` is None, or a binding owns Morph's `Mix`, the switch is a cut, as a new table is today.
- **Q5** **An ini setting, `max_slots`, in a new `[Tab]` section of `cthugha.ini`, default 8.** Each slot costs one RG16UI texture at render size: about 8.3 MB at the default 1920×1080 cap (`render_max`), about 33 MB at 3840×2160. Every slot's table is regenerated when the render size changes (`CthughaWindow.java:674-676`). "New Slot" refuses to go past the limit, with a notification ("At most 8 slots"). A screen config or saved current state with more slots than the limit, e.g. after the limit is lowered, loads the first `max_slots` and notifies how many were left out.
- **Q7.1** **Entirely in the generic parameter tree; no new endpoints.** The parts are the `Mode` enum, `Position` (animatable), the stepper leaves (Q2.2) and the slot list. The slot list is a `DynamicChildList` rendered with `ADD_LIST` (`UiHint.java:129-137`), like `WaveSystem`'s waves: its picker leaf is the new slot's generator and its create action is "New Slot", so "New Slot" with `Spiral` picked adds `Slot 3` running Spiral. Each slot is a `GeneratorRegistry` (Q1) with a "Delete" action. Screen configs recreate the slots before applying leaf values, and restore every registry as `RestoreAware` (`ScreenConfigParams.java:194-204`). Key bindings, jumps, any reordering (Q8) and any ring display (Q10.1) use actions, leaf writes and `UiHint`s read over SSE. ct#18's MCP inherits all of it.
- **Q8** **"Move up" and "Move down" actions on each slot.** They are ordinary actions beside "Delete" (no endpoint, Q7.1), and reorder both the slot list and the slot's position among the tree's children. `ParamNode` gains a way to move a child, since today it can only add, add first, remove and replace (`ParamNode.java:313-340`). Each move broadcasts `treeChanged`. The list order is the ring order used by `Forward`/`Back and forth` and by continuous sweeps. A screen config captures it, because `DynamicChildList.describe()` lists the children in order. Moving a slot doesn't rename it, so bindings on its paths keep working. "Move up" on the first slot and "Move down" on the last do nothing. Drag-to-reorder could come later on top of the same actions.
- **Q9** **Auto-named "Slot N", never renumbered**, as waves are (`WaveSystem.java:117-140`, `bumpCounterPast`). A counter gives each new slot the next number, and a recreated slot (from a screen config or the current state) keeps its saved name and bumps the counter past it. Deleting or moving slots never renames the others, so paths such as `Tab/Translate Source/Multi-slot/Slots/Slot 3/Spiral/Delta R` stay valid for bindings and triggers. Names can therefore drift from the ring order (e.g. `Slot 3, Slot 1, Slot 4`); the slot list is always shown in ring order, and the ring display (Q10.1) can show positions.
- **Q10.1** **A slot strip.** A new `UiHint` on the Multi-slot group names its `Position` leaf and its slot list, and a new SPA component, modelled on the video's chapter strip (`TimelineControl.tsx`, wired through `CHAPTER_CONTROL`/`POSITION_OF` in `ParamContainer.tsx:50-52, 145`), draws it. The strip has one equal segment per slot in ring order, each labelled with its name and generator (e.g. "Slot 3 · Spiral"). A playhead follows `Position` live over SSE (at most every 100 ms, `[remote] animation_broadcast_interval_ms`). The slot on screen is highlighted, and the slot being morphed to is partly highlighted. The `Position` slider stays below the strip, for scrubbing and its Animate control. Everything is resolved client-side from data already in the tree.
- **Q10.2** **Tapping a slot moves there with the stepper's morph.** Each slot has a "Go to" action, which the strip calls on a tap. It starts a move to that slot at once, over the stepper's `Morph` length with its `Easing` (Q2.2), so 1 beat, Smooth, by default, or a cut when `Morph` is Cut. After it arrives, the stepper carries on stepping from that slot. While a continuous binding owns `Position`, "Go to" does nothing and notifies "Position is animated". `[`/`]` (Q3.2) use the same move. A `PATCH` on `Position` itself (dragging the slider, or a trigger setting a value) stays a jump (Q2.3). Triggers and ct#18's agent can target a slot's "Go to" directly, without working out a `Position` value.
- **Q11** **"Go to" plus `Step`; nothing new.** To see a slot while editing it, tap it on the strip (its "Go to", Q10.2) and switch `Step` off (Q2.2) so the stepper stays there; switch `Step` back on to resume. Editing a slot never moves the picture by itself, so tuning an off-screen slot during a performance, or ct#18's agent doing so, doesn't disturb what is showing. A per-slot "Hold" toggle could be added later if setting up proves tedious.
- **Q12.1** **All inside `Tab/Translate Source`, swapped by `Mode`.** "Tab" keeps its single child, so `flattenSoleContainer` (`nodeUtils.ts:27`) still unwraps it, and the active generator stays `Translate Source`'s first container child (`GeneratorTab.tsx:56`). The children, in render order:
  
  | Child | Shown in | Notes |
  |---|---|---|
  | `Mode` (Single / Multi-slot) | both | added with `addChildFirst` (`ParamNode.java:318-323`), so it sits at the top |
  | `Generator`, the active generator, `Presets`, `Save Name`, `Save`, `Randomise`, `Random Source`, `Morph` | Single | `visible-when` `Mode` = Single (Q3.1) |
  | `Multi-slot` group | Multi-slot | `visible-when` `Mode` = Multi-slot, `default-open` |
  | `Pulse` (ct#38) | both | unchanged |
  
  `Multi-slot` holds the slot strip (Q10.1), `Position`, the stepper settings (`Step`, `Every`, `Morph`, `Easing`, `Order`, `On drop`) and `Slots`. `Slots` is a nested `ADD_LIST`, which `ParamContainer` already renders (`ParamContainer.tsx:41-42`), with a generator picker for new slots, "New Slot", and the slots, each with Go to, Move up, Move down and Delete. A slot parameter's path is therefore e.g. `Tab/Translate Source/Multi-slot/Slots/Slot 3/Spiral/Delta R`.
- **Q12.2** **Generic rendering, the same as ct#38's pulse (its Q8.1).** In the nested `ADD_LIST` (`ParamContainer.tsx:41-42`), each slot is a collapsed group headed with its name. Opening it shows the `Generator` search list, the selected generator's parameters as a collapsible group, `Presets`, `Save Name` and `Save` as rows, and the Go to, Move up, Move down and Delete actions. No SPA layout work is needed, and the slot strip (Q10.1) gives the overview. A slot header that shows its generator (e.g. "Slot 3 · Spiral") is recorded as a use case for ct#41's header status.
- **Q13** **A quick morph through one shared spare texture.** Multi-slot has one spare RG16UI texture beside the slots, whatever their number (about 8.3 MB at 1080p). A slot's new table (from a generator, preset or parameter change, or `T`/`SHIFT+T`) is uploaded into the spare. If the slot isn't showing, the spare becomes that slot's texture straight away and the old one becomes the spare. If the slot is fully showing, the A/B units hold the old and new tables and morph over Morph's `Duration` with its `Easing` (`TableMorph.java:80-83`), then the textures swap roles in the same way. If the stepper is partway through a move involving that slot, the change waits until the move ends (at most 4 beats). When `Duration` is None it is a cut. Tables that arrive while one is waiting or morphing replace the waiting one, as `TranslationRegenerator` already coalesces changes, so a slider drag lands as a short series of morphs, the same feel as tuning the Single table today (`TableMorph.java:138-149, 181-206`).

## Open questions

- **Q6** (implementation) How are slot tables regenerated: one at a time through the existing `TranslationRegenerator`, or with their own queue? This also covers regenerating every slot when the render size changes (`CthughaWindow.followOutputSize()`).
- **Q7.2** (implementation) Which structural changes broadcast `treeChanged` (a slot added or removed, a slot's generator swapped, the mode switched), and through which `setOnTreeChanged` wiring?

## Acceptance criteria

- In Single mode (the default), the single table and its automatic morph behave exactly as they do now.
- In Multi-slot mode, the user can add, configure and remove slots, each holding its own table.
- `Position` can be animated, and binding it to a beat helper moves the flow through the slots in time with the beat.
- The per-step translate cost does not grow with the number of slots.
- The mode, its slots and their tables round-trip through screen configs and the auto-saved current state.
- No new REST endpoints: Multi-slot is reached through the existing parameter API.
- With `Step` on, the stepper holds each slot and morphs to the next on the beat, by `Every`, `Morph`, `Easing` and `Order`; it holds the current slot while there is no tempo lock.
- A continuous binding on `Position` pauses the stepper; a one-off write to `Position` jumps, and the stepper continues from the nearest slot.
- Switching `Mode` morphs both ways and never changes the other mode's settings; the first switch to Multi-slot seeds `Slot 1` from the Single table.
- A new table for the slot on screen morphs in through the shared spare; a new table for a slot off screen changes nothing visible.
- The table keys (`T`, `SHIFT+T`, `SHIFT+S`, `[`, `]`) act on the current slot in Multi-slot mode and behave as now in Single mode.
- The slot strip shows the slots in ring order with a live playhead, and tapping a slot moves to it with the stepper's morph.
- Slots can be moved up and down; moving or deleting a slot never renames another, so bindings on slot paths keep working.
- `[Tab] max_slots` (default 8) limits the number of slots, for "New Slot" and when loading configs.
