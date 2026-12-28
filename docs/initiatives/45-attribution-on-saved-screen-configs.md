---
type: feature
status: draft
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

## Open questions

- **Q1** How does an action learn who invoked it? E.g. a per-call `ActionContext` carrying an invoker (source `ui`/`rest`/`mcp`/`trigger`/`key`, plus client name), built by `ParamOperations`, `EdgeTriggeredBinding` and `KeyBindingConfig`, instead of the one shared context.
- **Q2** How is the agent or client identified, given the stateless MCP transport only sees `clientInfo` at `initialize`: the `User-Agent` header, an explicit header set in the client config next to the token (e.g. `X-Cthugha-Client: claude-code`, also sent by the SPA as e.g. `remote-ui`), or a tool argument?
- **Q3** What does a config record: only who last saved it (`savedAt`, `savedBy`), or also who first created it when a save overwrites an existing config?
- **Q4** Does the auto-saved current state (`configs/.current.json`, written by `CurrentStatePersister` every 5 s) carry attribution too, or only named configs?
- **Q5** Where is the attribution shown: in the Configs tab beside each config (e.g. "saved by claude-code via MCP, 28 Dec 19:40"), only in the JSON file and API, or both?

## Acceptance criteria

_What must be true when this is done._
