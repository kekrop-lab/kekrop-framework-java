### METRICS-ISOLATION-1 — No public method or constructor of a public class accepts or returns a Micrometer type
- **kind:** req

For every public class in `org.kekrop.metrics`, no public method has a return type or a parameter type in `io.micrometer` or a sub-package of it, and no public constructor has such a parameter type. The build fails the moment a change reintroduces one. The check reads the compiled class files (ArchUnit); it inspects the raw return and parameter types of methods and the parameter types of constructors, not fields, generic arguments or `throws` clauses.

### METRICS-ISOLATION-3 — API and implementation are one module and Micrometer arrives transitively in every consumer
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3

Metrics are always on, the same way the service port is, so the transitive Micrometer dependency is accepted. There is no separate `kekrop-metrics-core` or handler module, because the feature generates no code and needs no build-time handler (see FRAMEWORK-MODULES-3 for the module's place in the map).

### METRICS-ISOLATION-4 — The public surface stays at counter, timer and gauge with flat string tags
- **kind:** info
- **depends:** METRICS-ISOLATION-1

No Micrometer-specific extra is passed through: no percentile histograms, no distribution configuration, no `MeterFilter`. The system does not expose such a capability through this API.

### METRICS-ISOLATION-5 — Hiding the engine exists so it can be swapped without touching a consumer
- **kind:** info
- **depends:** METRICS-ISOLATION-1, FRAMEWORK-MODULES-5

Because no Micrometer type crosses the public API, the engine can be replaced, even by a hand-written one, without changing any consumer: `kekrop-web-core`, `kekrop-database-core` or an application's own code (FRAMEWORK-MODULES-5).
