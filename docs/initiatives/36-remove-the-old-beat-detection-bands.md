---
type: refactor
status: draft
tags: [audio]
updated: 2026-11-22
---
# Remove the old beat-detection bands

## Goal

Remove the band-energy beat detector (render-core's `BeatDetector`, with the `bass` / `snare` / `hihat` bands from `[beats]`) now that tempo-locked beat tracking (`BeatClock`, backed by render-core's `BeatTrackerSink`) exists. Today the beat debug HUD still lists the three bands above the tracker's kick, pulse, confidence and bar position, and on real music their bars mostly sit near 0.00. The aim is one beat model, so scripts, animations and the HUD all follow the same notion of "the beat".

What uses the band detector today:

- **Audio pipeline:** `AudioPipeline` builds and rebuilds a `BeatDetector` from `BeatDetectorConfig` (`display/AudioPipeline.java:74-77, 138-160`). It shares the FFT pass with the spectrum waves.
- **Settings:** `BeatDetectorSettingsNode` is the Audio tab's "Beat Detector" section (per-band Hz ranges, plus threshold, sensitivity, decay and history), persisted to `[beats]` in `cthugha.ini` (`app/src/dist/cthugha.ini:145-157`). It is also captured by screen configs.
- **Beat presets:** `beatpresets/` (`BeatPreset`, `BeatPresetLibraryNode`) save and recall named sets of those settings.
- **Script helpers:** `bass()`, `snare()`, `hihat()` and `beat(name)` in `ScriptHelpers` (`binding/ScriptHelpers.java:131-170`), plus `ScriptHelpers.beatStrength` for code outside scripts.
- **Beat Pulse animation:** the `Band` source, with a `Band` picker built from `BeatDetectorConfig.load()` (`params/transform/animation/BuiltInPackages.java:133-189`).
- **Debug HUD:** `DebugBeatsPhase` draws one bar per band above the `BeatClock` rows.
- **Legacy config migration:** `LegacyValues` converts the detector's old per-frame `Decay` to `Decay Time` (`screenconfig/LegacyValues.java:22-25, 75, 143`). That migration goes with the detector.

**Effect on saved configs.** In `app/src/dist/configs/`, 9 named configs plus `.current.json` use the band helpers, all in trigger conditions or animation scripts. The distinct scripts are `bass() > 0.7`, `bass() > 0.6`, `bass() > 0.5`, `bass() > 0.8`, `hihat() > 0.7`, `hihat() > 0.9` and `snare()`. `bass()` is by far the most common (claire, coldfire, einstein_eye, fun_randomness and the dated configs).

## Dependencies

_None._

## Open questions

- **What happens to existing scripts that call `bass()`, `snare()`, `hihat()` or `beat(name)`?** Options: (a) remove the helpers, so those scripts fail to compile and the binding keeps its last-good function or reports the error; (b) keep the names as aliases onto tracker values (e.g. `bass()` → `kick()`); (c) rewrite the scripts in saved configs on load, through `LegacyValues`.
- **Is there a tracker equivalent for `snare()` and `hihat()`?** `BeatTrackerSink` gives tempo, beat phase and kicks (`kick()`), but nothing for snare or hi-hat onsets. Accept losing them, or ask render-core for more onset classes first?
- **What replaces the Beat Pulse `Band` source** in animations saved with it: fall back to `Kick`, or to `Beat`?
- **Do beat presets go entirely**, along with the `beatpresets/` folder and the Audio tab's preset library, or do they become presets for the Beat Tracker settings (Latency, Tempo scale)?
- **Does the FFT stay?** The spectrum waves still need `FrequencyProcessor`. Confirm that only the `BeatDetector` consumer goes, not the shared FFT pass.

## Acceptance criteria

_What must be true when this is done._
