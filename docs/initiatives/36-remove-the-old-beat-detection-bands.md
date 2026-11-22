---
type: refactor
status: designed
tags: [audio]
updated: 2026-11-22
docs: [CLAUDE.md, docs/SCREEN_CONFIGS.md]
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

- **Q1** Rewrite saved scripts on load, then remove the helpers. `LegacyValues`, which already migrates every load path (screen configs, `.current.json`, presets), rewrites `bass()` and `beat("bass")` to `kick()` inside binding condition and script strings, so `bass() > 0.7` loads as `kick() > 0.7` and saves that way next time. `bass()`, `snare()`, `hihat()`, `beat(name)` and `ScriptHelpers.beatStrength` are removed. Thresholds may need retuning by hand, since kick strength isn't band strength. What `snare()`/`hihat()` rewrite to is settled by Q2. Rejected: removing with no migration, which would leave every `bass()` trigger inert (a condition that never compiled has a null function and never fires: `ConditionParameter.java:75-80`, `EdgeTriggeredBinding.java:64`). Also rejected: keeping the names as aliases, which leaves two beat vocabularies.
- **Q2.1** No. render-core's beat package detects kicks (`KickDetector`, 80–250 Hz band-pass, peak-picked dB rise), onset strength (`SpectralFlux`), tempo and beat phase; there is no snare or hi-hat onset (`.agents/skills/render-core/beat.md`, table at lines 105-108). `BeatDetector`'s per-band energy is the only snare/hi-hat signal today.
- **Q2.2** Drop them. One beat model: `kick()` plus the tempo helpers (`bpm`, `beatPhase`, `beatPulse`, `beatRamp`, `beatSine`, `beatCount`, `beatConfidence`). Only claire, the two `config_20260815_*` configs, fun_randomness and `.current.json` use `snare()`/`hihat()`. Rejected: app-side snare/hi-hat detectors built from extra `KickDetector` instances on higher bands, which are unmeasured and kick-tuned (20 ms level, 10 dB rise, 100 ms refractory: `KickDetector.java:50,161`). If snare/hi-hat triggers are wanted later, the route is new onset classes in render-core, measured with its `beatEval` harness, as a separate initiative.
- **Q2.3** Everything rewrites to `kick()`, the same rule as Q1: `bass()`, `snare()`, `hihat()` and `beat("…")` (any band name) all become `kick()` inside binding condition and script strings, through `LegacyValues`. The saved uses: claire's Trigger 4 `hihat() > 0.7` and fun_randomness's Trigger 3 `hihat() > 0.9` (both fire `Videos/Random`, kept rare by 10 s / 5 s cooldowns) become `kick() > 0.7` / `kick() > 0.9`. claire's continuous `snare()` binding on `Videos/Playback/Invert` becomes `kick()`, so it flickers on kicks rather than snares. The two `config_20260815_*` copies of claire migrate the same way. Rejected: tempo-locked guesses such as a backbeat from `beatCount() % 2` (the tracker doesn't know the downbeat: `ScriptHelpers.java:196-198`), and disabling those bindings.
- **Q3** `Band` maps to `Kick`. `LegacyValues` rewrites a Beat Pulse `…/Source` value of `Band` to `Kick` and drops the stale `…/Band` picker key. The `BAND` source, its `Band` picker and `bandNames()` are removed from `BuiltInPackages.BeatPulse`. This is the same rule as Q1/Q2.3: band energy becomes the kick. No saved config uses `Band` today (the one Beat Pulse, on the video transform, uses `Beat`). Rejected: no migration, which would quietly fall back to the default `Beat` source and log a skipped-value warning.
- **Q4** Remove beat presets entirely: the `beatpresets/` package (`BeatPreset`, `BeatPresetNode`, `BeatPresetStore`, `BeatPresetLibraryNode`), its mount on the Audio tab (`ActionTreeBuilder.java:170`), `JCthugha.beatPresetStore`, the `beatpresets/**` exclude in `app/build.gradle`, and their mentions in the docs. Nothing saved is lost, since `app/src/dist/beatpresets/` is empty. Rejected: repurposing them for the Beat Tracker settings, which are two machine-level dials (`Latency`, `Tempo`) already persisted to `[BeatTracker]` and kept out of screen configs.
- **Q5** The FFT stays, at 4096. Only the `BeatDetector` sink goes (`freqProc.addSink(beatDetector)`), with its rebuild plumbing (`requestBeatDetectorReload`, `setOnBeatDetectorRebuilt`, `PendingBeatConfig`, `getBeatDetector`; `WavePhase.java:103-115`; `JCthugha.beatDetector`). The shared `FrequencyProcessor` keeps feeding the spectrum-family waves (`WavePhase.java:66`). `BeatTrackerSink` is a separate raw-sample capture sink and is untouched. The comment at `AudioPipeline.java:67-72` is reworded to justify 4096 by the spectrum waves' bass resolution (~11.7 Hz/bin). Rejected for this initiative: a smaller FFT for lower latency, which would coarsen the waves' low end.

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
