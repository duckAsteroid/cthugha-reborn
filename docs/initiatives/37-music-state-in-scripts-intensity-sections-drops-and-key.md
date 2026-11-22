---
type: feature
status: designed
tags: [audio]
updated: 2026-11-22
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md]
---
# Music state in scripts: intensity, sections, drops and key

## Goal

Make render-core's new music analysis (`MusicStateSink`, package `com.asteroid.duck.opengl.util.audio.music`, added in 1.2.0; see `.agents/skills/render-core/music.md`) available to binding scripts, so visuals can follow the shape of the music as well as the beat. For example: a trigger `drop()` that fires Random palette when the bass comes back, an Animate binding `intensity()` on a wave's zoom that calms in breakdowns, or `keyTonic()` steering palette hue.

What render-core provides:

- **`MusicState`**, published every 50 ms and smoothed. Values are 0–1 unless stated:
  - `intensity`, `bass` (< 150 Hz level relative to its recent range), `brightness`, `noisiness`, `busyness` and `kickRate`
  - `low` / `mid` / `high` energy shares
  - `key` (tonic 0–11, major or minor) and `keyConfidence`
  - `arousal` (reliable) and `valence` (a weak mood hint)
  - `levelDb` and `silent`
  - `section` (`SILENCE`, `GROOVE`, `BREAKDOWN`, `BUILDUP`), `sectionStart` and `novelty`
- **`MusicEvent`s** (`MUSIC_START`, `SILENCE_START`, `BREAKDOWN_START`, `BUILDUP_START`, `DROP`, `SECTION_CHANGE`, `TRACK_CHANGE`), drained one at a time from a 64-entry queue with `pollEvent()`.
- **Wiring:** `new MusicStateSink(sampleRate, beatTrackerSink)` takes its tempo from the beat tracker. It is one more capture sink beside the existing ones (`display/AudioPipeline.java:91`, `new AudioReader(List.of(pboSink, freqProc, beatTracker))`), and costs about 1% of real time on the audio thread.

How scripts see audio today: `ScriptHelpers.setContext(…)` (`binding/ScriptHelpers.java:72`) gives the helpers the shared `BeatClock`, which wraps `BeatTrackerSink` and backs `kick()`, `bpm()`, `beatPhase()` and the other tempo helpers. Continuous bindings evaluate a numeric script every tick. Edge-triggered bindings fire when a boolean condition goes false → true, at most once per cooldown (CLAUDE.md, "Binding System").

## Dependencies

- https://github.com/duckAsteroid/opengl-jogl-template — render-core 1.2.0 with `MusicStateSink` (1.2.0-RC1 is on GitHub Packages; the app moves off an RC once 1.2.0 is released)
- [36 Remove the old beat-detection bands](36-remove-the-old-beat-detection-bands.md) — removes the band detector from the HUD, ScriptHelpers, scriptHelp.ts and AudioPipeline first, so ct#37 adds the Music section and the `music.` helpers once, to the final shape

## Decisions

- **Q1.1** A `music.` namespace object, the same pattern as `state.`/`global.` (protected `ScriptState` fields on `ScriptHelpers`, `ScriptHelpers.java:58-62`), so scripts read `music.intensity() > 0.8`, `music.drop()`, `range(0.5, 2, music.intensity())`. `kick()` and the tempo helpers stay flat. The remote UI's script help (`remote-ui/src/scriptHelp.ts`) gets its own "Music" section. Rejected: flat helpers, which add about fifteen names to the shared namespace, including generic ones (`low()`, `high()`, `silent()`) and a clash with the removed `bass()`. Also rejected: a mix of flat and namespaced, which is two styles for one feature.
- **Q1.2** Everything except `time`. Exposed as `music.` methods: `intensity()`, `brightness()`, `noisiness()`, `busyness()`, `kickRate()`, `low()`, `mid()`, `high()`, `arousal()`, `valence()` (all 0–1, from the latest `MusicState`); `silent()` (boolean); `levelDb()` (raw dBFS, about −120 to 0); `keyTonic()` (0 = C … 11 = B, **−1 while the key is unknown**, i.e. `MusicState.key` is null for the first ~3 s and after silence); `keyMajor()` (boolean, false while unknown); `keyConfidence()` (0–1, 0 while unknown). The bass level is exposed under the name settled in Q1.3. `section`, `sectionStart` and `novelty` are covered by Q3. Before audio is up, every method returns the `MusicState.INITIAL` values (silent, −120 dB, 0.5 arousal/valence) and `keyTonic()` returns −1. Left out: `time` (the audio sample clock; scripts already have `t`).
- **Q1.3** `music.bassLevel()`: `MusicState.bass` (the < 150 Hz level relative to its recent range, smoothed over 0.5 s; 0–1). The name says it's a level, not a hit, and the word never appears as `bass()`, so ct#36's `bass()` → `kick()` rewrite can't touch it. Rejected: `music.bass()`, render-core's own name, which would require ct#36's rewrite to match only a bare `bass()`.
- **Q2** One-tick flags plus seconds-since for each event. The app drains `MusicStateSink.pollEvent()` in one place each frame, before bindings tick (`JCthugha.java:235`). For each event type it sets a flag that is true on exactly the next binding tick: `music.drop()`, `music.breakdownStart()`, `music.buildupStart()`, `music.sectionChange()`, `music.trackChange()`, `music.musicStart()`, `music.silenceStart()`. It also records the event's time, read through `music.sinceDrop()`, `music.sinceBreakdownStart()`, `music.sinceBuildupStart()`, `music.sinceSectionChange()`, `music.sinceTrackChange()`, `music.sinceMusicStart()`, `music.sinceSilenceStart()` (seconds; very large until the event first happens).
  
  **Why both.** The binding system has two kinds of binding, and each needs a different shape. A trigger fires on a false→true edge (`EdgeTriggeredBinding.java:60-71`), so it needs a flag that rises once per event: every trigger watching `music.drop()` fires exactly once, e.g. `music.drop()` → Random palette. An Animate binding evaluates a number every tick, so a one-frame flag is useless to it; it needs to know *how long ago* the event happened, so it can shape its own reaction over time. Examples to carry into the script help and docs: a zoom punch that decays after each drop, `Math.exp(-2 * music.sinceDrop())`, and a 4-second glow after a track change, `music.sinceTrackChange() < 4 ? 1 : 0`.
  
  An event that arrives during a trigger's cooldown is lost to that trigger, the same as any other condition. Rejected: flags alone (no use to Animate bindings), and flags held for a fixed window (crude steps for animations, and two close events merge into one edge).
- **Q3.1** Booleans only: `music.groove()`, `music.breakdown()`, `music.buildup()`, each true for the whole of that section. Section `SILENCE` is read through `music.silent()` (Q1.2), which is the same flag the structure detector uses to enter and leave `SILENCE` (`StructureDetector.java:126-133`). These complement the Q2 events: `music.breakdownStart()` is the instant a breakdown begins, while `music.breakdown()` holds for its duration. Examples: a trigger `music.breakdown()` → set a wave's `mode` to OVERLAY; an Animate binding `music.buildup() ? 0.995 : 0.99` on blur Softening. Rejected: a numeric `music.section()` code, either alone or alongside the booleans, which is cryptic in scripts and meaningless as an animation amount.
- **Q3.2** Both, novelty raw. `music.sectionTime()` is seconds since the current section began (`MusicState.time - sectionStart`, updated with each 50 ms state). It covers long grooves as well as event-started sections, e.g. a trigger `music.sectionTime() > 30` → Random palette when a groove has run 30 s. `music.novelty()` returns `MusicState.novelty` unchanged (≥ 0, unbounded), a "change is coming" signal that rises before a `SECTION_CHANGE`, e.g. `Math.min(1, music.novelty() / 1.5)` on a Jelly intensity. The script help says a section change fires around 1.2–1.5. render-core's docs disagree on the threshold (javadoc ~1.2, `MusicState.java:29-30`; music.md 1.5), which is for render-core to settle. Rejected: normalising novelty to 0–1 (it bakes in a disputed threshold and loses values above it), and leaving novelty out.
- **Q4** The app snaps event flags to the beat. After an event is drained, its flag (`music.drop()` and the other Q2 flags) rises on the tick where `BeatClock.beatCount()` next goes up, which adds at most one beat of delay (about 0.47 s at 128 BPM). This follows render-core's advice (music.md, "MusicEvent": start a transition at the next beat). If the tempo isn't locked (`bpm()` is 0 or `beatConfidence()` is below a threshold), the flag rises immediately. The threshold is an implementation choice, recorded when built. The `since…()` values count from detection, not from the snapped beat. Rejected: leaving snapping to scripts (fiddly conditions that can rise on several beats), and offering both raw and snapped flags (seven more names for a rarely wanted choice).
- **Q5.1** Yes: a "Music" section below the Tracker rows in `DebugBeatsPhase`, shown with the rest of the HUD (`D` / the Audio tab toggle). Bar rows for the 0–1 values most used as thresholds: `intens` (`music.intensity()`), `bass` (`music.bassLevel()`), `bright`, `noise`, `busy`, `arousal`. Three text rows: `section` with time in it (`BREAKDOWN 12.4s`; `SILENCE` when silent), `key` with confidence (`A minor 0.72`, `--` while unknown), and `event`, the last event and how long ago (`DROP 3.1s`, `--` before any). Same style as the tracker rows. Its colour comes from `[DebugBeats]` like the others. Whether it needs its own `StringRenderer`s (two texture units, which are scarce: `DebugBeatsPhase.java:46-48`) or shares the existing ones is left to implementation. Rejected: no HUD change (thresholds tuned blind) and text rows only (no live view of the levels).
- **Q5.2** ct#37 depends on ct#36. Both change `DebugBeatsPhase` (ct#36 removes the Bands section, ct#37 adds Music), `ScriptHelpers`, `remote-ui/src/scriptHelp.ts` and `AudioPipeline`. Landing ct#36 first means the HUD, helpers and help are written once, against the final shape. Rejected: independent order, which means double work and conflicts in those four files.
- **Q6** No settings. `MusicStateSink` has nothing to tune (constructors take only the sample rate and the beat tracker: `MusicStateSink.java:44,52`), and everything ct#37 adds is read-only. So there is no Audio-tab section, no new `cthugha.ini` section and nothing in screen configs. The Q4 snap threshold is a constant in code, with its value recorded in this initiative when built. The HUD's colour comes from the existing `[DebugBeats]` section. Rejected for now: an Audio-tab "Snap events to beat" toggle and threshold, which can be added later without affecting saved configs if snapping turns out wrong for some music.

## Open questions

_None._

## Acceptance criteria

- `AudioPipeline` feeds a `MusicStateSink` (taking its tempo from the existing `BeatTrackerSink`) beside the other capture sinks, and nothing else in the audio path changes.
- Scripts have a `music.` object with:
  - **levels:** `intensity()`, `bassLevel()`, `brightness()`, `noisiness()`, `busyness()`, `kickRate()`, `low()`, `mid()`, `high()`, `arousal()`, `valence()`, `levelDb()`
  - **key:** `keyTonic()` (−1 while unknown), `keyMajor()`, `keyConfidence()`
  - **sections:** `silent()`, `groove()`, `breakdown()`, `buildup()`, `sectionTime()`, `novelty()`
  - **event flags:** `drop()`, `breakdownStart()`, `buildupStart()`, `sectionChange()`, `trackChange()`, `musicStart()`, `silenceStart()`
  - **time since each event:** `sinceDrop()`, `sinceBreakdownStart()`, `sinceBuildupStart()`, `sinceSectionChange()`, `sinceTrackChange()`, `sinceMusicStart()`, `sinceSilenceStart()`
  
  These work in both Animate scripts and trigger conditions. Before audio is up they return the `MusicState.INITIAL` values.
- Each event raises its flag for exactly one binding tick, on the next beat when the tempo is locked and immediately otherwise. Two triggers on `music.drop()` both fire once per drop, subject to their cooldowns.
- `since…()` counts seconds from when the event was detected, and is very large before the first one.
- The beat debug HUD has a Music section with bars (`intens`, `bass`, `bright`, `noise`, `busy`, `arousal`) and `section`, `key` and `event` text rows.
- The remote UI's script help has a "Music" section listing every `music.` method, including the examples `Math.exp(-2 * music.sinceDrop())` (zoom punch after a drop) and `music.sinceTrackChange() < 4 ? 1 : 0` (glow after a track change), and the novelty threshold note (about 1.2–1.5).
- No new settings, `cthugha.ini` entries or screen-config keys.
- Unit tests cover event draining and one-tick flags (including two bindings seeing the same event), beat snapping with and without a locked tempo, `since…()`, unknown-key handling, and the values before audio starts.
