---
type: feature
status: done
tags: [agent-control]
updated: 2026-12-28
docs_impact:
  - docs/SCREEN_CONFIGS.md
  - docs/REMOTE_CONTROL.md
  - CLAUDE.md
---
# Attribution on saved screen configs

## Goal

Record who saved a screen config, so it's clear which tool (phone UI, script, MCP agent, trigger, key binding) and which agent made it, and when; and let whoever saves it, agent or person, describe it in a paragraph or more of notes.

Today a saved config holds only `name`, `params`, `dynamicChildren` and `structureHash` (`screenconfig/ScreenConfig.java`), written by `ScreenConfigStore.save()` (line 86). New fields (e.g. `savedAt`, `savedBy`) can be added without breaking older files, which would simply have none.

The hard part is knowing the caller:

- Saving is the Configs tab's `Save` action (`ScreenConfigLibraryNode.java:86`). Every caller runs it with the same shared `ActionContext`, which offers only `notify()` and `rng()`: the phone UI and scripts (REST `…/execute`), agents (MCP `run_action`), triggers and key bindings are indistinguishable to it. `ParamOperations` already knows `rest` from `mcp` (it tags event log entries with it) but doesn't pass that into the action.
- Which agent is not known per call: an MCP client names itself (`clientInfo`) only in `initialize`, and the transport is stateless, so `tools/call` doesn't carry it. The phone UI and a curl script both use REST, so telling them apart needs a marker too.

## Dependencies

_None._

## Related

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md)

## Decisions

- **Q1** A per-call context. `ActionContext` gains `invoker()` (default: unknown) and `withInvoker(Invoker)`; `CthughaActionContext` returns a copy sharing all its state, so actions' casts to `TabActionContext`/`PaletteActionContext` keep working. The three places that run actions pass `ctx.withInvoker(…)`: `ParamOperations.runAction` (source `rest` or `mcp`, plus the client from Q2), `EdgeTriggeredBinding.tick` (source `trigger`, detail the trigger's name) and `KeyBindingConfig.dispatch` (source `key`, detail the key). `Invoker` is a small record of `source`, `client`, `agent` (Q6) and `detail`, e.g. `{source: "mcp", client: "claude-code"}` or `{source: "trigger", detail: "Trigger 2"}`. Only screen-config saves record it; tab-preset saves (`GeneratorRegistry.java:323`) are out of scope.
- **Q2** An explicit `X-Cthugha-Client` header, falling back to the `User-Agent` as sent, then `unknown`. The SPA sends `remote-ui` (and the Library Manager `library-manager`) from its single request wrapper (`remote-ui/src/api.ts`); an agent's MCP config sets it beside the token (e.g. `"X-Cthugha-Client": "claude-code"`), and scripts can send their own. REST reads it from the request; MCP passes it to tool calls through the transport's `contextExtractor`, since a stateless `tools/call` doesn't carry `initialize`'s `clientInfo`. The client is a label, not authentication: anyone with the token can claim any name. The docs' MCP config example includes the header.
- **Q3** Both the creator and the last save: `created: {at, by}` and `saved: {at, by}`, where `at` is an ISO-8601 timestamp and `by` the Q1 invoker (`source`, `client`, `detail`). An overwrite (Save tapped twice with the same name, which replaces the whole file in `ScreenConfigStore.save`) carries `created` over from the file it replaces and sets a new `saved`, so e.g. an agent-made config later overwritten from the phone still says an agent made it. A config saved before this feature has no `created`, and an overwrite leaves it absent rather than guessing. No full history.
- **Q4** Named configs only; `configs/.current.json` carries no attribution. It is written by `CurrentStatePersister` on its own timer thread (no action, so no invoker), it holds everyone's changes mixed together (the ct#18 event log already records who changed what), and it only writes when its serialisation changes (`CurrentStateStore.serialize`/`writeSerialized`), which a `saved.at` timestamp would defeat, causing a write every 5 s. Since it shares the `ScreenConfig` class, the new `created`/`saved` fields are omitted when null, so its format is unchanged.
- **Q5** As a one-line subtitle under each config's name in the Configs tab, e.g. "claude-code via MCP · 28 Dec 19:40 (created by remote-ui via REST · 27 Dec)", generated from the file's structured `created`/`saved` fields. It is the `ScreenConfigNode`'s description (`withDescription`), which `ParamSerializer` already sends, so agents see the same text through `describe`/`get_params`; a `UiHint` marks it to be shown as a subtitle, since the SPA otherwise shows descriptions only as an info toggle on leaves and actions (`InfoButton`), not on group headers. A config with no attribution (saved before this feature) shows no subtitle.
- **Q6** A separate `agent` field beside `client`, taken only by MCP `run_action` (the only way an agent saves a config): an optional free-text argument (e.g. "Claude Opus 5.5", or a role such as "set-builder agent"), stored as `Invoker.agent` and in the event log's `run_action` entry. The header names the app connecting, set once by the user in the MCP config (`claude-code`); the argument names the agent or model the app is running, written by the agent itself, so both are kept and neither overrides the other. Shown first in the subtitle, e.g. "Claude Opus 5.5 · claude-code via MCP · 28 Dec 19:40". The MCP server instructions and `run_action`'s description ask agents to pass it. Like the header, it is a label, not authentication.
- **Q7** Plain-text notes of a paragraph or more, no Markdown rendering. A `Save Notes` field beside `Save Name` (`ScreenConfigLibraryNode`) is written by Save into the file's new `notes` field and then cleared, so an agent does `set_value("Configs/Save Notes", …)` then `run_action("Configs/Save", agent: …)`. An overwrite with blank notes keeps the existing ones (a quick re-save from the phone doesn't wipe an agent's write-up); notes given replace them. Each saved config has a `Notes` field beside `Load`/`Delete`; changing it rewrites only that field of the file and doesn't change `saved`, which records who captured the look. Both fields are multi-line: the SPA shows them as a wrapping textarea committed on blur (a new control type, since `StringLeaf`'s plain field is one line), keeping paragraph breaks. Agents read the text as the `Notes` value through `get_params`. The notes are their own field, so the config's description stays free for the Q5/Q6 attribution subtitle.

## Open questions

_None._

## Acceptance criteria

- [x] `ActionContext` has `invoker()` and `withInvoker(Invoker)`; `ParamOperations.runAction`, `EdgeTriggeredBinding` and `KeyBindingConfig` run actions with an invoker naming their source (`rest`/`mcp`, `trigger`, `key`), client and detail (covered by tests).
- [x] MCP `run_action` takes an optional `agent` argument, kept as `Invoker.agent` beside the client, logged with the `run_action` change and shown first in the subtitle; the server instructions and the tool description ask agents to pass it (covered by a test).
- [x] The client comes from `X-Cthugha-Client`, else `User-Agent`, else `unknown`, on both REST and MCP calls; the SPA sends `remote-ui` (`library-manager` from the Library Manager) (covered by a test).
- [x] Saving a named config writes `created` and `saved` (`at`, `by`); an overwrite keeps the replaced file's `created` and leaves it absent if that file had none (covered by a test).
- [x] Save writes `Save Notes` into the config's `notes` and clears it; an overwrite with blank notes keeps the old ones; each config's `Notes` field edits them without changing `saved`; both show as a multi-line text box (covered by a test).
- [x] `configs/.current.json` is unchanged: no attribution fields, and an unchanged tree still causes no write.
- [x] Each config in the Configs tab shows a one-line attribution subtitle (none for an unattributed config), and agents see the same text as the config node's description.
- [x] `docs/SCREEN_CONFIGS.md`, `docs/REMOTE_CONTROL.md` (the header, and the MCP config example including it) and `CLAUDE.md` describe the attribution and notes.
- [x] `./gradlew test` passes.

## Appendix: Rejected alternatives

- **One client field, a tool argument overriding the header** (Q6): it would lose whichever app the header named.
- **`agent` on every tree tool** (Q6): only saves record the invoker, so the argument is taken where it is used, by `run_action`.
- **Markdown notes rendered in the phone UI** (Q7): it needed a new renderer dependency; plain text that keeps paragraph breaks is enough.
