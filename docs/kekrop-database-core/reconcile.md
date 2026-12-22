### DATABASE-CORE-RECONCILE-1 — SchemaReconciler makes a MANAGED table match the model exactly, called from open
- **kind:** info
- **depends:** DATABASE-CORE-OPEN-2, DATABASE-CORE-ORPHAN-1

`SchemaReconciler` (final, package `schema`, no `Kekrop` prefix) is called from both `KekropDatabase.open(...)` overloads on a connection borrowed from the already-resolved `DataSource`, after dialect resolution and before the database becomes usable (DATABASE-CORE-OPEN-2). A `MANAGED` table belongs to the framework: by default the framework owns everything under its configured prefix and accumulating orphan garbage is the explicit opt-out (DATABASE-CORE-ORPHAN-1). `MANUAL` tables are never touched.

### DATABASE-CORE-RECONCILE-2 — Core computes a neutral plan as data and the dialect renders each operation to DDL
- **kind:** info
- **depends:** DATABASE-CORE-OPERATION-1

The plan is a list of the sealed `SchemaOperation` hierarchy (DATABASE-CORE-OPERATION-1); `Dialect.ddl` renders each. Core never sees SQL in either direction, neither building nor parsing it.

### DATABASE-CORE-RECONCILE-3 — A MANUAL table is never diffed or touched and still counts as a known table
- **kind:** req
- **depends:** DATABASE-SCHEMAMODE-3

Its registered physical name is recorded before the mode check, so it is never an orphan, and a column mismatch on it plans nothing, even beside a `MANAGED` table that does get altered.

### DATABASE-CORE-RECONCILE-4 — A table missing from the database is created with its indexes and foreign keys as separate operations
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-1

`CreateTable` carries every attribute already matching the model (the column diffs never apply to a brand-new table) with the physical name substituted into its embedded `TableMeta` and no indexes, then a `CreateIndex` per desired index and an `AddForeignKey` per attribute with a reference, in all cases separate operations. A foreign key's referenced table name is rewritten to its physical (prefixed) name, including a self-reference; a seed value is ignored for a new table, which takes the single `CreateTable` path. The dialect only ever sees physical names.

### DATABASE-CORE-RECONCILE-5 — The column diff adds, drops and recreates, alters the length, or alters nullability
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-1, DATABASE-CORE-COLLATION-1

For a matched table: a desired column absent from the actual table is an `AddColumn`; a type mismatch, including a physical column with no logical mapping, is a `DropColumn` immediately followed by an `AddColumn`; the same type differing only in length, precision, scale or declared collation is one `AlterColumnLength` (for `DECIMAL` precision and scale together are still one operation, a collation difference alone or with a size difference is still one, and types with inapplicable parameters on both sides produce none); a `notNull` difference is one separate `AlterColumnNotNull`, and both alters may apply to one column. A matched table with no divergence produces an empty plan, and an empty registry against a non-empty actual schema drops every actual table as an orphan.

### DATABASE-CORE-RECONCILE-6 — Indexes and foreign keys are compared by definition, one-to-one, and a changed one is dropped and created
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-1

Exact match always, in both modes: an index by `(columns, unique, where, method, operatorClass, nullsNotDistinct)` and a foreign key by `(column, referencedTable)`, never by name. Each actual definition satisfies at most one desired one, so a duplicate actual definition beyond what is still desired is genuinely extra and is dropped. Missing means create, extra means drop (by its actual name), changed means both: a switch of the method, of the operator class or of the `nullsNotDistinct` flag plans exactly one `DropIndex` and one `CreateIndex`, and an unchanged index of any method, with or without the flag, plans nothing. Neither carries data, so nothing is lost. Matching of foreign keys compares logical names on both sides, and only the resulting `AddForeignKey` is rewritten to the physical name.

### DATABASE-CORE-RECONCILE-7 — ENUM and STRING compare as the same physical type
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-5, DATABASE-CORE-RECONCILE-22

A desired `ENUM` against an actual `STRING` (or the reverse) is no mismatch: the plan is empty. A length difference on such a pair still fires `AlterColumnLength`, and an `ENUM` against a genuinely different type still drops and recreates. The exception narrows only the type-equality test.

### DATABASE-CORE-RECONCILE-8 — Every compared identifier is folded to lower case with Locale.ROOT
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-19

Table names (including across a prefix, and between two actual tables differing only in case), column names, index column names and foreign-key column and reference names. A case-only difference between the model's spelling and the database's reported spelling is never a schema difference.

### DATABASE-CORE-RECONCILE-9 — An index or foreign key touching a column that is being dropped is treated as already gone
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-20

For every column the plan drops, whether a type-mismatch drop and recreate, a plain orphan drop, or an unmappable-column orphan, the actual indexes and foreign keys touching it are excluded before the index and foreign-key diff: the desired definition, if still wanted, is created afresh, and no `DropIndex` or `DropForeignKey` is planned for the vanished one. A composite index spanning a recreated and an unchanged column is recreated whole; casing differences between the three spellings do not defeat the exclusion.

### DATABASE-CORE-RECONCILE-10 — The plan is table creates, column operations, index and foreign-key operations, then orphan-table drops, executed in one transaction as a batch
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-1, DATABASE-CORE-RECONCILE-25

A foreign key's target table already exists when the key is added (new tables with cyclic foreign keys both create before either key; a key from an existing table to a new one follows its create); the orphan-table drops come last. When a `MANAGED` table declares a `TRGM_OPS` index, the trigram support statement of DATABASE-CORE-RECONCILE-25 is executed before the first statement of the plan, outside it and outside its transaction, with its own auto-commit. The whole plan executes in one transaction on the reconciler's connection, sent as a JDBC batch in plan order (not multi-statement text): all statements commit together or none does. A failure rolls the transaction back, so a failed open leaves none of its changes; a `SQLException` becomes a `KekropDatabaseException` caused by it, naming the failing statement's exact SQL only when located; a `RuntimeException` or `Error` propagates unchanged. The connection's auto-commit state is restored on every path.

### DATABASE-CORE-RECONCILE-25 — When a MANAGED table declares a TRGM_OPS index, reconciliation executes the dialect's trigram support statement ahead of the plan, after the strict gate
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-3, DATABASE-CORE-RECONCILE-10, DATABASE-CORE-STRICT-4, DATABASE-CORE-STRICT-5, DATABASE-CORE-DIALECT-29, DATABASE-CORE-OPERATION-1, DATABASE-POSTGRES-DDL-24, DATABASE-ANNOTATION-18

When the model of at least one `MANAGED` table declares an index with `TRGM_OPS`, reconciliation executes the statement the dialect supplies for trigram support (DATABASE-CORE-DIALECT-29; on PostgreSQL, the statement of DATABASE-POSTGRES-DDL-24) once, before the first statement of the plan. That statement is not a plan operation: the plan keeps its set of operations (DATABASE-CORE-OPERATION-1). It is executed in strict and in auto mode alike and needs no change-log entry, and only after the strict gate has passed, so a strict plan refused for a destructive operation (DATABASE-CORE-STRICT-4) executes nothing, this statement included. A `MANUAL` table never triggers it (DATABASE-CORE-RECONCILE-3). When no `MANAGED` table declares a `TRGM_OPS` index, no such statement is executed at all, even if the index already exists in the database.

### DATABASE-CORE-RECONCILE-26 — The trigram support statement is never undone: the framework never drops the extension
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-25, DATABASE-CORE-RECONCILE-6

Reconciliation plans and executes nothing that reverses the statement of DATABASE-CORE-RECONCILE-25, and no dialect renders a statement that drops the `pg_trgm` extension, in any mode, even when the last `TRGM_OPS` index has been removed from the model: that index is dropped by the ordinary index diff (DATABASE-CORE-RECONCILE-6) and the extension stays installed.

### DATABASE-CORE-RECONCILE-27 — A failing trigram support statement fails reconciliation before any plan statement, naming pg_trgm through its SQL and carrying the cause
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-12, DATABASE-CORE-RECONCILE-25

When the statement of DATABASE-CORE-RECONCILE-25 fails on PostgreSQL (the database user lacks the privilege, or the extension is not available on the server), reconciliation throws `KekropDatabaseException` with the message of a failing DDL statement (DATABASE-CORE-RECONCILE-12), which carries the SQL and so names `pg_trgm`, and with the original failure as the cause. The statement runs before every plan statement, so no table, column or index of that reconciliation is created or changed, and `open` fails.

### DATABASE-CORE-RECONCILE-28 — The database user needs the CREATE privilege on the database, or an administrator installs pg_trgm beforehand
- **kind:** info
- **depends:** DATABASE-CORE-RECONCILE-25, DATABASE-CORE-RECONCILE-27

`pg_trgm` is a trusted extension, so a database owner without superuser rights can create it, but creating it takes the `CREATE` privilege on the database. A deployment whose application user lacks that privilege installs `pg_trgm` once beforehand (`CREATE EXTENSION pg_trgm`, as an administrator); the trigram support statement then creates nothing and reconciliation proceeds.

### DATABASE-CORE-RECONCILE-11 — A corrupted id column of a matched table fails the whole reconciliation before any DDL
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-21

The id column is never part of the attribute diff. `IdColumnState.MISSING` or `MALFORMED` on a matched table throws `KekropDatabaseException` saying the table is corrupted ("fix or drop it manually"), whichever table of several is corrupted, and no DDL is executed at all. A brand-new table is exempt, since `CreateTable` creates the id through the dialect's rendering.

### DATABASE-CORE-RECONCILE-12 — Introspection and DDL failures are wrapped in KekropDatabaseException with the cause
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-2, DATABASE-CORE-RECONCILE-27

A `SQLException` from `Dialect.introspect` becomes `KekropDatabaseException("Schema introspection failed for table-name prefix ...")` with the cause. A plan `SQLException` rolls the plan back whole and throws `KekropDatabaseException` with it as cause. Statement named: "Schema reconciliation DDL statement failed: <sql>", located by update counts or replay. None named: "... plan batch failed (N statement(s), none committed) and every statement passed on replay"; "... could not replay the failed plan to find its failing statement"; "... plan transaction failed (N statement(s), none committed)" (commit or non-batch error); "... could not open a transaction for the plan". Failed auto-commit restore alone: "... could not restore the connection's auto-commit state". A `RuntimeException` or `Error` propagates unchanged after the same rollback and restore. A failing trigram support statement is reported by DATABASE-CORE-RECONCILE-27. Reconciliation at open covers every registered entity.

### DATABASE-CORE-RECONCILE-13 — Introspection reads the whole database in logical types in one call
- **kind:** info

Introspection reads every table under the configured prefix and returns neutral models whose attribute types are already reverse-mapped to `ColumnType`; vendor quirks, such as the PostgreSQL `atttypmod` +4 length offset, stay inside the dialect module. Per table it also reports the id-column state and the names of columns whose physical type has no logical mapping.

### DATABASE-CORE-RECONCILE-14 — Model columns are always enforced and a rename is honestly a drop plus an add
- **kind:** info
- **depends:** DATABASE-CORE-STRICT-2

A column present in the model is brought exactly to the model; a type mismatch is a drop and recreate with data loss accepted, and there is no rename detection. The single exception is the length, precision or scale-only difference, one `ALTER` in both directions: a shrink is arbitrated by the database itself, which either converts or fails loudly, and a failed statement fails the open. This is the `auto` mode contract in full; in `strict` mode a type mismatch is a destructive operation needing a covering `change-type` entry instead (DATABASE-CORE-STRICT-2).

### DATABASE-CORE-RECONCILE-15 — Type mapping is not a separate SPI method
- **kind:** info

Logical-to-physical mapping lives inside `Dialect.ddl`'s rendering and physical-to-logical inside `Dialect.introspect`'s reverse mapping.

### DATABASE-CORE-RECONCILE-16 — The plan and the kept orphans are logged through KekropLogger
- **kind:** info
- **depends:** FRAMEWORK-LOGGING-1

Reconciliation and the database opening log through `KekropLogger`, not `System.Logger`. The computed plan is logged at INFO before execution (a DEBUG line when the schema already matches), and orphans kept under `schema-drop-orphans = false` are logged as warnings.

### DATABASE-CORE-RECONCILE-17 — The embedded TableMeta of CreateTable never carries indexes
- **kind:** info

Index truth for a `CreateTable` lives exclusively in the paired `CreateIndex` operations; the embedded `TableMeta` carries none, or each index would render twice under a dialect that read `table.indexes()` inside `ddl(CreateTable)`.

### DATABASE-CORE-RECONCILE-18 — An unmappable column is reported by name only and checked before the by-name attribute lookup
- **kind:** info

`AttributeMeta.type()` is `@NotNull`, so a physical column whose type has no logical mapping cannot appear in `ActualTable.meta().attributes()`; a dialect reports it exclusively through `unmappableColumns()`, and the reconciler checks that list before the by-name attribute lookup. An unmappable column absent from the model is folded into the orphan columns; one present in the model is a type mismatch, never an orphan.

### DATABASE-CORE-RECONCILE-19 — Identifier comparison is case-insensitive so that case-folding databases converge
- **kind:** info

A dialect that case-folds unquoted identifiers (PostgreSQL lower-cases them) would otherwise make the diff non-convergent. `Dialect.introspect` therefore needs no normalization of its own and may report identifiers in whatever casing the database hands back.

### DATABASE-CORE-RECONCILE-20 — Every column drop destroys its dependents at the database level so the plan must not rely on IF EXISTS leniency
- **kind:** info

Dropping a column silently destroys any index or foreign key touching it (PostgreSQL's `DROP COLUMN` cascades). The excluded-column set therefore covers every column drop: a type-mismatch drop and recreate, a model-field-rename orphan drop and an unmappable-column drop. The plan is self-consistent by construction.

### DATABASE-CORE-RECONCILE-21 — The id column is never auto-healed because that could mask real corruption
- **kind:** info
- **depends:** DATABASE-CORE-RECONCILE-11

Re-attaching an identity primary key to live rows could hide genuine corruption, so a missing or malformed id fails the reconciliation instead (DATABASE-CORE-RECONCILE-11).

### DATABASE-CORE-RECONCILE-22 — ENUM and STRING must compare equal or the column would be dropped and recreated on every open
- **kind:** info

Both render byte-for-byte identical `varchar(length)` DDL, and introspection can only report `STRING` for a `varchar` column, since nothing in the database records that it was declared `ENUM`. Without the single-homed exception (`SchemaReconciler#differentPhysicalType`), an `ENUM` column over a `STRING`-introspected `varchar` would be dropped and recreated on each run with identical before and after DDL, never converging. A one-time `STRING` to `ENUM` migration is a consequence, not the purpose.

### DATABASE-CORE-RECONCILE-23 — A JSONB column is created and added like any other and a second reconciliation of an unchanged model plans nothing
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-4, DATABASE-CORE-RECONCILE-5, DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-INTROSPECT-6

A `JSONB` attribute is created with its table or added as a column by the ordinary operations, rendered as physical `jsonb`. Because introspection reports `jsonb` back as `JSONB`, a model reconciled once and reconciled again unchanged yields an empty plan.

### DATABASE-CORE-RECONCILE-24 — A type change between JSONB and any other type is an ordinary type mismatch and no conversion is automatic
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-5, DATABASE-CORE-RECONCILE-14, DATABASE-CORE-STRICT-2

Changing a column from or to `JSONB` (for example `TEXT` to `JSONB`) is a full logical-type mismatch handled by the existing machinery unchanged: the drop-and-recreate of `auto` mode, and in `strict` mode a covering `change-type` entry whose `using` expression converts the data (for example `col::jsonb`). The framework adds no automatic conversion, because an existing value that is not valid JSON would fail mid-deploy.

### DATABASE-CORE-RECONCILE-29 — A UUID column is created and added like any other, a second reconciliation plans nothing and a type change to or from UUID is an ordinary type mismatch
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-4, DATABASE-CORE-RECONCILE-5, DATABASE-CORE-RECONCILE-14, DATABASE-CORE-STRICT-2, DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-INTROSPECT-6

A `UUID` attribute is created with its table or added as a column by the ordinary operations, rendered as physical `uuid`; because introspection reports `uuid` back as `UUID`, a model reconciled once and reconciled again unchanged yields an empty plan. Changing a column from or to `UUID` is a full logical-type mismatch handled by the existing machinery unchanged, in `auto` mode and in `strict` mode (DATABASE-CORE-STRICT-2) alike. The framework adds no automatic cast or data conversion.

### DATABASE-CORE-RECONCILE-30 — A BYTES column is created and added like any other, its declared size limit is never compared, and a second reconciliation plans nothing
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-4, DATABASE-CORE-RECONCILE-5, DATABASE-CORE-RECONCILE-14, DATABASE-CORE-STRICT-2, DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-INTROSPECT-6, DATABASE-TYPE-22

A `BYTES` attribute is created with its table or added as a column by the ordinary operations, rendered as physical `bytea`; because introspection reports `bytea` back as `BYTES`, a model reconciled once and reconciled again unchanged yields an empty plan, with or without a declared size limit. The size limit renders no DDL, so adding, changing or removing it plans no operation and is no difference (DATABASE-TYPE-22); a `bytea` column of a `BYTES` attribute differs from the model only in nullability, handled as for every other type. Changing a column from or to `BYTES` is a full logical-type mismatch handled by the existing machinery unchanged, in `auto` mode and in `strict` mode (DATABASE-CORE-STRICT-2) alike, with no automatic cast or data conversion.

### DATABASE-CORE-RECONCILE-31 — A column's own diff compares physical shape and a declared collation, and a reference divergence never recreates the column
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-6, DATABASE-CORE-COLLATION-1

The column diff compares type, length, precision, scale, notNull and, for a column with a declared collation, the collation (DATABASE-CORE-COLLATION-1). A reference divergence is reconciled at the constraint level alone (DATABASE-CORE-RECONCILE-6) and never recreates the column.
