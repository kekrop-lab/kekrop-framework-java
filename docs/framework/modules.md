### FRAMEWORK-MODULES-1 — The core modules depend strictly downward: model, bytecode, engine, maven-plugin
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3

`kekrop-model` knows nothing about the Class-File API or Maven. `kekrop-bytecode` depends on `kekrop-model`. `kekrop-engine` depends on `kekrop-bytecode` (the model reaches it through bytecode) and knows nothing about Maven. `kekrop-maven-plugin` depends on `kekrop-engine` (and also has a compile dependency on `kekrop-lifecycle`). The spine is `model <- bytecode <- engine <- maven-plugin`.

### FRAMEWORK-MODULES-2 — The engine is its own module so its logic is tested without Maven
- **kind:** info

The engine takes an `EngineInput` (class folder plus class loader) and can run from a plain `main()` or a test; the plugin stays a thin facade that only supplies that input from the Maven build. Maven is slow and awkward inside tests, and the engine is the trickiest part of the framework.

### FRAMEWORK-MODULES-3 — kekrop-api, kekrop-paging, kekrop-lifecycle and kekrop-metrics are leaves off the spine
- **kind:** info
- **depends:** API-DEPENDENCY-1, LIFECYCLE-STRUCTURE-1, PAGING-STRUCTURE-1, METRICS-ISOLATION-3

None of the four depends on the build-time spine or on a feature module; `kekrop-lifecycle` depends on `kekrop-logger` and, through it, `kekrop-api`, and none of the other three depends on another framework module. `kekrop-api` is depended on by the `kekrop-<feature>` lib modules (API-DEPENDENCY-1), `kekrop-lifecycle` by every module that participates in the runtime lifecycle (LIFECYCLE-STRUCTURE-1), `kekrop-paging` by the modules that use its page type (PAGING-STRUCTURE-1). `kekrop-metrics` depends only on Micrometer, hidden behind its own API (METRICS-ISOLATION-3).

### FRAMEWORK-MODULES-4 — The engine references the @KekropTrigger marker by name only, never through a dependency
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, FRAMEWORK-MATCHING-4, API-DEPENDENCY-2

`kekrop-engine` has no production dependency on `kekrop-api`: it recognizes the marker by its fully-qualified name read from bytecode. The rule and its reason are API-DEPENDENCY-2.

### FRAMEWORK-MODULES-5 — kekrop-monitor and the metrics consumers hang off the leaves, never off web
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, MONITOR-SERVER-2, METRICS-ISOLATION-5

`kekrop-monitor` (health and readiness service port) depends on `kekrop-lifecycle` and `kekrop-metrics` only, so it has no dependency on `kekrop-web` and no Jetty (MONITOR-SERVER-2). `kekrop-database-core` and `kekrop-web-core` depend on `kekrop-metrics` for their connection-pool, query and HTTP metrics (METRICS-ISOLATION-5). `kekrop-database`, `kekrop-database-core` and `kekrop-reference` depend on `kekrop-paging`; `kekrop-reference` never depends on `kekrop-database`.

### FRAMEWORK-MODULES-6 — Every feature module is a lib, a handler, or (database, web) a runtime core beside them
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1, FRAMEWORK-PAIRS-6, FRAMEWORK-PAIRS-7

Logging: `kekrop-logger` (annotation `@Loggable`, runtime facade; depends only on the `kekrop-api` marker) and `kekrop-logger-handler`. Database: `kekrop-database` (api), `kekrop-database-core` (neutral runtime engine), `kekrop-database-postgres` (first `Dialect`), `kekrop-database-handler`. Web: `kekrop-web` (api), `kekrop-web-core` (Jetty and Jackson runtime), `kekrop-web-handler`. Reference data: `kekrop-reference` and `kekrop-reference-handler`. Scheduled jobs: `kekrop-scheduler` (annotation `@Every`, registrar SPI and the lifecycle module that runs the jobs) and `kekrop-scheduler-handler`.

### FRAMEWORK-MODULES-7 — The test rigs are test-only reactor modules and are never published release artifacts
- **kind:** info

`kekrop-database-it`, `kekrop-database-e2e`, `kekrop-web-e2e`, `kekrop-mail-e2e` and `kekrop-scheduler-e2e` are standing oracles of their feature: an integration-test rig, and four `maven-invoker` acceptance sandboxes that run the real plugin over sample code (and, for database, web and scheduler, the real handler). The four e2e modules are built only in an opt-in profile. `kekrop-database-testkit` is different: it is a published test-support artifact for external consumers.

### FRAMEWORK-MODULES-8 — The sample and broken-sample fixtures have no module folder under docs
- **kind:** info

`kekrop-sample`, `kekrop-sample-handler` and `kekrop-broken-sample` are build-time fixtures that exist only to feed the `kekrop-maven-plugin` module's own `src/it` acceptance harness (the last one carries a deliberately malformed handler descriptor, proving the plugin fails the build fast). They carry no public contract, so they have no module folder under `docs/`.

### FRAMEWORK-MODULES-9 — kekrop-scheduler hangs off the lifecycle, metrics and logger leaves, never off database or web
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, FRAMEWORK-MODULES-5, SCHEDULER-STRUCTURE-2

`kekrop-scheduler` depends on `kekrop-lifecycle`, `kekrop-metrics` and `kekrop-logger` only (SCHEDULER-STRUCTURE-2), so a scheduled job works in an application with neither a database nor a web server; the job's own code reaches the database.

### FRAMEWORK-MODULES-10 — kekrop-web-idempotency joins web, database and scheduler so that kekrop-web-core stays free of the database feature
- **kind:** info
- **depends:** WEB-IDEMPOTENCY-STRUCTURE-2

`kekrop-web-idempotency` depends on `kekrop-web-core`, `kekrop-database-core` and `kekrop-scheduler` (WEB-IDEMPOTENCY-STRUCTURE-2). No existing module depends on it, and `kekrop-web-core` takes no dependency on the database feature.

### FRAMEWORK-MODULES-11 — kekrop-enum-code is a zero-dependency leaf of its own so that any module can use @Code, even one without web
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, ENUM-CODE-STRUCTURE-2, WEB-CORE-STRUCTURE-1

`kekrop-enum-code` holds the `@Code` annotation for an enum constant's external code and depends on nothing (ENUM-CODE-STRUCTURE-2). It stands alone because the enums that carry `@Code` live in modules with no web dependency, and `kekrop-api`, the trigger-marker leaf, is not a home for it. `kekrop-web-core` depends on it (WEB-CORE-STRUCTURE-1).
