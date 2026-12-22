### DATABASE-POSTGRES-CHANGELOG-1 — lockChangeLog takes a session-scoped advisory lock on hashtext of databaseName:tableNamePrefix and unlockChangeLog releases the same key
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-4

`lockChangeLog` runs `SELECT pg_advisory_lock(hashtext(?)::bigint)` with the parameter `<databaseName>:<tableNamePrefix>`; it blocks until acquired, and a session already holding it releases it only through `unlockChangeLog` or by ending. `unlockChangeLog` runs `SELECT pg_advisory_unlock(hashtext(?)::bigint)` with the identical key.

### DATABASE-POSTGRES-CHANGELOG-2 — The lock key includes the database name and the prefix so applications sharing one physical database do not contend
- **kind:** info
- **depends:** DATABASE-POSTGRES-CHANGELOG-1

Two applications sharing one physical database under a different name or prefix never contend on the same advisory-lock key.

### DATABASE-POSTGRES-CHANGELOG-3 — ensureChangeLogHistoryTable creates the prefixed schema_history table if it does not exist
- **kind:** req
- **depends:** DATABASE-CORE-RUNNER-12

The statement is `CREATE TABLE IF NOT EXISTS <tableNamePrefix>schema_history (id TEXT NOT NULL PRIMARY KEY, checksum TEXT NOT NULL, applied_at TIMESTAMPTZ NOT NULL DEFAULT now(), baseline BOOLEAN NOT NULL DEFAULT false)`.

### DATABASE-POSTGRES-CHANGELOG-4 — The history table is plain hand-written DDL outside the neutral model and is never diffed by SchemaReconciler
- **kind:** info
- **depends:** DATABASE-POSTGRES-CHANGELOG-3

`id` shares one id-space between a whole release and an individual entry (`ChangeLogRunner`'s class Javadoc). The table is framework plumbing the user's model never declares, so it is excluded from orphan-table dropping unconditionally, through the `alwaysKnownPhysicalNames` argument of `SchemaReconciler.reconcile` (`KekropDatabase.reconcileSchema`'s call site).

### DATABASE-POSTGRES-CHANGELOG-5 — appliedChangeLogEntries reads every row of the history table
- **kind:** req

It runs `SELECT id, checksum, applied_at, baseline FROM <tableNamePrefix>schema_history` and returns one `AppliedChangeLogEntry` per row. It is called only after `ensureChangeLogHistoryTable` has run on the same connection (the `Dialect#appliedChangeLogEntries` contract).

### DATABASE-POSTGRES-CHANGELOG-6 — recordChangeLogApplied inserts one history row and leaves applied_at to its default
- **kind:** req

The statement is `INSERT INTO <tableNamePrefix>schema_history (id, checksum, baseline) VALUES (?, ?, ?)`, so a caller never supplies the timestamp.

### DATABASE-POSTGRES-CHANGELOG-7 — Rename and drop change-log operations each render exactly one plain statement
- **kind:** req

`RenameColumn` is `ALTER TABLE <table> RENAME COLUMN <from> TO <to>`, `RenameTable` is `ALTER TABLE <from> RENAME TO <to>`, `DropColumn` is `ALTER TABLE <table> DROP COLUMN <column>` and `DropTable` is `DROP TABLE <table>`, through `changeLogDdl(ChangeLogOperation)`.

### DATABASE-POSTGRES-CHANGELOG-8 — ChangeType renders ALTER COLUMN ... TYPE with the new physical type and the authored USING expression verbatim
- **kind:** req
- **depends:** DATABASE-POSTGRES-COLLATION-1

The statement is `ALTER TABLE <table> ALTER COLUMN <column> TYPE <physical type of "to">[ COLLATE "<name>"] USING (<using>)`, the `COLLATE` clause present exactly when `to` declares a collation (quoted as an identifier, DATABASE-POSTGRES-COLLATION-1), so the column keeps its declared collation right after the entry runs. A `to` with no collation renders no `COLLATE`. A narrowing expression is carried unchanged.

### DATABASE-POSTGRES-CHANGELOG-9 — add-column renders a nullable ADD COLUMN, then the fill, then SET NOT NULL only when the column is NOT NULL
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-5, DATABASE-POSTGRES-DDL-10, DATABASE-POSTGRES-DDL-11, DATABASE-POSTGRES-DDL-19

The first statement is the `AddColumn` rendering of DATABASE-POSTGRES-DDL-5 for a copy of the column with `notNull` false, so it never fails against a table that already holds rows. A `Fill.Constant` reuses the `BackfillColumn` rendering (DATABASE-POSTGRES-DDL-10), with the literals of DATABASE-POSTGRES-DDL-11, and a `Fill.RandomUuid` on a `STRING` column reuses `externalIdBackfillDdl` (DATABASE-POSTGRES-DDL-19), unchanged, for an ordinary user column. On a `UUID` column it gives each existing row its own database-generated UUIDv7 stored as a native `uuid` value, the statement carrying no `::text` cast. The closing `SetNotNull` is rendered only when the desired column is `NOT NULL`; a nullable `add-column` entry skips it since there is nothing to tighten.

### DATABASE-POSTGRES-CHANGELOG-10 — An add-column with a constant fill the literal renderer refuses throws a KekropDatabaseException
- **kind:** req
- **depends:** DATABASE-POSTGRES-CHANGELOG-9, DATABASE-POSTGRES-DDL-11, DATABASE-POSTGRES-DDL-25, DATABASE-POSTGRES-DDL-26

The constant fill reuses the literal renderer of DATABASE-POSTGRES-DDL-11, so a `STRING` or `TEXT` value containing the NUL character fails fast naming the column (DATABASE-POSTGRES-DDL-25), and a column of type `DECIMAL`, `DATE`, `TIMESTAMP`, `ENUM` or `JSONB` fails fast naming the type and the column (DATABASE-POSTGRES-DDL-26).

### DATABASE-POSTGRES-CHANGELOG-11 — The dialect implements the five additive change-log Dialect methods plus changeLogDdl, and its share is rendering only
- **kind:** info
- **depends:** DATABASE-CORE-RUNNER-1, DATABASE-CORE-RUNNER-12

The five are `lockChangeLog`, `unlockChangeLog`, `ensureChangeLogHistoryTable`, `appliedChangeLogEntries` and `recordChangeLogApplied`; `ChangeLogRunner` (`org.kekrop.database.core.changelog`) drives them. The contract is in DATABASE-CORE-RUNNER-1 and DATABASE-CORE-RUNNER-12. `appliedChangeLogEntries` and `recordChangeLogApplied` throw `SQLException` to the caller and the dialect adds no handling.
