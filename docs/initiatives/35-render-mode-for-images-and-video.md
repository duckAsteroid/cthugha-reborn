---
type: feature
status: done
updated: 2026-11-22
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md]
docs_impact:
  - CLAUDE.md
  - docs/RENDERING_PIPELINE.md
---
# Render mode for images and video

## Goal

Give images and video the same per-element choice of where they draw that waves and quotes already have: `RenderMode` (`params/RenderMode.java`) — `OVERLAY` (crisp RGBA screen overlay), `BUFFER` (baked into the palette-indexed buffer, so blur and translate act on it) or `BOTH`. Today each of them is fixed to one side:

- **Images** (`FlashPhase`) are buffer-only. Each image is converted once to luma in the R channel (`FlashPhase.toIndexedRGBA`) and baked into `renderTex` with `TextureBakeRenderer` on a single simulation step. After that, blur and translate fade it out.
- **Video** (`VideoPhase`) is overlay-only. It is composited in `screenRender` with its own Blend Mode and Color Mode. The class javadoc gives the reason: "video is real RGBA colour, not a palette index".

The aim is that video can feed the flame (for example, a video's motion smeared by the current tab), and an image can be shown as a crisp overlay.

UI chrome phases (notifications, the work spinner, the beat debug HUD, the QR code) stay overlay-only.

## Dependencies

_None._

## Decisions

- **Q1 Images as an overlay are a timed flash.** An image stays a one-shot event in every mode. In OVERLAY/BOTH it shows in its own colours, fully opaque for `Hold` seconds (default 0.5), then fades out over `Fade` seconds (default 1.0). A new pick restarts the timer. In BOTH it also stamps into the buffer once.
- **Q2 Luma remapped into an index range.** A stamped pixel's index is `mix(Index Low, Index High, luma)`. Video, images (including Flash White) and quotes each have their own `Index Low`/`Index High`, which default to the full range.
- **Q3 Video stamps into the buffer on every simulation step**, weighted by its `Alpha` (`index = mix(existing, video, Alpha)` under NORMAL). The newest-frame upload runs in `frameUpdate`, before the steps.
- **Q4.1 One shared Blend Mode** for the overlay and the buffer. Each mode uses the same GL blend state in both places, so in the buffer it acts on the index value (ADD saturates at the last entry; LIGHTEN/DARKEN are max/min of indices).
- **Q4.2 Color Mode, Invert and Vignette apply in the buffer too**, before the luma → index conversion.
- **Q5 The Images tab has one `Transform`** with Animations, shared by every image and Flash White, used by both the buffer stamp and the overlay. Quotes bake with the identity matrix.
- **Q6 Shared as much as possible.** `TextureBakeRenderer` is the single draw path for flash images, the video and baked quote text, into the buffer (`INDEX` output) or onto the screen (`RGBA` output): placement, colour shaping, index range and blend state. `RenderModeParameter` holds every element's mode (all five wave models, the quote, images, video) with the `inBuffer()`/`onScreen()` dispatch and the `bufferOnly`/`overlayOnly` visible-when hints.
- **Q7 Defaults leave every look unchanged.** Images `BUFFER`, video `OVERLAY`, quotes `OVERLAY` (now explicit), waves `BUFFER`; full index ranges; identity image transform. No `LegacyValues` migration: an older config leaves the new parameters at their current values, as for any added parameter.

### Implementation decisions

- `TextureBakeRenderer` also draws the RGBA overlays (video, image flashes), so the overlay and the buffer share one shader, not just its colour-shaping code. `VideoPhase`'s own shader is gone; `BlendMode` and `ColorMode` are top-level enums in `display/`, with `BlendMode.applyGlState()`/`resetGlState()`.
- Image flashes upload real RGBA (keeping the PNG's alpha) instead of luma-in-red; the shader computes luma. No shipped image has transparency, so buffer flashes look the same.
- `FlashPhase` and `VideoPhase` compute their transform matrix once per frame in `frameUpdate`, so animations advance in real time however many passes draw, and a buffer flash lands wherever they are at that moment.
- The hold/fade curve is `FlashTimer` (no GL), unit tested.
- The shared mode helper is a parameter subclass (`RenderModeParameter extends EnumParameter<RenderMode>`) plus `RenderMode.inBuffer()`/`onScreen()`; the index dials are `IndexRange`. Parameter names are unchanged (`mode` on waves, `Mode` on the quote), so saved configs still load.

## Open questions

_None._

## Acceptance criteria

- The Images tab and the Videos tab each have a `Mode` (`OVERLAY` / `BUFFER` / `BOTH`). With the defaults (images `BUFFER`, video `OVERLAY`), the output looks the same as before.
- An image in `OVERLAY` or `BOTH` shows as a crisp RGBA overlay for `Hold` seconds, then fades out over `Fade` seconds. A new pick, from the selector, Random, Flash White or a trigger, restarts the timer.
- Video in `BUFFER` or `BOTH` stamps into the indexed buffer on every simulation step. It uses the shared Blend Mode and Alpha, after Color Mode, Invert and Vignette, and is then moved and faded by translate and blur like the rest of the flame.
- Video, images (including Flash White) and quotes each have `Index Low`/`Index High`, mapping luma 0–1 onto that range of palette entries. The default full range reproduces today's indices.
- The Images tab has a `Transform` with Animations that places the flash in both the buffer and the overlay. The default reproduces today's full-screen stretch.
- Every buffer stamp goes through one shared bake renderer (range, transform, blend state, optional colour shaping). Video's overlay uses the same colour-shaping code.
- Quotes, images, video and all five wave models get their `Mode` parameter, its visible-when hints and the indexed/screen dispatch from one shared helper.
- Saving and loading a screen config round-trips the new parameters.
- Unit tests cover the index remap, the hold/fade timing and the mode dispatch.

## Appendix: Rejected alternatives

- **Overlay images as a persistent layer** (or a "forever" Hold), like video: the picker would mean "flash" in one mode and "show" in another, and beat-triggered flashes would hard-swap the image.
- **Nearest-palette-colour conversion** for video: 54 of the 73 shipped palettes aren't brightness ramps, so neighbouring video colours would land on far-apart indices and blur would average them into unrelated colours.
- **Stamping video only when a new frame arrives**: strobes between crisp and smeared at a rate set by the video's fps and the Speed setting; an opaque stamp every step shows raw video with no smear.
- **A separate `Buffer Blend` dial**: only needed for BOTH with a different blend in each place; it can be added later without breaking saved configs. Keeping Blend Mode overlay-only would lose LIGHTEN, where dark video leaves the flame alone.
- **A "keep aspect" toggle** for images: Stretch X/Y can compensate by hand.
- **Per-phase mode handling**: each phase writing its own switch and visible-when hints, as before.
