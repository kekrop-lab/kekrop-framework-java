### DATABASE-TESTKIT-STRUCTURE-1 — The testkit is an ordinary published jar with its own src/main/java
- **kind:** info
- **depends:** FRAMEWORK-MODULES-7

Root package: `org.kekrop.database.testkit`, with no sub-package. The module is the connection-settings resolution, the PostgreSQL schema reset and the JUnit 5 extension that opens a `KekropDatabase` for a test. Unlike `kekrop-database-it` and `kekrop-database-e2e` (FRAMEWORK-MODULES-7), the pom sets neither `maven.install.skip` nor `maven.deploy.skip`, so the tag `publish` job picks the module up with no new publishing wiring (`project_params.md`, "Publication channels"). It is not a `test-jar` of the rig: a test-jar does not carry its own dependency closure to consumers, and Gradle `testFixtures` has no Maven equivalent.

### DATABASE-TESTKIT-STRUCTURE-3 — Each dependency has a scope chosen so nothing leaks into a consumer
- **kind:** info

`kekrop-database-core` is compile scope: the module builds a `KekropDatabaseConfig` and calls `KekropDatabase.open(...)`, and `kekrop-database` arrives transitively. JUnit 5 API is `provided`: the consumer brings its own version, and `provided` is on this module's own compile and test classpath, so the extension compiles here and its unit tests run against the same API. `org.jetbrains:annotations` is `provided` (nullability contracts only, the reactor-wide convention). `org.testcontainers:postgresql` is `provided` and not transitive, so a project that does not want Testcontainers does not get it and mode 2 is unavailable there rather than broken. `kekrop-database-postgres` is `test` scope only: `KekropDatabase.open` resolves a dialect before it connects, so this module's own connect-retry tests (a fake JDBC driver, no database) need one on the classpath. It never reaches a consumer.

### DATABASE-TESTKIT-STRUCTURE-4 — The testkit deliberately declares no JDBC driver
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-1, DATABASE-TESTKIT-CONTAINERS-16

A consumer already has a dialect module (`kekrop-database-postgres`, which owns the driver) on its test classpath, as the `kekrop-database-e2e` sandbox proves for the runtime path (DATABASE-E2E-SANDBOX-1). Pinning a driver version here would silently override the consumer's own, so the schema reset goes through `java.sql.DriverManager` against whatever driver the consumer supplies. Starting the container itself needs no driver either, but the connect probe that follows the start does (DATABASE-TESTKIT-CONTAINERS-16), so in container mode a driver is needed from the first acquisition.

### DATABASE-TESTKIT-STRUCTURE-5 — The artifact belongs in a consumer's test scope and is on no application's runtime path
- **kind:** info
- **depends:** DATABASE-TESTKIT-STRUCTURE-1

Nothing in the module is on an application's runtime path. It is nonetheless a published `jar` rather than test-only output (DATABASE-TESTKIT-STRUCTURE-1).

### DATABASE-TESTKIT-STRUCTURE-6 — The testkit connects to a named database and never provisions one, and it modifies no other module
- **kind:** info

Mode 1 connects to whatever its settings name; provisioning that database (a shared stand, CI's service container, a project's own script) is not the testkit's job, and mode 2 does not compete with it: a container is chosen only when no database was named and only by a project that put Testcontainers on its classpath. A project that wants neither points mode 1 at a database it provisioned some other way. The module only consumes `kekrop-database-core`.

### DATABASE-TESTKIT-STRUCTURE-7 — The shared-container store, the container seams and the Testcontainers adapter are package-private and are not API
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-4, DATABASE-TESTKIT-CONTAINERS-22

`SharedContainers`, `TestcontainersDatabaseProvider.ContainerHandle`, `ContainerStarter` and `ClasspathProbe`, `TestcontainersPostgres` and the seam constructors of `TestcontainersDatabaseProvider` taking a probe, a starter or a share are visible only to the module's own tests. A consumer's compiled code never names them, so their names and signatures may change without a contract change; a test-only seam stays package-private rather than becoming public API on a published artifact.

### DATABASE-TESTKIT-STRUCTURE-8 — The fixture accepts no consumer-supplied provider, though the provider interface and the selector are public
- **kind:** info
- **depends:** DATABASE-TESTKIT-MODES-1, DATABASE-TESTKIT-MODES-8

`TestDatabaseProvider` and `TestDatabaseProviderSelector` are public so a consumer can build its own selection over its own providers. `KekropDatabaseExtension` builds its candidate list itself from the builder's mode and settings and offers no setter that replaces it. The `TestDatabaseMode` pin is the one supported way to change which providers the fixture tries.

### DATABASE-TESTKIT-STRUCTURE-9 — The public types carry a Kekrop prefix only on the fixture and the exception, and are not renamed to unify it
- **kind:** info
- **depends:** DATABASE-TESTKIT-STRUCTURE-1

`KekropDatabaseExtension` and `KekropTestkitException` carry the `Kekrop` prefix; `ConnectionSettings`, `SchemaReset`, `TestDatabaseMode`, `TestDatabaseProvider`, `TestDatabaseProviderSelector`, `EnvironmentDatabaseProvider` and `TestcontainersDatabaseProvider` do not. The mix is accepted as it is: the types are published, so a rename is a breaking change for every consumer and gains nothing in behaviour.
