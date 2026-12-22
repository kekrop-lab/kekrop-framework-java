### ENGINE-DIAGNOSTIC-1 — A trigger annotation is recognized by the literal name of its marker
- **kind:** info
- **depends:** API-TRIGGER-6

A "Kekrop trigger annotation lacking a handler" is one whose annotation type carries the `@KekropTrigger` meta-marker of `kekrop-api` (API-TRIGGER-6). The engine recognizes it by the literal string `org.kekrop.api.KekropTrigger`: it does not import `KekropTrigger`, does not use `KekropTrigger.class.getName()`, and has no production compile dependency on `kekrop-api`; `kekrop-api` is on its test scope only. The annotation type's own `.class` is resolved through the run's class loader and probed by name, never classloaded.

### ENGINE-DIAGNOSTIC-2 — An unhandled trigger annotation on a class yields a WARN naming the annotation
- **kind:** req
- **depends:** ENGINE-DIAGNOSTIC-1, FRAMEWORK-MATCHING-8

When a scanned class carries a `@KekropTrigger`-marked annotation for which no loaded handler exists, `UnhandledTriggerDiagnostic.inspect` logs one WARN through `EngineLog` naming the annotation fully-qualified name. An ordinary annotation, not marked as a trigger, yields no WARN. The message also names the class file and hints at a missing handler dependency on the plugin classpath, the forgotten-handler silent failure this diagnostic exists for.

### ENGINE-DIAGNOSTIC-3 — The WARN is emitted once per annotation per run
- **kind:** req
- **depends:** ENGINE-DIAGNOSTIC-2, FRAMEWORK-MATCHING-8

`UnhandledTriggerDiagnostic` is built fresh per run, so its trigger memo (annotation name to is-trigger, one resolve per distinct annotation) and its warned-set are per-run by construction: N classes carrying the same unhandled trigger annotation produce one WARN, not N.

### ENGINE-DIAGNOSTIC-4 — An annotation type absent from the classpath is skipped silently
- **kind:** req
- **depends:** ENGINE-DIAGNOSTIC-2, FRAMEWORK-MATCHING-8

When the annotation type's `.class` is not served by the class loader (`getResourceAsStream` returns `null`), the annotation is not a known trigger and nothing is logged. `getResourceAsStream` is used, not `getResource`, so a loader that hides the resource yields the silent skip.

### ENGINE-DIAGNOSTIC-5 — A loaded handler silences the diagnostic and still applies
- **kind:** req
- **depends:** ENGINE-DIAGNOSTIC-2

An annotation owned by a loaded handler is never reported, and the handler still runs on the class.

### ENGINE-DIAGNOSTIC-6 — The diagnostic is best-effort and never fails a build
- **kind:** info
- **depends:** ENGINE-DIAGNOSTIC-4

A read or parse failure while probing the annotation type (`IOException`, `BytecodeException`) is swallowed as "not a trigger". The diagnostic only ever adds a WARN and never throws. Severity is WARN. The instance is not thread-safe, because the engine pass is single-threaded.

### ENGINE-DIAGNOSTIC-7 — The diagnostic fires only on the cheap-path exit of a class without handled annotations
- **kind:** info
- **depends:** ENGINE-DIAGNOSTIC-2

It reuses the single probe scan at the early exit of a class carrying no handled annotation. The `matching.isEmpty()` exit is not a site, because a handler for that annotation exists. A class carrying both a handled and an unhandled-trigger annotation goes to the model path and is not inspected; the per-name dedup still surfaces that annotation from any handler-free class.
