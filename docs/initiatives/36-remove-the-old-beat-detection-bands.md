---
type: refactor
status: done
tags: [audio]
updated: 2026-11-22
docs: [CLAUDE.md, docs/SCREEN_CONFIGS.md]
docs_impact:
  - CLAUDE.md
  - docs/SCREEN_CONFIGS.md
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

## Decisions

- **Q1 / Q2.3 Saved scripts are rewritten on load.** `LegacyValues` rewrites every bare `bass()`, `snare()`, `hihat()` and `beat("…")` call to `kick()` in binding `condition`/`script` values and the same fields of the dynamic-children specs, so claire's `bass() > 0.7` and `hihat() > 0.7` triggers and its `snare()` Invert binding load as `kick() > 0.7`, `kick() > 0.7` and `kick()`. The match excludes method calls on other objects (`(?<![\w.])`), so names like `music.bassLevel()` are untouched. The helpers and `ScriptHelpers.beatStrength` are gone; thresholds may need retuning by hand.
- **Q2.1 / Q2.2 Snare and hi-hat are dropped.** The tracker has no equivalent (render-core detects kicks, flux, tempo and beat phase only). The beat helpers are `kick()` and the tempo helpers.
- **Q3 Beat Pulse loses its `Band` source.** A saved `Band` loads as `Kick`; its `…/Band` picker value is dropped.
- **Q4 Beat presets are removed:** the `beatpresets/` package, the Audio tab's preset library, `JCthugha.beatPresetStore`, the build exclude and the `.gitignore` entry.
- **Q5 The FFT stays at 4096** for the spectrum waves; only the `BeatDetector` sink and its rebuild plumbing are gone. `BeatTrackerSink` is untouched.

### Implementation decisions

- Values under the removed `…/Beat Detector/…` subtree are dropped by `LegacyValues`, so old configs load without skipped-value warnings; the old per-frame `Decay` → `Decay Time` conversion went with them.
- `ScriptHelpers.setContext` takes only the `BeatClock` and the random source.
- The shipped `cthugha.ini` loses `[beats]` and `[BeatDetector]`; the Beat Tracker comments now sit under their own `[BeatTracker]` header, and `[DebugBeats]` loses its `color` (band rows) key.
- The remote UI's default and placeholder trigger condition is `kick() > 0.7`, and its script help no longer has a "Beat detection" section.

## Open questions

_None._

## Acceptance criteria

- No `BeatDetector` is built or fed: `AudioPipeline` drops the sink and its rebuild plumbing, and `BeatDetectorConfig`, `BeatDetectorSettingsNode` (the Audio tab's "Beat Detector" section) and `JCthugha.beatDetector` are gone. The `[beats]` section is removed from the shipped `cthugha.ini`. The shared FFT (4096) still feeds the spectrum waves.
- `bass()`, `snare()`, `hihat()`, `beat(name)` and `ScriptHelpers.beatStrength` no longer exist. The remaining beat helpers are `kick()` and the tempo helpers.
- Loading any saved config, `.current.json` or older state rewrites those calls to `kick()` in binding conditions and scripts. For example, claire's `bass() > 0.7` triggers, `hihat() > 0.7` trigger and `snare()` Invert binding all load working, as `kick() > 0.7`, `kick() > 0.7` and `kick()`.
- Beat Pulse has the sources Beat, Kick, Swell and Ramp. A saved `Band` source loads as `Kick`, and its stale `Band` key is dropped without a warning.
- Saved values under the removed "Beat Detector" subtree load without skipped-value warnings (dropped by `LegacyValues`).
- The beat debug HUD shows only the `BeatClock` rows (kick, pulse, confidence, bar position and BPM), with no band bars.
- Beat presets are gone: the `beatpresets/` package, the Audio tab's preset library and the build exclude.
- Unit tests cover the script rewrite (each of `bass()`, `snare()`, `hihat()`, `beat("…")`), the `Band` → `Kick` source migration and the dropped Beat Detector keys.

## Appendix: Rejected alternatives

- **Removing the helpers with no migration:** every `bass()` trigger would load inert, since a condition that never compiled has a null function and never fires (`ConditionParameter`, `EdgeTriggeredBinding`).
- **Keeping `bass()` and friends as aliases** for tracker values: two beat vocabularies.
- **App-side snare/hi-hat detectors** from extra `KickDetector` instances on higher bands: unmeasured and kick-tuned (20 ms level, 10 dB rise, 100 ms refractory). New onset classes in render-core, measured with its `beatEval` harness, would be the route if wanted later.
- **Tempo-locked guesses** for `snare()` (e.g. a backbeat from `beatCount() % 2`): the tracker doesn't know the downbeat.
- **No migration for Beat Pulse `Band`:** it would quietly fall back to `Beat` with a warning.
- **Repurposing beat presets** for the Beat Tracker's two machine-level dials.
- **A smaller FFT** for lower latency: it would coarsen the spectrum waves' low end.
