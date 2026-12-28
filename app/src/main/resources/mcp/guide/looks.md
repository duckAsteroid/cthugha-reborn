# Looks
> What to change when the person says "too busy", "darker", "more of that", and how to read a screenshot.

Change one or two things, say what you changed and what to expect, then look. If a change didn't
do what you expected, undo it before trying something else.

## Reading a screenshot

- Mostly background colour: trails too short (Softening low), little drawn, or a palette with a
  long dark low end.
- A uniform wash with no structure: trails too long (Softening near 1), too much in the buffer, or
  a large blur kernel.
- Fine noise everywhere: a chaotic table, a small kernel, a high Speed.
- Static: weak table or NoDistortion; low Speed; silence (`audio_state` shows silent).

## Feedback, and what usually causes it

- **Too busy / calmer**: lower `Render/Speed`; a gentler table; fewer waves; lower Pulse Amount;
  remove a trigger that fires often; slower animation packages.
- **Busier / more energy**: raise Speed; a stronger table; add a wave; animate
  `Tab/Translate Source/Pulse/Amount` on the beat; triggers on `kick()`.
- **Darker**: a palette with a long dark low end; lower `Render/Blur/Softening`; lower wave
  indices; less in the buffer.
- **Brighter**: a palette bright far down its ramp; higher Softening; more in the buffer.
- **Softer / smoother**: larger `Render/Blur/Kernel Size`; higher Softening; gentler table.
- **Sharper / crisper**: smaller kernel; switch an element to OVERLAY or BOTH.
- **Too repetitive**: morph to another table; animate `Tab/Translate Source/Morph/Mix`; change palette.
- **More of that / less of that**: repeat or reverse your last change, by a similar step.
- **Not this**: go back to what they liked last, then try a different direction.
- **Love it**: keep it; offer to save it to `Configs` with notes on why (topic `curate_configs`).

## Steps that are easy to see

Small changes can be invisible. Useful step sizes: Speed ±15; Softening ±0.01 near 0.99 (it is
very sensitive there); Kernel Size ±6; Zoom ×1.25; a different palette or table is always visible.
