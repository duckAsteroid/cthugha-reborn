---
type: feature
status: draft
tags: [tab-generators, remote-ui]
updated: 2026-12-26
---
# Icons and families for tab generators in the remote UI

## Goal

Make tab generators easier to recognise and find in the remote UI: give each one an icon, and group them by family in the picker. Today the Tab tab's `Generator` picker is a plain searchable list of 31 class names (Basketweave, BigHalfWheel, ChladniPlate, …).

**How it works today.**

- Generators are found by `ServiceLoader` through `@AutoService(TabGenerator.class)` (e.g. `tab/generators/rotation/Spiral.java:21`). `TabGenerator` declares only `generate()` and `randomise()` (`tab/TabGenerator.java`); nothing describes a generator for the UI, and no generator sets an `ICON` hint.
- The source is already arranged in family packages: `rotation/` (Spiral, Hurricane, Kaleidoscope, …), `wave/` (Ripple, Smoke, PlasmaFlow, …), `lens/` (FisheyeLens, CircleInversion, GravityWells, …), `chaos/` (CliffordAttractorFlow, MagneticPendulum) and `fractal/` (Mandelbrot), plus `NoDistortion`.
- `GeneratorRegistry` builds the `Generator` `EnumParameter` from the generators' simple class names (`tab/GeneratorRegistry.java:88-101`). An option is serialised as `{label, preview?, group?, tags?}` (`remote/ParamSerializer.java:82-113`), and `EnumParameter.withGroups(...)` already supplies `group` (`params/values/EnumParameter.java:87-93`), but the registry doesn't use it.
- `SearchListControl` draws each option as a text label only, with no icon, preview or group (`remote-ui/src/components/controls/SearchListControl.tsx:36-48`). `NodeIcon` can draw any lucide icon by name, loaded lazily (`remote-ui/src/components/NodeIcon.tsx:10-16`).

**The proposal.**

- **Each generator declares its icon and family** through default methods on `TabGenerator`, e.g. `String icon()` and `String family()`. The family defaults from the generator's package (Rotation, Wave, Lens, Chaos, Fractal), and the icon defaults to the family's icon; a generator overrides either. Examples: `Spiral` → `tornado`, `Ripple` → `waves`, `FisheyeLens` → `aperture`, `Mandelbrot` → `sparkles`. A new `ServiceLoader`-discovered generator gets a sensible icon without doing anything, and its own by overriding `icon()`.
- **`GeneratorRegistry` passes them through**: an `icon` on each `Generator` option (a new optional option field beside `preview`), the family as the option's existing `group`, and an `ICON` hint on each generator node, so the generator's collapsible header shows it.
- **The SPA shows them**: `SearchListControl` draws the icon before each label and groups the list under family headings, with search still across all of them; the generator's header shows its icon through `NodeIcon`.

Because the main table, ct#38's pulse and ct#39's slots all use `GeneratorRegistry`, all three pickers get the icons. ct#39's slot strip and slot headers can show them too (e.g. "Slot 3 · Spiral" with Spiral's icon), as can ct#41's header status.

## Dependencies

_None._

## Related

- [38 A pulse layer on the translation table for music-driven flow](38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md)
- [39 A multi-slot tab mode that moves between tables in time with the music](39-a-multi-slot-tab-mode-that-moves-between-tables-in-time-with.md)
- [41 Show a group's live status in its collapsed header](41-show-a-group-s-live-status-in-its-collapsed-header.md)

## Open questions

- **Q1** Which icon does each of the 31 generators get: one chosen per generator, or the family icon for most, with only a few overridden?
- **Q2** Does the picker also show a display name (e.g. "Big Half Wheel" rather than `BigHalfWheel`), declared beside the icon? The option label is the selector's value, which screen configs and preset folders (`tabs/<SimpleName>/`) store, so a display name would be presentation only.

## Acceptance criteria

- Every generator has an icon and a family, taken from `TabGenerator`'s defaults unless the generator overrides them.
- The `Generator` picker shows each generator's icon and groups them by family; searching still finds generators across every family.
- A generator's group header in the Tab tab shows its icon.
- A new generator registered through `@AutoService(TabGenerator.class)` gets its family's icon without further code.
