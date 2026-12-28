---
type: feature
status: designed
tags: [agent-control]
updated: 2026-12-28
---
# Attribution on saved screen configs

## Goal

Record who saved a screen config, so it's clear which tool (phone UI, script, MCP agent, trigger, key binding) and which agent made it, and when.

Today a saved config holds only `name`, `params`, `dynamicChildren` and `structureHash` (`screenconfig/ScreenConfig.java`), written by `ScreenConfigStore.save()` (line 86). New fields (e.g. `savedAt`, `savedBy`) can be added without breaking older files, which would simply have none.

The hard part is knowing the caller:

- Saving is the Configs tab's `Save` action (`ScreenConfigLibraryNode.java:86`). Every caller runs it with the same shared `ActionContext`, which offers only `notify()` and `rng()`: the phone UI and scripts (REST `…/execute`), agents (MCP `run_action`), triggers and key bindings are indistinguishable to it. `ParamOperations` already knows `rest` from `mcp` (it tags event log entries with it) but doesn't pass that into the action.
- Which agent is not known per call: an MCP client names itself (`clientInfo`) only in `initialize`, and the transport is stateless, so `tools/call` doesn't carry it. The phone UI and a curl script both use REST, so telling them apart needs a marker too.

## Dependencies

_None._

## Related

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md)

## Decisions

- **Q1** A per-call context. `ActionContext` gains `invoker()` (default: unknown) and `withInvoker(Invoker)`; `CthughaActionContext` returns a copy sharing all its state, so actions' casts to `TabActionContext`/`PaletteActionContext` keep working. The three places that run actions pass `ctx.withInvoker(…)`: `ParamOperations.runAction` (source `rest` or `mcp`, plus the client from Q2), `EdgeTriggeredBinding.tick` (source `trigger`, detail the trigger's name) and `KeyBindingConfig.dispatch` (source `key`, detail the key). `Invoker` is a small record of `source`, `client` and `detail`, e.g. `{source: "mcp", client: "claude-code"}` or `{source: "trigger", detail: "Trigger 2"}`. Only screen-config saves record it; tab-preset saves (`GeneratorRegistry.java:323`) are out of scope.
- **Q2** An explicit `X-Cthugha-Client` header, falling back to the `User-Agent` as sent, then `unknown`. The SPA sends `remote-ui` (and the Library Manager `library-manager`) from its single request wrapper (`remote-ui/src/api.ts`); an agent's MCP config sets it beside the token (e.g. `"X-Cthugha-Client": "claude-code"`), and scripts can send their own. REST reads it from the request; MCP passes it to tool calls through the transport's `contextExtractor`, since a stateless `tools/call` doesn't carry `initialize`'s `clientInfo`. The client is a label, not authentication: anyone with the token can claim any name. The docs' MCP config example includes the header.
- **Q3** Both the creator and the last save: `created: {at, by}` and `saved: {at, by}`, where `at` is an ISO-8601 timestamp and `by` the Q1 invoker (`source`, `client`, `detail`). An overwrite (Save tapped twice with the same name, which replaces the whole file in `ScreenConfigStore.save`) carries `created` over from the file it replaces and sets a new `saved`, so e.g. an agent-made config later overwritten from the phone still says an agent made it. A config saved before this feature has no `created`, and an overwrite leaves it absent rather than guessing. No full history.
- **Q4** Named configs only; `configs/.current.json` carries no attribution. It is written by `CurrentStatePersister` on its own timer thread (no action, so no invoker), it holds everyone's changes mixed together (the ct#18 event log already records who changed what), and it only writes when its serialisation changes (`CurrentStateStore.serialize`/`writeSerialized`), which a `saved.at` timestamp would defeat, causing a write every 5 s. Since it shares the `ScreenConfig` class, the new `created`/`saved` fields are omitted when null, so its format is unchanged.
- **Q5** As a one-line subtitle under each config's name in the Configs tab, e.g. "claude-code via MCP · 28 Dec 19:40 (created by remote-ui · 27 Dec)", generated from the file's structured `created`/`saved` fields. It is the `ScreenConfigNode`'s description (`withDescription`), which `ParamSerializer` already sends, so agents see the same text through `describe`/`get_params`; a `UiHint` marks it to be shown as a subtitle, since the SPA otherwise shows descriptions only as an info toggle on leaves and actions (`InfoButton`), not on group headers. A config with no attribution (saved before this feature) shows no subtitle.

## Open questions

_None._

## Acceptance criteria

- [ ] `ActionContext` has `invoker()` and `withInvoker(Invoker)`; `ParamOperations.runAction`, `EdgeTriggeredBinding` and `KeyBindingConfig` run actions with an invoker naming their source (`rest`/`mcp`, `trigger`, `key`), client and detail (covered by tests).
- [ ] The client comes from `X-Cthugha-Client`, else `User-Agent`, else `unknown`, on both REST and MCP calls; the SPA sends `remote-ui` (`library-manager` from the Library Manager) (covered by a test).
- [ ] Saving a named config writes `created` and `saved` (`at`, `by`); an overwrite keeps the replaced file's `created` and leaves it absent if that file had none (covered by a test).
- [ ] `configs/.current.json` is unchanged: no attribution fields, and an unchanged tree still causes no write.
- [ ] Each config in the Configs tab shows a one-line attribution subtitle (none for an unattributed config), and agents see the same text as the config node's description.
- [ ] `docs/SCREEN_CONFIGS.md`, `docs/REMOTE_CONTROL.md` (the header, and the MCP config example including it) and `CLAUDE.md` describe the attribution.
- [ ] `./gradlew test` passes.
