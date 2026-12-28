---
type: bug
status: done
updated: 2026-12-28
docs_impact:
  - CLAUDE.md
  - docs/RENDERING_PIPELINE.md
---
# Quote transforms pivot on the quote's centre

## Goal

Rotation, Spin, Zoom and the animation packages (Spin, Tumble 3D, Coin Spin, …) on Quotes/Transform turn and scale the quote about its own centre, so a spinning or tumbling quote stays on screen instead of swinging out of view.

## Problem

Seen live through MCP (FIRE2 palette, quote in BUFFER and BOTH modes):

- With no animations, a library quote shows: one line, wider than the screen at the default font size.
- Adding a **Spin** package (0.25 rev/s), or a **Tumble 3D** package, makes the quote vanish entirely; nothing of it is visible in the overlay or the buffer.
- A fixed `Rotation` of 20° shows it, but swung down into the bottom-left corner instead of tilted in place.
- `Zoom` shrinks it towards the left end of the line, so at 0.3 a long quote is small but still runs off the left edge. A `Translation` X of 0.5 is needed to bring it back on screen.

## Cause

`QuotePhase.applyTransform()` handed `TransformParams.applyTo()` a matrix already translated to the quote's anchor in the `StringRenderer`'s pixel space, where `quoteX = (refWidth - quoteW) / 2` and `quoteY = refHeight / 2`. So:

1. **Wrong pivot.** Everything turned and scaled about the anchor, the *left end* of the text line. For a line wider than the screen, `quoteX` is negative: the pivot was off the left edge.
2. **Wrong units.** `TransformParams` is built for NDC, but it acted in pixels: Pivot moved the rotation centre by a fraction of a pixel, the aspect correction stretched a rotated quote, and the 3-D perspective acted on geometry hundreds of units wide, projecting it far off-screen.

## Solution

`QuoteLayout` lays the quote and attribution out in text space from their glyph bounds, and builds each renderer's model matrix as `projection⁻¹ · T · L`: `L` maps text space to NDC at the projection's pixel scale, centred on the pivot box; `T` is the quote's `TransformParams`, composed in NDC as for every other element; `projection⁻¹` cancels the orthographic projection the renderer froze at init. `Quotes/Pivot On` (BLOCK, the default, or QUOTE) picks the pivot box. `QuoteLayoutTest` covers the centre under rotation, zoom and a 3-D Turn, Translation matching any element's, and the attribution moving rigidly.

Checked live: a fixed Rotation tilts the quote card about the screen centre; the Spin package turns it about its centre; Tumble 3D and a fixed Turn turn it in depth at its normal size, centred.

## Dependencies

_None._

## Decisions

- **Q1** Configurable. A Quotes setting chooses whether the transform pivots on the centre of the quote line alone or on the centre of the quote and attribution together as one block. With no author the two are the same. The default is the whole block, so configs saved before the change turn as one quote card. (implementation) The setting is `Quotes/Pivot On` (BLOCK, QUOTE), next to `Quotes/Transform`: the transform node is shared with every other element, so it holds no quote-only setting.
- **Q2** Yes: same units as every other element. The quote's transform is composed in NDC, with (0,0) at the screen centre and ±1 at the edges, then mapped into the text renderers' space. The quote (or block, per Q1) is laid out centred on screen, so the default Pivot (0,0) is its centre; Translation X 0.5 moves it a quarter of the screen width, as on a wave; the aspect-corrected rotation and the perspective packages behave as they do for waves.
- **Q3** Separate work: fitting a long quote on screen (wrap and/or shrink) is cthugha#50. This initiative fixes only the pivot and the units; a long quote may still overflow at Zoom 1 here.

## Related

- [50 Fit long quotes on screen: wrap or shrink](50-fit-long-quotes-on-screen-wrap-or-shrink.md)

## Open questions

_None._

## Acceptance criteria

- A quote with Rotation set tilts in place about its centre and stays where it was on screen.
- A quote with a Spin package, or Spin set, turns about its centre and stays on screen throughout.
- Tumble 3D, Coin Spin, Flip and Turn/Tip turn the quote in depth about its centre at its normal size, as they do for waves.
- Zoom scales the quote about its centre.
- Pivot and Translation move the quote by the same NDC amounts as on a wave.
- The attribution keeps moving rigidly with the quote under every transform.
- A Quotes setting chooses the pivot: the quote line alone, or the quote and attribution as one block (the default).
- The Quotes/Transform description in the parameter reference says what the pivot is.
- Tests cover the composed quote transform: the centre stays fixed under rotation and zoom.
