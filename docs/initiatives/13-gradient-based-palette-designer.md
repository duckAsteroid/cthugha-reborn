---
type: feature
status: done
updated: 2026-12-28
tags: [remote-ui]
docs_impact: "none: no code change; closing an initiative already delivered by 33443d0"
---
# Gradient-based palette designer

## Goal

A palette design tool (likely in the remote UI) where colour stops are placed along a line with curves/gradients between them, like PowerPoint's gradient designer. The generated palette is sized to hold every step rather than being fixed at 256 entries — IndexPaletteRenderer and the 256×N LUT layout already accept any entry count. From ideas.md #2.

## Dependencies

_None._

## Outcome

Already built before this initiative was drafted: the gradient editor shipped with the desktop Library Manager in `33443d0` (2026-08-03). Closed after checking the code against the goal; no further work.

## Open questions

_None._

## Acceptance criteria

- [x] The desktop Library Manager has a gradient palette editor (`remote-ui/src/library/PaletteGradientEditor.tsx`): colour stops placed along a bar, each with a Linear / Ease in / Ease out / Ease in/out curve to the next stop.
- [x] The palette's entry count is chosen by the user (2–4096, default 256), not fixed at 256.
- [x] The palette is saved as a named `.MAP` through `POST /api/v1/maps/{name}` and appears in the palette library.
