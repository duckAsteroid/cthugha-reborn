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
- **Q2** A small fixed set of generic tools addressed by parameter path, not one generated tool per node (the tree has ~500 entries and changes as waves and animations are added). Tree tools: `describe` (the ct#17 `ParamReference`, optionally one subtree, optionally with live state), `get_params`, `set_value(path, value)`, `run_action(path)`, `set_animation(path, script)` / `remove_animation(path)`, and `add_trigger` / `edit_trigger` / `remove_trigger`; observation tools: `screenshot`, `audio_state`, `events`. Runtime subtrees are created by following the reference's templates (e.g. `set_value("Wave/New Type", 2)` then `run_action("Wave/New Wave")`). The logic in `RemoteServer`'s `PATCH`/`POST`/`DELETE /api/v1/params/*` handlers moves into a shared class used by both REST and MCP, so the two behave identically (same validation, same errors, e.g. 400 for animating a `withNoAnimate()` parameter).
- **Q3** MCP is served by `RemoteServer`'s own Javalin server, on the same port and interface, at `/mcp`, behind the same `authFilter` as the REST routes. Three independent switches, each settable in `cthugha.ini`'s `[remote]` section and overridable on the command line (`RemoteConfig.parse`, as the other remote settings are):
    - `enabled = false` / `--no-remote` — no server at all (unchanged).
    - `mcp = false` / `--no-mcp` — no `/mcp` endpoint; the REST API and UI are unaffected. Default on.
    - `ui = false` / `--no-remote-ui` — the `remote-ui` bundle is not served (neither the phone UI nor the desktop Library Manager load; today `RemoteServer` adds it unconditionally) and the QR overlay is not shown on startup or token rotation; the REST API (`/api/v1/*`) and SSE stay up. Default on.
  
    E.g. a headless agent-only run is `--no-remote-ui`: MCP and the API, no QR on screen.
- **Q4** An agent uses a fixed token, configured with the existing `[remote] token = …` / `--remote-token=` (`RemoteConfig.fixedToken`, `TokenStore`'s fixed-token constructor), with the same value in the agent's MCP client config. No new token-delivery mechanism (no token file). With a random token the agent has no way to learn it except the QR overlay or the log; the docs say to set a fixed token for agent use. Logging of the remote URL is unchanged.
- **Q5** `screenshot` captures the displayed frame (the default framebuffer after the screen pass, overlays included) through the asynchronous path decided above: a GPU blit into a small FBO, `glReadPixels` into a pixel-pack buffer object with a fence, mapped on a later frame once the fence has signalled. The pixels stay in memory — nothing is written to disk — and are encoded off the GL thread and returned inline as MCP `ImageContent` (base64 data plus MIME type).
    - **Size**: agent-chosen long edge via `size`, default 512 px, capped at 1024 (a 16:9 frame at 512 is 512×288); the downscale happens in the blit.
    - **Format**: JPEG (quality ~85) by default, `format: "png"` on request.
    - **Pairing**: each capture also returns its capture time (seconds since start, the same clock as the event log) and the `audio_state` snapshot from that frame, e.g. `t: 12.61`, `{bpm: 124, beatPhase: 0.3, kick: 0.0, section: "groove", intensity: 0.72, …}`.
    - **Burst**: not in the first version (one PBO and fence per capture); an agent can call `screenshot` repeatedly. A burst is left for a later initiative.
- **Q6** An in-memory ring of the last 1,000 entries (lost on restart), each with a monotonic sequence number and a time on the same clock as `screenshot`'s `t`. Logged:
    - music events, when `MusicClock` releases their one-tick flag (the moment scripts see them), not when render-core queues them;
    - trigger firings — binding, target, applied value or action, result, and the reason when the target didn't resolve;
    - binding errors, only when one appears or clears (not every tick);
    - parameter changes made through MCP or REST (set value, run action, animation and trigger create/edit/delete).
  
    Read with `events(since?: seq, limit?: 200)`: returns the entries after `since`, `next` (the cursor for the following call) and `missed` (how many entries after `since` the ring overwrote before they were read); with no `since`, the newest `limit` entries. E.g. `events(since: 412)` → `{next: 415, missed: 0, events: [{seq: 413, t: 14.20, kind: "music", type: "drop"}, {seq: 414, t: 14.21, kind: "trigger", binding: "Trigger 2", target: "Images/Flash White", result: "ran"}, …]}`.
- **Q7** Neither needs MCP-specific tools. ct#17 (done) provides the model `describe` returns. ct#19 (live quotes) is its own initiative, implemented separately: whatever it adds to the parameter tree is reachable through the generic `set_value` / `run_action` tools and documented by `describe`, so ct#18 adds nothing for quotes.

## Dependencies

_None._

## Related

- [17 Browsable documentation of the parameter tree](17-browsable-documentation-of-the-parameter-tree.md)

## Open questions

_None._

## Acceptance criteria

_What must be true when this is done._
