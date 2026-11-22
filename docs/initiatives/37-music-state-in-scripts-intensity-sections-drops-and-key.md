---
type: feature
status: done
tags: [audio]
updated: 2026-11-22
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md]
docs_impact:
  - CLAUDE.md
  - docs/RENDERING_PIPELINE.md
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

- **Q1.1 A `music.` object** (`MusicHelpers`, a field on `ScriptHelpers` like `state.`/`global.`): `music.intensity() > 0.8`, `music.drop()`. `kick()` and the tempo helpers stay flat.
- **Q1.2 Every `MusicState` value except `time`:** `intensity()`, `bassLevel()`, `brightness()`, `noisiness()`, `busyness()`, `kickRate()`, `low()`/`mid()`/`high()`, `arousal()`, `valence()`, `levelDb()`, `silent()`, and the key as `keyTonic()` (−1 while unknown), `keyMajor()` (false while unknown), `keyConfidence()` (0 while unknown). Before audio, `MusicState.INITIAL`'s values.
- **Q1.3 The bass level is `music.bassLevel()`**, so ct#36's `bass()` → `kick()` rewrite can never touch it.
- **Q2 Each event has a one-tick flag and a seconds-since.** Triggers fire on a false→true edge, so each event type has a flag that is true for exactly one tick (`music.drop()`, `breakdownStart()`, `buildupStart()`, `sectionChange()`, `trackChange()`, `musicStart()`, `silenceStart()`): every trigger watching it fires once per event. Animations evaluate a number every tick, so a one-tick flag is useless to them; each event also has `music.since…()`, seconds since it was detected (`MusicClock.NEVER`, 1e9, before the first), so an animation can shape its own reaction, e.g. a zoom punch `Math.exp(-2 * music.sinceDrop())` or a 4-second glow `music.sinceTrackChange() < 4 ? 1 : 0`. An event during a trigger's cooldown is lost to that trigger.
- **Q3.1 Sections are booleans:** `music.groove()`, `breakdown()`, `buildup()`, with `silent()` covering `SILENCE`.
- **Q3.2 `music.sectionTime()` and raw `music.novelty()`** (a section change fires around 1.2–1.5; render-core's javadoc and music.md disagree on the exact threshold).
- **Q4 Flags snap to the beat:** a flag rises on the tick `BeatClock.beatCount()` next goes up; with no tempo lock it rises at once. `since…()` counts from detection.
- **Q5.1 The debug HUD has a Music section:** `intens`, `bass`, `bright`, `noise`, `busy`, `arousal` bars and `section`, `key`, `event` text rows.
- **Q5.2 Built after ct#36**, on the HUD, helpers and help it left.
- **Q6 No settings.**

### Implementation decisions

- `MusicClock` (`display/`) wraps the sink as a `Source` (state + `pollEvent`), so tests drive it with fakes. It is held as `JCthugha.musicClock` and ticked in `JCthugha.doRenderCPU()` immediately before `bindings.tick()`.
- **Snap threshold:** the tempo counts as locked when `bpm()` is a positive number and `confidence() ≥ 0.3` (`MusicClock.SNAP_MIN_CONFIDENCE`). A flag also never waits more than 2 s for a beat (`SNAP_MAX_WAIT_SECONDS`), so a tracker that stops ticking can't hold an event back. Events waiting together rise together.
- Detection times use the app's monotonic clock (`System.nanoTime`, injectable), so `since…()` advances smoothly every frame rather than in 50 ms state steps.
- `ScriptHelpers.setContext` takes the `MusicClock` alongside the `BeatClock`.
- The HUD's Music section has its own two `StringRenderer`s (the two texture units ct#36's Bands section freed), its colour from a new `[DebugBeats] music_color` (default CYAN). The three text rows are written into the label column, which spills over the empty bar column on those rows.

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

## Appendix: Rejected alternatives

- **Flat helpers** (`intensity()` beside `kick()`): about fifteen names in the shared namespace, including generic ones and a clash with the removed `bass()`. A mix of flat and namespaced: two styles for one feature.
- **`music.bass()`** (render-core's own name): would have needed ct#36's rewrite to match only a bare `bass()`.
- **Flags alone** (useless to animations), and **flags held for a fixed window** (crude steps for animations; two close events merge into one edge).
- **A numeric `music.section()` code:** cryptic in scripts and meaningless as an animation amount.
- **Normalising novelty to 0–1:** bakes in a disputed threshold and loses values above it.
- **Leaving beat snapping to scripts** (fiddly conditions that can rise on several beats), or **both raw and snapped flags** (seven more names).
- **No HUD change** (thresholds tuned blind) and **text rows only** (no live view of the levels).
- **A "Snap events to beat" setting:** can be added later without affecting saved configs if snapping turns out wrong for some music.
