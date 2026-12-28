# Colour
> Palettes as index ramps, the background at index 0, and how elements pick their colour.

## A palette is a ramp

A palette (`Render/Palette/Map`) is a list of colours, usually 256. Every pixel's value picks one.
Index 0 is the background colour. Fresh drawing usually uses a high index, and as the flame fades
(topic `flame`) each pixel walks down the palette towards 0. So a palette, read from its top end
to 0, is the colour life of a trail: one running white → yellow → red → black looks like fire;
one running white → cyan → deep blue → black looks like ice.

Palettes vary a lot. Some are smooth ramps; some are bands of unrelated colours (stripes and
contours appear as trails fade through them); some have a long dark low end (mostly dark, with
colour only where things were just drawn); some are bright almost to 0 (the screen stays full of
colour).

## Looking before choosing

- `palette_colours(path: "Render/Palette/Map", option: n)` gives sampled index → colour pairs. Read
  the low end (the background and the tail of every trail) and the top end (fresh drawing).
- `contact_sheet(path: "Render/Palette/Map")` shows the palettes as strips, numbered as `set_value`
  takes them; `preview` shows one.

Changing the palette recolours everything instantly and changes no shape, so it is the cheapest
big change you can make, and the most reversible.

## How elements pick their colour

- A wave drawn into the buffer writes its `index` (0 to 1, a fraction of the palette; default 1,
  the top entry), e.g. `Wave/Oscilloscope 1/index`. Lower values draw in colours further down the
  ramp; two waves with different indices draw in different colours from the same palette.
- A wave drawn as an OVERLAY uses its own `color` instead, e.g. `Wave/Oscilloscope 1/color/R`,
  unaffected by the palette.
- Images, video and baked quotes stamped into the buffer map black to `Index Low` and white to
  `Index High` (e.g. `Images/Index Low`, `Images/Index High`), so the picture's light and dark
  parts take colours from that stretch of the palette. Narrow the range to tint everything one
  colour; swap Low and High to invert it.

## Darker and brighter

- Darker: a palette with a long dark low end; lower `Render/Blur/Softening` (trails shorter, more
  background); lower wave indices; fewer elements in the buffer.
- Brighter: a palette that stays bright far down; higher Softening; more drawing in the buffer.
