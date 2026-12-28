---
type: feature
status: done
updated: 2026-12-28
tags: [agent-control]
docs_impact:
  - docs/REMOTE_CONTROL.md
  - CLAUDE.md
---
# Live quotes from an external source

## Goal

Allow quotes to be pushed live — by an agent, a script over the REST API, a trigger or a person on the phone remote — rather than only drawn from the static JSON quote files configured in `[Quotes]`. From ideas.md #10.

## Dependencies

_None._

## Related

- [18 MCP interface for agent control and scripting](18-mcp-interface-for-agent-control-and-scripting.md)

## Decisions

- A `Custom` group on the Quotes tab (`QuotesLibraryNode`) holds `Text` and `Author` string parameters and a `Show` action, following the tree's existing text-field-plus-action pattern (`Save Name` + `Save` in `ScreenConfigLibraryNode`). `Show` displays `Text`/`Author` immediately through `JCthugha.showQuote(Quote)`, exactly as picking a library quote does: the Quotes tab's render mode, transform and `Duration` apply. A blank `Author` draws no attribution line.
- Showing is an explicit action, not a side effect of editing `Text`, so changing both fields never flashes a half-updated quote and the same text can be shown again.
- Pushed quotes are not added to the library or written to any file, and the three nodes are not persisted (`withNoPersist()`) or animatable (`withNoAnimate()`).
- No dedicated endpoint: an agent or script uses the generic tree API (`PATCH /api/v1/params/Quotes/Custom/Text`, then `POST /api/v1/params/Quotes/Custom/Show`), and ct#18's `set_value`/`run_action` reach it the same way. A trigger targeting `Quotes/Custom/Show` (e.g. on `music.drop()`) shows the text on each drop.

### Implementation decisions

- `Show` with a blank `Text` does nothing apart from a notification.
- The current quote and its expiry are published together as one volatile value, so a quote shown from a server thread can't be read half-set by the GL thread or cleared by its expiry check (previously `getCurrentQuote()` could see the new quote with a stale or null expiry).

## Open questions

_None._

## Acceptance criteria

- [x] The Quotes tab has a `Custom` group with `Text`, `Author` and `Show`, each described; the group is not persisted (string parameters are never animatable).
- [x] Running `Show` displays the custom text and author for the Quotes tab's Duration, in its render mode and transform; a blank Author draws no attribution line; a blank Text shows nothing.
- [x] Showing the same text twice shows it again.
- [x] Setting `Text` and running `Show` works over the REST API (covered by a test).
- [x] `docs/REMOTE_CONTROL.md` describes pushing a quote; `CLAUDE.md`'s `QuotePhase` notes mention it.
- [x] `./gradlew test` passes.
