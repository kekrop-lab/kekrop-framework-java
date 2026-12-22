### DATABASE-CORE-STRICT-1 — Strict reconciliation checks the fully computed plan once before any DDL is rendered or executed
- **kind:** info
- **depends:** DATABASE-STRICT-1

`KekropDatabaseConfig.schemaChanges()` carries a `SchemaChangesMode` (`STRICT` or `AUTO`, in package `config`: a whole-database runtime setting, deliberately not the per-table `SchemaMode` of the api module); `DEFAULT_SCHEMA_CHANGES` is `STRICT`. `SchemaReconciler.reconcile` checks it once the plan is computed (`enforceStrictMode`): the plan is converted by an exhaustive switch (`toStrictOperation`, so a future `SchemaOperation` kind is still a compile error there) into the api's `StrictSchemaOperation` mirror and classified by the shared `StrictSchemaClassifier` (DATABASE-STRICT-1). `AUTO` never reaches the gate.

### DATABASE-CORE-STRICT-2 — Without an entry only changes that cannot lose data are applied and the framework-owned seeded columns are exempt
- **kind:** info
- **depends:** DATABASE-CORE-STRICT-5, DATABASE-STRICT-3

Reconciliation applies without a covering change-log entry only changes that cannot lose data. Applied without an entry: create table, add nullable column, alter length, precision or scale in place (the code lets a shrink through too, which the database arbitrates, DATABASE-CORE-STRICT-5), relax `NOT NULL`, create index, add foreign key, drop and recreate of an index or foreign key (no data carried), set `NOT NULL`. Destructive, needing an entry: drop column, drop table, a type change including narrowing (`change-type` with `using`), a vanished column or table that could be a rename, and orphan drops under `schema-drop-orphans`, plus a user `NOT NULL` column added with no seed value (no row count is checked). Exempt: the seeding triple, the `external_id` path and the `created_at`/`updated_at` path (filled deterministically by the framework); the NOT NULL rule is for user columns only. Runtime classification: DATABASE-STRICT-3.

### DATABASE-CORE-STRICT-3 — database.schema-changes selects strict or auto and strict is the default
- **kind:** info
- **depends:** DATABASE-CORE-RECONCILE-14, DATABASE-EVOLUTION-2

`auto` keeps today's reconcile-and-drop behaviour (DATABASE-CORE-RECONCILE-14) for throw-away databases; in `strict` a planned destructive operation that no entry covers fails `open(...)` naming what is missing and suggesting the exact entry text, one suggestion per plausible intent (for example rename versus drop). In `strict` orphan drops are destructive even with `schema-drop-orphans` on. The config key, its environment variable and its default are user-facing contract (DATABASE-EVOLUTION-2); core owns the reconciliation behaviour the mode switches between.

### DATABASE-CORE-STRICT-4 — A strict plan with a destructive operation is refused whole, executes nothing and names every offender with suggestions
- **kind:** req
- **depends:** DATABASE-CORE-STRICT-1

`KekropDatabaseException` "Schema reconciliation refused (database.schema-changes=strict): the plan holds N destructive operation(s) not covered by a change-log entry — nothing was executed.", listing each offender (`StrictSchemaClassifier.describeDestructiveOperation`) and then the ready-to-paste suggestions (`suggestEntries`). Refused in strict: a type mismatch, an orphan column drop even with `schema-drop-orphans` on, an orphan table drop, and a user `NOT NULL` column added with no seed; a vanished column paired with a newly added one suggests both `rename-column` and `drop-column`. Nothing in the plan runs, not only the offending operations. With an orphan table drop in the plan, a sentence before the suggested entries says the table is under the present prefix but no class declares it, and names `database.table-name-prefix` and that prefix as the way out when the table belongs to another program; without one there is no such sentence.

### DATABASE-CORE-STRICT-5 — Strict still allows every non-destructive operation and the framework-owned paths
- **kind:** req
- **depends:** DATABASE-CORE-STRICT-2, DATABASE-CORE-RECONCILE-25

Allowed without an entry: `CreateTable`, adding a nullable column, widening and narrowing a length (both directions, since the database arbitrates a shrink), relaxing and tightening `NOT NULL`, creating an index and adding a foreign key, drop and recreate of an index or foreign key, the trigram support statement executed ahead of the plan for a `TRGM_OPS` index (DATABASE-CORE-RECONCILE-25), the seeding triple, the `external_id` path and the `created_at`/`updated_at` path. The framework-owned triples need no separate carve-out: they always emit their own `AddColumn` forced nullable, tightened afterwards by a dedicated `SetNotNull`.

### DATABASE-CORE-STRICT-6 — A type mismatch on a NOT NULL column is one destructive change and a kept orphan column never blocks
- **kind:** req
- **depends:** DATABASE-CORE-STRICT-4, DATABASE-STRICT-3

The drop and recreate of a `NOT NULL` column reports one change with no stray `add-column` suggestion (the re-add half is excluded, DATABASE-STRICT-3); an orphan column kept as a warning because `schema-drop-orphans` is false plans no drop and so never blocks `strict`.

### DATABASE-CORE-STRICT-7 — AUTO executes a destructive plan unchanged and logs a loud warning at every open
- **kind:** req
- **depends:** DATABASE-CORE-STRICT-1, DATABASE-CORE-CONFIG-4

`reconcile` executes every planned operation unconditionally in `AUTO` and logs a `WARNING` built by `SchemaReconciler#autoModeWarning` (same return-the-text idiom as the orphan warnings) naming `AUTO`, that every planned operation executes unconditionally, destructive ones included, and that `STRICT` is the production default. It is the runtime backstop for a caller whose build does not enable `-Werror` on deprecation (DATABASE-CORE-CONFIG-4): a production app in `AUTO`, by informed choice or by silent inheritance, is told at every `open(...)`.

### DATABASE-CORE-STRICT-8 — A destructive diff is covered by an entry because the change log runs first, not because the reconciler looks one up
- **kind:** info
- **depends:** DATABASE-CORE-OPEN-5

`KekropDatabase.reconcileSchema` runs `ChangeLogRunner.apply` on the SAME connection strictly before the reconciler (DATABASE-CORE-OPEN-5). An entry that itself performs a destructive mutation leaves the actual schema matching the model by the time the reconciler introspects it, so the corresponding destructive diff never appears in the plan. No "coverage" parameter is accepted by the reconciler; a destructive operation that ordering did not resolve still refuses in `strict` exactly as before.
