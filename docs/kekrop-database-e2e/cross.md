### DATABASE-E2E-CROSS-1 — cross-module-app is the only place that crosses a Maven module boundary with a table-superclass donor
- **kind:** info
- **depends:** ENGINE-NEIGHBOR-12

It is the executable proof that a `@TableSuperclass` donor compiled and woven in one Maven module reaches an `@Table` entity compiled in a genuinely separate module, read as a jar dependency. `sample-app` proves the same-module case. `donor-module` declares `Base` and `Creature`, woven through the real `TableSuperclassHandler`, producing generated hydration members (`kekropHydrateAttributes`, `kekropAttributeValue`, `kekropBeforeInsert`, `kekropCopySnapshotFields`). `entity-module` depends on that jar and declares `Player` and `Monster` extending `Creature`; its compile resolves the donor's inherited generated members from the jar through the compile-classpath fallback of the engine's neighbour resolution (ENGINE-NEIGHBOR-12), across the reactor boundary.

### DATABASE-E2E-CROSS-2 — The sandbox is a nested multi-module reactor of five children cloned and processed by the same invoker configuration
- **kind:** info
- **depends:** DATABASE-E2E-CROSS-1

`cross-module-app/pom.xml` declares `donor-module`, `audit-donor-module`, `entity-module`, `second-entity-module` and `app`. The invoker's project discovery spans the whole tree, not only its root pom, with the same isolated `localRepositoryPath` (`target/it-repo`) and the same `extraArtifacts` list as `sample-app`.

### DATABASE-E2E-CROSS-3 — The sandbox is nested inside src/it and not a top-level framework reactor module
- **kind:** info
- **depends:** DATABASE-E2E-SANDBOX-4

Applying `kekrop-maven-plugin` to a module of the reactor session building that plugin is a chicken-and-egg risk avoided everywhere else (`sample-app` also uses a forked, separate Maven process, DATABASE-E2E-SANDBOX-4). Nesting it in the proven invoker mechanism gives the load-bearing guarantee without a riskier build shape.

### DATABASE-E2E-CROSS-4 — The children carry no install or deploy skip properties because the isolation is structural
- **kind:** info

No child is ever installed to `~/.m2` or a registry, nor built in the framework's own reactor: the invoker's `install` and `run` executions seed and build the whole tree inside an isolated local repository. There is nothing to skip, so skip properties would obscure the real mechanism with a redundant guard. The isolation is by structure, not by declaration, and is recorded so that a maintainer asking "why not add skip properties for consistency" finds the answer.

### DATABASE-E2E-CROSS-5 — donor-module must declare kekrop-database-core because the engine reads bytecode, never source
- **kind:** info

`TableSuperclassHandler`'s generated hydration code calls `org.kekrop.database.core.metadata.JdbcValues` and `GeneratedSupport` directly (a deliberate indirection). For the engine's external-call resolver to resolve them, `JdbcValues` must be present as compiled classes on the donor module's own build classpath. `sample-app` and `entity-module` get `kekrop-database-core` transitively through `kekrop-database-postgres`; `donor-module` stands alone and must declare it, or generation fails with "cannot resolve external call ... JdbcValues.string: no .class for owner ... on the build classpath".

### DATABASE-E2E-CROSS-6 — Each entity table carries its own copy of every donor level's columns and no donor table exists
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-1

Against a real PostgreSQL, the `Player` and `Monster` tables each carry their own copy of the columns of every donor level (`Creature` and `Base`), and no table exists for a donor.

### DATABASE-E2E-CROSS-7 — audit-donor-module is a third, independent donor lineage for the row-timestamp flags
- **kind:** info

It proves the built-in `createdAt` and `updatedAt` flags (monotone-OR up the donor chain) with a shared donor that lives in another module than its entity. Its only class, `AuditedRelic`, declares `@TableSuperclass(createdAt = true, updatedAt = true)` with no `@Table` and no `@Attribute` field of its own, mirroring the degenerate-case fixture of `kekrop-database-handler`. It is deliberately not chained onto `Base` and `Creature`. `Vault` (extends `AuditedRelic`, own flags silent) proves "donor on, subclass silent stays on"; `Beacon` (extends the existing `Creature`, flags at the default `false`, turns `updatedAt` on itself with `@Table(updatedAt = true)`) proves "donor off, subclass on turns on", without perturbing `Player` and `Monster`.

### DATABASE-E2E-CROSS-8 — Insert applies every donor level's hook base first and a private donor attribute is hydrated on read
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-1, DATABASE-INHERITANCE-12, DATABASE-HANDLER-HOOKCHAIN-2

On insert of a cross-module entity every inheritance level's hook runs, the base level first, and the private donor attribute is hydrated on read.

### DATABASE-E2E-CROSS-9 — second-entity-module and the app module exist because the oracle needs two entity-declaring modules on one classpath
- **kind:** info

`donor-module` and `audit-donor-module` carry only `@TableSuperclass`, so the oracle needs a second entity-declaring module: `second-entity-module` declares its own `@Table` entity `Note` in `org.kekrop.it.cross.second`, unrelated to the others (no shared donor, package or dependency), with its own unique `@Index` so schema reconciliation, not merely table existence, is exercised. `app` is the oracle: a fifth child depending on both entity modules, mirroring a reporting consumer's assembly module; it declares no `@Table` and runs no `kekrop-maven-plugin` execution, so there is nothing to generate. Each entity module's own suite runs on its own classpath and could not catch a registrar defect that shows only on the combined classpath.

### DATABASE-E2E-CROSS-10 — An overridden hook on Monster fires exactly once, observed through the stored row
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-1

An overridden hook on `Monster` fires exactly once on insert, which the stored row shows.

### DATABASE-E2E-CROSS-11 — A donor-declared unique index is materialized independently on each entity's own table and rejects a duplicate row
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-1, DATABASE-HANDLER-INDEXES-7

The index declared on the donor (`Base.tag`) exists on each entity's own table, independently, and a duplicate row is rejected by PostgreSQL.

### DATABASE-E2E-CROSS-12 — Vault stamps both donor-contributed timestamp columns with one equal instant that round-trips
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-7, DATABASE-TIMESTAMPS-2, DATABASE-CORE-TIMESTAMPS-1

On insert the framework stamps `created_at` and `updated_at` of `Vault`, contributed by a donor in another module; neither entity declares a Java field or `@Attribute` for either column, so the application never stamps them. Both hold one equal instant that round-trips unchanged.

### DATABASE-E2E-CROSS-13 — A second save leaves created_at unchanged and advances updated_at
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-12

A second save of `Vault` leaves `created_at` unchanged and advances `updated_at`.

### DATABASE-E2E-CROSS-14 — changedAttributes never reports the donor-contributed timestamp columns
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-12

`Vault`'s own `@BeforeUpdate(old)` hook never sees either column in `KekropEntities.changedAttributes(old, this)`.

### DATABASE-E2E-CROSS-15 — The reconciled Vault schema carries both donor-contributed columns with the right type and NOT NULL
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-12

The reconciled `Vault` schema carries both donor-contributed columns, `created_at` and `updated_at`, as timestamp columns that are `NOT NULL`.

### DATABASE-E2E-CROSS-16 — A donor-off entity has no created_at column and throws on createdAt
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-7

`Beacon`, extending the existing `Creature` whose flags are `false`, has no `created_at` column and `createdAt()` throws.

### DATABASE-E2E-CROSS-17 — A subclass turns updated_at on itself under a donor-off lineage and advances it on every update
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-7

`Beacon` turns `updatedAt` on with `@Table(updatedAt = true)` across the same module boundary, and `updated_at` moves on every UPDATE.

### DATABASE-E2E-CROSS-18 — On the combined classpath both entity modules' registrars are discovered and their tables reconciled
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-9, MAVEN-PLUGIN-REGISTRAR-2

The registration check reads `EntityRegistry.metaOf(...)` and `EntityRegistry.all()` directly and finds five entities (`Player`, `Monster`, `Beacon`, `Vault` and `Note`), never inferring registration merely from a table's existence, since a later change that created tables by another route would still leave that assertion able to catch a dropped registrar. Both modules' tables exist after the schema reconciliation `KekropDatabase.open(...)` runs before any `db.table(...)` call.

### DATABASE-E2E-CROSS-19 — A Player from entity-module round-trips through save, read by id and a where query on the combined classpath
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-18

A `Player` from entity-module is saved, read by id and found by a where query on the combined classpath of both entity modules.

### DATABASE-E2E-CROSS-20 — A Note from second-entity-module round-trips through save, read by id and a where query on the combined classpath
- **kind:** req
- **depends:** DATABASE-E2E-CROSS-18

A `Note` from second-entity-module is saved, read by id and found by a where query on the combined classpath of both entity modules.
