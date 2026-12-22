### DATABASE-CORE-SEED-1 — A NOT NULL column with a seed, absent from a populated table, is added as nullable, backfilled, then tightened
- **kind:** req
- **depends:** DATABASE-CORE-RECONCILE-5, DATABASE-CORE-OPERATION-3

A single `AddColumn` rendering `NOT NULL` has nothing to put in already-populated rows. When a desired `notNull` column is genuinely absent from a matched table AND `columnSeedValues` carries an entry for it, the reconciler plans `AddColumn` (the attribute with `notNull` forced to `false`), `BackfillColumn(table, column, seed)` and `SetNotNull`, in that order. Without a seed, or for a nullable column, it plans the plain `AddColumn`; an already-present column never consults the seed. `SetNotNull` is the fixed always-tightening final step, distinct from the general `AlterColumnNotNull`. Two seeded columns on one table each get their own complete triple, in order. There is no production seed source: every production caller passes an empty map.

### DATABASE-CORE-SEED-2 — The seed key pairs the physical table name with the column, so equal-shaped columns of different tables stay distinct
- **kind:** req
- **depends:** DATABASE-CORE-SEED-1

Two tables' structurally identical `NOT NULL` columns (a realistic case: the `version BIGINT NOT NULL` convention is identical across many entity tables) are distinct keys, so an ordinary `Map.of` expresses two different seeds. A key whose column shape does not equal the desired one simply misses the lookup and degrades to the plain `AddColumn`, never silently seeding an unrelated column.

### DATABASE-CORE-SEED-4 — The seed is transient, written once into existing rows, and rendered only for types a dialect implemented
- **kind:** info
- **depends:** DATABASE-CORE-SEED-1

The column carries no database-level default before or after. The value reaches DDL text as a literal (the DDL channel is plain SQL, not parameterised), so a dialect renders it only for the `ColumnType`s it implemented literal rendering for and fails fast on any other, never guessing at quoting and escaping (an injection surface); `PostgresDialect` implements `LONG` only, the optimistic-locking version counter.

### DATABASE-CORE-SEED-5 — The external_id column absent from a populated table always takes the generated-backfill triple
- **kind:** req
- **depends:** DATABASE-CORE-SEED-1, DATABASE-CORE-EXTERNALID-3

When the desired column is marked `externalIdColumn()` and absent from a matched table the plan is `AddColumn` (nullable), `BackfillGeneratedExternalId`, `SetNotNull`, decided by the marker alone and never consulting `columnSeedValues`, even if a seed entry is present for it. A brand-new table takes the single `CreateTable` path, the same `planNewTable` exemption `BackfillColumn` has.

### DATABASE-CORE-SEED-6 — A single shared literal cannot seed a unique column so the backfill is generated per row by the database
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-19

One shared literal would leave every backfilled row with the same value, violating the unique index the next operation must succeed against. `BackfillGeneratedExternalId(table, column)` therefore has no `value` field. It is rendered by `Dialect.externalIdBackfillDdl(physicalTableName, column)`, a plain abstract method with no default, so that a sealed case alone cannot compile against a `ddl(...)` that is one unconditional fallback with the generation never rendered; every implementation's `ddl` case delegates to it. `PostgresDialect` renders `UPDATE <table> SET external_id = uuidv7()::text WHERE external_id IS NULL`: the database generates each value with its native `uuidv7()`, available because the framework supports exactly one PostgreSQL major, 18; `::text` matches the `varchar` storage and yields the canonical form the Java generator produces.

### DATABASE-CORE-SEED-7 — created_at and updated_at absent from a populated table take the same generated-backfill triple with a timestamp backfill
- **kind:** req
- **depends:** DATABASE-CORE-SEED-5, DATABASE-CORE-SEED-9

A desired column marked `createdAtColumn()` or `updatedAtColumn()` and genuinely absent from a matched table plans `AddColumn` (nullable), `BackfillGeneratedTimestamp`, `SetNotNull`, unconditionally and never consulting `columnSeedValues`; a brand-new table takes the single `CreateTable` path.

### DATABASE-CORE-SEED-9 — The timestamp backfill is its own operation that uses the database clock, rendered by an abstract Dialect method
- **kind:** info
- **depends:** DATABASE-POSTGRES-DDL-21

Enabling `createdAt`/`updatedAt` on a populated table needs the same nullable-add, backfill, `SET NOT NULL` path as `external_id`, but the seed is the DATABASE's own current clock, never a Java `Instant.now()`, since the point of the columns is that the database stamps them. `BackfillGeneratedTimestamp(table, column)` is kept as its own named member, not folded into the external-id one (a timestamp backfill is not an external id, and a reader of a rendered plan should not be told otherwise); unlike `external_id`, all rows of one statement legitimately share the value, so a plain `now()` suffices. `Dialect.timestampBackfillDdl(physicalTableName, column)` is a plain abstract method; `PostgresDialect` renders `UPDATE <table> SET <column> = now() WHERE <column> IS NULL`, with no cast since `now()` already returns `timestamptz`.
