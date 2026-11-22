---
type: feature
status: designed
updated: 2026-11-22
docs: [CLAUDE.md, docs/RENDERING_PIPELINE.md]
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

- **Q1** A timed flash. In OVERLAY, an image is still a one-shot event: it gets two new dials in the Images tab, `Hold` and `Fade`, both in seconds. A new pick restarts the timer. No "forever" value and no persistent image layer, so a trigger such as "on each kick, flash a random image" behaves the same in every mode. In BOTH, the image stamps into the buffer once and also shows as the timed overlay.
- **Q2** Luma, remapped into an index range. A pixel's index is `mix(Index Low, Index High, luma)`. Video, images (including Flash White) and quotes each get their own `Index Low`/`Index High` dials, which default to the full range (first to last entry), so existing looks are unchanged. The remap lives in `TextureBakeRenderer` (two uniforms), which all three already bake through. Nearest-palette-colour was rejected: 54 of the 73 shipped palettes aren't brightness ramps, so neighbouring video colours would land on far-apart indices and blur would average them into unrelated colours.
- **Q3** On every simulation step, weighted by the video's existing `Alpha`: `index = mix(existing, video, Alpha)`. The flame keeps running under the video, and the video keeps bleeding in. It behaves the same whatever the video's frame rate, and a paused video acts as a constant source. Alpha 1.0 overwrites the buffer completely. Rejected: stamping only when a new frame arrives, which strobes between crisp and smeared at a rate set by the video fps and the Speed setting. Implementation note: the newest-frame upload (`UploadRing.uploadNewest`, currently in `screenRender`) moves to `frameUpdate`, so the steps see the newest frame.
- **Q4.1** One shared Blend Mode for both the overlay and the buffer. Each of the six modes uses the same GL blend state on the R16 buffer that `VideoPhase.applyBlendMode` uses on RGB, so it acts on the index value. NORMAL is the Alpha mix from Q3. ADD adds and saturates at the last entry. LIGHTEN/DARKEN are max/min of indices, with the Alpha fade worked into the shader output the same way the overlay does it. MULTIPLY/SCREEN are their index-space equivalents. The buffer bake sets its blend state explicitly, because `TextureBakeRenderer` sets none of its own. Rejected for now: a separate `Buffer Blend` dial, which would be needed only for BOTH mode with a different blend in each place; it can be added later without breaking saved configs. Also rejected: keeping Blend Mode overlay-only, which would lose LIGHTEN, where dark video leaves the flame alone and bright video burns in.
- **Q4.2** All three apply in the buffer. The buffer path reuses the video shader's colour shaping (Color Mode, then Invert, then Vignette; `VideoPhase` FRAG), and then computes `index = mix(Index Low, Index High, luma(shaped))`. COLOR and GRAYSCALE give the same result in the buffer. BLACK_WHITE stamps a two-entry stencil (Low/High). Invert swaps which end of the range is dark. Vignette fades the edges toward `Index Low`, so with LIGHTEN or ADD a full-screen video melts into the flame instead of stamping a hard-edged rectangle.
- **Q5** Yes: one `Transform` (`TransformParams`, with its Animations) on the Images tab, shared by every image and Flash White. It applies to the buffer stamp, sampled once when the stamp happens (with animations running, each flash lands at a different angle or position), and to the overlay flash on every frame of its Hold + Fade. `TextureBakeRenderer` gets a `uTransform` uniform in its vertex shader. Quotes pass the identity matrix, because they place their text when drawing it offscreen. The Transform's defaults reproduce today's full-screen stretch. Outside the transformed quad the buffer is untouched. Not included: a "keep aspect" toggle (Stretch X/Y can compensate by hand).
- **Q6** Share as much as possible and make it generic. (1) One bake path: `TextureBakeRenderer` grows into the single RGBA → buffer stamp used by quotes, images and video. It carries the Index Low/High remap (Q2), the `uTransform` (Q5), explicit per-Blend-Mode GL state with the Alpha fade (Q4.1), and an optional colour-shaping stage (Color Mode, Invert, Vignette; Q4.2) that moves out of `VideoPhase`'s FRAG, so the overlay and the buffer share one shaping implementation. (2) One mode helper: the `Mode` (`RenderMode`) parameter, its default, the `withVisibleWhen` hints on buffer-only and overlay-only dials, and the "stamp in `indexedRender` when BUFFER/BOTH, draw in `screenRender` when OVERLAY/BOTH" dispatch live in shared code. Quotes, images, video and the wave models all use it, instead of each writing its own switch (`QuotePhase.java:133,164`; `OscilloscopeModel.java:24,57-59` and the other wave models). Its exact shape (a base class, a composed node, or a helper) is left to the implementer.
- **Q7** Defaults chosen so nothing looks different until changed. Images: Mode `BUFFER`, `Hold` 0.5 s, `Fade` 1.0 s, Index Low/High = full range, Transform = identity. Video: Mode `OVERLAY`, Index Low/High = full range. Quotes: Mode `OVERLAY` (unchanged, now an explicit default), Index Low/High = full range. Waves: `BUFFER` (unchanged). No `LegacyValues` migration: a config saved before this change has no keys for the new parameters, so loading it leaves them at their current values (`ScreenConfigParams.applyValues`), the same as for any parameter added later.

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
