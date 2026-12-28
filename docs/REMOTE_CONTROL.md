# Remote Control Design Specification

## Overview

The remote control feature allows a phone or tablet on the same local network to control Cthugha's runtime parameters via a browser-based UI. A lightweight embedded HTTP server exposes the parameter tree as a REST API; a React single-page application (served from the same server) provides the UI. The same server answers MCP at `/mcp`, so an agent can control the visualisation and watch what it does (see [MCP](#mcp-agent-control)). Access is secured with a rotating bearer token displayed as a QR code on screen.

---

## Architecture

```
┌─────────────────────────────────────┐
│          Cthugha JVM process        │
│                                     │
│  ┌─────────────┐  ┌──────────────┐  │
│  │ Parameter   │  │ Embedded     │  │
│  │ Tree (Node) │◄─│ HTTP Server  │  │
│  └─────────────┘  │   (Javalin)  │  │
│                   └──────┬───────┘  │
│  ┌─────────────┐         │          │
│  │ Token Store │◄────────┘          │
│  └─────────────┘                    │
│  ┌─────────────┐                    │
│  │ QR Overlay  │                    │
│  │ (OpenGL,    │                    │
│  │  QrPhase)   │                    │
│  └─────────────┘                    │
└─────────────────────────────────────┘
           ▲  HTTP (LAN only)
           │
    ┌──────┴──────┐
    │  Browser    │
    │  React SPA  │
    └─────────────┘
```

### Sub-projects (Gradle multi-project build)

| Module | Language | Purpose |
|--------|----------|---------|
| `:app` | Java | The Cthugha application |
| `:remote-ui` | TypeScript / React | Static SPA; built by npm/Vite; output bundled into `:app` jar |

`:app`'s `processResources` task depends on `:remote-ui:npmBuild` and copies the SPA's `dist/` output into `resources/remote/` before packaging into the jar. Javalin serves it from the classpath at runtime (`cfg.staticFiles.add("/remote", Location.CLASSPATH)`).

---

## Security Model

- **Plain HTTP** — transport is unencrypted. This is intentional: the feature is LAN-only and avoids self-signed certificate browser warnings. Do not expose the server port externally.
- **Bearer token** — a random 256-bit value encoded as URL-safe Base64 (`TokenStore.rotate`). Every API request under `/api/` (except `GET /api/v1/info` and `GET /api/v1/maps/preview/*`, both intentionally public) must supply it either as `Authorization: Bearer <token>` or as a `?token=` query parameter — the latter exists because browsers' `EventSource` cannot set custom headers, so SSE connections rely on the query param.
- **Token lifecycle** — invoking the "Rotate Token" action (bound to `R` by default) regenerates the token instantly via `TokenStore.rotate`. All clients holding the old token lose access immediately; comparison uses `MessageDigest.isEqual` (constant-time).
- **Multi-client** — multiple browsers may connect simultaneously with the same valid token. The embedded Jetty thread pool is deliberately small (`min_threads`/`max_threads` in `[remote]`, defaults 2/8) since the server is expected to serve at most a couple of phones, not a public audience.
- **No persistence** — the token lives only in `TokenStore`'s in-memory field and is never written to disk.

---

## Token Flow

```
Server starts (remote.enabled = true)
      │
      ▼
Generate initial 256-bit token  (SecureRandom → URL-safe Base64)
Compose URL:  http://<detected-ip>:<port>/?token=<base64-token>
Render QR code as OpenGL overlay (QrPhase / QrOverlay) — shown immediately at startup
      │
      ▼
User scans QR on phone → browser opens → SPA loads
SPA reads ?token= from the URL into an in-memory module variable (never localStorage)
SPA makes API/SSE requests using that token
      │
      ▼
Server's auth filter detects the first request that passes the token check
  → invokes the registered onFirstAuth callback → QrPhase.hide()
      │
      ▼
User presses R (or triggers "Remote / Rotate Token" from any already-connected client)
      │
      ▼
TokenStore.rotate() issues a new token; RemoteServer.resetFirstAuth() re-arms the latch
QrPhase.show(newUrl) redisplays the QR overlay
broadcaster.broadcastAll("tokenRotated", "{}") tells every connected SSE client its token is dead
      │
      ▼
SPA, on receiving `tokenRotated` (or any 401), fires a `session-expired` browser event,
clears its token and shows a full-screen "scan the QR code to reconnect" overlay
```

Unlike an opt-in "press a key to start advertising" model, the server starts and shows its QR code automatically whenever remote control is enabled — there is no separate "go visible" step.

The QR overlay also has its own auto-hide timeout (`qr_display_seconds` in `[remote]`, default 30s in code but set to `true`/unset per `cthugha.ini`'s shipped values); whichever of "someone authenticated" or "timeout elapsed" happens first hides it.

---

## HTTP Server

**Library:** Javalin (embeds Jetty). Chosen for clean routing, built-in SSE support, and minimal boilerplate.

**Port:** configurable via `[remote] port` in `cthugha.ini`; the shipped default is `8363` (an homage to the Amiga).

**Startup:** `CthughaWindow` starts the server when `remoteConfig.enabled` is true. It binds to all interfaces via `app.start(config.port)`; the QR URL's host is whichever local IP `NetworkUtils.detectBaseUrl` resolves (optionally pinned to a specific NIC via `[remote] network_interface`, e.g. `wlp59s0`).

### Authentication

A Javalin `before` filter (`RemoteServer.authFilter`) applies to every path under `/api/` except `GET /api/v1/info` and `GET /api/v1/maps/preview/*`. Static SPA assets under `/remote/**` and the SPA root `/` are never gated (they contain no state).

`/mcp` is a separate servlet (see [MCP](#mcp-agent-control)) and checks the same token itself, from the `Authorization: Bearer` header only; it does not fire `onFirstAuth`, so an agent connecting doesn't hide the QR code before a phone has scanned it.

Missing or invalid token → `401` with body `{"error": "invalid_token"}`. The first request that *does* pass the check after a token rotation fires the `onFirstAuth` callback exactly once (latched by an `AtomicBoolean`, re-armed by `resetFirstAuth()` on the next rotation).

---

## Parameter Model Extensions

### `controlled` flag

The animation system (`AnimationBinding`) drives parameters continuously. A remote client writing to such a parameter would fight the animator and produce no visible effect. Rather than blocking writes, the parameter surfaces this state so the UI can communicate it clearly.

`AbstractValue` (`params/AbstractValue.java`) holds the flag directly:

```java
boolean isControlled();
void setControlled(boolean controlled);
```

`AnimationBinding` calls `target.setControlled(true)` when it starts driving a parameter each tick and `target.setControlled(false)` when the binding is removed (see `animation/AnimationBinding.java`).

`PATCH /api/v1/params/{path}` still accepts writes even when `controlled = true` — the write goes through to the parameter value; whether the animation binding then overwrites it on the next tick is its own business. When this happens the response includes `"warning": "controlled_by_animator"`. The remote UI (`ParamLeaf.tsx`) greys out the control and shows a lock icon whenever `controlled` is true, but always keeps the live value visible via SSE.

### UI hints — `Map<String, String>`, not a single enum

Rather than one `uiHint` enum field, every `Node` carries an open `Map<String, String>` (`Node.getUiHints()`, populated via `ParamNode.withUiHint(key, value)`). Keys and well-known values are defined in `params/UiHint.java`:

| Key | Meaning |
|---|---|
| `control-type` | Which widget to render. Values: `SLIDER` (default for numeric leaves), `KNOB`, `CAROUSEL` (enum with prev/next arrows and optional image preview per option), `TABS` (container renders its container children as a horizontal tab strip), `EXPANDER` (a `TABS` child that renders below the strip as a collapsible section instead), `CODE_EDITOR` (a `StringNode` renders as a resizable script editor), `TEXT_AREA` (a `StringNode` renders as a wrapping multi-line text box for prose, committed on blur) |
| `subtitle` | `"true"` on a container → its `description` shows as a one-line subtitle under its name (e.g. who saved a config) |
| `skip-children` | `"true"` → remote UI should not render this container's children inline |
| `hidden` | `"true"` → remote UI omits this node entirely (e.g. actions kept only for keyboard-binding lookups) |
| `icon` | A Lucide icon name (kebab-case, e.g. `"music"`, `"volume-2"`, `"wifi"`) shown beside the label |
| `scale` | Applies to `SLIDER`/`KNOB`: `"log"` maps the control's position through a power curve (`1-(1-t)^3`) for finer resolution near the top of the range; absent = linear |

```java
zoom.withUiHint(UiHint.CONTROL_TYPE, UiHint.KNOB)
    .withUiHint(UiHint.ICON, "zoom-in");
```

This map is serialised wholesale as `uiHints` on every node in the JSON tree (see `ParamSerializer`), so it is deliberately kept separate from the backend-only `isRemoteAllowed()` / `isPersistExcluded()` flags — see `PARAMS.md` for the rationale.

### `description` — on-demand hint, not a tooltip

`Node.getDescription()` / `ParamNode.withDescription(String)` attaches an optional human-readable explanation to any node. It is purely descriptive — nothing parses or relies on it — and is included in the serialised JSON as `description` whenever non-blank. Many parameters across the tree now carry one.

The remote UI renders it as a tap-to-expand info toggle (`InfoButton.tsx`, used by `ParamLeaf.tsx`, `ActionButton.tsx`, and `StringLeaf.tsx`) rather than a hover tooltip, since the primary client is a phone, where hover doesn't exist.

### API exposure

Leaf-node JSON responses look like:

```jsonc
{
  "name": "speed",
  "type": "DOUBLE",
  "value": 0.42,
  "min": 0.0,
  "max": 1.0,
  "controlled": true,          // ← animation binding currently owns this
  "uiHints": { "control-type": "KNOB", "icon": "gauge" },
  "description": "How fast the flame spreads, in buffer-heights per second."
}
```

`ENUM` leaves additionally carry an `options` array of `{label, preview?}` (the `preview` URL, when present, is served by the unauthenticated `GET /api/v1/maps/preview/*` endpoint — used for palette-map thumbnails).

### Change events

`AbstractValue.setValue(...)` fires `ParamNode.fireSubtreeListeners(path)`, which bubbles up through every ancestor. `RemoteEventBroadcaster.register()` attaches one `SubtreeChangeListener` per subscribed node per connected SSE client. See `PARAMS.md` for the full change-event data flow and `SCREEN_CONFIGS.md` for how the same tree is captured/replayed as named snapshots — both build on this same `Node`/`ParamNode` foundation.

---

## REST API

Base path: `/api/v1/`

### Parameter Tree

#### `GET /api/v1/params`
Returns the full parameter tree as JSON, rooted at the top-level container. Nodes that fail `isRemoteAllowed()` are omitted entirely (recursively).

#### `GET /api/v1/params/{path}`
Returns a single node by slash-delimited path, e.g. `/api/v1/params/Wave/Oscilloscope/amplitude`. Returns `404` if the path does not exist.

#### `PATCH /api/v1/params/{path}`
Sets the value of a leaf node.

```json
{ "value": 0.75 }
```

- `StringValue` / `StringParameter` nodes take a string `value`; if the node is a `CompilableValue` (e.g. an animation-script string) and compilation fails, the response includes a `compileError` field but the raw text is still stored.
- Numeric `AbstractValue` nodes take a numeric `value`; out-of-range values return `400 value_out_of_range`.
- Returns `404` if the path doesn't exist, `403` if `isRemoteAllowed()` is false, `400` if the node is a container or neither a `StringValue` nor an `AbstractValue`.
- Writes succeed even when `controlled = true`; the response then includes `"warning": "controlled_by_animator"`.

#### `POST /api/v1/params/{path}/execute`
Invokes an `Action` node, with an action context naming the caller (`ActionContext.invoker()`: source `rest` and the client, taken from the `X-Cthugha-Client` header, else the `User-Agent`, else `unknown`; a saved screen config records it, see `SCREEN_CONFIGS.md`). The SPA sends `X-Cthugha-Client: remote-ui`, the Library Manager `library-manager`; a script can send its own name. The client is a label, not authentication. Returns `{}` on success, `400 not_an_action` if the target isn't an action, `403 not_allowed` if `isRemoteAllowed()` is false, `404` if the path doesn't exist. Path may be empty (root) or a nested path, e.g. `Configs/my_favourite/Load/execute`.

The writes on this page (`PATCH`/`POST`/`DELETE` under `/api/v1/params/`) go through `ParamOperations`, which the MCP tools share, so both validate the same way and fail with the same error codes. Each successful write is recorded in the event log the MCP `events` tool reads.

#### `POST /api/v1/params/{path}/randomise`
Calls `node.randomise(rng)` on the specified node (a fresh `java.util.Random` per call). Works on containers (randomises all descendants) or individual leaves. Returns the updated node JSON for a leaf, `{}` for a container.

#### Example: pushing a quote
The Quotes tab's `Custom` group shows a quote of your own, e.g. from a script or agent. Set the text and author, then run `Show`; it displays like a library quote, for the Quotes tab's `Duration`, in its render mode and transform. A blank `Author` draws no attribution line, and `Show` with a blank `Text` shows nothing. Pushed quotes are not added to the library or saved.

```
PATCH /api/v1/params/Quotes/Custom/Text      {"value": "Drop incoming"}
PATCH /api/v1/params/Quotes/Custom/Author    {"value": "the DJ"}
POST  /api/v1/params/Quotes/Custom/Show/execute
```

A trigger targeting `Quotes/Custom/Show` shows the current text each time its condition fires (e.g. `music.drop()`).

### Parameter Reference

#### `GET /api/v1/reference`
Returns `ParamReference`'s documentation of the tree: `entries` (one per remote-visible node, keyed by full path, with type, range, default, scale, enum options, animatable, persisted, key bindings and description) and `templates` (how to create waves, animation packages and tab generators, with every option's description and entries). `?live=true` adds each value's `value`, `controlled`, `animation` and `triggers`, shaped as in `GET /api/v1/params`. Key bindings come from the key registry `CthughaWindow` hands over with `RemoteServer.setKeyRegistry` once `[keys]` is registered; until then `keys` is empty. See `PARAMS.md` for the format.

### Palette Preview Images

#### `GET /api/v1/maps/preview/{name}`
Unauthenticated. Serves a pre-rendered PNG preview of a `.MAP` palette file from `maps/{name}.MAP.png`, used as the `preview` thumbnail for palette `EnumParameter` options in the UI's `CAROUSEL` control. `404` if the file doesn't exist.

### Server-Sent Events

#### `GET /api/v1/events`
Long-lived SSE stream (`app.sse`, kept alive via Javalin's `client.keepAlive()`). Clients declare which subtrees they want pushed to them via one or more `path` query parameters, e.g. `?path=Wave&path=Tab/Translate%20Source`. Each value is resolved to a `Node` and, if it's a `ParamNode`, a `SubtreeChangeListener` is attached to it for the lifetime of the connection (`RemoteEventBroadcaster.register`). Omitting `path` entirely subscribes to the whole tree.

Because `EventSource` cannot set request headers, the bearer token is passed as `?token=` on this endpoint (see Security Model above).

**Delivery is batched, not synchronous.** A `SubtreeChangeListener` fires on the render thread and only enqueues a `{path, value, controlled}` snapshot into a per-client pending map (last-write-wins — rapid repeated changes to the same param collapse to one event). A dedicated `sse-flusher` daemon thread drains each client's pending map and performs the actual `sendEvent` I/O at a fixed interval, configurable via `[remote] animation_broadcast_interval_ms` (default `100` = 10 fps) — this keeps the render thread free of network I/O and throttles the update rate of animated parameters, which would otherwise change every frame.

| Event name | Trigger | Payload |
|---|---|---|
| `paramChanged` | A subscribed leaf's value or `controlled` flag changes | `{"path": "Wave/Oscilloscope/amplitude", "value": 0.75, "controlled": false}` |
| `tokenRotated` | The token is rotated (`R` / Remote → Rotate Token) | `{}` — the SPA treats this as a session-expired signal |
| `treeChanged` | The tab-generator tree structure changes (e.g. `GeneratorRegistry` swaps in a different generator) | `{}` — the SPA re-fetches `GET /api/v1/params` |

There is no separate `paramControlled` event — a change to `controlled` alone is delivered on the same `paramChanged` event as the value, since both are captured together per change. `tokenRotated` and `treeChanged` are sent to every connected client via `broadcaster.broadcastAll(...)`, bypassing the per-client subscription/batching path entirely. There is no dedicated `ping` event; Javalin's `client.keepAlive()` handles the underlying connection heartbeat.

### Server Info

#### `GET /api/v1/info`
Unauthenticated. Returns `{"version": "1.0"}`. Safe to call to check liveness before a token is known.

---

## MCP (agent control)

`/mcp` serves the Model Context Protocol so an agent can script the visualisation and observe the result. It is the MCP Java SDK's stateless Streamable HTTP servlet transport (`HttpServletStatelessServerTransport`, built in `mcp/McpEndpoint`), added to Javalin's Jetty as its own servlet beside Javalin's `/*` servlet. `POST /mcp` answers each JSON-RPC request with one JSON response (the client must send `Accept: application/json, text/event-stream`); `GET /mcp` answers `405`. There are no sessions and no server-sent notifications: every tool is request/response.

The servlet rejects a request without the bearer token in `Authorization: Bearer <token>` with `401 {"error":"invalid_token"}`. Since the token is otherwise only shown in the QR code and the log, set a fixed one for agent use (`[remote] token = …` or `--remote-token=…`) and put the same value in the agent's MCP client configuration, e.g.:

```json
{ "type": "http", "url": "http://localhost:8363/mcp",
  "headers": { "Authorization": "Bearer my-agent-token",
               "X-Cthugha-Client": "claude-code" } }
```

`X-Cthugha-Client` names the client app (else its `User-Agent` does); `McpEndpoint`'s transport context extractor passes it to each tool call, since a stateless `tools/call` carries no `initialize` client info.

### Tools

The tools (`mcp/McpTools`) are a fixed set addressed by parameter path; the tree changes as waves and animations are added, so there is no tool per node. Each answers JSON text. A failure sets the result's `isError` and answers `{"error": code, "status": httpStatus}` with the code the REST API would give (`not_found`, `not_allowed`, `value_out_of_range`, `not_animatable`, `already_animated`, `not_animated`, …).

| Tool | Arguments | Does |
|---|---|---|
| `guide` | `topic?` | The agent guide (see below): a topic's Markdown, or with no topic the topics with their one-line summaries |
| `describe` | `path?`, `live?` | `ParamReference` (as `GET /api/v1/reference`), optionally only the entries at and under `path`; templates are always included |
| `get_params` | `path?` | The node as `GET /api/v1/params/{path}` serialises it |
| `set_value` | `path`, `value` | As `PATCH /api/v1/params/{path}`; a JSON boolean becomes `1`/`0`, an enum takes its option index |
| `run_action` | `path`, `agent?` | As `POST …/execute`, the caller being source `mcp`, the client and `agent`, a free-text self-description (e.g. a model name) that the server instructions ask agents to pass; a config saved this way records both |
| `set_animation` | `path`, `script`, `enabled?` | Creates the continuous binding on `path`, or edits the one already there |
| `remove_animation` | `path` | As `DELETE …/animation` |
| `add_trigger` | `path`, `condition`, `cooldown?`, `value?` | As `POST …/triggers`; the answer's `trigger` is the new trigger's name |
| `edit_trigger` | `path`, `name`, `condition?`, `cooldown?`, `value?`, `enabled?` | As `PATCH …/triggers/{name}` |
| `remove_trigger` | `path`, `name` | As `DELETE …/triggers/{name}` |
| `screenshot` | `size?` (long edge, default 512, max 1024), `format?` (`jpeg` default, `png`) | The next displayed frame, overlays included, as inline image content, followed by text `{t, width, height, audio}` |
| `preview` | `path`, `option?` | One option of a selector with previews (palette `Map`, `Image`, `Video`), by the index `set_value` takes, or the current one; doesn't select it. A palette's colour strip (PNG), an image's thumbnail (PNG), or a video's filmstrip (JPEG), then text `{path, option, name, …}` |
| `contact_sheet` | `path`, `group?`, `from?`, `count?` (default 24, palettes 32, max 64) | A selector's options in one image, each labelled "index · name": a 6-column grid of thumbnails (JPEG), or stacked palette strips (PNG). `group` limits it to one image folder or video primary theme. Text `{total, from, shown: [{index, name}], next?, groups?}` |
| `palette_colours` | `path`, `option?`, `samples?` (default 16) | A palette's colours as index → `#rrggbb` at evenly spaced indices, 0 and the last always included (the palette's size gives every entry); doesn't make it active |
| `audio_state` | — | `BeatClock` (bpm, beatConfidence, beatPhase, beatCount, beatPulse, kick) and `MusicClock` values (silent, levelDb, intensity, bass, brightness, noisiness, busyness, kickRate, low/mid/high, key, keyConfidence, arousal, valence, section, sectionTime, novelty, lastEvent, sinceLastEvent); `available: false` before audio starts |
| `events` | `since?`, `limit?` (default 200) | Event log entries, see below |
| `wait_for` | `kinds?`, `types?`, `since?`, `timeout?` (seconds, default 30, max 120) | Blocks until an event-log entry matches, then answers `{next, missed, events, audio}`; on timeout `{timed_out: true, next, audio, …}`. `kinds` filters on `kind` (default any; `music` alone when only `types` is given); `types` filters `music` entries by `type`. Without `since`, only entries logged after the call count. `EventLog.await` wakes the call as soon as an entry is logged. Each wait holds a Jetty thread, so at most 2 run at once; a third answers `429 too_many_waits` |

Runtime subtrees are created through ordinary values and actions, following `describe`'s templates, e.g. `set_value("Wave/New Type", 2)` then `run_action("Wave/New Wave")`.

### Guide and prompts

The server instructions say what Cthugha is and point to `guide`. `guide` serves hand-written Markdown topics from the jar (`app/src/main/resources/mcp/guide/`, listed in `mcp/Guide`): `overview` (what Cthugha is, one simulation step in visual terms, a map of the tabs), `flame` (translation table, morph, pulse, blur, Softening and Speed and how they combine), `colour` (palettes as index ramps, index 0 as the background, how elements pick their index), `elements` (waves, flashes, video, quotes and the render modes), `motion` (transforms, animation packages, animations, triggers and the script helpers), `looks` (what to change for feedback such as "too busy" or "darker") and one per workflow. Each starts with a `# Title` and a `> summary` line. `GuidePathsTest` checks every parameter path the guide names in backticks against the application tree, so a renamed parameter fails the build.

The workflow topics are also MCP prompts (`prompts/list`, `prompts/get`; Claude Code offers them as `/mcp__<server>__<name>`): `controller(mood?)` (the agent drives the visuals while a person judges), `build_look(brief)`, `curate_configs` and `vj(track?)`. A prompt answers one user message: a pointer to `guide(topic: "overview")`, the workflow's topic, and the arguments given.

### Feedback tab

When MCP is on, `CthughaWindow` mounts `FeedbackNode` (`feedback/`) as the "Feedback" tab: the verdict actions Love it, Not this, More, Less, Calmer, Busier, Darker, Brighter and Undo, a `Message` text with `Send`, and `Preferences`. A verdict or a sent message logs a `feedback` event with the current audio state and shows a notification; the app does nothing else with it, it is for the agent (`wait_for(kinds: ["feedback"])`). `Preferences` is the person's general taste in plain text, saved to `preferences.md` in the working directory whenever it changes and read back on start (local, not shipped); the tab is excluded from screen configs.

### Previews

`preview`, `contact_sheet` and `palette_colours` work on any `EnumParameter` whose options carry preview URLs (`withPreviewUrls`), so a new previewable selector needs no new tool code. `Previews` (`mcp/`) maps a preview URL back to its library, the same code the REST preview endpoints use: a palette's `PaletteMap` read with `MapFileReader.load`, an image's `RandomImageSource.loadThumbnail` and a video's `VideoLibrary.thumbnailFile`, all capped at 240 px. `ContactSheet` lays the thumbnails out with their labels. A video's filmstrip shows one frame per chapter, 10% of the way into it and labelled with its name (up to 6), or, for a video without chapters, 4 frames evenly spaced through it, labelled with their time; `VideoLibrary.frames` decodes them with one FFmpeg decoder, and the strip is cached beside the video as `<file>.strip-<key>.png` with its frames in `<file>.strip-<key>.json`, the key following the chapters so editing them makes a new strip. Errors: `not_previewable` (not a selector with previews), `option_out_of_range`, `not_a_palette`, `no_such_group`, `invalid_count`, `preview_unavailable` (the file is gone).

### Screenshots

`FrameGrabber` (`display/`) captures without making the GL thread wait. At the end of a frame's screen pass it blits the default framebuffer (scaled, linear) into a small renderbuffer the size of the capture, starts `glReadPixels` into a pixel-pack buffer and places a fence. Each later frame checks the fence with a zero timeout; once it has signalled, the buffer is mapped and its bytes copied out. Flipping them into an image happens on a virtual thread, and JPEG (quality 0.85) or PNG encoding on the thread answering the request. One capture is in flight at a time. The capture is never larger than the window. A multisampled default framebuffer is first resolved at full size, since a scaling blit can't read multisampled pixels. Each capture carries its time `t` (seconds on the event log's clock) and the `audio_state` read on the frame it was taken, so an agent can line it up with `events`. A capture that hasn't finished in 5 s (e.g. a minimised window that isn't rendering) answers `capture_timeout`.

### Event log

`EventLog` (`eventlog/`, held as `JCthugha.eventLog`) is an in-memory ring of the last 1,000 entries, lost on restart. Each has a sequence number `seq`, a time `t` in seconds since the app started, a `kind` and kind-specific fields:

| `kind` | Logged when | Fields |
|---|---|---|
| `music` | `MusicClock` raises an event's one-tick flag, the moment scripts see it | `type` (`music_start`, `silence_start`, `breakdown_start`, `buildup_start`, `drop`, `section_change`, `track_change`) |
| `trigger` | A trigger fires | `binding`, `target`, `result` (`ran`, `set` or `failed`), `value`, `reason` (why it failed) |
| `binding_error` | A binding's error (compile error, non-animatable target) appears, changes or clears | `binding`, `target`, `error`, or `cleared: true` |
| `feedback` | A Feedback tab verdict or message | `verdict` (`love_it`, `not_this`, `more`, `less`, `calmer`, `busier`, `darker`, `brighter`, `undo`) or `message`, `client`, `audio` |
| `change` | A REST or MCP write succeeds | `op` (`set_value`, `run_action`, `randomise`, `set_animation`, `edit_animation`, `remove_animation`, `add_trigger`, `edit_trigger`, `remove_trigger`), `path`, `source` (`rest` or `mcp`), and the value, script, trigger or condition involved; a `run_action` adds `client` and `agent` |

`events(since: n)` returns the entries after `n`, oldest first, up to `limit`; with no `since`, the newest `limit`. The answer's `next` is the `since` for the following call, and `missed` counts the entries after `since` that the ring overwrote before they were read:

```json
{"next": 415, "missed": 0, "events": [
  {"seq": 413, "t": 14.2, "kind": "music", "type": "drop"},
  {"seq": 414, "t": 14.21, "kind": "trigger", "binding": "Trigger 2", "target": "Images/Flash White", "result": "ran"}]}
```

---

## React SPA (`remote-ui`)

### Build

- **Vite + React + TypeScript**, styled with Tailwind utility classes; Radix UI primitives (`Collapsible`, `Tabs`) plus `lucide-react` icons and small bespoke controls under `components/controls/` (`SliderControl`, `KnobControl`, `ToggleControl`, `EnumControl`, `CarouselControl`).
- Output: `dist/` → copied into `:app`'s jar at `resources/remote/`.
- Javalin serves `index.html` at `GET /` (`spaRoot.addFile`) and static assets under `/remote/` (`staticFiles.add`).

### Token Bootstrap (`token.ts`)

On load, `initToken()`:
1. Reads `?token=<value>` from the URL and stores it in a module-level variable — never `localStorage`, so a stale token can't survive a rotation across page reloads.
2. If no token is present, `App.tsx` renders a "Scan the QR code displayed on screen to connect" prompt instead of the parameter tree.

Every subsequent API call (`api.ts`) attaches `Authorization: Bearer <token>` when a token is known, and `X-Cthugha-Client` (`remote-ui`, or `library-manager` as set by `library-main.tsx` through `setClientName`); a `401` response dispatches a `session-expired` window event, which `App.tsx` listens for to clear state and show the reconnect overlay.

### UI Structure

- **`ParamTree.tsx`** — fetches the full tree once via `GET /api/v1/params` on mount, re-fetching (without a loading spinner) on a `tree-changed` event.
- **`ParamContainer.tsx`** — collapsible tree node (Radix `Collapsible`), showing its `description` under the name when hinted `subtitle`. When expanded, opens an SSE subscription scoped to that container's own path (`useSSE([path])`) so all descendant changes are caught without over-subscribing collapsed branches. A container with `uiHints['control-type'] === 'TABS'` instead renders via `TabsContainer.tsx`.
- **`TabsContainer.tsx`** — renders a container's `CONTAINER` children as a horizontal tab strip (Radix `Tabs`), except children hinted `EXPANDER`, which render below the strip as ordinary collapsible sections. Only the active tab's subtree is SSE-subscribed.
- **`ParamLeaf.tsx`** — renders the type/hint-appropriate control (`SliderControl`, `KnobControl`, `ToggleControl`, `EnumControl`, or `CarouselControl` for enums with `control-type=CAROUSEL`). Shows a lock icon and disables the control when `controlled` is true; live value/`controlled` state comes from the container's SSE subscription, overriding the initially-fetched value.
- **`StringLeaf.tsx`** — plain text input, a wrapping multi-line text box committed on blur (when `control-type=TEXT_AREA`), or (when `control-type=CODE_EDITOR`) a multi-line script editor with a dirty-state indicator, Cancel/Update buttons, an inline script-reference help panel, and `compileError` display.
- **`ActionButton.tsx`** — button that calls `POST .../execute`, with a busy spinner while in flight.
- **`InfoButton.tsx`** — shared tap-to-expand toggle used by all three leaf components above to reveal a node's `description`.
- Nodes hinted `hidden: "true"` are filtered out of rendering entirely; `NodeIcon.tsx` maps an `icon` hint string to a `lucide-react` component.
- **`library/ReferenceSection.tsx`** — the desktop Library Manager's Reference page: renders `GET /api/v1/reference` as a table of every path (searchable by path, description and key) with a Live values toggle (`?live=true`), followed by the templates with their create/remove steps and each option's entries.

### Disconnect / Token Rotation Handling

On a `tokenRotated` SSE event (`useSSE.ts`) or any `401` from `api.ts`, a `session-expired` window event fires: `App.tsx` clears its "has token" state and shows a full-screen "Session ended — scan the QR code to reconnect" overlay. Separately, `useSSE.ts` also tracks raw `EventSource` connect/error state and fires `connection-lost` / `connection-restored` events (with a 3s debounce on loss, to avoid flashing on transient hiccups), driving a distinct "app unreachable" overlay.

---

## QR Code Rendering

**Library:** [nayuki/qrcodegen](https://github.com/nayuki/QR-Code-generator) Java port — zero dependencies, MIT licensed.

`QrOverlay` (`remote/QrOverlay.java`) renders the `QrCode`'s module grid as a monochrome RGBA OpenGL texture, centred on screen at 2/3 of the smaller screen dimension, scaled to an integer pixel-per-module factor for crisp edges. It optionally blits a logo (`/logo/cthugha.png`) into the centre, sized as a configurable percentage of the QR area (`qr_logo_size` in `[remote]`, 0–30%); the error-correction level is chosen automatically based on that percentage (`MEDIUM` ≤15%, `QUARTILE` ≤25%, `HIGH` above that) so the code stays scannable despite the occlusion. `QrPhase` (`display/phase/QrPhase.java`) is a thin `RenderPhase` wrapper that renders `QrOverlay` during the screen pass and exposes thread-safe `show(url)` / `hide()` proxies; it is only added to the phase list when remote control is enabled.

**Hide triggers (whichever comes first):**
1. The first authenticated API/SSE request arrives — `RemoteServer`'s `onFirstAuth` callback calls `QrPhase.hide()`.
2. `qr_display_seconds` seconds elapse since the overlay was shown (checked every frame in `QrOverlay.doRender`; 0 = never auto-hide).

Rotating the token (see Token Flow) always redisplays the QR overlay via `QrPhase.show(url)`, regardless of its current visibility.

---

## Key Binding

Remote control has no hardcoded key binding in code. Instead, the server registers an ordinary `Action` node (`General/Remote/Rotate Token`) in the parameter tree, and `[keys]` in `cthugha.ini` maps a physical key to it like any other action:

```ini
[keys]
R = General/Remote/Rotate Token
```

If `remote.enabled` is false the `Remote` node (and its action) is never created, so the binding — even if still listed in `[keys]` — has nothing to invoke.

---

## Gradle Multi-project Structure

```
cthugha-reborn/              ← settings.gradle root (no build.gradle here)
├── app/                     ← Java application
│   ├── build.gradle
│   └── src/
├── remote-ui/                  ← React sub-project
│   ├── build.gradle          ← wraps npm tasks
│   ├── package.json
│   ├── vite.config.ts
│   └── src/
└── settings.gradle          ← includes ':app', ':remote-ui'
```

### `:remote-ui` build.gradle

Two `Exec` tasks under the `base` plugin:

- `npmInstall` — runs `npm ci`; only runs when `package-lock.json` exists (`onlyIf`).
- `npmBuild` — runs `npm run build`, depends on `npmInstall`. Output: `dist/`.

### `:app` build.gradle

```groovy
processResources {
    dependsOn ':remote-ui:npmBuild'
    from(project(':remote-ui').file('dist')) {
        into 'remote'
    }
}
```

The SPA assets land at `resources/remote/` and are served from the classpath by Javalin.

---

## Enabling the Remote Server

Unlike an opt-in flag, the remote server is **enabled by default** in the shipped `cthugha.ini` and disabled via a command-line override:

```ini
[remote]
enabled = true
port = 8363
network_interface = wlp59s0
qr_logo_size = 10
```

```
cthugha [--no-remote] [--no-mcp] [--no-remote-ui] [--remote-port=N] [--remote-qr-timeout=N] [--remote-interface=NAME] [--remote-token=VALUE]
```

| `[remote]` ini key | CLI flag | Default | Meaning |
|---|---|---|---|
| `enabled` | `--no-remote` (forces off) | `false` (code default; shipped ini sets `true`) | Start the embedded HTTP server |
| `mcp` | `--no-mcp` (forces off) | `true` | Serve `/mcp`; the REST API and UI are unaffected |
| `ui` | `--no-remote-ui` (forces off) | `true` | Serve the `remote-ui` bundle (phone UI and Library Manager) and show the QR overlay; the REST API, SSE and `/mcp` stay up either way |
| `port` | `--remote-port=N` | `8080` (code default; shipped ini sets `8363`) | TCP port to bind |
| `qr_display_seconds` | `--remote-qr-timeout=N` | `30` | Seconds before the QR overlay auto-hides (0 = never) |
| `qr_logo_size` | — | `0` | Logo area as % of QR modules (0–30) |
| `network_interface` | `--remote-interface=NAME` | auto-detect | NIC whose IP is advertised in the QR URL; trusts the named interface even if the OS marks it virtual (e.g. USB ethernet adapters) |
| `token` | `--remote-token=VALUE` | random per-rotation | Pins the bearer token to a fixed value instead of a random one, so the same `?token=` URL keeps working across app restarts, and so an agent's MCP configuration can hold it. **Local use only** — a fixed token is not secret-strength and defeats the point of rotation; never set this for a machine reachable beyond your own dev LAN. |
| `min_threads` / `max_threads` | — | `2` / `8` | Jetty thread pool bounds |
| `animation_broadcast_interval_ms` | — | `100` | SSE flush interval (see Change Events above) |

When `token` is set, `TokenStore.rotate` (called at startup and by the "Rotate Token" action) always (re)sets the token back to the fixed value rather than drawing new randomness — so pressing `R` redisplays the QR code but the URL/token itself doesn't change.

`RemoteConfig.parse` reads the ini first, then lets CLI flags override individual fields (`--no-remote` short-circuits `enabled` to `false` regardless of the ini). When the server is disabled, no port is bound, `QrPhase` is never added to the render phase list, and the `Remote` param-tree node (and its `Rotate Token` action) is never created. With `ui` off, `QrPhase` is not added either and `/` answers `404`, e.g. a headless agent-only run is `--no-remote-ui`.

---

## Implementation Notes

### SSE Broadcaster

`RemoteEventBroadcaster` (`remote/RemoteEventBroadcaster.java`) holds a `CopyOnWriteArrayList<ClientRecord>`, one per connected SSE client. Each `ClientRecord` pairs the Javalin `SseClient` handle with the list of `SubtreeChangeListener`s it installed (one per subscribed `ParamNode`) and a `ConcurrentHashMap<String, PendingEvent>` of not-yet-flushed changes.

A listener fires synchronously on the render thread when a subscribed descendant changes, but does no I/O — it just overwrites the pending map entry for that path (last-write-wins). A dedicated `sse-flusher` daemon thread (`startFlushing(intervalMs)`) drains and sends each client's batch at the configured interval, keeping all socket I/O off the render thread. `broadcastAll` bypasses this queue entirely for rare, must-arrive-now system events (`tokenRotated`, `treeChanged`). Terminated clients are detected via `SseClient#terminated()` before each send (skipping calls that would otherwise just log a duplicate Javalin warning) and pruned lazily via `unregister` on send failure or `client.onClose`.
