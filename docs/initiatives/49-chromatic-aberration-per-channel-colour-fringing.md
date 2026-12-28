---
type: spike
status: draft
updated: 2026-12-28
---
# Chromatic aberration: per-channel colour fringing

## Goal

Find out whether splitting the red, green and blue channels slightly gives trippier colour-fringed looks, and which way to build it. Compare a cheap display-only fringe in the palette pass with a per-channel translate inside the flame's feedback loop. Both should be animatable so the separation can follow the music.

## Background

Each pixel holds one palette index (`renderTex`/`displayTex`, R16), and the palette is applied only in the screen pass.

- **Translate (once per simulation step).** `MorphTranslateRenderer` computes one displacement per pixel, `d = mix(dA, dB, mix) + pulseAmount × dPulse` (`app/src/main/java/io/github/duckasteroid/cthugha/display/MorphTranslateRenderer.java:19`, shader at `:47-97`), and fetches the index from `dst + d`.
- **Display (once per frame).** `IndexPaletteRenderer` (`app/src/main/java/io/github/duckasteroid/cthugha/display/IndexPaletteRenderer.java:44-52`) reads one index per pixel, rounds it to the nearest palette entry, and outputs that entry's RGB.

Two ways to split the channels:

- **A. Display-only fringe (preferred to try first).** In `IndexPaletteRenderer`'s shader, sample the index three times at slightly different positions, then take red from `palette[index_r]`, green from `palette[index_g]` and blue from `palette[index_b]`. Candidate offset shapes:
  - radial, scaled about the screen centre: red outward, blue inward, the classic lens fringe
  - a small fixed X/Y shift per channel
  - a small rotation per channel about the centre

  It needs no change to the buffers, translate or blur, and the cost is two extra texture reads per screen pixel per frame. The fringe doesn't build up through the feedback loop. It is a fixed lens-like split of whatever the flame shows.
- **B. Per-channel translate in the feedback loop (for comparison).** Make the indexed buffer three channels (RGB16). The elements stamp the same index into all three, and the translate fetches each channel with its own displacement: for example `d × (1 ± k)`, or `d + pulseAmount_c × dPulse` reusing the pulse layer. The blur and fade then run per channel, and the display combines them as in A. Differences build up step by step, so older trails split more than fresh ones. This costs about 3× the memory traffic in translate and blur, and changes every indexed draw path.

## Dependencies

_None._

## Measures

- **Question:** Does a display-only per-channel fringe (A) give a convincing, controllable chromatic-aberration look on Cthugha's flame, at negligible cost? Is the per-channel feedback version (B) visibly better enough to justify its cost and the buffer-format change?
- **Hypothesis:** A is nearly free (two extra texture fetches per screen pixel) and looks good at small separations, especially radial, on high-contrast palettes. B gives a more organic, trail-age-dependent split, but costs about 3× in translate and blur and touches every indexed draw path, so A is the one to adopt unless B looks dramatically better.
- **Measure:**
  - Build A in `IndexPaletteRenderer` with an animatable separation amount (0 = off, identical to today) and an offset-shape choice (radial, shift, rotate).
  - Time the screen pass at 1080p, with the separation off and at a strong setting, on the dev machine.
  - Take screenshots on at least four palette/table combinations: COLDFIRE on Spiral, RAINBOW on LinearSlider, ICE on Spiral, FIRE2 on Hurricane. For each, capture separation 0, a subtle setting and a strong one.
  - Build B only as far as needed for a screenshot comparison: the scaled mode on the main table. Time translate plus blur per step against today.
- **Answer criteria:**
  - **Adopt A** if its screen-pass cost increase is under 0.2 ms per frame at 1080p, separation 0 is pixel-identical to today, and the fringing reads as intentional on at least three of the four combinations.
  - **Pursue B separately** only if its comparison screenshots show a clearly different, more striking effect that A can't approximate, and its per-step cost stays within budget at Speed 120.
- **Time-box:** 2 days

## Findings

_Written when the spike completes: method, results against the criteria, conclusion, and whether the code should be adopted, adapted or abandoned (and where it lives)._

## Open questions

- **Q1** Where should the controls live: on the Render tab beside Palette and Blur (e.g. `Render/Fringe/Amount`, `Render/Fringe/Shape`), or in their own group?
- **Q2** Should the separation be able to be negative (blue outward, red inward), and should there be a centre point setting for the radial shape?
- **Q3** Should the overlay elements (crisp waves, text, video drawn on screen) be fringed too? A runs before them in the screen pass, so by default they would stay crisp. That may be what we want: a crisp overlay over a fringed flame.

## Acceptance criteria

- The Findings record the measured cost of A, and of B if built, against the answer criteria, with the comparison screenshots or a description of them.
- The spike says which approach to adopt, and the spike code is kept on its own branch, written to be built on.
- A follow-up feature initiative is drafted for the chosen approach, or the idea is abandoned with the reason recorded.
