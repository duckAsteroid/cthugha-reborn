# Overview
> What Cthugha is, what one frame does, and where each part lives in the tree. Read this first.

Cthugha Reborn is a music visualiser: a Java port of Cthugha, a 1990s DOS program. It listens to
the audio playing on this machine and turns it into flowing, flame-like images on a screen that a
person is watching. You control it; you cannot hear the music, but `audio_state` and `events` tell
you what it is doing, and `screenshot` shows you the result.

## The picture is a field of palette indices

The image is not stored as colours. Every pixel holds a *palette index*: a position from 0 to the
end of the active palette (usually 256 entries). Only at the very end is each index looked up in
the palette to get a colour. So:

- Changing the palette (`Render/Palette/Map`) recolours everything at once without changing any shape.
- Index 0 is the background. Everything fades towards it.
- Elements drawn into the picture (waves, flashes, baked text) write an index, not a colour.

## One step of the simulation

The picture is a feedback loop. Many times a second (`Render/Speed` steps per second, default 60):

1. **Translate**: every pixel moves to a new place given by the *translation table* (the Tab tab),
   e.g. a spiral, a ripple, a zoom. This is what makes the picture flow.
2. **Draw**: waves, flashes, video and text set to BUFFER (or BOTH) are drawn into the picture as
   indices, on top of what moved.
3. **Blur and fade**: the picture is blurred (`Render/Blur/Kernel Size`) and every index is
   multiplied by `Render/Blur/Softening`, a little under 1, so it sinks towards 0.

The next step starts from the result. A wave drawn once is carried by the table, spreads out and
fades: that trail is the flame. The guide's `flame` topic explains how to shape it.

Once per displayed frame, the picture is coloured through the palette, then anything set to
OVERLAY (or BOTH) is drawn on top crisply, in its own colours, outside the feedback loop.

## Where things live

Paths are what every tool takes. `describe` lists every path with its range, default and meaning.

- `Wave`: the audio-reactive waves (oscilloscope, spectrum and clock shapes). Add with `Wave/New Type` then `Wave/New Wave`.
- `Audio`: the capture device and the beat tracker.
- `Tab`: the translation table, its morphing, and the pulse layer (topic `flame`).
- `Render`: the palette (`Render/Palette/Map`), blur and fade (`Render/Blur/Softening`) and the simulation speed (`Render/Speed`).
- `Images`: image flashes. `Videos`: a looping video. `Quotes`: text.
- `Configs`: saved looks, with notes saying what they are and who made them.
- `Feedback`: the person's verdicts and messages to you, and their `Feedback/Preferences`.
- `General`: app settings and the master switch for animations and triggers.

## Before you change anything

1. Read `Feedback/Preferences` (`get_params`): the person's taste, kept across sessions.
2. Look: `screenshot`, then `audio_state`.
3. Change one or two things at a time, and look again. Tell the person what you changed.

Other topics: `flame`, `colour`, `elements`, `motion`, `looks`, and the workflows `controller`,
`build_look`, `curate_configs`, `vj`.
