# Elements
> Waves, image flashes, video and quotes, and what OVERLAY, BUFFER and BOTH look like.

## Render modes

Every element has a mode (`mode` on a wave, `Images/Mode`, `Quotes/Mode`, `Videos/Playback/Mode`):

- **BUFFER**: drawn into the picture as palette indices, then carried by the table, blurred and
  faded with everything else. It becomes part of the flame and takes the palette's colours.
- **OVERLAY**: drawn on top, crisp, in its own colours, outside the feedback loop. It doesn't
  leave trails and doesn't change with the palette.
- **BOTH**: both at once: a crisp element with a flame growing from it.

BUFFER is what makes Cthugha look like Cthugha; OVERLAY is for things that should stay legible.

## Waves

`Wave` holds any number of waves, drawn in list order (later on top). Add one by setting
`Wave/New Type` to a type's index, then running `Wave/New Wave`; it appears named after its type,
e.g. "Spectrum 1". Each has `Delete`. Types:

- Oscilloscope: the waveform as a line (`amplitude`, `lineWidth`, `ellipse`).
- Radial wave: the waveform bent round a circle.
- Spectrum: frequency bars.
- Radial spectrum: frequency bars round a circle.
- Radial clock: a ring of ticks, one per frequency bin.

Every wave has a `Transform` (topic `motion`), e.g. `Wave/Oscilloscope 1/Transform/Zoom`, and an
`index` or `color` (topic `colour`). More waves in the buffer means more fuel for the flame and a
busier picture; one or two is usually plenty.

## Image flashes

`Images/Image` flashes an image when selected; `Images/Random` flashes a random one;
`Images/Flash White` flashes white. In BUFFER mode a flash is stamped once and the flame carries
it away; as an OVERLAY it holds for `Images/Hold` seconds then fades over `Images/Fade`. Placed by
`Images/Transform`. Flashes are events: fire them from triggers (topic `motion`), e.g. on a drop.
Browse with `contact_sheet(path: "Images/Image", group: …)`.

## Video

`Videos/Video` picks a looping video; `Videos/Playback/Alpha` sets its opacity,
`Videos/Playback/Mode` how it is drawn (OVERLAY by default), and `Videos/Playback/Speed` its
playback rate. In BUFFER mode it is stamped into the flame on every step, which is very strong:
lower Alpha a lot. Browse with `contact_sheet(path: "Videos/Video")`; `preview` shows a strip of
frames per chapter.

## Quotes

`Quotes/Quote` shows a quote from the library for `Quotes/Duration` seconds; `Quotes/Custom/Text`,
`Quotes/Custom/Author` and `Quotes/Custom/Show` show your own words. OVERLAY by default; BUFFER
melts the text into the flame. The quote is centred on screen and `Quotes/Transform` turns and
scales it about its centre, in the same screen units as any element; `Quotes/Pivot On` picks
BLOCK (quote and attribution together, the default) or QUOTE (the quote line alone). A long
quote is one line and may run off the edges at Zoom 1: lower `Quotes/Transform/Zoom` to fit it.
