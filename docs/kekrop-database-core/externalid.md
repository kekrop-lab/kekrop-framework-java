### DATABASE-CORE-EXTERNALID-1 — INSERT generates a fresh UUIDv7 for the external id and writes it back only after the INSERT is confirmed
- **kind:** req
- **depends:** DATABASE-EXTERNALID-2, DATABASE-CORE-EXTERNALID-3

For a table whose attributes carry `externalIdColumn`, `insert()` generates one UUIDv7 per call and binds it through the per-attribute override slot, never read from `EntityAccess.attributeValue` (there is no user field), and calls `EntityAccess.writeExternalId` only after the INSERT returned a generated key; a failed INSERT leaves no write-back. Two inserts produce two different values.

### DATABASE-CORE-EXTERNALID-2 — UPDATE leaves external_id out of the statement entirely
- **kind:** req
- **depends:** DATABASE-CORE-EXTERNALID-3

Unlike `created_at`, which stays an ordinary attribute at UPDATE and round-trips, `external_id` never appears in the UPDATE `SET` clause and no bind slot or `writeExternalId` call exists for it, matching `Table#externalId()`'s generated-once, immutable contract more strongly than a round trip. `CrudExecutor.update()` builds a filtered `TableMeta` (the same attributes minus the `externalIdColumn` one) and hands that to `Dialect.updateSql(...)`; a dialect renders only the attributes of the `table` argument it is given, so no `Dialect` SPI change is needed for this part.

### DATABASE-CORE-EXTERNALID-3 — The external id column is recognized by its marker and is skipped by the notNull pre-check
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-8

`AttributeMeta.externalIdColumn()` is the gate (`hasExternalIdColumn`), the same explicit-marker shape as the timestamps and for a different reason (DATABASE-CORE-METADATA-8). The column is `NOT NULL` in the schema by construction but unknown at the pre-check's point in `insert()`, so the executor's skip (covering all three markers) never evaluates it.

### DATABASE-CORE-EXTERNALID-4 — UuidV7Generator yields canonical lowercase version-7 UUID strings that are distinct and strictly increasing
- **kind:** req
- **depends:** DATABASE-CORE-EXTERNALID-7

`next()` returns the 36-character lowercase hyphenated form with version nibble `7` and variant bits `10`; a burst of values (including several in the same millisecond) is all distinct and strictly increasing in lexicographic order, and every value in a batch matches the canonical pattern.

### DATABASE-CORE-EXTERNALID-5 — getByExternalId fails fast on a table without the column and otherwise looks the row up by external_id
- **kind:** req
- **depends:** DATABASE-CORE-EXTERNALID-3, DATABASE-EXTERNALID-3, DATABASE-CONTROLLER-5

`CrudExecutor.getByExternalId(entityClass, externalId)` throws `KekropDatabaseException` naming the entity class when `hasExternalIdColumn` is false, before any SQL is built (never an empty `Optional`, which would hide the misconfiguration, DATABASE-EXTERNALID-3). Otherwise it renders `WHERE external_id = ?` as a `WherePredicate.Comparison` through the same `Dialect.pagedSelectSql` every filtered read uses and returns the first, and only, row or `Optional.empty()`. `TableController.getByExternalId` delegates to it, the running override of the api's default (DATABASE-CONTROLLER-5).

### DATABASE-CORE-EXTERNALID-6 — The lookup yields at most one row and needs no new SPI surface
- **kind:** info
- **depends:** DATABASE-CORE-EXTERNALID-5, DATABASE-CORE-SEED-6

`external_id` is unique by construction (the framework-owned unique index), so the lookup never matches more than one row. Only the schema-side generated-backfill DDL genuinely needed a new `Dialect` method (DATABASE-CORE-SEED-6).

### DATABASE-CORE-EXTERNALID-7 — The generator is monotonic within a millisecond by RFC 9562 Monotonic Random and one instance serves each executor
- **kind:** info

Layout: 48-bit big-endian Unix-ms timestamp, version `0111`, 12-bit `rand_a`, variant `10`, 62-bit `rand_b`, from `SecureRandom`, rendered by `UUID#toString()`. Calls in the same millisecond pin the timestamp and treat the 74-bit `rand_a`/`rand_b` payload as one counter incremented per call, in a `synchronized` section: the deliberate exception to `Dialect`'s statelessness (the generator is not a `Dialect`). A backward clock jump is folded into the same branch, so it can never mint a value sorting before one already generated; a counter overflow advances the internal clock by one synthetic millisecond with a fresh random payload instead of wrapping.
