---
type: feature
status: done
updated: 2026-12-28
tags: [agent-control]
docs_impact:
  - docs/REMOTE_CONTROL.md
  - CLAUDE.md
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
- The MCP server runs inside the app, served by `RemoteServer`'s Javalin server on the same port and interface at `/mcp`, rather than as a separate bridge over the REST API. Screenshots, audio state and the event log all depend on app internals (the GL thread, `BeatClock`, `MusicClock`, binding firings).
- **Q1** It uses the official MCP Java SDK, `mcp-core` with `mcp-json-jackson2` (Jackson 2, so no dependency on ct#22). Its servlet transport runs in Javalin 6's Jetty 11 as its own servlet beside Javalin's `/*` servlet, and the transport is proved by `McpEndpointTest` over real HTTP.
- **Q2** A small fixed set of generic tools addressed by parameter path, not one tool per node (the tree has ~500 entries and changes as waves and animations are added). Tree tools: `describe` (the ct#17 `ParamReference`, optionally one subtree, optionally live), `get_params`, `set_value`, `run_action`, `set_animation`, `remove_animation`, `add_trigger`, `edit_trigger`, `remove_trigger`. Observation tools: `screenshot`, `audio_state`, `events`. Runtime subtrees are created by following the reference's templates (e.g. `set_value("Wave/New Type", 2)` then `run_action("Wave/New Wave")`). The logic of `RemoteServer`'s `PATCH`/`POST`/`DELETE /api/v1/params/*` handlers lives in `ParamOperations`, used by both REST and MCP, so the two give the same validation and error codes.
- **Q3** Three independent switches, each in `cthugha.ini`'s `[remote]` section and overridable on the command line:
    - `enabled = false` / `--no-remote`: no server at all.
    - `mcp = false` / `--no-mcp`: no `/mcp`; the REST API and UI are unaffected. Default on.
    - `ui = false` / `--no-remote-ui`: the `remote-ui` bundle is not served (neither the phone UI nor the Library Manager) and no QR overlay is shown; the REST API, SSE and `/mcp` stay up. Default on. E.g. a headless agent-only run is `--no-remote-ui`.
- **Q4** The agent authenticates with the same bearer token as the phone remote (`TokenStore`), configured as a fixed token with `[remote] token = …` / `--remote-token=`, with the same value in the agent's MCP client config. There is no new token-delivery mechanism, and the docs say to set a fixed token for agent use.
- A screen capture for the agent must not make the GL thread lag. render-core's screenshot path (`GLWindow.captureNextFrame()`) blocks on `glReadPixels` into client memory and converts the full frame on the GL thread, so the capture is asynchronous instead.
- **Q5** `screenshot` captures the displayed frame (the default framebuffer after the screen pass, overlays included). `FrameGrabber` blits it, scaled, into a small renderbuffer, starts `glReadPixels` into a pixel-pack buffer and places a fence, then checks the fence on later frames with a zero timeout and maps the buffer once it has signalled. Nothing is written to disk; the image is built and encoded off the GL thread and returned inline as MCP image content.
    - **Size**: long edge `size`, default 512 px, at most 1024, never larger than the window (16:9 at 512 is 512×288).
    - **Format**: JPEG (quality 0.85) by default, `format: "png"` on request.
    - **Pairing**: each capture also returns its time `t` (seconds on the event log's clock) and the `audio_state` read on the frame it was taken.
    - **Burst**: not in this version; an agent calls `screenshot` repeatedly.
- **Q6** `EventLog` is an in-memory ring of the last 1,000 entries (lost on restart), each with a monotonic sequence number and a time on the same clock as `screenshot`'s `t`. It logs:
    - music events, when `MusicClock` raises their one-tick flag (the moment scripts see them);
    - trigger firings: binding, target, applied value or action, result, and the reason when it failed;
    - binding errors, only when one appears, changes or clears;
    - successful REST and MCP changes (set value, run action, randomise, animation and trigger create/edit/delete), tagged with their source.

  `events(since?, limit? = 200)` returns the entries after `since`, `next` (the cursor for the following call) and `missed` (entries after `since` the ring overwrote before they were read); with no `since`, the newest `limit` entries.
- **Q7** Neither ct#17 nor ct#19 needs MCP-specific tools: `describe` returns ct#17's model, and ct#19's `Quotes/Custom` nodes are reached through `set_value` / `run_action`.

### Implementation decisions

- The transport is the SDK's stateless Streamable HTTP servlet (`HttpServletStatelessServerTransport`): every tool is request/response, so sessions and server-sent notifications aren't needed. `GET /mcp` answers 405.
- `/mcp` checks the token in its own servlet wrapper (`Authorization: Bearer` only), since Javalin's `before` filter only covers Javalin's servlet. It doesn't fire `onFirstAuth`, so an agent connecting doesn't hide the QR code before a phone has scanned it.
- A tool failure sets `isError` and answers `{"error": code, "status": httpStatus}` with the REST API's error code.
- `set_animation` creates the animation or edits the one already on the path. `set_value` turns a JSON boolean into `1`/`0`; `add_trigger` answers the new trigger's name.
- One capture is in flight at a time and later requests queue. A multisampled default framebuffer is resolved at full size before the scaling blit. A capture not finished within 5 s answers `capture_timeout` (e.g. a minimised window that isn't rendering).
- The event log's clock is seconds since the app started.

## Dependencies

_None._

## Related

- [17 Browsable documentation of the parameter tree](17-browsable-documentation-of-the-parameter-tree.md)

## Appendix: Rejected alternatives

- **A separate bridge process over the REST API.** Screenshots, audio state and the event log need app internals, so a bridge would need nearly as many app changes plus an extra component to package.
- **A separate agent token or token file.** The phone's token, fixed for agent use, is enough, and a token file adds a delivery mechanism to secure.
- **render-core's existing screenshot path** (`GLWindow.captureNextFrame()` → `readFramebuffer()`). It blocks the GL thread on `glReadPixels` into client memory and converts the full-resolution frame there.
- **A hand-written `POST /mcp` JSON-RPC endpoint on Javalin, or moving to Javalin 7 (ct#23).** These were the fallbacks if the SDK's servlet transport didn't work on Jetty 11. It does, so neither was needed.
- **One generated tool per parameter node.** The tree has ~500 entries and changes at runtime.
- **A screenshot burst.** Left for a later initiative; repeated `screenshot` calls cover it for now.

## Open questions

_None._

## Acceptance criteria

- [x] `/mcp` is served by `RemoteServer`'s Javalin server through the MCP Java SDK's servlet transport; a request without the bearer token gets 401, and `initialize`, `tools/list` and `tools/call` work with it (covered by a test).
- [x] `[remote] mcp` / `--no-mcp` turns off only `/mcp`; `[remote] ui` / `--no-remote-ui` stops serving the `remote-ui` bundle and showing the QR overlay while the REST API and SSE stay up.
- [x] The tree tools (`describe`, `get_params`, `set_value`, `run_action`, `set_animation`, `remove_animation`, `add_trigger`, `edit_trigger`, `remove_trigger`) share their logic with the REST handlers, so the two give the same validation and errors (covered by tests).
- [x] `screenshot` returns the displayed frame as inline JPEG (default) or PNG at the requested long edge (default 512, max 1024), with its capture time and the `audio_state` from that frame; the GL thread only blits, starts an async read into a PBO and polls a fence, never waiting on it.
- [x] `audio_state` returns the `BeatClock` and `MusicClock` values.
- [x] `events` reads a 1,000-entry in-memory ring of music events, trigger firings, binding error appear/clear and REST/MCP parameter changes, with `since`/`limit`, `next` and `missed` (covered by a test).
- [x] `docs/REMOTE_CONTROL.md` and `CLAUDE.md` describe the MCP interface, its switches and setting a fixed token for agents.
- [x] `./gradlew test` passes.
