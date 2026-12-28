---
brindley: 1
name: cthugha
aliases:
  - ct
title: Cthugha Reborn initiatives
summary: "Planned work for Cthugha Reborn: features, fixes, performance and tooling for the app, render pipeline and remote UI."
status: active
docs: [CLAUDE.md, docs/*.md, README.MD]
types: [feature, bug, perf, refactor, docs, chore, build, spike]
tags:
  transforms: Affine/perspective transforms (TransformParams) and animating them
  smoothness: "Frame pacing and render-loop performance: stalls, dropped frames, per-frame cost"
  render-core: Fixes that land upstream in the render-core library, then get picked up here
  upgrades: Major-version dependency and toolchain migrations
  tab-generators: Translation-table generators, presets and their regeneration
  agent-control: "Driving and documenting the app programmatically: parameter-tree docs, MCP, live content"
  remote-ui: Work mostly in the React remote UI (:remote-ui)
---
# Cthugha Reborn initiatives

Planned work for Cthugha Reborn: features, fixes, performance and tooling for the app, render pipeline and remote UI.

<!-- brindley:generated:begin — do not edit by hand; regenerate instead -->

### Active

| # | Initiative | Type | Status | Ready / blocked by | Open Qs | Owner |
|---|------------|------|--------|--------------------|---------|-------|
| 9 | [Cross-fade between simulation steps for smooth presentation](09-decouple-simulation-from-display-with-interpolated-presentat.md) | spike | designed | ✅ ready | 0 | — |
| 12 | [Global animatable transform applied to the whole render](12-global-animatable-transform-applied-to-the-whole-render.md) | feature | draft | — | 0 | — |
| 14 | [Random saved tab preset action](14-random-saved-tab-preset-action.md) | feature | draft | — | 0 | — |
| 15 | [Regenerate action to reseed partly-random tab generators](15-regenerate-action-to-reseed-partly-random-tab-generators.md) | feature | draft | — | 0 | — |
| 16 | [Per-type notification toggles](16-per-type-notification-toggles.md) | feature | draft | — | 0 | — |
| 22 | [Migrate to Jackson 3](22-migrate-to-jackson-3.md) | chore | draft | — | 0 | — |
| 23 | [Migrate the remote server to Javalin 7](23-migrate-the-remote-server-to-javalin-7.md) | chore | draft | — | 0 | — |
| 24 | [Migrate tests to JUnit 6](24-migrate-tests-to-junit-6.md) | chore | draft | — | 0 | — |
| 25 | [Move the remote-ui toolchain to its new major versions](25-move-the-remote-ui-toolchain-to-its-new-major-versions.md) | chore | draft | — | 0 | — |
| 30 | [Save both morph slots in screen configs](30-save-both-morph-slots-in-screen-configs.md) | feature | draft | — | 0 | — |
| 33 | [Choose the GPU and windowing platform, with native Wayland support](33-choose-the-gpu-and-windowing-platform-with-native-wayland-su.md) | feature | draft | — | 1 | — |
| 34 | [Save animation stacks as named, reusable packages](34-save-animation-stacks-as-named-reusable-packages.md) | feature | draft | — | 0 | — |
| 39 | [A multi-slot tab mode that moves between tables in time with the music](39-a-multi-slot-tab-mode-that-moves-between-tables-in-time-with.md) | feature | designed | ✅ ready | 0 (+2 impl.) | — |
| 40 | [More pulse layers and a Blend mode](40-more-pulse-layers-and-a-blend-mode.md) | feature | draft | — | 0 | — |
| 41 | [Show a group's live status in its collapsed header](41-show-a-group-s-live-status-in-its-collapsed-header.md) | feature | draft | — | 0 | — |
| 42 | [Icons and families for tab generators in the remote UI](42-icons-and-families-for-tab-generators-in-the-remote-ui.md) | feature | draft | — | 2 | — |
| 43 | [Controllable simulated audio feed over the API and MCP](43-controllable-simulated-audio-feed-over-the-api-and-mcp.md) | feature | draft | — | 8 (+1 impl.) | — |
| 48 | [Spectrum bar count and more control over the spectrum waves](48-spectrum-bar-count-and-more-control-over-the-spectrum-waves.md) | feature | draft | — | 6 | — |
| 49 | [Chromatic aberration: per-channel colour fringing](49-chromatic-aberration-per-channel-colour-fringing.md) | spike | draft | — | 3 | — |
| 50 | [Fit long quotes on screen: wrap or shrink](50-fit-long-quotes-on-screen-wrap-or-shrink.md) | feature | draft | — | 5 | — |

### Dependencies

```mermaid
flowchart RL
  n9["🟢 9 Cross-fade between simulation steps for smooth presentation"]
  n12["✏️ 12 Global animatable transform applied to the whole render"]
  n14["✏️ 14 Random saved tab preset action"]
  n15["✏️ 15 Regenerate action to reseed partly-random tab generators"]
  n16["✏️ 16 Per-type notification toggles"]
  n22["✏️ 22 Migrate to Jackson 3"]
  n23["✏️ 23 Migrate the remote server to Javalin 7"]
  n24["✏️ 24 Migrate tests to JUnit 6"]
  n25["✏️ 25 Move the remote-ui toolchain to its new major versions"]
  n30["✏️ 30 Save both morph slots in screen configs"]
  n33["✏️ 33 Choose the GPU and windowing platform, with native Wayland support"]
  n34["✏️ 34 Save animation stacks as named, reusable packages"]
  n39["🟢 39 A multi-slot tab mode that moves between tables in time with the music"]
  n40["✏️ 40 More pulse layers and a Blend mode"]
  n41["✏️ 41 Show a group's live status in its collapsed header"]
  n42["✏️ 42 Icons and families for tab generators in the remote UI"]
  n43["✏️ 43 Controllable simulated audio feed over the API and MCP"]
  n48["✏️ 48 Spectrum bar count and more control over the spectrum waves"]
  n49["✏️ 49 Chromatic aberration: per-channel colour fringing"]
  n50["✏️ 50 Fit long quotes on screen: wrap or shrink"]
  n1["✅ <s>1 Size the internal render buffer from the display at a chosen resolution</s>"]
  n8["✅ <s>8 Make the flame simulation independent of display frame rate</s>"]
  n3["✅ <s>3 Update all dependencies to their latest releases</s>"]
  n28["✅ <s>28 Morph between translation maps: two slots and an animatable Mix</s>"]
  n20["✅ <s>20 Named animation packages with their own dials</s>"]
  n38["✅ <s>38 A pulse layer on the translation table for music-driven flow</s>"]
  n9 --> n1
  n9 --> n8
  n22 --> n3
  n23 --> n3
  n24 --> n3
  n25 --> n3
  n30 --> n28
  n34 --> n20
  n39 --> n38
  n40 --> n38
  click n9 href "09-decouple-simulation-from-display-with-interpolated-presentat.md"
  click n12 href "12-global-animatable-transform-applied-to-the-whole-render.md"
  click n14 href "14-random-saved-tab-preset-action.md"
  click n15 href "15-regenerate-action-to-reseed-partly-random-tab-generators.md"
  click n16 href "16-per-type-notification-toggles.md"
  click n22 href "22-migrate-to-jackson-3.md"
  click n23 href "23-migrate-the-remote-server-to-javalin-7.md"
  click n24 href "24-migrate-tests-to-junit-6.md"
  click n25 href "25-move-the-remote-ui-toolchain-to-its-new-major-versions.md"
  click n30 href "30-save-both-morph-slots-in-screen-configs.md"
  click n33 href "33-choose-the-gpu-and-windowing-platform-with-native-wayland-su.md"
  click n34 href "34-save-animation-stacks-as-named-reusable-packages.md"
  click n39 href "39-a-multi-slot-tab-mode-that-moves-between-tables-in-time-with.md"
  click n40 href "40-more-pulse-layers-and-a-blend-mode.md"
  click n41 href "41-show-a-group-s-live-status-in-its-collapsed-header.md"
  click n42 href "42-icons-and-families-for-tab-generators-in-the-remote-ui.md"
  click n43 href "43-controllable-simulated-audio-feed-over-the-api-and-mcp.md"
  click n48 href "48-spectrum-bar-count-and-more-control-over-the-spectrum-waves.md"
  click n49 href "49-chromatic-aberration-per-channel-colour-fringing.md"
  click n50 href "50-fit-long-quotes-on-screen-wrap-or-shrink.md"
  click n1 href "01-cap-the-internal-render-resolution-at-high-window-sizes.md"
  click n8 href "08-make-the-flame-simulation-independent-of-display-frame-rate.md"
  click n3 href "03-update-all-dependencies-to-their-latest-releases.md"
  click n28 href "28-blend-between-two-translation-maps-over-time.md"
  click n20 href "20-named-animation-packages-with-their-own-dials.md"
  click n38 href "38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md"
```

### Themes

- **agent-control** — Driving and documenting the app programmatically: parameter-tree docs, MCP, live content · 1 open, 5 closed or deferred
- **audio** · 2 open, 3 closed or deferred
- **remote-ui** — Work mostly in the React remote UI (:remote-ui) · 3 open, 2 closed or deferred
- **render-core** — Fixes that land upstream in the render-core library, then get picked up here · 1 open, 5 closed or deferred
- **smoothness** — Frame pacing and render-loop performance: stalls, dropped frames, per-frame cost · 2 open, 9 closed or deferred
- **tab-generators** — Translation-table generators, presets and their regeneration · 6 open, 4 closed or deferred
- **transforms** — Affine/perspective transforms (TransformParams) and animating them · 2 open, 2 closed or deferred
- **upgrades** — Major-version dependency and toolchain migrations · 4 open, 1 closed or deferred

### Completed

| # | Initiative | Type | Updated |
|---|------------|------|---------|
| 1 | [Size the internal render buffer from the display at a chosen resolution](01-cap-the-internal-render-resolution-at-high-window-sizes.md) | perf | 2026-10-25 |
| 2 | [Bundle a pinned JDK 25 runtime with the app](02-bundle-a-pinned-jdk-25-runtime-with-the-app.md) | build | 2026-10-24 |
| 3 | [Update all dependencies to their latest releases](03-update-all-dependencies-to-their-latest-releases.md) | chore | 2026-10-24 |
| 4 | [Fix AudioReader busy-spin upstream in render-core](04-fix-audioreader-busy-spin-upstream-in-render-core.md) | bug | 2026-10-25 |
| 5 | [Stop render-core wave setters allocating and rebuilding every frame](05-stop-render-core-wave-setters-allocating-and-rebuilding-ever.md) | perf | 2026-10-25 |
| 6 | [Throttle tab regeneration driven by animation bindings](06-throttle-tab-regeneration-driven-by-animation-bindings.md) | bug | 2026-10-25 |
| 7 | [Upload video frames asynchronously via pixel buffer objects](07-upload-video-frames-asynchronously-via-pixel-buffer-objects.md) | perf | 2026-10-25 |
| 8 | [Make the flame simulation independent of display frame rate](08-make-the-flame-simulation-independent-of-display-frame-rate.md) | feature | 2026-10-25 |
| 10 | [Make primitive parameter values safe to read across threads](10-make-primitive-parameter-values-safe-to-read-across-threads.md) | bug | 2026-12-28 |
| 11 | [Bring CLAUDE.md up to date with the current codebase](11-bring-claude-md-up-to-date-with-the-current-codebase.md) | docs | 2026-10-24 |
| 13 | [Gradient-based palette designer](13-gradient-based-palette-designer.md) | feature | 2026-12-28 |
| 17 | [Browsable documentation of the parameter tree](17-browsable-documentation-of-the-parameter-tree.md) | feature | 2026-12-28 |
| 18 | [MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md) | feature | 2026-12-28 |
| 19 | [Live quotes from an external source](19-live-quotes-from-an-external-source.md) | feature | 2026-12-28 |
| 20 | [Named animation packages with their own dials](20-named-animation-packages-with-their-own-dials.md) | feature | 2026-10-25 |
| 21 | [Make TransformParams easy to animate](21-make-transformparams-easy-to-animate.md) | feature | 2026-10-25 |
| 26 | [Fix render-core's Agent-Docs manifest artifact name upstream](26-fix-render-core-s-agent-docs-manifest-artifact-name-upstream.md) | bug | 2026-10-25 |
| 27 | [Move the agent-docs Gradle plugin to 3.x](27-move-the-agent-docs-gradle-plugin-to-3-x.md) | chore | 2026-10-25 |
| 28 | [Morph between translation maps: two slots and an animatable Mix](28-blend-between-two-translation-maps-over-time.md) | feature | 2026-10-25 |
| 31 | [Make beat decay and spectrum peaks frame-rate independent](31-make-beat-decay-and-spectrum-peaks-frame-rate-independent.md) | bug | 2026-10-25 |
| 32 | [Find and remove the 100-400 ms presentation stalls](32-find-and-remove-the-100-400-ms-presentation-stalls.md) | spike | 2026-10-25 |
| 35 | [Render mode for images and video](35-render-mode-for-images-and-video.md) | feature | 2026-11-22 |
| 36 | [Remove the old beat-detection bands](36-remove-the-old-beat-detection-bands.md) | refactor | 2026-11-22 |
| 37 | [Music state in scripts: intensity, sections, drops and key](37-music-state-in-scripts-intensity-sections-drops-and-key.md) | feature | 2026-11-22 |
| 38 | [A pulse layer on the translation table for music-driven flow](38-a-pulse-layer-on-the-translation-table-for-music-driven-flow.md) | feature | 2026-12-26 |
| 44 | [Let agents see palettes, images and videos over MCP](44-let-agents-see-palettes-images-and-videos-over-mcp.md) | feature | 2026-12-28 |
| 45 | [Attribution on saved screen configs](45-attribution-on-saved-screen-configs.md) | feature | 2026-12-28 |
| 46 | [Agent guidance and interactive MCP use](46-agent-guidance-and-interactive-mcp-use.md) | feature | 2026-12-28 |
| 47 | [Quote transforms pivot on the quote's centre](47-quote-transforms-pivot-on-the-quote-s-centre.md) | bug | 2026-12-28 |

### Closed

- 29 [Breathing morph: two tab slots with an animatable mix](29-breathing-morph-two-tab-slots-with-an-animatable-mix.md) (superseded — superseded by 28 — Rolled into ct#28: the two tab slots and the animatable Mix are now ct#28's morph mechanism.)

<!-- brindley:generated:end -->
