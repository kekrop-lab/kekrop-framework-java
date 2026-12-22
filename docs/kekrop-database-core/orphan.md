### DATABASE-CORE-ORPHAN-1 — An orphan table under the prefix is dropped when schema-drop-orphans is true and otherwise kept with a warning
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-9

An orphan table is one whose physical name starts with the configured prefix and is registered by no table, in either `SchemaMode`. With `schemaDropOrphans()` true (the default) every orphan gets a `DropTable` (two orphans differing only in case are both dropped); with `false` none is dropped, all are kept (not only the first), and every open logs a loud warning listing them.

### DATABASE-CORE-ORPHAN-2 — An orphan column of a MANAGED table is dropped when the flag is true and otherwise kept with a warning that calls out NOT NULL ones
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-9

An actual column absent from the model, including one reported only through `unmappableColumns()`, gets a `DropColumn` when the flag is true. With `false` it is kept and the per-open warning lists every kept column, calling out the `NOT NULL` ones, because a generated INSERT never populates them and will fail against them unless the database supplies a default (the model carries no "has a database default" fact to qualify that further).

### DATABASE-CORE-ORPHAN-3 — An explicitly empty prefix disables orphan-table dropping whatever the flag says
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-8

With no prefix an unregistered table's ownership is undecidable, so it is only ever listed in the per-open warning (which states that the prefix is explicitly empty), never dropped. Orphan columns inside an already-registered table stay governed by `schema-drop-orphans`, so in the same run an orphan column is still dropped and the orphan table is kept.

### DATABASE-CORE-ORPHAN-4 — A MANUAL table's registered name is never reported as an orphan
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-3

A genuine orphan table beside it is still dropped.

### DATABASE-CORE-ORPHAN-5 — The foreign keys of all orphan tables are dropped as one batch before any orphan table is dropped
- **kind:** req

`SchemaReconciler.planOrphanTables` plans every orphan table's `ActualTable.foreignKeys()` as `DropForeignKey` first, then every `DropTable`. `Dialect.introspect` returns tables in the catalog scan's undefined order, so two orphans where one references the other cannot rely on drop order, and drops stay plain (no `CASCADE`). The orphan step is therefore self-sufficient without a topological sort or a dialect-side `CASCADE`. A foreign key from a still-desired table into an orphan is a different, covered case: it is an unmatched actual key on that table's own diff, planned and executed before the orphan step.

### DATABASE-CORE-ORPHAN-6 — Always-known physical names are never orphans whatever the prefix or the flag
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-1, DATABASE-CORE-OPEN-5

The `alwaysKnownPhysicalNames` parameter of `reconcile` is folded into the known names before the orphan check: never diffed (so never planned as a `CreateTable`) and never an orphan. `KekropDatabase` passes the change-log history table's physical name when a change log was applied (DATABASE-CORE-OPEN-5).

### DATABASE-CORE-ORPHAN-7 — The kept-orphan warnings name every orphan and state why it was kept
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-1

The warning for kept orphan columns names every column and calls out the `NOT NULL` ones; the warning for kept orphan tables names every table and states the reason (`schema-drop-orphans=false`, or that the prefix is explicitly empty).

### DATABASE-CORE-ORPHAN-8 — The prefix is the ownership marker and a user-owned table in the same database must use another prefix
- **kind:** info

The default prefix `kekrop_` makes orphan-table dropping safe against an existing foreign database out of the box. A user-owned table sharing the database MUST use a different prefix.

### DATABASE-CORE-ORPHAN-9 — One flag governs orphans and every column present in the model is always enforced
- **kind:** info

`KekropDatabaseConfig.schemaDropOrphans()` (config key `schema-drop-orphans`, boolean, default `true`) governs orphan tables and orphan columns only; it never relaxes the exact enforcement of a column that is in the model.

### DATABASE-CORE-ORPHAN-10 — In strict mode an orphan drop is destructive even when the flag is on
- **kind:** info
- **depends:** DATABASE-CORE-ORPHAN-9, DATABASE-CORE-STRICT-3

In `strict` mode an orphan drop needs a covering change-log entry; in `auto` the `schema-drop-orphans` flag keeps its meaning unmodified.

### DATABASE-CORE-ORPHAN-11 — The physical name idempotency_key under the configured prefix is never an orphan
- **kind:** req
- **depends:** DATABASE-CORE-ORPHAN-6

A table whose physical name is the configured `tableNamePrefix` followed by `idempotency_key` is a known framework table, like those of DATABASE-CORE-ORPHAN-6: reconciliation never plans to drop it, whatever the flag and the schema mode, and never lists it in the kept-orphan warning. This holds whether or not the module that owns the table is on the classpath, and with an explicitly empty prefix the name is plain `idempotency_key`.
