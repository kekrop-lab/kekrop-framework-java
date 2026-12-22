### WEB-E2E-TESTING-1 — The rig's evidence is the green web-e2e job, which every sandbox's own oracle feeds
- **kind:** info
- **depends:** WEB-E2E-TESTING-5, WEB-E2E-MECHANISM-5

`sample-app`, `multi-module-app` and `idempotent-app` use `maven-failsafe-plugin` suites bound to `integration-test` and `verify`; `test-route` uses a surefire test and a `verify.groovy`; the five fail-on-purpose fixtures use `invoker.buildResult = failure` and a `verify.groovy`. A green pipeline of the job proves the rig has run once; a green merge-request pipeline without it proves nothing about the rig.

### WEB-E2E-TESTING-2 — Every sample-app suite starts its own server on an ephemeral port while the failsafe fork and the metrics registry are shared
- **kind:** info
- **depends:** WEB-E2E-SAMPLE-17

No `forkCount` or `reuseForks` restriction is set, unlike `kekrop-database-e2e`'s shared-database reset window, since parallel forks would not stomp shared state. All `*IT` classes of `sample-app` run in one shared fork, so the `kekrop-metrics` registry is JVM-wide state across the suites, which is why the metrics scenario asserts only deltas (WEB-E2E-SAMPLE-17).

### WEB-E2E-TESTING-3 — Sandboxes never share test code by reference and the ported Prometheus parser has no test of its own here
- **kind:** info

`org.kekrop.it.prometheus` is copied into the test sources of `sample-app`; the parser's own unit test is deliberately not ported, because this sandbox uses the parser as a tool against a real scrape and `kekrop-database-e2e` already verifies the grammar.

### WEB-E2E-TESTING-4 — The module is the standing end-to-end oracle of the boxed web feature, is never published and holds only a maven-invoker acceptance sandbox
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7, WEB-E2E-IDEMPOTENT-1

The rig builds a real sample application with the real `kekrop-maven-plugin` and the real `kekrop-web-handler` codegen and exercises it over real HTTP, and for the socket half real WebSocket, against the started server (FRAMEWORK-MODULES-7). Every sandbox but `idempotent-app` needs no external service, only a real Maven and JDK; `idempotent-app` needs a real PostgreSQL (WEB-E2E-IDEMPOTENT-1).

`maven.install.skip` and `maven.deploy.skip` are `true`, `dependency-check.skip` is `true` (never published, so out of the scan scope). It has no `src/main` and no `src/test/java` at its own root: the content is the `src/it` sandboxes. There is no production package; the sandboxes live in `org.kekrop.it.web` and below.

### WEB-E2E-TESTING-5 — The static analyzer never sees this module and its evidence is the green web-e2e job
- **kind:** info
- **depends:** WEB-E2E-TESTING-4

Because the module sits behind the off-by-default profile, Qodana analyses it neither locally nor in the release gate.
