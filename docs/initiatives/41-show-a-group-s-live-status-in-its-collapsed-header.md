---
type: feature
status: draft
tags: [remote-ui]
updated: 2026-12-26
---
# Show a group's live status in its collapsed header

## Goal

Let a collapsed group in the remote UI show at a glance whether it is doing anything, without opening it. For example, the Tab tab's "Pulse" group (ct#38) could show `Amount` with an "animated" mark when a binding drives it, and "Morph" could show `Mix`.

Today a group's header shows only its icon and name (`remote-ui/src/components/ParamContainer.tsx:78-90`), and groups start collapsed unless they carry `default-open` (`ParamContainer.tsx:36`). Whether a leaf inside is set or animated is visible only after expanding the group, through the leaf's own control and its lock/animated state when a binding owns it (`ParamLeaf.tsx`; `docs/REMOTE_CONTROL.md`, "UI Structure").

The likely shape is a new `UiHint` on a container, e.g. `header-status`, naming a direct child leaf by node name, like the existing `preview-of`, `pause-control` and `position-of` hints (`params/UiHint.java`). The header would then show that leaf's live SSE value and, when a binding controls it, an "animated" mark. It would be resolved client-side from data already in the tree, so no new endpoint or event would be needed. Candidates beyond the pulse: Morph's `Mix`, each wave's render Mode, and each Multi-slot slot's generator (ct#39), so a collapsed slot reads e.g. "Slot 3 · Spiral".

## Dependencies

_None._

## Related

- [38 A pulse layer on the translation table for music-driven flow](38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md)

## Open questions

_None._

## Acceptance criteria

- A container carrying the hint shows its named child's live value in its collapsed header, updating over SSE.
- When a binding controls that child, the header shows that it is animated.
- Containers without the hint look exactly as they do now.
