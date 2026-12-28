---
type: feature
status: done
updated: 2026-12-28
docs_impact:
  - docs/REMOTE_CONTROL.md
  - CLAUDE.md
---
# Agent guidance and interactive MCP use

## Goal

Agents connected over MCP understand what Cthugha Reborn controls (waves, translation tables, palettes, flashes, quotes, video, bindings) and work with what is playing now: they look at the current render and music state, react to it and change things in response, instead of setting parameters blind. This may mean richer server instructions and tool descriptions, MCP prompts or resources, and agent skills (e.g. a shipped skill for building a look, VJing to a track, or saving and describing configs).

In particular, skills that let an agent act as a **visualisation controller for a human**: the agent drives the visuals while the person watches, and it uses them as the judge of what it can't fully perceive itself. It proposes and makes changes, asks what works and what doesn't ("more of that", "too busy", "darker"), turns that feedback into adjustments, and remembers the person's preferences across the session, e.g. by saving configs they like with notes on why (ct#45).

## Dependencies

_None._

## Related

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md)
- [44 Let agents see palettes, images and videos over MCP](44-let-agents-see-palettes-images-and-videos-over-mcp.md)
- [45 Attribution on saved screen configs](45-attribution-on-saved-screen-configs.md)

## Decisions

- **Q1** The MCP server delivers the guidance itself, since an agent controlling the visuals runs outside this repo (e.g. Claude Code started elsewhere, Claude Desktop) and reaches the app only through `/mcp`, so repo skills (`.agents/skills/`) never load for it. The centrepiece is an explanation of what Cthugha is, how its internals work, and how they map to the parameters and actions an agent controls. It comes from a `guide` tool with topics (tools are what agents call reliably; MCP resources mostly need a user to @-mention them). The server instructions (`McpEndpoint.java:33`) stay short: what Cthugha is, a pointer to `guide`, and the prompts. Workflows such as the visualisation controller are MCP prompts (Claude Code shows them as `/mcp__cthugha__<name>`), with Q2 settling which; their loop also lives in a `guide` topic for clients without prompt support. No repo-shipped skill or plugin for now.
- **Q6** A hand-written guide, served by `guide(topic)` from Markdown files in the jar (`app/src/main/resources/mcp/guide/`), explaining how the internals combine. Each parameter already describes itself (`ParamReferenceTest` requires it; e.g. Blur Fade, `ActionTreeBuilder.java:156`), but nothing says how they combine, and `docs/RENDERING_PIPELINE.md` is written for developers (FBOs, R16 textures). Topics: `overview` (what Cthugha is; one frame in visual terms; a map of the tabs), `flame` (translate → blur → fade; what `Tab/…`, `Render/Blur/*` and `Render/Speed` do to motion and trails; morph and pulse), `colour` (palettes as index ramps, index 0 the background everything fades to, a wave's `Index`, `Index Low`/`Index High`, why `palette_colours` matters), `elements` (waves, flashes, quotes, video; what OVERLAY/BUFFER/BOTH look like), `motion` (transforms, animation packages, animations and triggers with beat and `music.` helpers, script examples) and `looks` (cause and effect for taking feedback, e.g. "too busy" → fewer waves, lower Speed, a calmer table; "darker" → a palette with a long dark low end, or a higher Fade). Every parameter path the guide names in backticks is checked by a test against the live tree and the `describe` templates, so a rename fails the build. Per-parameter facts (ranges, defaults, options) stay in `describe`, which the guide points to. Not generated: the explanation isn't in the code or `ParamReference`. The first draft is written from the code and reviewed by the user.
- **Q2** Four MCP prompts (each with its loop also in a `guide` topic, per Q1):
  1. `controller(mood?)`: the visualisation controller. The agent drives the visuals and the person judges. Each round it reads the state (`screenshot`, `audio_state`, the active palette and table), makes one or two changes, says what it changed and what to expect, asks for a verdict, maps it to causes using the `looks` topic ("too busy", "more of that", "darker"), and offers to save a liked look with notes on why (ct#45). Small steps, so the person can tell which change did what.
  2. `build_look(brief)`: one look from a description (e.g. "icy and slow, sparse waves"): browse with `contact_sheet`/`palette_colours`, build, check with `screenshot`, save with notes. No feedback loop; `controller` can follow.
  3. `curate_configs`: load each saved config, screenshot it, fill in or correct notes where missing, and suggest near-duplicates for the person to delete; nothing is deleted without asking.
  4. `vj(track?)`: performing a track, reacting to its structure (drops, breakdowns, build-ups, track changes) as it plays. It prefers setting up in-app triggers and animations on `music.` and beat helpers, which react on time, over changing things by hand, and keeps hand changes for larger moves between sections. How it follows the music without polling hard is Q5.
- **Q5** A blocking `wait_for(kinds?, types?, since?, timeout? = 30 s, max 120 s)` MCP tool, since polling `events` (which returns at once, `EventLog.read`, `EventLog.java:85`) costs a model turn per call and is still late. It holds the call until an event-log entry matches: `kinds` filters on `music`/`trigger`/`change`/`binding_error`, and `types` filters music events (e.g. `drop`, `breakdown_start`, `track_change`). `since` works as in `events`, so nothing is missed between calls; without it, only new entries count. It answers the matching entries, `next` and `audio_state` at that moment, or on timeout `timed_out: true` with `audio_state`. `EventLog` gains wait/notify, so the call wakes as soon as an entry is logged, with no busy loop. Jetty's pool is small (at most 8 threads, `RemoteConfig.java:17`, `RemoteServer.java:138`) and each wait holds one, so at most 2 waits run at once and a third answers `429 too_many_waits`, keeping the phone UI served. The 120 s cap stays inside Claude Code's MCP tool timeout. `vj` sets up triggers and animations for the moment-to-moment reaction and loops on `wait_for(types: [breakdown_start, drop, buildup_start, track_change])` for larger changes between sections.
- **Q3** Both: in the agent's chat, and from a Feedback tab in the phone UI, since a person watching is likely away from the keyboard with the phone already connected. The tab holds quick-verdict actions (Love it, Not this, More, Less, Calmer, Busier, Darker, Brighter, Undo) and a free-text `Message` field with a `Send` action, e.g. "keep the palette, lose the spiral". These are ordinary `Action`s and a string in the parameter tree, so they reach the phone UI and MCP with no special plumbing. Each press logs a new event kind, `feedback`, carrying the verdict or message, the time and the `audio_state` then, so the agent knows what was showing. The app does nothing else on a press: Undo means "revert your last change" and is the agent's to act on, and with no agent connected presses are only logged. A notification confirms each press on screen ("👍 sent"). `controller` waits with `wait_for(kinds: [feedback])` between rounds and still reads chat. The tab is not shown when MCP is off (`--no-mcp`, `[remote] mcp = false`).
- **Q4** A Preferences document the app keeps, shared by every agent and client. It is a `Preferences` text field on the Feedback tab (`TEXT_AREA`, as config notes), saved to `preferences.md` in the working directory: local like `state.ini`, not shipped, not part of screen configs, and kept across restarts (unlike the event log, which is in memory, and unlike an agent's own memory, which is tied to one client and machine). It holds general taste in plain text for both person and agent, e.g. likes, dislikes, and notes for moods or genres ("hates strobing", "warm palettes for ambient, icy for techno"), and can point to saved configs by name; liked looks themselves still go into saved configs with notes (ct#45). Agents read it before choosing anything in `controller`, `build_look` and `vj` (the prompts and `guide` say so), propose additions from what they observe ("you've rejected three strobing looks — add 'avoid fast flashing'?"), and write them with `set_value` only once the person agrees, so the change is logged and attributed in the event log. The person can read and edit it from the phone.

## Open questions

_None._

## Acceptance criteria

- [x] A `guide(topic?)` MCP tool serves hand-written Markdown topics from `app/src/main/resources/mcp/guide/`: `overview`, `flame`, `colour`, `elements`, `motion`, `looks`, plus one per workflow (`controller`, `build_look`, `curate_configs`, `vj`); no topic lists them with one-line summaries. The user has reviewed the first draft.
- [x] A test checks that every parameter path the guide names in backticks exists in the live tree or a `describe` template, so a rename fails the build.
- [x] The server instructions say briefly what Cthugha is and point to `guide`, the prompts and the Preferences document.
- [x] MCP prompts `controller(mood?)`, `build_look(brief)`, `curate_configs` and `vj(track?)` are listed and return their workflow as described in Q2, each starting by reading the Preferences (covered by a test listing and getting them).
- [x] `wait_for(kinds?, types?, since?, timeout?)` blocks until a matching event-log entry or the timeout (default 30 s, max 120 s), wakes as soon as an entry is logged, returns the entries, `next` and `audio_state` (or `timed_out: true`), and answers `429 too_many_waits` to a third concurrent wait (covered by tests).
- [x] A Feedback tab (shown only when MCP is on) has Love it, Not this, More, Less, Calmer, Busier, Darker, Brighter and Undo actions, a `Message` field with `Send`, each press logging a `feedback` event with the verdict or message and the `audio_state`, and confirming on screen (covered by a test).
- [x] The Feedback tab's `Preferences` text field is saved to `preferences.md`, restored on start, not shipped and not part of screen configs (covered by a test).
- [x] `docs/REMOTE_CONTROL.md` (MCP: `guide`, prompts, `wait_for`, `feedback` events, Feedback tab, Preferences) and `CLAUDE.md` describe them.
- [x] `./gradlew test` passes.
