---
type: feature
status: draft
updated: 2026-12-28
---
# Fit long quotes on screen: wrap or shrink

## Goal

A quote wider than the screen is wrapped onto several centred lines and/or shrunk so the whole quote and its attribution fit on screen at Zoom 1, instead of running off both edges.

## Problem

`QuotePhase` lays the quote out as one line (`quoteRenderer.setText(quoteText)`, `QuotePhase.java:242`) at the `[Quotes] quote_size` font size, relative to the render height (`makeFontTexture`, `QuotePhase.java:290-296`). Nothing wraps it or fits it to the width, so a long quote runs off both edges at Zoom 1. In a live session, quotes needed Zoom 0.3 to show in full.

## Dependencies

_None._

## Related

- [47 Quote transforms pivot on the quote's centre](47-quote-transforms-pivot-on-the-quote-s-centre.md)

## Open questions

- **Q1** Wrap, shrink, or both? For example: wrap onto up to N lines, then shrink if it still doesn't fit. What is the most lines a quote may take?
- **Q2** How much margin is left at the screen edges, and is it a setting?
- **Q3** Is the fit computed at Zoom 1, before the transform, so Zoom still scales the fitted block? Or does it take the transform into account?
- **Q4** How are the wrapped lines aligned: centred, or by the existing `attrAlign`-style setting? Where does the attribution go relative to a multi-line block?
- **Q5** Does the fit apply in both BUFFER and OVERLAY modes, and to the Custom quote pushed by agents?

## Acceptance criteria

- A quote longer than the screen width is shown in full at Zoom 1, inside the margins.
- A short quote is drawn exactly as it is today.
- The attribution stays with the quote and stays on screen.
- The quote transform (ct#47's block pivot) turns the whole fitted block as one unit.
- Tests cover the line breaking and the fitted size for long, short and single-word quotes.
