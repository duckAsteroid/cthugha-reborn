---
type: feature
status: draft
updated: 2026-12-28
---
# Spectrum bar count and more control over the spectrum waves

## Goal

A Spectrum wave can be set to show fewer, wider bars (e.g. 16 or 32) that still cover the whole frequency range. The spectrum options render-core already offers become settings on the wave: frequency range, layout (reversed or mirrored), bar direction, gap, filled style and peak behaviour. That way a look like mirrored bars down each side of the screen can be built from settings instead of Stretch and Translation workarounds.

## Problem

Seen live through MCP while building the "Denver Luna build" config: two Spectrum waves anchored LEFT and RIGHT, mirrored, with fewer and thicker bars.

- **No bar count.** Every spectrum wave draws one bar per bin of the shared `FrequencyProcessor`, which `AudioPipeline` builds with 128 log-spaced bins from 20 Hz to 20 kHz: `new FrequencyProcessor(4096, 128, 48_000f, 20f, 20_000f, -80f, 0f)` (`app/src/main/java/io/github/duckasteroid/cthugha/display/AudioPipeline.java:57`). `SpectrumAnalyser` draws `numBins` bars, or twice that for MIRRORED. The only way to get fewer bars was Stretch X 3 with Translation X 2, which zooms into the bass-to-mid third and pushes the rest off-screen. Going further hits Translation's ±2 limit, so the deepest bass goes off-screen as well.
- **No orientation control.** The LEFT preset puts the bass at the top and RIGHT at the bottom. Flipping the right-hand row to match needed a 3-D Turn of 180° on its transform.
- **render-core options not exposed.** `SpectrumModel` (`app/src/main/java/io/github/duckasteroid/cthugha/display/wave/SpectrumModel.java`) has only enabled, mode, position, the bar and peak colours, showBars and showPeakTicks. `WavePhase` builds the analyser with only colours set (`app/src/main/java/io/github/duckasteroid/cthugha/display/phase/WavePhase.java:345-359`), so the following stay at their defaults:
  - the gap between bars (`SpectrumAnalyser(FrequencyProcessor, float gapFraction)`)
  - `withLayout` (NORMAL, REVERSED, MIRRORED)
  - `withDirection` (UP, DOWN, BOTH)
  - `withRenderMode` (BARS, FILLED)
  - `withNumFillSamples`
  - `withPeakDynamics` (dwell, fall time)
  - `withPeakLineWidth`

  (render-core sources: `.agents/skills/render-core/assets/sources/com/asteroid/duck/opengl/util/wave/SpectrumAnalyser.java`.)

- **No opacity.** The overlay bars are drawn with standard alpha blending (`WavePhase.java:166`), but their alpha is fixed: `SpectrumModel` builds the colour vectors with alpha 1 when shown and 0 when hidden (`SpectrumModel.java:113-123`). The bars can't be made translucent over the flame and video; they are solid or off.

RadialClock already has a bin range and stride (`binStart`, `binEnd`, `binSkip`; `RadialClockModel.java:25-29`), so there is a precedent for per-wave bin selection.

## Dependencies

_None._

## Open questions

- **Q1** How is a per-wave bar count achieved? Options:
  - (a) Group adjacent bins of the shared 128-bin processor, by max or mean, in the app or in render-core's `SpectrumAnalyser`. Is that a render-core change?
  - (b) Give each spectrum wave its own `FrequencyProcessor` with its own bin count. That adds FFT work per wave.
  - (c) A global bar-count setting on the shared processor, which would change every spectrum wave at once.
- **Q2** Should Spectrum gain a frequency range (low and high Hz, or a bin range like RadialClock's), so a row can cover only the bass and low mids without the Stretch and Translation workaround?
- **Q3** Which render-core options become settings? Layout (NORMAL, REVERSED, MIRRORED), direction (UP, DOWN, BOTH), gap, style (BARS, FILLED), and peak dwell, fall and line width are all candidates. Are any rebuild-only (set at construction), and is a rebuild on change acceptable, as the colours already work (`WavePhase` marks the analyser dirty and rebuilds it)?
- **Q4** Should RadialSpectrum get the same bar count and range settings, since it reads the same processor?
- **Q5** Should a REVERSED option replace the Turn-180° trick for making LEFT and RIGHT rows mirror each other, or should the LEFT and RIGHT presets themselves agree on bass position?
- **Q6** Should the overlay opacity be one Alpha for the whole wave (bars and peaks), or separate alphas for bars and peak ticks? Should it also apply to Oscilloscope, Radial wave, RadialSpectrum and RadialClock overlays, which may have the same fixed alpha?

## Acceptance criteria

- A Spectrum wave has a bar count setting. At 16 the row shows 16 evenly spaced, wider bars covering its whole frequency range, with no Stretch or Translation needed.
- The new settings save and load with screen configs, and their parameter-reference descriptions are complete.
- Two Spectrum waves anchored LEFT and RIGHT can be made to mirror each other (bass at the same end) using a setting.
- A Spectrum wave's overlay has an opacity setting, and is animatable, so the bars can sit translucently over the flame and video.
- The render-core spectrum options settled in Q3 are settings on the wave and take effect live.
- Tests cover bin grouping or resampling (e.g. 128 bins into 16 bars gives each bar the expected group) and the new parameters' persistence.
