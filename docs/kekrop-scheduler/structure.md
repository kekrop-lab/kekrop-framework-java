### SCHEDULER-STRUCTURE-1 — kekrop-scheduler is the lib half of the scheduler pair, with the root package org.kekrop.scheduler
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1, FRAMEWORK-LOGGING-1

`kekrop-scheduler` holds the `@Every` annotation, the job registrar SPI and the lifecycle module that runs the jobs; it ships into the application. Its sibling `kekrop-scheduler-handler` holds the build-time checks and the registrar codegen and never reaches the application runtime. Where the module logs, it logs only through `KekropLogger` (FRAMEWORK-LOGGING-1).

### SCHEDULER-STRUCTURE-2 — kekrop-scheduler depends on the lifecycle, metrics and logger modules and on no database or web module
- **kind:** info
- **depends:** SCHEDULER-STRUCTURE-1, LIFECYCLE-STRUCTURE-1, FRAMEWORK-MODULES-3

Direct dependencies on `kekrop-*` modules: `kekrop-lifecycle`, `kekrop-metrics` and `kekrop-logger` (which brings `kekrop-api`). The module must not depend on `kekrop-database*`, `kekrop-web*`, `kekrop-engine`, `kekrop-bytecode` or `kekrop-model`: a job reaches its database through the application's own code, so the scheduler stays usable in an application without a database or a web server.

### SCHEDULER-STRUCTURE-3 — The lifecycle module is discovered through the ServiceLoader file like the other runtime modules
- **kind:** req
- **depends:** SCHEDULER-MODULE-1, LIFECYCLE-MODULE-1, LIFECYCLE-DISCOVERY-1

The module registers `KekropSchedulerModule` in `META-INF/services/org.kekrop.lifecycle.KekropModule`, so the lifecycle loader finds it with no application code naming it. The file is hand-written.
