### DATABASE-POSTGRES-DDL-1 — ddl renders all fourteen SchemaOperation kinds through an exhaustive switch, one statement each except a where-carrying CreateIndex
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-14

The kinds are `CreateTable`, `AddColumn`, `DropColumn`, `AlterColumnLength`, `AlterColumnNotNull`, `BackfillColumn`, `BackfillGeneratedExternalId`, `BackfillGeneratedTimestamp`, `SetNotNull`, `CreateIndex`, `DropIndex`, `AddForeignKey`, `DropForeignKey` and `DropTable`. The sealed hierarchy makes a missing case a compile error. `CreateIndex` on an index with a `where` predicate renders two statements (DATABASE-POSTGRES-DDL-14).

### DATABASE-POSTGRES-DDL-2 — CreateTable renders the identity id column first, then one definition per attribute
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-14

The statement is `CREATE TABLE <table> (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, <attribute definitions>)`; the id column name is `BindSlot.Id.COLUMN_NAME` (`id`). An entity with no attributes renders the id column only.

### DATABASE-POSTGRES-DDL-3 — The id is GENERATED ALWAYS and not BY DEFAULT because the application never supplies ids
- **kind:** info
- **depends:** DATABASE-POSTGRES-INTROSPECT-9

By recorded policy the application never supplies an id, so the database enforces it. Introspection judges only exactly this shape `OK` (DATABASE-POSTGRES-INTROSPECT-9).

### DATABASE-POSTGRES-DDL-4 — CreateTable embeds no index and no foreign key
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-2

Indexes and foreign keys are always separate `CreateIndex` and `AddForeignKey` operations, matching `SchemaOperation.CreateTable`'s own contract that the embedded `TableMeta.indexes()` is always empty.

### DATABASE-POSTGRES-DDL-5 — AddColumn and every column definition render name, physical type and NOT NULL when required
- **kind:** req
- **depends:** DATABASE-POSTGRES-TYPES-1, DATABASE-POSTGRES-COLLATION-1

`AddColumn` is `ALTER TABLE <table> ADD COLUMN <name> <physical type>[ NOT NULL]`; the same `<name> <physical type>[ NOT NULL]` text defines each column in `CREATE TABLE`. A column with a declared collation adds a `COLLATE` clause (DATABASE-POSTGRES-COLLATION-1).

### DATABASE-POSTGRES-DDL-6 — Drops render the bare form with no IF EXISTS and no CASCADE
- **kind:** req

`DropColumn` is `ALTER TABLE <table> DROP COLUMN <column>`, `DropIndex` is `DROP INDEX <index name>`, `DropForeignKey` is `ALTER TABLE <table> DROP CONSTRAINT <constraint name>`, and `DropTable` is `DROP TABLE <table>`. The index and constraint names are the actual names found by introspection, carried by the operation.

### DATABASE-POSTGRES-DDL-7 — Drops are plain because a plan never relies on leniency and a failing drop must fail the open loudly
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-6, DATABASE-CORE-RECONCILE-20

A reconciliation plan never depends on `IF EXISTS` or `CASCADE` (DATABASE-CORE-RECONCILE-20); a genuinely failing drop is a real problem and fails `open(...)`.

### DATABASE-POSTGRES-DDL-8 — AlterColumnLength renders ALTER COLUMN ... TYPE with the new physical type and the declared collation
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-14, DATABASE-POSTGRES-COLLATION-1

The statement is `ALTER TABLE <table> ALTER COLUMN <column> TYPE <physical type>[ COLLATE "<name>"]`, covering a `varchar` length, a `numeric` precision and scale and a declared collation (DATABASE-POSTGRES-COLLATION-1); PostgreSQL rebuilds the column's indexes with the new collation. A shrink is arbitrated by PostgreSQL itself; the dialect adds no guard.

### DATABASE-POSTGRES-DDL-9 — AlterColumnNotNull renders SET NOT NULL or DROP NOT NULL
- **kind:** req

The statement is `ALTER TABLE <table> ALTER COLUMN <column> SET NOT NULL` when the operation sets the constraint and `... DROP NOT NULL` when it removes it.

### DATABASE-POSTGRES-DDL-10 — BackfillColumn renders an UPDATE of the NULL rows and SetNotNull renders SET NOT NULL
- **kind:** req

With `AddColumn`, these are the members of the NOT NULL column seeding triple. `BackfillColumn` is `UPDATE <table> SET <column> = <literal> WHERE <column> IS NULL`; `SetNotNull` is `ALTER TABLE <table> ALTER COLUMN <column> SET NOT NULL`.

### DATABASE-POSTGRES-DDL-11 — The backfill literal is rendered for LONG, INT, BOOL, STRING, TEXT and UUID by the column's logical type
- **kind:** req
- **depends:** DATABASE-HANDLER-YAML-7, DATABASE-POSTGRES-DDL-25, DATABASE-POSTGRES-DDL-26

The literal depends on the column's `ColumnType`. `LONG` is the decimal integer of `Number.longValue()` and `INT`, in its own branch separate from `LONG`, the decimal integer of `Number.intValue()`, both without quotes. `BOOL` is `TRUE` or `FALSE`. `STRING` and `TEXT` are an escape-string literal `E'...'` in which every `\` is doubled and every `'` is doubled, so the server reads back exactly the original value whatever `standard_conforming_strings` is set to and a value can never break out of the literal. `UUID` is `'<canonical lowercase hyphenated form>'::uuid` of the `java.util.UUID`. `BackfillColumn`'s own constructor already rejects a value whose Java type the column does not accept at all; the dialect's own refusals are DATABASE-POSTGRES-DDL-25 and DATABASE-POSTGRES-DDL-26.

### DATABASE-POSTGRES-DDL-12 — The backfill literal renderer handles only the listed types and does not guess quoting rules
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-11, DATABASE-POSTGRES-DDL-26

The literal renderer handles only the types of DATABASE-POSTGRES-DDL-11; every other column type fails fast (DATABASE-POSTGRES-DDL-26). The DDL channel is plain SQL text, not a parameterised statement, so a renderer that guessed the quoting of a further type would be an injection surface.

### DATABASE-POSTGRES-DDL-13 — CreateIndex of a BTREE index without a where predicate renders one CREATE [UNIQUE] INDEX statement, with NULLS NOT DISTINCT when the flag is set
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1, DATABASE-POSTGRES-DDL-23, DATABASE-ANNOTATION-19

The statement is `CREATE [UNIQUE ]INDEX <name> ON <table> (<columns joined by ", ">)`, with no `USING` clause; the name is the deterministic physical name of DATABASE-POSTGRES-NAMING-1. A unique index with the `nullsNotDistinct` flag ends the statement with ` NULLS NOT DISTINCT` after the closing parenthesis (`CREATE UNIQUE INDEX <name> ON <table> (<columns>) NULLS NOT DISTINCT`); an index without the flag renders exactly as before. A `GIN` index renders by DATABASE-POSTGRES-DDL-23.

### DATABASE-POSTGRES-DDL-14 — CreateIndex with a where predicate renders CREATE INDEX ... WHERE and a COMMENT ON INDEX carrying the authored text
- **kind:** req
- **depends:** DATABASE-POSTGRES-INTROSPECT-13, DATABASE-POSTGRES-DDL-23, DATABASE-POSTGRES-DDL-13

The first statement ends with ` WHERE <predicate>`, after the `USING gin (...)` part for a `GIN` index (DATABASE-POSTGRES-DDL-23) and after ` NULLS NOT DISTINCT` for an index with the `nullsNotDistinct` flag (DATABASE-POSTGRES-DDL-13); the second is `COMMENT ON INDEX <name> IS '<predicate>'` with every single quote in the authored text doubled. The comment is what introspection prefers when reading the predicate back (DATABASE-POSTGRES-INTROSPECT-13).

### DATABASE-POSTGRES-DDL-15 — AddForeignKey renders ADD CONSTRAINT with the deterministic name and REFERENCES the target's id column
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-2

The statement is `ALTER TABLE <table> ADD CONSTRAINT <name> FOREIGN KEY (<column>) REFERENCES <referenceTable> (id)`. The name follows DATABASE-POSTGRES-NAMING-2. The dialect renders `referenceTable()` exactly as supplied and never applies a table-name prefix, because it receives none.

### DATABASE-POSTGRES-DDL-16 — AddForeignKey with a null referenceTable throws a KekropDatabaseException naming the column and table
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-15

The check is a defensive contract guard: the reconciler builds the operation only for an attribute that carries a reference table, so a missing one is a violated contract and fails fast rather than rendering `REFERENCES null`.

### DATABASE-POSTGRES-DDL-19 — externalIdBackfillDdl renders an UPDATE that gives each NULL row its own uuidv7()::text, and ddl delegates to it
- **kind:** req
- **depends:** DATABASE-CORE-SEED-6

The statement is `UPDATE <table> SET <column> = uuidv7()::text WHERE <column> IS NULL`, the database generating a fresh value per row. The `ddl` case for `BackfillGeneratedExternalId` is one line delegating to this method, the routing every other operation uses.

### DATABASE-POSTGRES-DDL-20 — externalIdBackfillDdl is abstract on Dialect so a fallback-style dialect cannot compile without a real override
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-19, DATABASE-POSTGRES-STRUCTURE-5, DATABASE-CORE-SEED-6, DATABASE-CORE-DIALECT-23, DATABASE-POSTGRES-CHANGELOG-9

`uuidv7()` is native from PostgreSQL 18, the framework's one supported major (DATABASE-POSTGRES-STRUCTURE-5), and the dependency is re-checked whenever that major moves. The `::text` cast matches the physical `varchar` storage of the external-id column, which is text and not a `UUID` attribute (a declarative `random-uuid` fill of a `UUID` column uses the same generator without the cast, DATABASE-POSTGRES-CHANGELOG-9), and the canonical lowercase hyphenated 36-character form. The method is deliberately abstract rather than one more sealed case; the full rationale is in DATABASE-CORE-SEED-6 and DATABASE-CORE-DIALECT-23.

### DATABASE-POSTGRES-DDL-21 — timestampBackfillDdl renders an UPDATE of the NULL rows with now(), and ddl delegates to it
- **kind:** req
- **depends:** DATABASE-CORE-SEED-9

The statement is `UPDATE <table> SET <column> = now() WHERE <column> IS NULL`, for the framework-owned `created_at` and `updated_at` columns; the `ddl` case for `BackfillGeneratedTimestamp` is one line delegating to it. No cast is needed.

### DATABASE-POSTGRES-DDL-22 — The timestamp backfill uses the database clock, shares one value across the rows of one UPDATE, and needs no cast
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-21, DATABASE-CORE-SEED-9

The value comes from the database's own current clock via `now()`, never a Java-side `Instant.now()`. Unlike `external_id`, every row one such `UPDATE` backfills legitimately shares the same value, and `now()` already returns `timestamptz`, the physical storage of `ColumnType.TIMESTAMP`. The timestamp backfill as its own operation is recorded in DATABASE-CORE-SEED-9.

### DATABASE-POSTGRES-DDL-23 — CreateIndex of a GIN index renders USING gin with the operator class on every column, and an optional where predicate
- **kind:** req
- **depends:** DATABASE-POSTGRES-NAMING-1, DATABASE-ANNOTATION-18, DATABASE-POSTGRES-DDL-14

The statement is `CREATE INDEX <name> ON <table> USING gin (<column> [<operator class>], ...)`, never `UNIQUE`. With `JSONB_PATH_OPS` each column is followed by `jsonb_path_ops`; with `JSONB_OPS`, the default, no operator class is rendered; with `TRGM_OPS` each column is followed by `gin_trgm_ops`, as in `CREATE INDEX <name> ON <table> USING gin (<column> gin_trgm_ops, ...)`. A `where` predicate adds ` WHERE <predicate>` and the comment statement exactly as for a B-tree index (DATABASE-POSTGRES-DDL-14).

### DATABASE-POSTGRES-DDL-24 — The trigram extension is ensured with CREATE EXTENSION IF NOT EXISTS pg_trgm
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-23

The statement that ensures the extension behind `TRGM_OPS` renders exactly as `CREATE EXTENSION IF NOT EXISTS pg_trgm`, with no schema clause and no `CASCADE`. It is idempotent: on a database that already holds the extension it creates nothing.

### DATABASE-POSTGRES-DDL-25 — A STRING or TEXT backfill value containing the NUL character throws a KekropDatabaseException naming the column
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-11

The NUL character (`\0`) cannot be stored in PostgreSQL text, so the dialect refuses the value while rendering the literal, before any statement runs; the message names the column. The refusal applies to `BackfillColumn` and to a constant fill of an `add-column` entry alike.

### DATABASE-POSTGRES-DDL-26 — A backfill value of a column type without a literal throws a KekropDatabaseException naming the type and the column
- **kind:** req
- **depends:** DATABASE-POSTGRES-DDL-11

`DECIMAL`, `DATE`, `TIMESTAMP`, `ENUM` and `JSONB` have no literal form, so the dialect throws a `KekropDatabaseException` naming the type and the column. `JSONB` accepts a `String` value at the `ColumnType` level and is refused explicitly: it is never rendered as a `STRING` or `TEXT` literal.

### DATABASE-POSTGRES-DDL-27 — The render-time refusal names the shared literal renderer, also for a change-log constant fill
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-26, DATABASE-HANDLER-YAML-7

The refusal text of DATABASE-POSTGRES-DDL-26 begins "BackfillColumn literal rendering ..." also when the caller is the constant fill of a change-log `add-column`, because both callers share the one literal renderer and the message must name the column type and the column. From a YAML change log the parser refuses an unsupported constant first (DATABASE-HANDLER-YAML-7), so the text is reached only by a hand-built change-log operation.
