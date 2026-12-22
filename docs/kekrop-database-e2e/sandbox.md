### DATABASE-E2E-SANDBOX-1 — Each sandbox is wired exactly as an end user would wire the feature and is built by a real Maven through the real plugin
- **kind:** info
- **depends:** MAVEN-PLUGIN-TESTING-4

The sandboxes are `sample-app`, `cross-module-app`, `loader-app` and the four schema-evolution sandboxes under `src/it`, driven by `maven-invoker-plugin` (the same mechanism as `kekrop-maven-plugin`'s own acceptance harness, MAVEN-PLUGIN-TESTING-4). The light api (`kekrop-database`) and the chosen `Dialect` module (`kekrop-database-postgres`) are on the sample project's compile classpath; the heavy handler (`kekrop-database-handler`) is contributed only to the plugin's own `<dependencies>`, so `ServiceLoader` discovers it at build time and it is never on the sample's runtime classpath. The plugin's `generate` goal, bound to `process-classes`, runs the real `TableHandler` codegen; failsafe's `integration-test` and `verify` goals then run the sandbox's own `*IT` suites against a real PostgreSQL.

### DATABASE-E2E-SANDBOX-2 — The module is built only when the root-pom profile database-e2e is active
- **kind:** info

The root `pom.xml` profile `database-e2e` (`-Pdatabase-e2e`) only adds `<module>kekrop-database-e2e</module>` to the reactor and declares no properties or plugins of its own. A plain `mvn verify`, and every ordinary merge-request pipeline build, never builds the module. The `kekrop-database-it` and `kekrop-database-testkit` modules, by contrast, are ordinary reactor modules. The module has no `src/main` and no `src/test/java`; its content is standalone sample Maven projects under `src/it`.

### DATABASE-E2E-SANDBOX-3 — The oracle is opt-in because it needs a real PostgreSQL and a meaningfully slower build
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-2, DATABASE-E2E-CI-4

Not every build or consumer of the framework has a PostgreSQL, and the acceptance-sandbox build is meaningfully slower than the rest of the reactor's `mvn verify`. The standing job that does pay for it is described in DATABASE-E2E-CI-4.

### DATABASE-E2E-SANDBOX-4 — Sandboxes are standalone projects and never reactor siblings of the framework build or of each other
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-1, MAVEN-PLUGIN-TESTING-2, DATABASE-E2E-METRICS-7

Applying `kekrop-maven-plugin` to a module of the same reactor session that builds the plugin is a chicken-and-egg risk this project has avoided everywhere else, so each sandbox is a forked, real, separate Maven process (MAVEN-PLUGIN-TESTING-2). It is also why a helper shared between sandboxes is copied, not depended on (DATABASE-E2E-METRICS-7).

### DATABASE-E2E-SANDBOX-5 — A sandbox's invoker.properties sets goals verify, except the forgotten-entry sandbox, which expects a failing process-classes build
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-1, DATABASE-E2E-EVOLUTION-11, DATABASE-E2E-DEPENDENCY-1

The `dependency-entities-*` sandboxes are build-only too (DATABASE-E2E-DEPENDENCY-1). `cross-module-app`, `loader-app`, `sample-app` and the upgrade, hotfix and strict-mode sandboxes set `invoker.goals = verify`, which takes precedence over any pom-configured default (the plugin's own hardcoded fallback is `package`), so running the sandbox to `verify` is the whole check. `schema-evolution-forgotten-entry-app` sets `invoker.goals = process-classes` and `invoker.buildResult = failure`, making the invoker treat the expected failure as the success condition (DATABASE-E2E-EVOLUTION-11).

### DATABASE-E2E-SANDBOX-11 — The invoker runs a sandbox's verify.groovy as its post-build hook
- **kind:** req
- **depends:** DATABASE-E2E-SANDBOX-1

The module's `maven-invoker-plugin` configuration names `verify` as the post-build hook script and carries the Groovy interpreter as a plugin dependency, so a `verify.groovy` in any sandbox under `src/it` actually runs and a failed assertion in it fails the sandbox. A sandbox without such a script is unaffected.

### DATABASE-E2E-SANDBOX-6 — The KEKROP_IT environment variables reach a sandbox by being inherited by the forked invoker build
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-1, DATABASE-IT-SETTINGS-1, DATABASE-E2E-CI-4, DATABASE-E2E-SANDBOX-8, DATABASE-E2E-CI-3

`KEKROP_IT_JDBC_URL`, `KEKROP_IT_DB_USER` and `KEKROP_IT_DB_PASSWORD` are reused from `kekrop-database-it` (DATABASE-IT-SETTINGS-1) and inherited by the forked sub-build from whatever process invokes the outer module (the CI job, DATABASE-E2E-CI-4). Each sandbox that talks to a database reads them through its own configuration class (DATABASE-E2E-SANDBOX-8, DATABASE-E2E-CI-3).

### DATABASE-E2E-SANDBOX-7 — The oracle sandboxes carry no post-build verify script because their JUnit suites already assert everything
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-11, DATABASE-E2E-DEPENDENCY-1

`kekrop-maven-plugin`'s own harness uses a Groovy script because its oracle content is a bytecode-level assertion (the `ClassFile.verify` check plus a marker-method check). The content of the database-facing sandboxes is ordinary JUnit `*IT` suites running against a live database inside the sandbox's own failsafe binding, so a second assertion layer would be redundant and not additive. The build-only sandboxes, which need no database and assert on a build result, a build log or a written file, are the ones with a `verify.groovy` (DATABASE-E2E-SANDBOX-11): `schema-evolution-forgotten-entry-app` and the `dependency-entities-*` sandboxes (DATABASE-E2E-DEPENDENCY-1).

### DATABASE-E2E-SANDBOX-8 — Each sandbox re-implements a minimal connection config and schema reset instead of depending on kekrop-database-it
- **kind:** info

The sample app carries `SampleItConnectionConfig` and `SchemaResetExtension` in `org.kekrop.it.sample`; the other database-facing sandboxes carry their own copies (`AppConnectionConfig`, `CrossModuleConnectionConfig`, `LoaderAppConnectionConfig`, `SeEvoItConnectionConfig`, with `AppSchemaResetExtension`, `CrossModuleSchemaResetExtension` and per-package `SchemaResetExtension`). Each resets with `DROP SCHEMA IF EXISTS public CASCADE` and `CREATE SCHEMA public` as two separate statements before each test. The duplication convention is deliberate and is the same one the Prometheus parser follows.

### DATABASE-E2E-SANDBOX-9 — The sample-app hosts the plain end-to-end suites of the feature
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-1

Its entities are in `org.kekrop.it.sample` (`Product` is the minimal sample entity that several suites share, beside donor, audited, stamped, tracked, enum-bearing and external-id entities) and `org.kekrop.it.sample.crate`.

### DATABASE-E2E-SANDBOX-10 — Every database-facing sandbox runs failsafe single-forked with a reused fork
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-8

The failsafe configuration of `sample-app`, the three schema-evolution sandboxes that run suites, `cross-module-app`'s `entity-module` and `app`, and `loader-app`'s `app` is `forkCount=1` with `reuseForks=true`, because every suite in a sandbox shares one physical database and resets its schema between tests.
