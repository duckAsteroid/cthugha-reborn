---
type: feature
status: done
updated: 2026-12-28
tags: [agent-control, remote-ui]
docs: [docs/PARAMS.md, docs/REMOTE_CONTROL.md, CLAUDE.md]
docs_impact:
  - docs/PARAMS.md
  - docs/REMOTE_CONTROL.md
  - CLAUDE.md
---
# Browsable documentation of the parameter tree

## Goal

A browsable reference to the parameter tree for people and agents: every parameter path (the IDs bindings, key bindings and the REST API target) with its type, range, default, options, key bindings and description, plus documentation of how to create the parts of the tree that exist only at runtime (waves, animation packages, tab generators). One Java model, `ParamReference`, serves the REST API, the dump and the Library Manager's Reference page, and is what ct#18's MCP describe tool returns. From ideas.md #8.

## Dependencies

_None._

## Decisions

- **Q1** A shared Java-side reference model, `ParamReference` (`reference/`): a flat list of entries, one per remote-visible node, keyed by full path (e.g. `Wave/Oscilloscope 1/Transform/Zoom`), built from the live tree on each request. It is served at `GET /api/v1/reference`, written by `--dump-format=reference`, rendered by the desktop Library Manager's Reference page, and is the model ct#18's MCP describe tool returns.
- **Q2** Each entry carries the node's contract: `path`, `type` (`NodeType`), `min`, `max`, `default` (`AbstractValue.getDefaultValue()`, new, implemented by every value type), `scale` (the `SCALE` hint), enum `options`, `animatable`, `persisted` (false when the node or an ancestor is `withNoPersist()`), `keys` (the `[keys]` combinations targeting the path) and `description`; fields that don't apply are omitted. Live state — `value`, `controlled`, `animation`, `triggers` — is added only on request (`?live=true`, `--dump-live`), copied from `ParamSerializer`'s output for the node so it has the same shapes as `GET /api/v1/params`.

  Example: `{ "path": "Wave/Oscilloscope 1/Transform/Zoom", "type": "DOUBLE", "min": 0.25, "max": 4.0, "default": 1.0, "scale": "geometric", "animatable": true, "persisted": true, "keys": [], "description": "…" }`.
- **Q3** A `templates` section documents each kind of subtree created at runtime — `wave` (`WaveSystem`), `animation` (every transform's `AnimationList`) and `generator` (every `GeneratorRegistry`: the main table and the pulse layer). Each template gives the kind's description, the live parent paths and the naming rule, the create and remove steps as `set`/`run` operations with placeholders (e.g. set `{parent}/New Type` to `{option index}`, run `{parent}/New Wave`), and every option with its index, name, label, instance name, description and entries relative to the instance. Option entries come from detached instances (`WaveType.newInstance`, `AnimationType.newInstance`, `GeneratorRegistry.getSources()`); a test confirms building the reference leaves the live tree unchanged.
- **Q4** Every option is described on its own node: `WaveType.description()` and `AnimationType.description()` (set on every instance), and a `withDescription` in each of the 30 generators that lacked one (with a class javadoc where missing). `ParamReferenceTest` builds the app's full tree from `JCthugha.createPhases()` plus every template and fails on any remote-visible value, action or template option without a description; filling the gaps it found also described the shared `Reset`, `Delete` and add actions, `ColorParam`'s R/G/B, the remaining wave `enabled` flags, the General toolbar and tab-step actions, Flash White and the video playback settings.

### Implementation decisions

- The endpoint is `GET /api/v1/reference`, not `/api/v1/params/reference`, so it can't collide with a node named "reference" under the `/api/v1/params/*` routes.
- Enums are set by option index (`ParamValues.applyText` parses a number), so templates' create steps and option entries give the index.
- `RemoteServer.setKeyRegistry` hands the key registry to the server once `[keys]` is registered; the constructor is unchanged.
- The dump moved from the end of `init()` to the end of `registerKeys()`: render-core calls `registerKeys()` after `init()`, so dumps were written before any key binding existed and never showed keys.
- With keys now dumped, `CTRL` in `[keys]` turned out to parse to a `null` modifier (render-core names it `CONTROL`, from `GLFW_MOD_CONTROL`); `KeyBindingConfig` now maps `CTRL` to `CONTROL`, which also makes `CTRL+PRINT_SCREEN` (Record 5s) a real Control binding.

## Appendix: Rejected alternatives

- **A UI-only reference view over `/api/v1/params`** — agents and the dump would get nothing, and every client would rebuild paths from nested names.
- **A generated file only** (a new dump format kept in `docs/`) — a snapshot of one launch that goes stale and can't be browsed live.
- **Live state always included** — the reference would change from moment to moment; live state is opt-in instead.
- **Live instances only, no templates** — the reference would document only what already exists, so nobody could learn what a Spectrum wave, an Orbit package or the Ripple generator offers before creating one.
- **Leaving missing descriptions visible, or a warning-only check** — agents would plan from undocumented options, and gaps would accumulate silently.

## Open questions

_None._

## Acceptance criteria

- [x] A Java reference model builds, from the live tree, a flat list of entries — one per remote-visible node, keyed by full path — with `path`, `type`, `min`, `max`, `default`, `scale`, `options`, `animatable`, `persisted`, `keys` and `description`, omitting fields that don't apply.
- [x] `AbstractValue` exposes `getDefaultValue()`, implemented by every value type.
- [x] The model includes a `templates` section for wave instances, animation packages and tab generators, each giving the kind's description, where instances live and how they are named, how to create and remove one as path operations, every option with its description, and each option's entries relative to the instance. Templates are built from detached instances; building them leaves the live tree and running state unchanged (covered by a test).
- [x] With the live option, each entry also carries `value`, `controlled`, `animation` and `triggers` in the same shapes as `/api/v1/params`; without it, none of them appear.
- [x] `GET /api/v1/reference` (with `?live=true`) serves the model behind the existing bearer-token auth.
- [x] A `--dump-format` value (`reference`, with `--dump-live`) writes the same model to the dump file.
- [x] The desktop Library Manager has a searchable reference page rendering the model, entries and templates, searchable by path and description.
- [x] Every wave type, animation package and tab generator has a one-sentence description on its own node.
- [x] A unit test builds the default tree plus every template and fails on any remote-visible value, action or option node with a blank description; it passes.
- [x] `docs/PARAMS.md` and `docs/REMOTE_CONTROL.md` describe the reference model, endpoint and dump format; `CLAUDE.md` mentions them.
- [x] `./gradlew test` passes.
