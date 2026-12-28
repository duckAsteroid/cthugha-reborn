---
type: feature
status: draft
updated: 2026-12-28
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

## Open questions

_None._

## Acceptance criteria

_What must be true when this is done._
