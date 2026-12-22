### DATABASE-CORE-RAW-1 — The raw lane runs the caller's SQL verbatim with bind parameters only and needs no Dialect
- **kind:** info

`RawExecutor` (package `raw`, no `Kekrop` prefix) backs `KekropDatabase.query`, `queryAs` and `execute`; there is one instance per open database, built at open time from that instance's `TransactionContext`. Raw SQL written this way is knowingly dialect-specific: the neutrality guarantee covers only the generated path. There is no extra facade beyond `KekropDatabase`.

### DATABASE-CORE-RAW-2 — query returns every row fully materialized as a KekropRow
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1, DATABASE-CORE-RAW-8

Rows come back in result-set order as a `List<KekropRow>` (empty when there are none), each built once inside the `withConnection` scope, with no streaming: the `ResultSet` and `PreparedStatement` are closed, in that order, before the connection is released.

### DATABASE-CORE-RAW-3 — A non-null parameter binds as is and a null parameter binds an untyped SQL NULL
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1

`PreparedStatement.setObject(index, value)` for a non-null element and `setNull(index, Types.NULL)` for `null`, in `query`, `queryAs` and `execute`; with no parameters nothing is bound. The raw lane has no attribute metadata to type a `NULL`, unlike `CrudExecutor`; where a driver needs a typed value, casts or `coalesce` are the caller's job. An empty SQL string is passed through verbatim.

### DATABASE-CORE-RAW-4 — execute returns the affected row count and zero is a normal outcome
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1, DATABASE-CORE-CRUD-18

`execute(sql, params)` returns the number of affected rows as an `int`; a statement that matches no row returns `0` and nothing is thrown. `CrudExecutor` second-guesses its own generated SQL against a known row; `RawExecutor` never second-guesses user-written SQL.

### DATABASE-CORE-RAW-5 — queryAs materializes entities through fromRow, refreshes their snapshot and requires the full entity row
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1

Each row goes through `EntityAccess.fromRow` followed by `refreshSnapshot`, exactly like `CrudExecutor.get`. The result set must carry every entity column, including `id`; extra columns beyond the entity are tolerated. When `fromRow` raises a `SQLException`, `queryAs` throws `KekropDatabaseException` addressed by the entity class, carrying the SQL text, the original message, the hint that `queryAs` requires the full entity row (use `query()` for a partial selection) and the cause. An unregistered entity class fails through `EntityRegistry.accessOf`.

### DATABASE-CORE-RAW-6 — The missing-column diagnosis is a stated hint, not an asserted fact
- **kind:** info
- **depends:** DATABASE-CORE-RAW-5

A missing entity column is the typical cause `fromRow` reports through a `SQLException`, but a value-conversion failure or a mid-read connection error surface through the same catch. The message therefore states the full-row requirement as a hint beside the original `SQLException` message, carries the SQL so the caller sees which columns were selected, and points to the cause.

### DATABASE-CORE-RAW-7 — A JDBC failure becomes an addressed exception that carries the SQL text and never the bind values
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1

Any `SQLException` while preparing, binding or executing (outside the `queryAs`-specific translation above) becomes `KekropDatabaseException("Raw SQL operation failed. SQL: <sql>")` with the original as the cause, because the bind values may be sensitive. A failure inside a transaction rolls the transaction back; a failure on a later row of `queryAs` is atomic and still cleans up its resources.

### DATABASE-CORE-RAW-8 — KekropRow reads a column by name case-insensitively through typed getters and a generic get
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1

`getString`, `getLong`, `getInteger`, `getBoolean`, `getDecimal`, `getInstant`, `getLocalDate` and `get(String)` match the name with `Locale.ROOT` case folding, mirroring JDBC by-name semantics; `columnNames()` lists every column in result-set order and original case. A column labelled with the empty string is addressable by that exact name, and a zero-column row fails every lookup. A null column name is rejected.

### DATABASE-CORE-RAW-9 — An absent column fails with an addressed exception and a present NULL column returns null
- **kind:** req
- **depends:** DATABASE-CORE-RAW-8

A column the row does not have is reported with an addressed exception from every getter; a column that is present but `NULL` is a normal outcome, never a fail-fast, including a row whose every column is `NULL`.

### DATABASE-CORE-RAW-10 — A typed getter on a value of another type fails with an addressed exception and never a ClassCastException
- **kind:** req
- **depends:** DATABASE-CORE-RAW-8

A typed getter never raises a bare `ClassCastException`: a value of another type is rejected with an addressed exception naming the column, the requested type and the actual type, and pointing to `get(String)`. There is no numeric widening: the actual type is whatever the driver and the caller's own SQL produce, so a mismatch is a routine outcome.

### DATABASE-CORE-RAW-11 — getInstant and getLocalDate also accept the driver-native shapes
- **kind:** req
- **depends:** DATABASE-CORE-RAW-10

`getInstant` accepts `Instant` (as is), `java.sql.Timestamp` and `OffsetDateTime` (`toInstant()`); `getLocalDate` accepts `LocalDate` (as is) and `java.sql.Date` (`toLocalDate()`), per JDBC 4.3 §B.3. Any other actual type is the addressed mismatch exception.

### DATABASE-CORE-RAW-12 — Duplicate column labels fail fast when the row is constructed
- **kind:** req
- **depends:** DATABASE-CORE-RAW-8

Two labels that collide case-insensitively, an exact duplicate (a joined `SELECT *` with `id` on both sides) or a case-only one (`SELECT a AS "ID", b AS "id"`), reject the whole row with `KekropDatabaseException` that names the label and all labels and advises aliasing. The constructor takes index-aligned label and value lists and detects the collision with `containsKey` (not the return of `put`, which would miss a present-but-`NULL` first occurrence); lists of different sizes are an `IllegalArgumentException`, a framework-internal invariant.

### DATABASE-CORE-RAW-13 — Values are read positionally because a by-label read cannot see duplicates or an unaliased expression
- **kind:** info
- **depends:** DATABASE-CORE-RAW-12

`RawExecutor.readRows` takes the labels from `ResultSetMetaData` once and reads `getObject(index)`, never `getObject(label)`: by JDBC 4.3 a by-label read of a result with duplicate labels silently returns the first matching column's value for every occurrence, which would make the duplication undetectable, and an unaliased computed column reports an empty label on which `getObject("")` throws for a query that otherwise succeeded.

### DATABASE-CORE-RAW-14 — The lane is fully materialized because the connection returns to the pool when the callback exits
- **kind:** info
- **depends:** DATABASE-CORE-RAW-3, DATABASE-CORE-RAW-7

`withConnection` returns the connection to the pool when the callback exits, so the `ResultSet` must be consumed inside it; the lane therefore has no streaming. The bind rule is DATABASE-CORE-RAW-3 and the `SQLException` wrapping DATABASE-CORE-RAW-7.

### DATABASE-CORE-RAW-15 — queryAs requires the full entity row so that a partially hydrated entity can never reach save()
- **kind:** info
- **depends:** DATABASE-ANNOTATION-15

A partially hydrated entity is a live `KekropEntity` whose `save()` does a full-row UPDATE and would silently clobber the unloaded columns with nulls: the partially-loaded-entity trap that rejected `hidden`. Partial selections are `query()`'s job. `queryAs` reuses the `fromRow` read half and defines no seam of its own.

### DATABASE-CORE-RAW-16 — Raw operations ride the bound transaction connection and otherwise borrow their own
- **kind:** req
- **depends:** DATABASE-CORE-RAW-1, DATABASE-CORE-TRANSACTION-4

Inside `db.transaction(...)` a raw operation uses the bound connection with no new transaction machinery; outside, each operation borrows its own.
