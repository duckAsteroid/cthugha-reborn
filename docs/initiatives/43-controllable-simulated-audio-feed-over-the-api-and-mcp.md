---
type: feature
status: draft
tags: [agent-control]
updated: 2026-12-28
---
# Controllable simulated audio feed over the API and MCP

## Goal

Let a person, script or agent drive the app with a simulated audio feed whose sound can be changed live through the REST API and MCP, so bindings and triggers can be exercised and checked without real music, e.g. raise the tempo, start a kick pattern or fake a drop, then watch the screenshot, `audio_state` and event log (ct#18) respond. The simulated feed's controls are runtime-only: never persisted to `cthugha.ini`, screen configs or the auto-saved session.

The feed can range from simple tones of different kinds up to full synthetic dance tracks like the ones render-core's beat-detection evaluation uses. Optionally, the simulated audio can be monitored — played out through a real audio output — so a person can hear what the visuals are reacting to.

What exists today:

- The only simulated source is render-core's fixed `SimulatedSources.middleC(clock)` (a middle-C tone panned at 1 Hz), added in `AudioPipeline` (`display/AudioPipeline.java:62`) under `SIMULATED_SOURCE_NAME` and selectable from the Audio tab (`AudioSourceNode`) like a hardware line. It has no controls.
- render-core's published `util.audio.simulated` package has the building blocks for generated tones: `Waveform` (frequency, amplitude, phase; `transpose`, `amplify`), `CompositeWaveform` (a stereo mix of sources), `Note` (a source gated by a bar-length bit pattern, e.g. `"1000100010001000"`, with a `StereoPositioner`) and `SimulatedDataSource(name, clock, StereoDataSource)`.
- render-core's beat-detection evaluation (`SyntheticTracks`, in its `beatEval` source set, not in the published jar) renders deterministic, annotated dance tracks through a mastering bus (reverb, noise, compressor, soft clipper): `clicks-120`, `four-on-floor-128`, `buried-kick-140`, `rolling-bass-124`, `offbeat-bass-122`, `breakbeat-130`, `lofi-hiphop-90`, `breakdown-126`, `tempo-change-120-128`, plus `arranged128()` (intro, groove, breakdown, build-up, drop, with section times) and `mixedTracks()` (a gapless 124 → 132 BPM mix with a key change). These exercise exactly what the beat tracker and `MusicStateSink` detect, including breakdowns, drops and track changes.
- Monitoring has only a prototype: `SimulatedDataSource.main` in render-core plays the middle-C source out through a `SourceDataLine` (marked TODO). Nothing in the app plays audio out.

## Dependencies

_None._

## Related

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md)

## Known problems with the current simulated source

Observed: with "Simulated: Middle C (panned)" selected, the waves go quiet (flat) after a short time. Not yet reproduced or confirmed; from reading render-core 1.2.0-RC1's `util.audio.simulated` sources, likely causes are:

- **Very low level.** `SimulatedSources.middleC` uses `Waveform.MIDDLE_C.amplify(100)` on a 16-bit scale (±32767), about −50 dBFS, so the tone is barely above silence to begin with.
- **Samples are dropped and their timing restarts on each read.** `SimulatedAudioLine.read` computes how many samples are due from `now - lastRead`, then generates them starting at `now` rather than at `lastRead`, and sets `lastRead = now + samplesRead × period`. `AudioReader` reads at most `CHUNK_SIZE` (64 bytes, 16 stereo frames) per call, and the clock it samples (`ctx.getClock()`) only advances once per displayed frame. So each frame likely delivers one 16-frame chunk (about 960 frames per second at 60 Hz instead of 48,000), after which `lastRead` is ahead of `now` and `available()` reports nothing until the next frame. Each chunk also starts at a new time, so the waveform is discontinuous.
- **Panned to silence half the time per channel.** `OscillatingStereoPositioner.fullScale(1.0)` sweeps hard left to hard right at 1 Hz, so each channel fades fully out once a second. This is expected, but it adds to the impression of a quiet signal.

The controllable feed built here must deliver a continuous, full-rate signal at a sensible level: generate from `lastRead` onwards (not from `now`), be paced by wall-clock time rather than the once-per-frame render clock, and default to a level the waves and analysers respond to. Whether that is fixed in render-core's `SimulatedAudioLine` or worked around in the app is part of Q6.

## Open questions

- **Q1** Which controls does the simulated feed offer: a tone (frequency, amplitude, waveform), a tempo-locked kick/percussion pattern (BPM, bar pattern), noise level, or a richer layered "song" with bass, kick and lead that can be switched on and off?
- **Q2** Do music events (drop, breakdown, build-up, section change) arise only from what `MusicStateSink` detects in the simulated signal, or can the feed also inject them directly into `MusicClock` so a trigger can be tested deterministically?
- **Q3** Where do the controls live: as `withNoPersist()` parameter nodes in the Audio tab (so REST, the phone UI, `describe` and ct#18's generic `set_value` reach them with no new endpoint), or as a dedicated endpoint and MCP tool?
- **Q4** Does the controllable feed replace the fixed "Simulated: Middle C (panned)" source, and does changing a control take effect live while it is the selected source, or need it to be reselected?
- **Q5** Can a caller switch the audio source to the simulated feed (and back to the previous line) through the API, given the selected source is persisted today — and is that switch itself persisted?
- **Q6** (implementation) Is a live-adjustable source buildable from render-core's `util.audio.simulated` as is (e.g. a `StereoDataSource` whose parameters are read on each sample), or does it need a render-core change?
- **Q7** Where does the synthetic-track generator come from: promote render-core's `SyntheticTracks` (and its mixing and mastering helpers) from the `beatEval` source set into the published library, making this depend on a render-core release, or port it into the app?
- **Q8** Are synthetic tracks played as pre-rendered loops (pick a track, restart, seek, loop — rendered once into memory; `arranged128` is about 3 minutes, roughly 35 MB of float samples at 48 kHz) or generated live so tempo and parts can change while it plays?
- **Q9** How does monitoring work: which output device (system default, or chosen like the input source), a volume control, off by default, and should the monitored sound be delayed to line up with the visuals or played as soon as it is generated?

## Acceptance criteria

_What must be true when this is done._
