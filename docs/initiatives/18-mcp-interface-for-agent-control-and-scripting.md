---
type: feature
status: draft
updated: 2026-12-28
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
- **Q1** Use the official MCP Java SDK: `mcp-core` with `mcp-json-jackson2` (keeps Jackson 2, so this does not depend on ct#22), its servlet Streamable HTTP transport mounted in Javalin's Jetty, with the bearer-token check applied to that servlet as `RemoteServer.authFilter` applies it to the REST routes. The SDK is built against Jakarta Servlet 6.1 while Javalin 6 runs Jetty 11 (Servlet 5.0), so the first implementation step proves the transport works there behind the auth. If it does not, fall back to a hand-written stateless `POST /mcp` JSON-RPC endpoint on Javalin (`initialize`, `tools/list`, `tools/call`, `ping`; `GET /mcp` answers 405) rather than taking ct#23 (Javalin 7) as a dependency. Either way the tools are plain request/response, so the tool layer does not depend on which transport is used.

## Dependencies

_None._

## Related

- [17 Browsable documentation of the parameter tree](17-browsable-documentation-of-the-parameter-tree.md)

## Open questions

- **Q2** What shape is the tool surface: a few generic tools addressed by parameter path (read tree/subtree, set value, invoke action, create/edit/delete animation and trigger bindings), or one generated tool per action/parameter?
- **Q3** Where is the endpoint served and when is it on: the same port and interface as `RemoteServer` at a fixed path (e.g. `/mcp`), and does `--no-remote` also turn MCP off or is there a separate switch?
- **Q4** How does an agent get the bearer token, given `TokenStore` rotates it and today it is only shown in the QR overlay (or fixed with `--remote-token=`)?
- **Q5** What does the screenshot tool return: image size (fixed, or agent-chosen up to a cap), format (PNG or JPEG), and is a short burst of frames in scope for the first version?
- **Q6** How much does the event log keep (a ring of N entries, or the last M seconds), and how does an agent read only what's new since its last call?
- **Q7** Are ct#17 (parameter-tree documentation) and ct#19 (live quotes) in scope here as MCP tools, or separate initiatives that ct#18 depends on or leaves for later?

## Acceptance criteria

_What must be true when this is done._
