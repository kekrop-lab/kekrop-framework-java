### DATABASE-STRICT-1 — The strict classification and its suggestion text exist once, in this module, and are shared
- **kind:** info
- **depends:** DATABASE-CORE-STRICT-1, DATABASE-HANDLER-ORACLE-13

`StrictSchemaOperation` and `StrictSchemaClassifier` are framework-internal machinery, not part of the application-facing contract. `StrictSchemaOperation` is the build-time-safe, minimal mirror of core's runtime `SchemaOperation` (a table and column name plus the one `notNull` boolean the classification needs); `StrictSchemaClassifier` holds `isDestructive`, `describeDestructiveOperation` and `suggestEntries`. They are the one implementation that core's `SchemaReconciler` strict gate and the handler's build-time forgotten-entry oracle both call, never forked. They live here because the handler may not compile-depend on core. Pure data in, text out: no JDBC, no `Dialect`, no connection.

### DATABASE-STRICT-2 — StrictSchemaOperation is a sealed hierarchy of exactly thirteen members
- **kind:** req
- **depends:** DATABASE-STRICT-1

`CreateTable`, `AddColumn(table, column, notNull)`, `DropColumn`, `AlterColumnLength`, `AlterColumnNotNull`, `BackfillColumn`, `BackfillGeneratedExternalId`, `SetNotNull`, `CreateIndex`, `DropIndex`, `AddForeignKey`, `DropForeignKey` and `DropTable`, each a record carrying the table name.

### DATABASE-STRICT-3 — Only DropColumn, DropTable and an unpaired NOT NULL AddColumn are destructive
- **kind:** req
- **depends:** DATABASE-STRICT-2

`isDestructive(operation, plan)` is an exhaustive switch with no default: `DropColumn` and `DropTable` are always destructive; `AddColumn` is destructive exactly when `notNull` is true AND the whole plan holds no `DropColumn` on the same table and the same column name (compared case-insensitively, `Locale.ROOT`); every other member is never destructive. A future member is a compile error, never a silent pass as allowed. An `AddColumn` paired with a `DropColumn` on the same column (the type-mismatch drop and recreate) is not counted a second time as an unrelated "no seed value" problem, because the `DropColumn` half already reports the change.

### DATABASE-STRICT-5 — suggestEntries yields one ready-to-paste change-log entry per plausible intent
- **kind:** req
- **depends:** DATABASE-STRICT-3

Correlated against the WHOLE plan: a dropped column with a same-named `AddColumn` in the plan gets only a `change-type` suggestion; any other dropped column gets a `rename-column` suggestion for every differently-named column added to the same table in the same plan, plus `drop-column`; a dropped table gets a `rename-table` suggestion for every table created in the plan, plus `drop-table`; a destructive `AddColumn` gets `add-column` with a `fill`. Each suggestion is two lines of the entry YAML syntax, for example `  - id: drop-<table>-<column>` followed by `    drop-column: {table: <table>, column: <column>}`.

### DATABASE-STRICT-6 — describeDestructiveOperation names the offending operation and rejects a non-destructive one
- **kind:** req
- **depends:** DATABASE-STRICT-3

It returns "drop column '<c>' on table '<t>'", "drop table '<t>'" or "add NOT NULL column '<c>' on table '<t>' with no seed value to backfill the existing rows". Any other operation throws `IllegalStateException` saying `isDestructive`'s own filtering is broken.

### DATABASE-STRICT-7 — The timestamp backfill reuses the external-id strict marker instead of a fourteenth member
- **kind:** info
- **depends:** DATABASE-STRICT-2

Core's `SchemaReconciler` maps `SchemaOperation.BackfillGeneratedTimestamp` onto `StrictSchemaOperation.BackfillGeneratedExternalId`. Both are framework-owned, dialect-rendered backfills never emitted outside their own seeding triple, which is the only property the classifier reads. The mirror is therefore not literally one-for-one (fourteen runtime members, thirteen here).
