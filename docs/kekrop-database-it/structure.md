### DATABASE-IT-STRUCTURE-1 — The module is test-only and never a published release artifact
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7

The pom sets `maven.install.skip`, `maven.deploy.skip` and `dependency-check.skip` to `true`: it is never installed or deployed, the release checklist never touches it, and it is out of the OWASP Dependency-Check scope because it is never published. Root package: `org.kekrop.database.it` under `src/test/java`. It has no `src/main`; it holds shared fixtures plus the `*IT` suites of the `database-controller` feature, run against a real PostgreSQL and not against a fake or in-memory one.

### DATABASE-IT-STRUCTURE-2 — Every dependency is test scope, except the nullability annotations
- **kind:** info

`kekrop-database-core`, `kekrop-database-postgres` and `kekrop-database-testkit` are `test` scope, as are JUnit 5 API and engine, AssertJ, `org.testcontainers:postgresql` and `com.google.auto.service:auto-service-annotations`; `org.jetbrains:annotations` is `provided`. `kekrop-database-postgres` owns the PostgreSQL JDBC driver, runtime-scoped, which transits into the test scope, so the rig pins no driver version of its own. `auto-service-annotations` is there because a `provided` dependency is never transitive: without it, test-compiling a suite that references `PostgresDialect` reads its `CLASS`-retention `@AutoService` marker unresolved, a classfile lint warning that fails the build under `-Xlint:all -Werror`.

### DATABASE-IT-STRUCTURE-4 — The dependency map points strictly downward and kekrop-database-core stays pure-unit
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7

The live-database story lives entirely in this module, so `kekrop-database-core` keeps its fake dialect and no shipping module depends on `kekrop-database-it` at compile time. The rig is not part of the `model`, `bytecode`, `engine`, `maven-plugin` spine (FRAMEWORK-MODULES-7).
