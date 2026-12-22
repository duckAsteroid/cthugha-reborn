---
type: feature
status: draft
updated: 2026-12-10
tags: [agent-control]
---
# MCP interface for agent control and scripting

## Goal

Expose the parameter tree and actions over MCP so an agent can control and script the configuration, building on the existing REST API in RemoteServer. From ideas.md #9.

The agent should also be able to observe what it is controlling, so it can check that its bindings do what it meant:

- **See the visualisation** — capture the rendered GL output (the next displayed frame, likely downscaled, possibly a short burst for motion) and return it inline as an image. Builds on the existing capture path (`CthughaWindow.captureNextFrame()`), which today only writes a PNG file via render-core's `ScreenshotWriter`.
- **See the audio analysis** — a snapshot of current values: `BeatClock` (BPM, confidence, beat phase, kick) and `MusicClock.state()` (intensity, bass, key, section, …).
- **See what happened** — a timestamped event log the agent reads after the fact (MCP is request/response, so it cannot watch a live stream): music events drained by `MusicClock`, trigger firings (and why one failed), and continuous-binding errors. Nothing records these today; `MusicClock` keeps only the last event and when each type last happened, and triggers only a `status` string.

Pairing a screenshot with the audio snapshot from the same frame lets the agent connect cause and effect (e.g. the drop fired at 12.4 s, then this is the frame 200 ms later).

## Decisions

- "Seeing the UX" means the rendered visualisation only. The phone remote UI (`:remote-ui`) is for people, not agents, and is out of scope.
- The MCP server runs inside the app (in the JVM alongside `RemoteServer`'s Javalin server, over the MCP HTTP transport), not as a separate bridge process over the REST API. Screenshots, audio state and the event log all depend on app internals (the GL thread, `BeatClock`, `MusicClock`, binding firings), so a bridge would need nearly as many app changes plus an extra component to package.
- The agent authenticates with the same bearer token as the phone remote (`TokenStore`), not a separate agent token.
- A screen capture for the agent must not make the GL thread lag (no dropped or late frames). render-core's screenshot path (`GLWindow.captureNextFrame()` → `readFramebuffer()`) does not meet this: it calls `glReadPixels` into client memory, which blocks until the GPU has finished the frame, and then converts the full-resolution pixels to a `BufferedImage` on the GL thread; only the PNG encoding and writing run on another thread. The capture therefore has to be asynchronous, as render-core's video recording path already is (PBO `glReadPixels`, read back a frame later):
  - downscale on the GPU first (blit the frame into a small FBO), so only an agent-sized image is read back;
  - read it back into a pixel-pack buffer object and fence it, mapping it on a later frame once the fence has signalled, never waiting on it;
  - convert and encode the image (and answer the MCP request) off the GL thread.

  The GL thread's work per capture is then a blit, an async read and a fence check.

## Dependencies

_None._

## Related

- [17 Browsable documentation of the parameter tree](17-browsable-documentation-of-the-parameter-tree.md)

## Open questions

_None._

## Acceptance criteria

_What must be true when this is done._
