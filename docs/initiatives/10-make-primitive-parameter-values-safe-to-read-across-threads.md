---
type: bug
status: done
updated: 2026-12-28
docs: [docs/PARAMS.md]
docs_impact:
  - docs/PARAMS.md
---
# Make primitive parameter values safe to read across threads

## Goal

Parameter values are written from Javalin HTTP threads (`ParamValues.applyText` → `setValue`) and the render thread (bindings → `setNormalisedValue`), and read on the render thread's hot path and on `TranslationRegenerator`'s background thread. The primitive `value` fields of `DoubleParameter`, `IntegerParameter`, `LongParameter` and `BooleanParameter` were plain, so nothing guaranteed a reader saw another thread's write (PERFORMANCE_REVIEW.md #16; `StringParameter` and `ScriptParameter` already used `volatile`). They are now `volatile`, and `BooleanParameter` has the primitive `setNormalisedValue` override it lacked (PERFORMANCE_REVIEW.md #15).

## Dependencies

_None._

## Decisions

- **Q1** Yes: every primitive value field in `params/values/` is made `volatile` — `DoubleParameter.value`, `IntegerParameter.value`, `BooleanParameter.value` and `LongParameter.value` (the last is read by `TranslationRegenerator`'s background thread through `Hurricane`/`Space`'s `Speed`, and `volatile` also rules out a split 64-bit write). Subclasses (`GeometricDoubleParameter`, `ObjectParameter`, `EnumParameter`) inherit the fix. The fields stay public; the ~259 direct `.value` reads are unchanged.

## Open questions

_None._

## Acceptance criteria

- [x] `DoubleParameter.value`, `IntegerParameter.value`, `BooleanParameter.value` and `LongParameter.value` are `volatile`; no primitive value field in `params/values/` is left plain.
- [x] `BooleanParameter` overrides `setNormalisedValue(double)`: it sets the field directly without boxing (≥ 0.5 is on, matching `setValue`'s rounding) and fires change listeners.
- [x] A unit test covers the `BooleanParameter.setNormalisedValue` override (0, just below and at 0.5, 1; listeners fire) — `BooleanParameterTest`.
- [x] `./gradlew test` passes.
