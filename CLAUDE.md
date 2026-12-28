# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Cthugha Reborn is a Java port of the 1990s DOS music visualization software Cthugha. It renders real-time audio-reactive visual effects using a palettized (colour-indexed; 256 entries by convention) pixel buffer rendered via OpenGL, translation tables for distortion, and multiple waveform renderers layered on top. A phone/tablet can control runtime parameters via a browser-based remote UI served from an embedded HTTP server.

## Build & Run Commands

This is a Gradle multi-project build (`:app` + `:remote-ui`). The Java toolchain is Java 25 from Amazon Corretto; the foojay resolver (`settings.gradle`) downloads it when no matching JDK is installed.

The packaged distribution (`installDist`, `distZip`, `distTar`) bundles a trimmed Corretto 25 runtime under `runtime/`, linked by the `jlinkRuntime` task from the toolchain JDK using the module list `runtimeModules` in `app/build.gradle`. A library that needs a JDK module not on that list fails only at runtime on the bundled JVM, so add the module there. `bin/cthugha-reborn` runs on the bundled runtime and ignores `JAVA_HOME`/`PATH`. Set `CTHUGHA_JAVA_HOME` to run on a different JVM instead (e.g. to benchmark another one).

```bash
# Build (also builds the remote-ui React SPA and bundles it into the jar)
./gradlew build

# Run (working directory is app/src/dist/, for config/maps/images/glsl)
./gradlew run

# Run unit tests (excludes the smoke test)
./gradlew test

# Run a single test class
./gradlew test --tests "io.github.duckasteroid.cthugha.JCthughaTest"

# Launch the installed distribution end-to-end and check startup, rendering and the remote API
# (needs a real display; not part of test/check)
./gradlew smokeTest

# Report dependencies with newer releases
./gradlew :app:dependencyUpdates -Drevision=release
```

Command-line flags (`Main`, `RemoteConfig`, `DumpConfig`): `--stdin` / `--key-input=<path>` inject key presses from stdin or a named pipe, `--remote-token=` fixes the remote bearer token (`./gradlew run` uses `THIS_IS_A_TEST`), `--remote-port=`, `--remote-interface=`, `--remote-qr-timeout=`, `--no-remote`, `--no-mcp` (no `/mcp` endpoint), `--no-remote-ui` (no phone UI bundle or QR overlay; API, SSE and MCP stay up), and `--dump-params[=<file>]` / `--dump-format=` (`json`, `text`, or `reference` for the `ParamReference` documentation, plus `--dump-live` for live values) write the parameter tree out once `[keys]` is registered, then exit. The start script also takes `--audio-source=<pactl-source>` (default: monitor of the current default sink).

The `app/src/dist/` directory is the runtime working directory and contains:
- `cthugha.ini` — configuration file (parsed by ini4j), including `[keys]` key bindings (`KeyBindingConfig`)
- `state.ini` — app/machine preferences remembered across restarts (fullscreen, notifications, …); local, not shipped
- `preferences.md` — the person's taste in visuals for agents, edited on the Feedback tab; local, not shipped
- `maps/` — palette map files for color translation effects
- `images/` — PNG image files used as flash visualizations
- `videos/` — video files for the video overlay; local, not shipped
- `quotes.json`, `strings.txt` — quote text sources
- `textures/` — splash images
- `glsl/` — GLSL shader source files loaded at runtime (do NOT delete; not embedded in jar)
- `tabs/` — saved tab (translation table) preset files
- `configs/` — saved screen configs plus the auto-saved `.current.json` session state; local, not shipped

The `distributions` block in `app/build.gradle` excludes the local-only content from the packaged distribution.

Further design docs live in `docs/`: `RENDERING_PIPELINE.md`, `PARAMS.md`, `REMOTE_CONTROL.md`, `SCREEN_CONFIGS.md`.

## Architecture

### Rendering Pipeline

The rendering is OpenGL-based, managed by `CthughaWindow` (extends render-core's `GLWindow`), driven by an ordered list of `RenderPhase` implementations. Each displayed frame does per-frame work, runs a whole number of flame-simulation steps, then a screen pass. The simulation steps at a fixed rate in wall-clock time, the Render tab's "Speed" (`JCthugha.simSpeed`, steps per second, default 60): `StepClock` (`display/`) turns elapsed time into 0 or more steps per frame (one per frame when Speed matches the refresh rate, catch-up after a stall capped at `ceil(speed/refresh)+1`), so motion speed doesn't depend on the display. A frame that runs no step re-presents the last one.

**Per frame:**
1. **CPU tick** (`JCthugha.doRenderCPU()`) — advances animations and frame rate stats; uploads palette LUT when dirty; then **`phase.frameUpdate()`** for each phase (e.g. `WavePhase` uploads the latest audio and runs the FFT/beat detection)

**Each simulation step** — indexed pass (while `renderFBO` is bound — writes directly to the R16 `renderTex`):
2. **Translate** (`MorphTranslateRenderer`) — GPU shader reads the two RG16UI translation map slots, blends their displacements by `TableMorph`'s Mix, adds the pulse layer's displacement weighted by its Amount, and shifts every pixel of `displayTex` into `renderTex`
3. **`phase.indexedRender()`** for each phase in order — waves, flash images, quote text and video in `BUFFER`/`BOTH` mode write palette indices directly into `renderTex`

4. **Two-pass Gaussian blur** (render-core's `BlurTextureRenderer`, `xBlur` + `yBlur`) with fade multiplier — `renderTex` → `flameTex` → `displayTex`, creating the flame spread effect. This feeds the *next* step's translate, not this frame's display, so fresh waves appear at full value before they start fading

**Screen pass**, once per frame (after palette display, renders RGBA overlays):
5. **Display** (`IndexPaletteRenderer`) — palette-converts `renderTex` (R16 indices) to RGBA for the window using a 256×N LUT texture (256×1 for a standard palette)
6. **`phase.screenRender()`** for each phase in order — waves, quote text, flash images and video in `OVERLAY`/`BOTH` mode, notifications, the work spinner, the beat debug HUD and the QR code (each phase manages its own blend state)

**Render buffer size**: the indexed textures, blur intermediate and map slots share one size, which follows the output (window, or monitor when fullscreen) and is rebuilt in place when it changes (`CthughaWindow.followOutputSize()`, debounced 250 ms): by default the output's shape fitted within `[display] render_max` (default 1920×1080, `0` = no cap), or an explicit `render_width`/`render_height` (pixels, or % of the current output) — computed by `RenderSize` (`display/`).

**Fixed-role textures**: `displayTex` is always the blur output/translate source; `renderTex` is the translate output/indexed-render target/display source. Both are R16 format (GL_R16, 16-bit single-channel; palette index stored as `index/(paletteSize-1)` normalised to `[0, 1]`, so 1.0 is the last entry — `IndexPaletteRenderer` rounds to the nearest entry, unlike render-core's `PaletteRenderer`, whose `floor` decode wraps 1.0 to entry 0). `flameTex` is a GRAY intermediate used only between the two blur passes.

`RenderMode` (`params/RenderMode.java`: `OVERLAY`, `BUFFER`, `BOTH`) is the per-element choice between drawing as a crisp RGBA screen overlay, baking into the indexed buffer (subject to blur/translate), or both. Every wave model, the quote, flash images and the video have a `RenderModeParameter` of this type: phases draw from `indexedRender` when `inBuffer()` and from `screenRender` when `onScreen()`, and `bufferOnly(node)`/`overlayOnly(node)` set the remote UI's visible-when hint on mode-specific sibling dials. Elements that stamp a texture into the buffer have an `IndexRange` (`Index Low`/`Index High`): a stamped pixel's index is `mix(low, high, luma)`. Interface phases (notifications, work spinner, beat HUD, QR code) are overlay-only.

`TextureBakeRenderer` (`display/`) is the single draw path for texture-based elements (flash images, the video, baked quote text), into the buffer or onto the screen: placement by a transform matrix, colour shaping (`ColorMode`, invert, vignette), `INDEX` output (luma → index range) or `RGBA` output, and a `BlendMode` whose GL state it sets and resets itself; in the R16 buffer the blend acts on the index value.

### Render Phase Components

`RenderPhase` (`display/phase/RenderPhase.java`) is a simple interface with default no-op methods: `init`, `frameUpdate` (once per displayed frame), `indexedRender` (once per simulation step), `screenRender` (once per frame), `dispose`, and `registerActions`. `CthughaWindow` drives an ordered list of phases: `JCthugha.createPhases()` defines the core order (`WavePhase`, `FlashPhase`, `VideoPhase`, `QuotePhase`, `NotifPhase`, `DebugBeatsPhase`), and `CthughaWindow` appends `WorkPhase` and, when the remote server is enabled, `QrPhase`. Phases register their own actions via `registerActions()`.

The implementations live in `display/phase/`:

- **`WavePhase`** — owns `AudioPipeline` and reconciles its live GL renderer objects against `cthugha.waveSystem`'s dynamic instance list once per frame (building/disposing renderers as instances are added/removed), rendering each in list order. In the indexed pass a wave writes palette indices into the R16 render texture (its `index` parameter picks the entry); in the screen pass it draws in its RGB `colour`.
- **`FlashPhase`** — one-shot flash events (a PNG image or white), drawn by its `Mode`: stamped into `renderTex` once on the next step (`BUFFER`, the default) and/or shown as an overlay in the image's own colours that holds for `Hold` seconds and fades over `Fade` seconds (`FlashTimer`). Placed by the Images tab's `Transform`. Registers "Flash White" and its parameters on the "Images" tab; picking a specific image (or a random one) happens via the "Images" tab's `ImagesLibraryNode`.
- **`VideoPhase`** — plays a randomly chosen video from `videos/` on loop, drawn by its `Mode`: an overlay blended onto the screen (`OVERLAY`, the default) and/or stamped into `renderTex` on every simulation step (`BUFFER`), with the same transform, colour shaping, Blend Mode and Alpha in both. Each displayed frame `frameUpdate` uploads the newest decoded frame. Decoding (javacv/FFmpeg) runs on a background thread, paced against each frame's PTS, and writes each frame into one of three slots of a persistently mapped pixel-unpack buffer (`VideoPhase.UploadRing`, slot hand-off in `FrameSlots`); the GL thread only issues a GPU-side `glTexSubImage2D` from the newest slot and fences it, and a slot is reused once its fence has signalled (the decoder drops a frame when no slot is free). Videos are picked via the "Videos" tab's `VideosLibraryNode`.
- **`QuotePhase`** — renders the current quote according to its `RenderMode`. When baking into the indexed buffer, it saves/restores the GL framebuffer binding (`glGetIntegerv(GL_FRAMEBUFFER_BINDING)`) to temporarily render RGBA text then bake it back into the restored render FBO. Its `Transform` is composed in NDC like every element's, about the centre of the box `Pivot On` names (`BLOCK`, quote and attribution together, the default; or `QUOTE`, the line alone), which sits at the screen centre; `QuoteLayout` lays the text out and builds the renderers' model matrices, cancelling the `StringRenderer`'s frozen pixel projection. Registers the "Toggle Quote Mode" action; picking a specific quote (or a random one) happens via the "Quotes" tab's `QuotesLibraryNode`, whose `Custom` group (`Text`, `Author`, `Show`) shows a quote pushed live, e.g. by a script or agent, without adding it to the library. A blank author draws no attribution line.
- **`NotifPhase`** — renders transient notification messages as a 3-second RGBA screen overlay. Notifications are produced by `JCthugha.notify()` and polled each frame.
- **`DebugBeatsPhase`** — HUD for tuning beat- and music-driven bindings: the `BeatClock`'s kick, beat pulse and confidence bars (drawn with `SolidQuad`) and a four-box bar position indicator with the tempo in BPM; then the `MusicClock`'s intensity, bass, brightness, noisiness, busyness and arousal bars and its current section (with time in it), key (with confidence) and last event (with time since). Shown while `AudioSourceNode.debugBeats` is on (the "Audio" tab, or the `D` key); configured in `[DebugBeats]`.
- **`WorkPhase`** — spinning indicator and status label shown while `BackgroundWorkQueue` (`work/`) has work in flight; configured in `[Work]`.
- **`QrPhase`** — wraps `QrOverlay`. `show(url)` / `hide()` are thread-safe proxies for the remote server.

`PhaseConfig` holds the INI-parsing helpers the phases share.

### Core Data Structures

- **`TabBuffer`** (`tab/TabBuffer.java`) — holds the pre-allocated RG16UI translation map as a direct `ByteBuffer` viewed as a `ShortBuffer`. Filled by `TabMapping.compute()` and uploaded to `translateMapTex` via `glTexSubImage2D`.
- **`PaletteMap`** (`map/PaletteMap.java`) — RGB lookup table (256 entries for every shipped `.MAP`, but any count is accepted). Held by `JCthugha`; uploaded to GPU as a texture each frame when dirty.
- **Translation tables** (`tab/`) — `TabMapping` holds pre-computed RG16UI pixel displacement data. `TabGenerator` implementations in `tab/generators/`, grouped by family (`rotation/` e.g. `Spiral`, `Hurricane`; `wave/` e.g. `Smoke`, `Ripple`; `lens/`; `chaos/`; `fractal/`; plus `NoDistortion`), generate these mappings. `TabStore` saves/loads named presets to the `tabs/` directory. `GeneratorRegistry` manages the set of active generators; their parameters are not animatable, since each change regenerates the whole table. `TranslationTable` holds one table's CPU side (buffer in use, spare, epoch, registry): `JCthugha.mainTable` and the pulse layer's. `TranslationRegenerator` runs regenerations off the GL thread (with no on-screen work indicator), one at a time per table, coalescing changes made meanwhile into one follow-up run, into a reused spare `TabBuffer`. Preset Load and Save act on the table of the registry they belong to (`TabActionContext.tableFor`), and every registry's Presets list refreshes after any save or delete (`TabStore.addChangeListener`). `TableMorph` (the Tab tab's "Morph" group: Duration, Easing, Mix) morphs every map change in over the Duration by blending two map slots, A and B, by Mix; a new table loads into the less visible slot, a mid-morph arrival first bakes the current blend into a slot, and a continuous binding on Mix owns it (new tables swap in once their slot is nearly hidden). `PulseLayer` (the Tab tab's "Pulse" group, `Tab/Translate Source/Pulse`) adds a second table's displacement on top of the morph, weighted by an animatable `Amount` (0–1, default 0 = off), for music-driven flow via bindings; its table comes from its own `GeneratorRegistry` at `…/Pulse/Source` (starting on `NoDistortion`), and a new pulse table goes live once `Amount` ≤ 0.05 or after 1 s.
- **Transforms** (`params/transform/`) — `TransformParams`, `PerspectiveParams` and `XYParam` are composite parameter nodes for 2-D spatial transforms, used by every wave model, `QuotePhase`, `FlashPhase` and `VideoPhase` (each a `Transform` node). `TransformParams` leads with the controls most often animated, each one binding: `Zoom` (a `GeometricDoubleParameter`, 0.25×–4×, so 1× sits mid-range for bindings and the slider), `Rotation` (degrees) and `Spin` (rev/s, accumulated from elapsed time in `applyTo()`; at 0 the accumulated angle eases back to rest, `Angles.settle`), then `Stretch` X/Y (multiplied by Zoom), `Pivot`, `Translation`, `Shear` and `Perspective`, and a `Reset` action that restores those defaults and zeroes the spins without touching the animations. `applyTo()` composes them in a fixed order: rotate about the pivot → shear → scale → translate, inside the perspective projection, whose Turn and Tip (and their spins) rotate the element in depth (the spins ease back to rest at 0 too); a non-zero one, or a 3-D package, switches the projection on at the distance that keeps the element its normal size. Each transform also carries an `Animations` list (`params/transform/animation/`): an `ADD_LIST` of built-in `AnimationPackage`s (`AnimationType`: Breathe, Spin, Orbit, Drift, Jelly, Beat Pulse, Tumble, Coin Spin, Flip, Swing, Fly Through, Tumble 3D), each an ordinary param node with an Intensity and its own dials. Packages never write the transform's leaves: every frame each advances its own phase by elapsed time and adds its effect to a `TransformOffsets`, which `applyTo()` combines with the base values (zoom-like factors multiply, angles and positions add), so any number stack and Intensity 0 returns the element exactly to its settings (a spinning package eases its angle back to rest when its speed or intensity is 0).

### Parameter System

`ParamNode` / `Node` (`params/`) provide a tree-structured parameter hierarchy. Every major component extends `ParamNode`, exposing typed parameters via `params/values/` (`BooleanParameter`, `DoubleParameter`, `EnumParameter`, `IntegerParameter`, `StringParameter`, etc.) that can be introspected, animated, and serialized. The parameter tree is exposed over the remote HTTP API.

`Action` / `AbstractAction` (`params/action/`) extend the tree with invokable operations. Actions receive a typed `ActionContext` (sub-interfaces like `TabActionContext`, `PaletteActionContext`, `CthughaActionContext`) that provides access to runtime state without coupling actions to the window. `ActionTreeBuilder` assembles the top-level tree, whose children are the remote UI's tabs: "Wave", "Audio", "Tab", "Render" (palettes and blur), "Images", "Videos", "Quotes", "Configs" and "General", plus "Feedback" when MCP is on.

`ParamSerializer` (`remote/`) serializes the full parameter tree to JSON for the remote API. `UiHint` (`params/UiHint.java`) string constants attached to parameters (control type, `hidden`, `visible-when`, `scale`, …) guide how the remote UI renders each control. `Node.withDescription(String)` attaches an optional human-readable explanation, surfaced in the remote UI as a tap-to-expand info toggle (`InfoButton` in `remote-ui`) rather than a hover tooltip, since the primary client is a phone.

### Binding System

`BindingSystem` (`binding/`) extends `ParamNode` and manages a single `CopyOnWriteArrayList<Binding>` of script-driven bindings. It is an internal manager: it and every binding are marked `withNoRemote()`, so bindings never appear as a tab of their own. Instead each binding is shown and edited on the parameter or action it targets.

`Binding` is the common base: every binding has an `enabled` flag and a `target` — always a path string, resolved lazily against the tree root fresh on every tick rather than held as a direct object reference. A target that hasn't been created yet, or one that has since been deleted from the tree (e.g. a removed wave), simply fails to resolve for that tick — no explicit release/cleanup call is required. `BindingMode` (fixed per binding) selects both the evaluation model and the script kind:

- **`CONTINUOUS`** — implemented by `ContinuousBinding`: a numeric `ScriptParameter` (Janino-compiled `AnimScript`, e.g. `"sine(0.05)"`) evaluated once per CPU tick against elapsed time `t`, clamped to `[0,1]`, and pushed into the resolved target's `AbstractValue` via `setNormalisedValue`. Whichever leaf is currently resolved gets the binding published as its `AnimationBindingView` (see `AbstractValue#getAnimationBinding()`), so the remote serializer embeds live script/enabled/error state directly on that leaf's JSON; the association follows the resolved target and clears itself automatically when the path stops resolving. When it takes control of a leaf the binding remembers the leaf's value (`restValue`, saved in its `DynamicChildList` spec as `rest`) and gives it back whenever it lets go — disabled, deleted or retargeted; re-enabling takes over from whatever the leaf is then set to. Created, edited and removed via the "Animate" control on the target parameter (`POST`/`PATCH`/`DELETE /api/v1/params/{path}/animation`). A parameter marked `withNoAnimate()` (`AbstractValue#isAnimatable()`) rejects create and edit with 400; a binding that resolves onto one anyway (e.g. restored from an older config) leaves it under manual control, reports the reason as its error, and can still be deleted.
- **`EDGE_TRIGGERED`** — implemented by `EdgeTriggeredBinding`: a boolean `ConditionParameter` script (Janino-compiled `ConditionScript`, e.g. `"kick() > 0.7"`) paired with `cooldown` and `value`. On a false→true transition (no more than once per `cooldown` seconds) it resolves `target` and either calls `execute()` on it (if an `Action`) or applies `value` via `ParamValues.applyText()` (if a settable leaf) — which behaviour applies is decided purely by what `target` resolves to at fire time — or sets the binding's `status` field to an explanatory message if the path doesn't resolve to either. `ParamSerializer` embeds a `triggers` array on whatever node each trigger targets, and triggers are created, edited and removed through `POST /api/v1/params/{path}/triggers` and `PATCH`/`DELETE /api/v1/params/{path}/triggers/{name}`; they are auto-named `"Trigger N"`. In the SPA, `TriggerEditor` renders the fire-value as a control matching the target leaf's own type/min/max/options, and omits it for an `Action` target.

`ScriptHelpers` is the shared base for both script kinds, providing `t`, wave helpers (`sine`/`cosine`/`saw`/`tri`/`pulse`/`phase`), `range(min, max, value)` to remap a `[0,1]` value into a sub-range, tempo helpers locked to the predicted beat (`bpm()`/`beatConfidence()`/`beatPhase()`/`beatCount()`/`beatPulse()`/`beatPulse(sharpness)`/`beatRamp(beats)`/`beatSine(beats)`/`kick()`, backed by `BeatClock`), the `music.` object (`MusicHelpers`, backed by `MusicClock`: levels such as `music.intensity()`/`music.bassLevel()`, the key as `music.keyTonic()` (−1 while unknown)/`keyMajor()`/`keyConfidence()`, sections as `music.groove()`/`breakdown()`/`buildup()`/`silent()` plus `sectionTime()` and `novelty()`, and for each structural event a one-tick flag such as `music.drop()` for triggers and a seconds-since such as `music.sinceDrop()` for animations), random helpers (`random()`/`random(min,max)`), and script state: `state.get(key, default)`/`state.set(key, value)` scoped to the individual `Binding` (backed by `Binding#localState()`), and `global.get`/`global.set` shared across every binding in the owning `BindingSystem` (backed by `BindingSystem#globalState()`). Both are intentionally ephemeral — reset on restart, not captured by screen configs, since `ScreenConfigParams` only walks leaf value nodes and an arbitrary `Map<String,Object>` doesn't fit that model. Scripts are a single expression (no statement sequencing), so `state.set`/`global.set` return the value they just stored, letting a script update and use its own state in one expression, e.g. an incrementing counter: `state.set("n", state.get("n", 0.0) + 1)`. On compile failure a binding keeps running its last-good function; only the reported error changes — the SPA surfaces this without interrupting the binding. `BindingSystem.tick()` runs each CPU tick via `cthugha.bindings.tick()`.

### Audio System

`AudioPipeline` (`display/AudioPipeline.java`) owns capture and feeds samples to the wave renderers, built entirely on render-core's `util.audio` API (see the render-core skill in `.agents/skills/render-core/` and its `audio.md` for the library-side reference). It holds an `AudioSources` list — real hardware lines discovered via `LineAcquirer.allLinesMatching()` plus an always-available `SimulatedSources.middleC()` fallback (`AudioPipeline.SIMULATED_SOURCE_NAME`) — and owns its own selected-index tracking, since `AudioSources`/`LineAcquirer` track no notion of "current" themselves. `AudioSourceNode` (`display/AudioSourceNode.java`) exposes this list as the remote-UI "Audio" tab; because the param tree is built before `AudioPipeline` exists, it independently re-discovers device names via the same static `LineAcquirer` scan and reconciles by exact name once the live pipeline is up.

FFT is done via render-core's `FrequencyProcessor`/`FFTProcessor` (wrapping JTransforms) and consumed by render-core's `SpectrumAnalyser` / `RadialSpectrumAnalyser` and the app's own `RadialClockAnalyser` (wired up in `WavePhase`). Its 4096-point size gives the spectrum waves about 11.7 Hz per bin, so their bass end spreads over many bars.

Tempo comes from render-core's `BeatTrackerSink` (`util.audio.beat`, see the skill's `beat.md`), a third capture sink alongside the `PboAudioSink` and `FrequencyProcessor` that tracks tempo, predicts beat phase and detects kicks on the capture thread. `BeatClock` (`display/`) is the app's view of it, held as `JCthugha.beatClock`: it applies the user's `TempoScale` (Half/Normal/Double, for a tracker locked at the wrong tempo octave) and derives `beatPulse`/`beatRamp`. `BeatTrackerSettingsNode` is the Audio tab's "Beat Tracker" section (Latency, Tempo), persisted to `[BeatTracker]` in `cthugha.ini` and excluded from screen configs.

Music structure comes from render-core's `MusicStateSink` (`util.audio.music`, see the skill's `music.md`), a fourth capture sink that takes its tempo from the `BeatTrackerSink` and publishes a smoothed `MusicState` (intensity, bass level, brightness, noisiness, busyness, kick rate, energy shares, key, arousal, valence, section, novelty) every 50 ms, plus a queue of `MusicEvent`s (music start, silence start, breakdown start, build-up start, drop, section change, track change). `MusicClock` (`display/`) is the app's view of it, held as `JCthugha.musicClock` and ticked by `JCthugha.doRenderCPU()` just before the bindings: it drains the event queue once per frame and, for each event type, raises a flag that is true for exactly one tick — on the next beat (`BeatClock.beatCount()` going up) when the tempo is locked (a BPM and confidence ≥ 0.3), immediately otherwise, and never more than 2 s late — and records the detection time for `secondsSince`. One flag rising once is what triggers need (each fires once per event, subject to its cooldown); seconds-since is what animations need to shape a reaction over time, e.g. `Math.exp(-2 * music.sinceDrop())`. It has no settings.

### Wave Models

Wave models live in `display/wave/`. Each is a `ParamNode` holding one wave's parameters (render mode, palette index, colour, transform, …); `WavePhase` builds the matching render-core renderer for each:
- `OscilloscopeModel` — time-domain waveform oscilloscope (render-core `AudioWave`)
- `RadialWaveModel` — radial time-domain wave (render-core `RadialWave`)
- `SpectrumModel` — frequency spectrum bars (render-core `SpectrumAnalyser`)
- `RadialSpectrumModel` — radial spectrum analyser (render-core `RadialSpectrumAnalyser`)
- `RadialClockModel` — "clock face" spectrum analyser, one capsule per FFT bin around a circle, over a configurable bin range (the app's own `RadialClockAnalyser`)

`WaveSystem` (`display/wave/WaveSystem.java`) extends `ParamNode` (mounted directly as the "Wave" tab) and manages a dynamic, ordered `CopyOnWriteArrayList<ParamNode>` of wave instances, following the same pattern `BindingSystem` uses for its list of `Binding`s. It holds any number of independently-configured instances of any of the five types (`WaveSystem.WaveType`), auto-named `"{Type} {N}"` (e.g. "Oscilloscope 1", "Oscilloscope 2") in the order they were added via the "New Wave" action's type picker; each instance gets a "Delete" action appended as an extra child. Render order (in `WavePhase`) matches list order, so later entries composite on top of earlier ones — reordering is not supported. `WaveSystem` implements `DynamicChildList` (`describe()`/`recreate()`) so a screen config round-trips the set of instances (name + type; per-instance param values are captured separately as ordinary leaf values). Because `Binding#target` resolves lazily by path (see Binding System above), a binding targeting a param inside a deleted wave instance simply stops resolving on its next tick — no explicit cleanup is needed on wave deletion.

### Session State and Defaults

The live parameter tree is auto-saved as the unnamed "current" state: `CurrentStatePersister` re-captures it via `ScreenConfigParams` on a fixed interval (default 5 s, `[session] current_state_interval` in `cthugha.ini`) and on clean exit, and `CurrentStateStore` writes it to `configs/.current.json`; it is restored on the next launch. `JCthugha.resetToDefaults()` — run when there is no saved current state, and as the user-invoked "Reset to Defaults" action — leaves one "Oscilloscope 1" wave with an "osc rotation" continuous binding (`sine(0.05)`) on its rotation. App/machine preferences that aren't part of a visualisation (e.g. fullscreen, notifications) are remembered separately in `state.ini` and excluded from screen configs.

### Remote Control

`RemoteServer` (`remote/`) embeds a Javalin HTTP server that exposes the parameter tree as a REST API under `/api/v1/` (plus palette, image and video library endpoints) and serves a React SPA (built from `:remote-ui`, bundled into the jar under `remote/`; not served, and no QR shown, with `[remote] ui = false`). Access is secured with a rotating bearer token stored in `TokenStore` and displayed as a QR code overlay via `QrOverlay`. Server-Sent Events (SSE) via `RemoteEventBroadcaster` push parameter changes to connected browsers. The REST writes go through `ParamOperations`, shared with MCP, so both validate alike and log each change to the event log. See `docs/REMOTE_CONTROL.md` for the full design spec.

**MCP** (`mcp/`): the same server answers the Model Context Protocol at `/mcp` (off with `[remote] mcp = false`), through the MCP Java SDK's stateless servlet transport (`McpEndpoint`) behind the same bearer token; agents should use a fixed token (`[remote] token`). `McpTools` is a fixed set of path-addressed tools: tree tools (`describe`, `get_params`, `set_value`, `run_action`, `set_animation`, `remove_animation`, `add_trigger`, `edit_trigger`, `remove_trigger`), observation tools (`screenshot`, `audio_state`, `events`, and `wait_for`, which blocks until a matching event, at most 2 at once) and preview tools (`preview`, `contact_sheet`, `palette_colours`), which show a selector's palette, image or video options without selecting them, through `Previews` (`mcp/`, the REST preview code, laid out by `ContactSheet`; a video's preview is a filmstrip of its chapters). `screenshot` is captured by `FrameGrabber` (`display/`) at the end of the screen pass without making the GL thread wait (scaled blit, `glReadPixels` into a pixel-pack buffer, fence polled on later frames, image built and encoded off the GL thread), paired with the `audio_state` (`AudioState`) of that frame. `events` reads `EventLog` (`eventlog/`, `JCthugha.eventLog`): an in-memory ring of the last 1,000 music events (logged by `JCthugha.doRenderCPU()` as `MusicClock` raises each flag), trigger firings and binding errors appearing/clearing (logged by `BindingSystem`), and REST/MCP changes. `CthughaWindow` hands the window side to `RemoteServer` as `AgentServices`. Agents learn the app from `guide`, hand-written Markdown topics under `app/src/main/resources/mcp/guide/` (`mcp/Guide`; `GuidePathsTest` checks every path they name exists), and the workflow topics are also MCP prompts (`controller`, `build_look`, `curate_configs`, `vj`). With MCP on, the "Feedback" tab (`feedback/FeedbackNode`) lets a person watching send verdicts and messages to the agent as `feedback` events, and holds their `Preferences`, kept in `preferences.md`.

**Invokers**: every action runs with an `ActionContext` naming its caller, `ctx.invoker()`, an `Invoker` (`params/action/`) of `source` (`rest`, `mcp`, `trigger`, `key`), `client` (the `X-Cthugha-Client` header, else the `User-Agent`; the SPA sends `remote-ui`, the Library Manager `library-manager`), `agent` (MCP `run_action`'s free-text `agent` argument) and `detail` (a trigger's name or a key). `ParamOperations.runAction`, `EdgeTriggeredBinding` and `KeyBindingConfig` each pass `actionContext.withInvoker(…)`; `CthughaActionContext` returns a copy sharing its state. Client and agent are labels, not authentication.

### Palette Library

`PaletteLibraryNode` (`map/`) extends `ParamNode` (mounted under the "Render" tab) and exposes the available `.MAP` palette files as a browseable parameter node, allowing the remote UI to list and switch palettes.

### Screen Configs

The `screenconfig/` package implements named, resolution-independent snapshots of the whole parameter tree (waves, bindings, blur, active palette, active tab generator and its own params) — surfaced as the "Configs" tab. `ScreenConfigParams.capture()` returns a `Snapshot` record pairing an order-preserving flat map of every leaf value (skipping subtrees marked `Node.isPersistExcluded()`, set via `ParamNode.withNoPersist()`, independent of the remote-visibility and UI-hint mechanisms) with, for every opted-in `DynamicChildList` subtree, the structural description needed to recreate its runtime-created children. `DynamicChildList` (`params/`) is a small opt-in contract — `describe(): List<ChildSpec>` / `recreate(List<ChildSpec>)` — for a subtree whose children are added/removed at runtime via their own API rather than fixed at construction — implemented by `BindingSystem`'s list of `Binding`s, `WaveSystem`'s list of wave instances and each transform's `AnimationList`. Nested lists recreate in capture order (a wave instance before the animations on its transform). `ScreenConfigParams.apply()` calls `recreate(...)` on every opted-in subtree named in the snapshot *before* walking leaf values, so a config saved with N bindings loads correctly into a session with zero — the recreated children's paths (e.g. `Bindings/Trigger 1/condition`) already exist by the time leaf-value application runs. `ScreenConfigStore` persists named configs (leaf-value map + dynamic-children map) as JSON under `configs/`, with free-text `notes` (the Configs tab's `Save Notes`, editable afterwards as each config's `Notes`) and `created`/`saved` attribution (`at` plus the Save action's invoker; an overwrite keeps `created`), shown as each config's subtitle (its description, `UiHint.SUBTITLE`); `.current.json` carries neither. See `docs/SCREEN_CONFIGS.md` for the full design.

### Other Packages

- `img/`, `quote/`, `video/` — the image, quote and video libraries behind the "Images", "Quotes" and "Videos" tabs.
- `dump/` — `--dump-params` output of the parameter tree as text, JSON or the parameter reference.
- `reference/` — `ParamReference`, documentation of the tree (every path's type, range, default, options, key bindings and description, plus templates for creating waves, animation packages and tab generators), served by `GET /api/v1/reference`, written by `--dump-format=reference` and shown on the Library Manager's Reference page (see `docs/PARAMS.md`). `ParamReferenceTest` fails on any remote-visible value, action or template option without a description.
- `config/` — `Config`, which loads `cthugha.ini` and the auto-persisted `state.ini`.
- `GameModeIntegration` — best-effort request for a CPU priority boost from Linux's GameMode daemon over D-Bus; a no-op when it's unavailable.

## Key Dependencies

Versions live in `app/build.gradle` and `remote-ui/package.json`.

| Library | Purpose |
|---|---|
| render-core | OpenGL window, shaders, textures, wave renderers, audio capture/FFT/beat detection, font/string rendering |
| LWJGL | OpenGL / GLFW bindings |
| JOML | Vector/matrix types for render-core API |
| Javalin | Embedded HTTP server for remote control |
| MCP Java SDK (`mcp-core`, `mcp-json-jackson2`) | MCP server for agent control at `/mcp` |
| Jackson | JSON serialization of parameter tree, screen configs and session state |
| Nayuki QR Code generator | QR code generation for remote URL |
| JTransforms | FFT for spectrum analysis |
| Janino | Runtime compilation of binding scripts |
| javacv / javacpp / FFmpeg | Video decoding for the video overlay (Linux x86-64 natives only) |
| ini4j | INI config file parsing |
| commons-lang3, commons-numbers-fraction | Primitive array utilities, fractions |
| AutoService | Generates `META-INF/services` entries (annotation processor) |
| SLF4J + Logback | Logging |
| JUnit 5 + Mockito | Testing |
| React, Radix UI, Tailwind CSS, lucide-react, Vite, TypeScript | Remote UI SPA (`:remote-ui`) |

## Initiatives (tickets / issues)
Planned work lives in Brindley collections — "initiative", "ticket" and "issue" all mean the same
thing: folders whose `README.md` front-matter contains
`brindley: 1`, holding one Markdown file per initiative, named `<number>-<slug>.md`
(format: https://github.com/duckAsteroid/brindley/blob/main/FORMAT.md). This repo's collection is
`docs/initiatives/` (name `cthugha`, alias `ct`, e.g. `ct#3`).
- Never rename or move initiative files or their asset directories. Status is the `status`
  front-matter field.
- Dependencies are the links under an initiative's `## Dependencies` heading (non-blocking
  links go under `## Related`). Implement only an initiative that is `designed` and whose
  linked initiatives are all `done`. Confirm external (http) dependencies yourself; report any
  you cannot confirm.
- Ask about open questions before implementing; `(implementation)` questions are yours to
  settle — record the decision in the initiative.
- If, while building, you reach a decision the initiative doesn't settle and that matters to
  what you build, don't guess: add it as an ordinary open question and stop to ask. The
  initiative stays in-progress, and readiness checks fail until it is resolved. Mark a question
  `(implementation)` only when the choice is genuinely yours to make.
- When discussing open questions with the user: one at a time, in open chat (no form or
  multiple-choice prompts), grounded in the actual code (cite `path:line`; say "unclear from
  code" rather than guess), with concrete examples from the real domain. Record each decision
  in the initiative as it is made.
- On completion, in the same commit as the code: update the project docs to describe the code
  as it now is — present tense, no history, no rejected alternatives, no links to initiatives —
  and record `docs_impact` (files updated, or `none: <reason>`); settle the initiative's
  wording, moving rejected alternatives into `## Appendix: Rejected alternatives`; set
  `status: done` and `updated`.
- A spike (`type: spike`) measures what its `## Measures` section asks and records
  `## Findings`; its code stays on its own branch and may become the basis of the real
  implementation, so write it to be built on.
- New initiative: next number in the collection, filename `<number>-<slug>.md`,
  `status: draft`, and a `type` (e.g. `feature`, `bug`, `refactor`).
