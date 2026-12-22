### DATABASE-POSTGRES-STRUCTURE-1 — PostgresDialect is the first Dialect implementation: stateless, thread-safe, with a public no-arg constructor
- **kind:** info

Root package `org.kekrop.database.postgres`; the module holds this one class, `PostgresDialect` (`final`), which implements `org.kekrop.database.core.dialect.Dialect` for the `database-controller` boxed feature. It holds no mutable instance state and declares no constructor, so the implicit public no-arg constructor is the one `ServiceLoader` uses; the `Dialect` implementation contract requires statelessness and thread safety. One class carries the DML and DDL rendering, the type mapping, the `pg_catalog` introspection and the change-log runtime rendering.

### DATABASE-POSTGRES-STRUCTURE-2 — name() returns the fixed selection key "postgres"
- **kind:** req

`PostgresDialect.name()` returns `"postgres"`, also exposed as the constant `PostgresDialect.NAME`. It is the documented configuration value a user writes to select this dialect explicitly.

### DATABASE-POSTGRES-STRUCTURE-3 — The dialect is discoverable through ServiceLoader, by name and as the sole candidate
- **kind:** req

`@AutoService(Dialect.class)` makes the compile-time processor emit `META-INF/services/org.kekrop.database.core.dialect.Dialect`. `DialectResolver.resolve("postgres")` returns a `PostgresDialect`, and `DialectResolver.resolve(null)` auto-selects it when it is the only discovered dialect and none is configured.

### DATABASE-POSTGRES-STRUCTURE-4 — The services file is generated, not hand-written, so the Dialect SPI registers the way the Handler SPI does
- **kind:** info

The compile-time registration is aligned with the `Handler` SPI's own `@AutoService` mechanic in `kekrop-database-handler` and `kekrop-logger-handler`. Modern JDKs (23 and later) no longer run classpath-only annotation processors implicitly, so the module requests the processor explicitly through `annotationProcessorPaths` in its `pom.xml`, with `auto-service-annotations` at `provided` scope.

### DATABASE-POSTGRES-STRUCTURE-5 — supportedServerMajorVersion() returns 18
- **kind:** req

The declared PostgreSQL major version is `18`, matching this project's own IT and CI rigs. The method is abstract on `Dialect` with no opt-out at any layer, so a real value is not optional for the one production implementor.

### DATABASE-POSTGRES-STRUCTURE-6 — Only the server major version is pinned
- **kind:** info
- **depends:** DATABASE-POSTGRES-STRUCTURE-5, DATABASE-CORE-OPEN-3, DATABASE-CORE-OPEN-4, INFRA-GITLAB-15

`KekropDatabase`'s shared open path (DATABASE-CORE-OPEN-3, DATABASE-CORE-OPEN-4) checks the declared value against the connected server's own major version before schema reconciliation runs, and a mismatch fails `open(...)` fast naming both versions. The exact patch level is the application's own business.

### DATABASE-POSTGRES-STRUCTURE-7 — The module's resolved classpath must never carry kekrop-bytecode, kekrop-engine, kekrop-model
- **kind:** req

Codegen must never leak into the app runtime. The `pom.xml` enforces it at compile time (none of those artifacts is a declared dependency); the rule is also pinned against the real resolved test classpath, so a later accidental, possibly transitive, dependency fails a test before any line references it.
