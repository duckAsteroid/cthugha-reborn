---
type: feature
status: draft
tags: [agent-control]
updated: 2026-12-28
---
# Controllable simulated audio feed over the API and MCP

## Goal

Let a person, script or agent drive the app with a simulated audio feed whose sound can be changed live through the REST API and MCP, so bindings and triggers can be exercised and checked without real music, e.g. raise the tempo, start a kick pattern or fake a drop, then watch the screenshot, `audio_state` and event log (ct#18) respond. The simulated feed's controls are runtime-only: never persisted to `cthugha.ini`, screen configs or the auto-saved session.

Today the only simulated source is render-core's fixed `SimulatedSources.middleC(clock)` (a middle-C tone panned at 1 Hz), added in `AudioPipeline` (`display/AudioPipeline.java:62`) under `SIMULATED_SOURCE_NAME` and selectable from the Audio tab (`AudioSourceNode`) like a hardware line. It has no controls. render-core's `util.audio.simulated` package has the building blocks for richer feeds: `Waveform` (frequency, amplitude, phase; `transpose`, `amplify`), `CompositeWaveform` (a stereo mix of sources), `Note` (a source gated by a bar-length bit pattern, e.g. `"1000100010001000"`, with a `StereoPositioner`) and `SimulatedDataSource(name, clock, StereoDataSource)`.

## Dependencies

_None._

## Related

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md)

## Open questions

- **Q1** Which controls does the simulated feed offer: a tone (frequency, amplitude, waveform), a tempo-locked kick/percussion pattern (BPM, bar pattern), noise level, or a richer layered "song" with bass, kick and lead that can be switched on and off?
- **Q2** Do music events (drop, breakdown, build-up, section change) arise only from what `MusicStateSink` detects in the simulated signal, or can the feed also inject them directly into `MusicClock` so a trigger can be tested deterministically?
- **Q3** Where do the controls live: as `withNoPersist()` parameter nodes in the Audio tab (so REST, the phone UI, `describe` and ct#18's generic `set_value` reach them with no new endpoint), or as a dedicated endpoint and MCP tool?
- **Q4** Does the controllable feed replace the fixed "Simulated: Middle C (panned)" source, and does changing a control take effect live while it is the selected source, or need it to be reselected?
- **Q5** Can a caller switch the audio source to the simulated feed (and back to the previous line) through the API, given the selected source is persisted today — and is that switch itself persisted?
- **Q6** (implementation) Is a live-adjustable source buildable from render-core's `util.audio.simulated` as is (e.g. a `StereoDataSource` whose parameters are read on each sample), or does it need a render-core change?

## Acceptance criteria

_What must be true when this is done._
