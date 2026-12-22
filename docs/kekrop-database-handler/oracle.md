### DATABASE-HANDLER-ORACLE-1 — The forgotten-entry check is vacuous, with one INFO log line, for a database that has no sealed release yet
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-11, DATABASE-HANDLER-MODEL-4

For each database `ForgottenEntryOracle.check` first writes both snapshot artifacts (DATABASE-HANDLER-ORACLE-11) and then, with no release, logs exactly one `Context#log()` INFO line `schema-changes: database '<name>' has no sealed release yet — the forgotten-entry oracle is vacuous until the first release.` and returns; even an otherwise destructive-looking current model is green. The line is printed only for a database that genuinely has no sealed release, never because the module holding the change log has no entity of its own: the model checked is the merged one (DATABASE-HANDLER-MODEL-4). No database and no connection is involved: everything is symbolic.

### DATABASE-HANDLER-ORACLE-2 — Each valid entity records its full table shape into a run-scoped model keyed by physical table name
- **kind:** req
- **depends:** DATABASE-HANDLER-MODEL-4

On the zero-violations path `recordCurrentModelSnapshot` records the columns (donor chain, own, `version`, then `created_at`, `updated_at`, `external_id` when their effective flags are set), each column with the declared collation of its attribute when it has one, the indexes (the donor-then-own merge plus the `external_id` unique index) and the foreign keys (from every `references` attribute, resolved by the same `resolveReferencedTableName` the codegen uses), mirroring the baked `TableMeta` composition facts without re-deriving any AST. The key is the resolved prefix plus the logical table name. The accumulator is an instance field, correct because one `TableHandler` is constructed per engine run; an invalid entity contributes nothing, since the build fails before `runComplete`. This model holds the entities of the module's own run; the checks and snapshots use it merged with the dependency modules' published descriptions (DATABASE-HANDLER-MODEL-4).

### DATABASE-HANDLER-ORACLE-3 — Every head release's declared snapshot must agree exactly on table and column names, or the build fails naming both heads
- **kind:** req

A conflict message reads `head '<a>' and head '<b>' disagree: table '<t>': only in the first head [..], only in the second head [..]`, thrown as `schema-changes forgotten-entry check for database '<name>': its head releases do not converge on a single expected schema`, before any destructive-difference check runs. This is stricter than the validator's permissive union of heads. Only column names are compared (two heads sealing one column with a different type is an authored, reviewable difference).

### DATABASE-HANDLER-ORACLE-4 — The expected schema is the converged snapshot with current.yaml's entries applied in order over full column shapes
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-3, DATABASE-HANDLER-YAML-8

`rename-column`, `rename-table`, `drop-column` and `drop-table` move or remove the tracked columns; `add-column`, `change-type` and `java` overwrite the touched column's shape from the entry's own `column`, `to` or `affects`, collation included. A column's collation otherwise travels with it through a rename and the snapshot (DATABASE-HANDLER-YAML-8). Every column's shape is known from the start, so a column never touched by any entry still has a real shape to diff against.

### DATABASE-HANDLER-ORACLE-5 — A destructive difference between the expected schema and the current model fails the build with the offending differences and suggested entry text
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-4

A table or column in the expected schema and absent from the model is an unexplained drop (`DropTable`, `DropColumn`); a column in the model and absent from the expected schema of an existing tracked table is an unexplained add (`AddColumn` carrying its notNull); a brand-new table is never diffed column by column (`CreateTable`, never destructive, the exemption `SchemaReconciler#planNewTable` applies). Only these four `StrictSchemaOperation` kinds are synthesized, and those `StrictSchemaClassifier.isDestructive` flags fail with `Schema-changes forgotten-entry check failed for database '<name>': the current model holds <n> destructive difference(s) against the change log, not covered by a change-log entry.` plus `Suggested change-log entry text`.

### DATABASE-HANDLER-ORACLE-15 — A rename with no covering entry is red and suggests two entries, while the same rename covered by an entry, an additive nullable column and a covered table drop are green
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-5

A rename seen by the diff as a drop plus an add suggests both `rename-column` and `drop-column`; the same rename with a covering entry is green, as is an additive nullable column. A table dropped from code without an entry is red and suggests `drop-table`; with a covering `drop-table` entry it is green.

### DATABASE-HANDLER-ORACLE-6 — A physical type difference on any column, touched or not, is a drop and add pair that suggests change-type, and a length-only difference is not destructive
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-5, DATABASE-HANDLER-ORACLE-18

The pair uses the same table and column name, so the classifier recognizes it and suggests `change-type` through the one shared formatter, byte for byte. Only a genuine physical type difference counts (mirroring `SchemaReconciler#differentPhysicalType`): `STRING` and `ENUM` are the same physical type; a length, precision, scale or notNull-only difference is never represented, since `AlterColumnLength` and `AlterColumnNotNull` are not destructive. A collation-only difference is likewise never represented (DATABASE-HANDLER-ORACLE-18). This fires for every column, touched or not.

### DATABASE-HANDLER-ORACLE-7 — A newly added version, created_at, updated_at or external_id column is never destructive
- **kind:** req

It is synthesized as a nullable `AddColumn` then `BackfillGeneratedExternalId` (for `external_id`) or `BackfillColumn` (every other framework-owned name) and a closing `SetNotNull`, none of which the classifier flags, never as a single `NOT NULL` `AddColumn`. Enabling `createdAt`, `updatedAt` or `externalId` on an already-sealed, already-populated table with no entry is therefore green.

### DATABASE-HANDLER-ORACLE-8 — The oracle and the runtime reconciler exempt created_at and updated_at the same way, and the oracle modelling detail does not change its verdict
- **kind:** info
- **depends:** DATABASE-CORE-SEED-7, DATABASE-CORE-SEED-9, DATABASE-HANDLER-ORACLE-7

The runtime plans a nullable `AddColumn`, a timestamp backfill and `SetNotNull` for an absent `created_at` or `updated_at`, unconditionally (DATABASE-CORE-SEED-7, DATABASE-CORE-SEED-9), so the build-time exemption of DATABASE-HANDLER-ORACLE-7 agrees with the runtime. The oracle's plan is a model only: `planFrameworkOwnedColumnAdd` synthesizes the shared `BackfillColumn` for these two names (and `BackfillGeneratedExternalId` for `external_id`), not `BackfillGeneratedTimestamp`; none of the three steps is classified destructive, so the verdict is the same.

### DATABASE-HANDLER-ORACLE-9 — The table-name prefix is database.table-name-prefix from kekrop.properties in the build output, defaulting to kekrop_
- **kind:** req
- **depends:** DATABASE-CORE-CONFIG-3, DATABASE-CORE-CONFIG-7, LIFECYCLE-CONFIG-1, DATABASE-HANDLER-MODEL-4

`ForgottenEntryOracle.resolveTableNamePrefix` reads `kekrop.properties` through `Context#readResource` and the key `database.table-name-prefix`, and uses `kekrop_` (by value, the default of `KekropDatabaseConfig`) when the file or the key is absent. The prefix resolved in the assembling module is also the one applied to the logical table names of the dependency modules' descriptions (DATABASE-HANDLER-MODEL-4).

### DATABASE-HANDLER-ORACLE-16 — A kekrop.properties the oracle cannot parse raises a KekropDatabaseException naming the file, with the cause preserved
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-9

When the forgotten-entry oracle reads `kekrop.properties` (DATABASE-HANDLER-ORACLE-9) and cannot parse it, for example because of a malformed `\uXXXX` escape such as `database.table-name-prefix=\uZZZZ` (which makes `Properties.load` throw `IllegalArgumentException`), it raises a `KekropDatabaseException` whose message names the file and whose cause is the original exception. No raw `IllegalArgumentException` escapes the oracle.

### DATABASE-HANDLER-ORACLE-10 — A prefix overridden only at deploy time is invisible at build time, so such a project writes the physical names the override produces
- **kind:** info
- **depends:** DATABASE-HANDLER-ORACLE-9

An environment variable or system property is not read. The read is a minimal mirror of `KekropDatabaseConfigLoader`'s string-with-default read (the handler has no compile dependency on `kekrop-database-core`); it does not reuse `KekropConfigSource`, whose classloader scan and environment machinery do not fit a single-location, `classesDir`-relative read.

### DATABASE-HANDLER-ORACLE-11 — Two deterministic snapshot artifacts are written on every build, sorted, outside the packaged output
- **kind:** req
- **depends:** ENGINE-ARTIFACT-1, ENGINE-ARTIFACT-2, DATABASE-HANDLER-MODEL-4

Both describe the merged model (DATABASE-HANDLER-MODEL-4), so in a module that holds a change log and no entity they still list the dependency modules' tables. Through `Context#registerBuildArtifact` (ENGINE-ARTIFACT-1, ENGINE-ARTIFACT-2): `schema-changes/<database name>/snapshot` (plain text) and `schema-changes/<database name>/current-model.yaml` (the structured shape of a release's embedded snapshot), under the `kekrop` sibling of `classesDir` (`target/kekrop/...`), whether or not a release exists. The text has one `table <name>` line per table sorted by name, then `  column <name> type=.. length=.. precision=.. scale=.. notNull=..` sorted by name, `  index columns=[..] unique=.. where=..` sorted by the joined column list and `  foreignKey column=.. referencedTable=..` sorted by column. Two builds of an unchanged model are byte-identical, whatever the engine's per-run entity order.

### DATABASE-HANDLER-ORACLE-13 — The classification and the suggestion formatter are shared with the runtime reconciler in kekrop-database and not forked
- **kind:** info
- **depends:** DATABASE-CORE-STRICT-1, DATABASE-STRICT-1

`StrictSchemaOperation` (a build-time-safe mirror of the destructive-relevant shape: table and column names and the one boolean `AddColumn#notNull()`) and `StrictSchemaClassifier` (`isDestructive`, `describeDestructiveOperation`, `suggestEntries`) live in `org.kekrop.database`. `SchemaReconciler#enforceStrictMode` converts its own plan through `toStrictOperation`, an exhaustive switch where a future `SchemaOperation` kind is still a compile error. Both types are marked framework-internal in their Javadoc. `differentPhysicalType` is a tiny dependency-free predicate duplicated on purpose.

### DATABASE-HANDLER-ORACLE-14 — Every database's change log is checked against the whole run's model, mirroring runtime reconciliation against all registered entities
- **kind:** info
- **depends:** DATABASE-HANDLER-ORACLE-2, DATABASE-HANDLER-ORACLE-4, DATABASE-CORE-OPEN-7, DATABASE-CORE-STRICT-1, DATABASE-HANDLER-MODEL-4

`ForgottenEntryOracle.checkAll` passes the same `currentModelSnapshot` (the merged model of DATABASE-HANDLER-MODEL-4: every valid `@Table` entity of the run plus the dependency modules' published tables) to the check of each database found under `kekrop/schema-changes/`. This mirrors runtime, where each opened database is reconciled against `EntityRegistry.all()`. There is no entity-to-database association at build time (`@Table` carries no database name) or at runtime. Both sides refuse only an unexplained destructive difference (a drop, or an add of a NOT NULL column); a table missing from a database is a `CreateTable`, never destructive, and the oracle never diffs a brand-new table column by column (DATABASE-HANDLER-ORACLE-4). The runtime reconciler skips `SchemaMode.MANUAL` tables. Several databases sharing one schema are a supported shape; placing entities in particular databases is outside this contract.

### DATABASE-HANDLER-ORACLE-18 — A declared collation is compared like the other column properties, and a collation-only difference is never destructive
- **kind:** req
- **depends:** DATABASE-HANDLER-ORACLE-2, DATABASE-HANDLER-ORACLE-4, DATABASE-HANDLER-ORACLE-5, DATABASE-HANDLER-ORACLE-6, DATABASE-CORE-COLLATION-1, DATABASE-CORE-COLLATION-2, DATABASE-STRICT-3

The expected schema and the current model both carry a column's declared collation. A column whose model declares a collation that differs from the expected one, or that the expected shape lacks, differs only as the runtime reconciliation would plan it, one `AlterColumnLength` (DATABASE-CORE-COLLATION-1), which is not destructive (DATABASE-STRICT-3): the difference is never synthesized as a drop and add pair, never fails the build and suggests no entry. A column whose model declares no collation is never compared on it, whatever the expected shape holds (DATABASE-CORE-COLLATION-2). A column with a real physical type difference stays the drop and add pair of DATABASE-HANDLER-ORACLE-6, whatever its collation.
