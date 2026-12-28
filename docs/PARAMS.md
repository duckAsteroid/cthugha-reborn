# Parameter System

The `params` package provides a hierarchical, typed, runtime-tunable parameter tree used throughout Cthugha Reborn. Every major component exposes its tuneable state as nodes in this tree, which is then driven by the animation system, exposed via keyboard bindings, and pushed to remote browser clients over SSE.

---

## Node tree structure

Nodes follow the **Composite** pattern. Interior nodes group child nodes; leaf nodes hold values or represent actions.

```
Node (interface)
├─ ParamNode               — composite grouping node (NodeType.CONTAINER)
│  ├─ AbstractValue           — leaf: bounded numeric value
│  │  ├─ BooleanParameter     — on/off flag (0 or 1 numerically)
│  │  ├─ DoubleParameter      — bounded double; supports range remapping
│  │  ├─ IntegerParameter     — bounded int
│  │  ├─ LongParameter        — bounded long
│  │  └─ ObjectParameter      — arbitrary object stored as an index
│  │     └─ EnumParameter     — specialisation for enum types / ordered lists
│  ├─ StringValue             — leaf: mutable String (no min/max)
│  │  └─ StringParameter
│  ├─ ContainerNode           — anonymous grouping wrapper (no logic)
│  └─ AbstractAction          — leaf: invokable operation (NodeType.ACTION)
└─ NodeType                   — enum discriminator (CONTAINER, BOOLEAN, DOUBLE, …, ACTION)
```

Sub-packages:

| Package | Contents |
|---|---|
| `params.values` | Concrete typed leaf nodes |
| `params.action` | Action system: `Action`, `AbstractAction`, `ActionContext` |
| `params.transform` | 2-D transform composites: `XYParam`, `PerspectiveParams`, `TransformParams` |
| `params.transform.animation` | Animation packages stacked on a transform: `AnimationList`, `AnimationPackage`, `AnimationType`, `TransformOffsets` |

---

## Defining parameters

Declare child parameters as `public` fields. The no-arg constructor discovers them automatically via reflection:

```java
public class MyRenderer extends ParamNode {
    public final DoubleParameter speed = new DoubleParameter("Speed", 0.0, 10.0, 1.0);
    public final BooleanParameter enabled = new BooleanParameter("Enabled", true);

    // no-arg: name = simple class name, children discovered from public Node fields
    public MyRenderer() {}
}
```

Or call `initChildren(...)` explicitly from a named constructor:

```java
public MyRenderer(String name) {
    super(name);
    initChildren(speed, enabled);
}
```

### Reading values across threads

Values are written from remote HTTP threads (`ParamValues.applyText` → `setValue`) and from the render thread (bindings, via `setNormalisedValue`), and read on the render thread and on background threads such as `TranslationRegenerator`'s. Every value field in `params/values/` is `volatile` (`DoubleParameter`, `IntegerParameter`, `LongParameter` and `BooleanParameter`'s primitive `value`, and `StringParameter`'s), so a reader on any thread sees the latest write, and hot paths can read the public `value` field directly without a lock or boxing. `volatile` makes single reads and writes safe, not read-modify-write sequences: change a value with one `setValue`/`setNormalisedValue` call, never `p.value += …` from more than one thread. Every primitive type overrides `setNormalisedValue(double)` so a binding drives it without boxing; `BooleanParameter` treats a fraction `>= 0.5` as on, the same rounding as `setValue`.

---

## Actions

Actions are invokable leaf nodes. They appear as buttons in the remote UI and can be bound to keyboard shortcuts.

```java
new AbstractAction("Save preset", ctx -> {
    if (ctx instanceof TabActionContext tctx) {
        tctx.tabStore().save(tctx.currentBuffer(), tctx.resolution());
        ctx.notify("Saved");
    }
});
```

`ActionContext` is intentionally minimal (`notify`, `rng`). Domain-specific sub-interfaces in each package extend it:

| Interface | Package | Adds |
|---|---|---|
| `TabActionContext` | `tab` | `tabStore()`, `registry()`, `currentBuffer()`, `loadTabBuffer()` |
| `PaletteActionContext` | `map` | `currentPalette()`, `loadPalette()` |
| `CthughaActionContext` | `display` | top-level composite; implements all sub-interfaces |

Action bodies cast to the sub-interface they need. Sensitive actions (e.g. Quit) should be marked `withNoRemote()`.

---

## Change events

Two layers of change notification propagate outward from leaf value nodes:

```
AbstractValue.setValue(...)
  │
  ├─ fires AbstractValue.changeListeners   (leaf-level, Runnable)
  │    └─ used by RemoteEventBroadcaster to enqueue per-client SSE events
  │
  └─ fires ParamNode.fireSubtreeListeners(path)
       └─ bubbles up through every ancestor in the tree
            └─ used by RemoteEventBroadcaster to subscribe to subtrees
```

**Leaf listeners** (`AbstractValue.addChangeListener`) notify when a single parameter changes.

**Subtree listeners** (`ParamNode.addSubtreeListener`) notify any ancestor when any descendant changes, receiving the full slash-delimited path of the changed node. The remote SSE broadcaster attaches one subtree listener per connected browser client.

---

## Animation system

`AnimationSystem` and `AnimationBinding` (in `animation/`) drive any `AbstractValue` from a render-core `WaveFunction`. Each frame, `AnimationBinding.tick()`:

1. Evaluates the sine wave at the current `frequency` and `phase` parameters.
2. Maps the `[-1, 1]` output to `[0, 1]`.
3. Calls `target.setNormalisedValue(...)`, which maps the fraction linearly to `[min, max]`.

`AbstractValue.setControlled(true)` is called when a binding is active; the remote UI uses this to grey out controlled parameters.

```java
// Wire a parameter to a 0.3 Hz sine wave
animationSystem.addBinding("Speed oscillator", myRenderer.speed, 0.3);
```

---

## Remote API exposure

Every node in the tree is serialised to JSON by `ParamSerializer` and exposed via the Javalin HTTP server. Two mechanisms gate visibility:

- **`isRemoteAllowed()`** — returns `false` after calling `withNoRemote()`. The serialiser omits the node from the JSON payload; the server returns 403 for any direct request targeting it.
- **`UiHint`** — key/value strings attached via `withUiHint(key, value)` that tell the React UI how to render a node (widget type, icon, whether to skip children inline, etc.).

```java
myParam
    .withUiHint(UiHint.CONTROL_TYPE, UiHint.SLIDER)
    .withUiHint(UiHint.ICON, "rotate-cw");

sensitiveAction.withNoRemote();
```

A node can also carry a `description` string via `withDescription(...)`, included in the JSON payload
when non-blank. It's for people and agents reading the tree, not code — nothing parses it — but every
remote-visible value and action must have one: `ParamReferenceTest` builds the full tree plus every
template option and fails on any that is blank (see [Parameter reference](#parameter-reference)). Because `withDescription`/`withUiHint`/etc. return `ParamNode` (not the concrete subtype), chain
them as separate statements rather than on a typed field declaration:

```java
public DoubleParameter zoom = new DoubleParameter("Zoom", 50, 4000, 250);

public MyGenerator() {
    // ...
    zoom.withDescription("Pixels per unit of the complex plane. Higher = more magnified.");
}
```

The remote UI renders it as a tap-to-expand info toggle next to the control (`InfoButton` in
`remote-ui/src/components`) rather than a hover tooltip, since the primary client is a phone.

See `REMOTE_CONTROL.md` for the full remote API design.

## Parameter reference

`ParamReference` (`reference/`) turns the live tree into documentation: a JSON object served by
`GET /api/v1/reference`, written by `--dump-params --dump-format=reference`, and shown on the
Library Manager's Reference page. It has two parts.

**`entries`** — one per remote-visible node, in tree order, keyed by its full `path` (root excluded:
the same path bindings, `[keys]` and the REST API use). Each carries the node's contract, omitting
fields that don't apply:

| Field | Meaning |
|---|---|
| `path`, `type` | full path and `NodeType` (`DOUBLE`, `ENUM`, `ACTION`, `CONTAINER`, …) |
| `min`, `max`, `default` | range and `AbstractValue.getDefaultValue()`, as numbers (booleans are 0/1) |
| `scale` | the `SCALE` hint, `log` or `geometric`, when the range isn't linear |
| `options` | enum labels; an enum is set by option **index** (`ParamValues.applyText` parses a number) |
| `animatable` | whether a continuous binding may drive it (`isAnimatable()`) |
| `persisted` | whether screen configs capture it (false when it or an ancestor is `withNoPersist()`) |
| `keys` | `[keys]` combinations bound to this path, e.g. `["CONTROL+PRINT_SCREEN"]` |
| `description` | the node's `withDescription` text |

```json
{ "path": "Wave/Oscilloscope 1/Transform/Zoom", "type": "DOUBLE", "min": 0.25, "max": 4.0,
  "default": 1.0, "scale": "geometric", "animatable": true, "persisted": true, "keys": [],
  "description": "…" }
```

Asked for `live` (`?live=true`, `--dump-live`), value and action entries also carry `value`,
`controlled`, `animation` and `triggers`, in the same shapes as `GET /api/v1/params`.

**`templates`** — one per kind of subtree created at runtime: `wave` (`WaveSystem`), `animation`
(every transform's `AnimationList`) and `generator` (every `GeneratorRegistry`: the main table and
the pulse layer). Each gives the kind's `description`, the live `parents` its instances sit under,
how instances are named (`naming`), how to create one and remove one as API steps (`create`,
`remove`: `set` a path to a value, `run` an action; `{parent}`, `{instance}` and `{option index}` are
placeholders), and its `options`. Each option has its `index`, enum `name`, `label`, the
`instanceName` its node gets, a `description`, and its `entries` with paths relative to the instance.
For example, to add a Spectrum wave: set `Wave/New Type` to `2`, then run `Wave/New Wave`; the new
`Wave/Spectrum 1` then has the entries the `SPECTRUM` option lists. Option entries are read from
detached instances built the way the app builds them (`WaveType.newInstance`,
`AnimationType.newInstance`, the generators `GeneratorRegistry.getSources()` holds), so building the
reference never changes the live tree. Option descriptions come from `WaveType.description()` and
`AnimationType.description()` (set on every instance's node) and each generator's own
`withDescription`.

---

A third, independent gate — `isPersistExcluded()` / `withNoPersist()` — controls whether a node is
included when the whole tree is captured as a named "screen config" snapshot. It's deliberately
kept separate from `getUiHints()` since that map is serialised to the browser on every tree fetch,
while persistence exclusion is a backend-only concern. See `SCREEN_CONFIGS.md`.

---

## Data flow summary

```
Keyboard binding
  └─ Action.execute(ctx)
       └─ modifies state directly

AnimationSystem.tick()  (once per render frame)
  └─ AnimationBinding.tick()
       └─ AbstractValue.setNormalisedValue(...)
            └─ setValue(...)
                 ├─ AbstractValue.changeListeners  → RemoteEventBroadcaster (enqueue SSE)
                 └─ ParamNode.subtreeListeners  → RemoteEventBroadcaster (per subtree SSE)

RemoteServer  (Javalin HTTP)
  ├─ GET  /params          → ParamSerializer serialises full tree to JSON
  ├─ POST /params/{path}   → resolves node by path, calls setValue / execute
  └─ SSE  /events          → RemoteEventBroadcaster flushes queued events per client
```
