### SCHEDULER-E2E-MECHANISM-1 — The module is built only when the root-pom scheduler-e2e profile is active
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7

The profile `scheduler-e2e` of the root `pom.xml` has the single effect of adding `<module>kekrop-scheduler-e2e</module>` to the reactor (`mvn -Pscheduler-e2e -pl kekrop-scheduler-e2e -am verify`). A plain `mvn verify` never builds the module, because the acceptance-sandbox build is meaningfully slower than the rest of the reactor's `verify`.

### SCHEDULER-E2E-MECHANISM-2 — The module is never published and holds only the src/it sandboxes
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-1

`maven.install.skip` and `maven.deploy.skip` are `true`, and `dependency-check.skip` is `true` (never published, so out of the scan scope). The module has no `src/main` and no `src/test/java` at its own root: its content is the standalone sandbox projects under `src/it`.

### SCHEDULER-E2E-MECHANISM-3 — Each sandbox is a standalone Maven project built by a real Maven through the real plugin, wired as a consumer would wire the feature
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-1, SCHEDULER-STRUCTURE-1, SCHEDULER-STRUCTURE-3, WEB-E2E-MECHANISM-2, SCHEDULER-HANDLER-DISCOVERY-3

Each directory under `src/it` is driven by `maven-invoker-plugin` (the mechanism of WEB-E2E-MECHANISM-2) as a nested reactor seeded with the freshly built framework artifacts. The sandbox depends on `kekrop-scheduler`, `kekrop-scheduler-handler` is resolved by the plugin through the descriptor of `kekrop-scheduler` (SCHEDULER-HANDLER-DISCOVERY-3) and listed nowhere in the sandbox, and the build runs the `kekrop-maven-plugin` `generate` goal. The sandbox ships no `META-INF/services/org.kekrop.scheduler.KekropJobRegistrar` file and no hand-written registrar. A sandbox runs in a forked, separate Maven process, never as a sibling of the framework reactor.

### SCHEDULER-E2E-MECHANISM-4 — The module needs no database and no external service
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-3, SCHEDULER-STRUCTURE-2

The sandboxes depend on no `kekrop-database*` and no `kekrop-web*` module. A job records its runs in memory of the application process, and the suite reads that record directly. No environment variable, service container or network address is read.

### SCHEDULER-E2E-MECHANISM-5 — The application is started by KekropLifecycle.start as a consumer starts it, with a test module beside the scheduler
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-3, SCHEDULER-MODULE-1, SCHEDULER-STRUCTURE-3

A suite starts the application with one `KekropLifecycle.start` call, which finds `KekropSchedulerModule` and the test `KekropModule` of the sandbox through `ServiceLoader` (the test module is the one hand-written services entry). No job class is named by the suite's start-up code, and the suite never calls the scheduler module directly.

### SCHEDULER-E2E-MECHANISM-6 — The shortest period is one minute, the internal clock seam is out of reach, and the suite waits for no second tick
- **kind:** info
- **depends:** SCHEDULER-E2E-MECHANISM-5, SCHEDULER-TIMING-1, SCHEDULER-TIMING-5, SCHEDULER-ANNOTATION-1

`minutes` is the smallest unit of `@Every`, and the clock and sleeper seam cannot be substituted from outside the scheduler module (SCHEDULER-TIMING-5). The sandbox jobs therefore declare `@Every(minutes = 1)` and every assertion rests on the immediate first run of SCHEDULER-TIMING-1; no suite waits a full period for a second run. Timing between ticks is pinned by the scheduler module's own tests.

### SCHEDULER-E2E-MECHANISM-7 — The sandboxes build with the kekrop-scheduler dependency alone, and one sandbox keeps the former manual wiring
- **kind:** req
- **depends:** SCHEDULER-E2E-MECHANISM-3, SCHEDULER-HANDLER-DISCOVERY-3, MAVEN-PLUGIN-DISCOVERY-21

The sandboxes, apart from the `manual` module named next, declare `kekrop-maven-plugin` with no `kekrop-scheduler-handler` under its `<dependencies>`, and the registrars of their jobs are generated all the same. The sandbox `manual-wiring` is one nested reactor of two modules built from the same sources: `single` with the descriptor alone and `manual` with `kekrop-scheduler-handler` also listed under the plugin's `<dependencies>`, the former wiring. Both build, and their generated registrars and services files are identical, byte for byte, each job registered once (MAVEN-PLUGIN-DISCOVERY-21).
