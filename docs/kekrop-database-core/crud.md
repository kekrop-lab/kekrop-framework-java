### DATABASE-CORE-CRUD-1 — CrudExecutor builds SQL through the Dialect, executes it through PreparedStatement bind parameters and applies the prefix itself
- **kind:** info

`CrudExecutor` (`crud` package, no `Kekrop` prefix, internal machinery) is one per open `KekropDatabase`, built at `open(...)` and shared by every `table(...)` call. It needs that instance's `Dialect`, `TransactionContext` and table-name prefix. Every operation routes through `TransactionContext.withConnection`, never an ad-hoc connection, and binds only `PreparedStatement` parameters: no value is ever interpolated into SQL text. The physical table name is `tableNamePrefix + TableMeta.name()`, computed by the executor so the dialect never sees or applies a prefix.

### DATABASE-CORE-CRUD-2 — save inserts when the id is null, reading the generated key back by name, and updates the full row otherwise
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-1, DATABASE-CORE-EXTERNALID-2

`save(entity)` with `id() == null` runs INSERT through `prepareStatement(sql, new String[] {"id"})`, reads the key with `getGeneratedKeys().getLong("id")` (standard JDBC, no `RETURNING`) and writes it into the entity in place through `EntityAccess.writeId`. With a non-null id it runs a full-row UPDATE by id, every attribute of the table rewritten except the framework-owned `external_id` column, which is left out of the SET clause (DATABASE-CORE-EXTERNALID-2). The generated `save()` override stays a single call either way; the branch lives inside the executor. A table with no attribute at all still inserts and updates (binding only the id).

### DATABASE-CORE-CRUD-3 — An INSERT that returns no generated key fails with KekropDatabaseException
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-2

The statement and result set are still closed and the connection released; the entity is not given an id.

### DATABASE-CORE-CRUD-4 — get returns the materialized entity or empty and count returns the row count
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-1

`get(entityClass, id)` runs select-by-id and returns the entity built by `EntityAccess.fromRow` (then snapshot-refreshed), or `Optional.empty()` when there is no row; `count(entityClass)` returns the unfiltered row count and fails with `KekropDatabaseException` if the count statement returns no row. Both close the result set, statement and connection in order.

### DATABASE-CORE-CRUD-5 — delete fails with KekropRowNotFoundException when no row matched and with KekropDatabaseException for a never-persisted entity
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-18

A by-id DELETE that affects zero rows throws `KekropRowNotFoundException` for the entity class and id (it is a `KekropDatabaseException`, so existing catches keep working). `delete()` on an entity whose `id()` is `null` throws a plain `KekropDatabaseException` before any SQL is built: a different condition, never persisted, not a not-found.

### DATABASE-CORE-CRUD-6 — deleteIfExists follows the delete steps and reports a missing row as an ordinary outcome
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-5, DATABASE-ENTITY-11

`CrudExecutor.delete` and `deleteIfExists` run the same steps in the same order: the `id() == null` fail-fast, then the `@BeforeDelete` hook, then the hook-did-not-change-id check, then the DELETE. `deleteIfExists` reports a row that is already gone as an ordinary outcome and constructs no exception on that path; a never-persisted entity still fails fast as for `delete`. The entity-side contract is DATABASE-ENTITY-11.

### DATABASE-CORE-CRUD-7 — An UPDATE that affects zero rows fails with KekropOptimisticLockException
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-18, DATABASE-CORE-LOCKING-3

`update` throws `KekropOptimisticLockException` for the entity class and id, not the not-found exception: with a version column the statement carries a version predicate (DATABASE-CORE-LOCKING-3).

### DATABASE-CORE-CRUD-8 — A notNull attribute that is currently null fails before any SQL with KekropConstraintViolationException
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-2, DATABASE-CORE-TIMESTAMPS-5, DATABASE-CORE-EXTERNALID-3, DATABASE-CORE-HOOKS-2

Before INSERT or UPDATE SQL is built every `notNull` attribute of `TableMeta.attributes()` is read through `EntityAccess.attributeValue`; a `null` throws `KekropConstraintViolationException` naming the entity class and the attribute, with no network round trip. The database's own `NOT NULL` constraint stays as the backstop. The check skips the columns marked `createdAtColumn`, `updatedAtColumn` or `externalIdColumn`, which the executor itself populates (DATABASE-CORE-TIMESTAMPS-5, DATABASE-CORE-EXTERNALID-3), and runs after the lifecycle hook so the hook can fill the attribute (DATABASE-CORE-HOOKS-2).

### DATABASE-CORE-CRUD-9 — INSERT, UPDATE, DELETE and the reads use the physical name with the configured prefix
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-1

The `physicalTableName` handed to the dialect is the configured prefix followed by the logical name, for insert, update, delete, select-by-id, count and list alike.

### DATABASE-CORE-CRUD-10 — Attribute values bind with their logical SQL type and null binds a typed NULL
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-1, DATABASE-CORE-CRUD-21

A `null` attribute value binds through `PreparedStatement.setNull(index, type)` with the `java.sql.Types` code of its `ColumnType` (`STRING`/`ENUM` `VARCHAR`, `TEXT` `LONGVARCHAR`, `INT` `INTEGER`, `LONG` `BIGINT`, `BOOL` `BOOLEAN`, `DECIMAL`, `TIMESTAMP`, `DATE`, `JSONB` and `UUID` `OTHER`, `BYTES` `BINARY`), never the untyped `setObject(index, null)` the JDBC spec calls non-portable; the mapping is exhaustive over `ColumnType`, so a new type without a mapping is a compile error. A non-null value binds through the three-argument `setObject` with that type, a `TIMESTAMP` `Instant` converted to `Timestamp` and an `ENUM` value converted to its `name()`, never its `ordinal()`; a `UUID` value binds as the `java.util.UUID` itself, never as text; a `BYTES` value binds as the `byte[]` itself (DATABASE-CORE-CRUD-21).

### DATABASE-CORE-CRUD-11 — Attribute slots bind with an explicit SQL type while the id, limit and offset slots do not
- **kind:** info

`BindSlot.Attribute` slots bind with an explicit SQL type. Without the explicit type PgJDBC cannot infer a SQL type for some Java shapes behind a `ColumnType` (`java.time.Instant` behind `TIMESTAMP`), and a bound but unconverted `Instant` fails a second way: PgJDBC accepts no JSR-310 type for `timestamp`/`timestamptz` except `OffsetDateTime`. `Timestamp` is the shape `JdbcValues.instant` accepts back, keeping read and write symmetric. A scalar `BindSlot.WhereValue` binds the same way, with the `ColumnType` of the predicate leaf that owns its value index (a comparison's column, `LONG` for `id`; an `IN` carries its own type), so a where value gets the same conversion and explicit SQL type as an `Attribute` slot of that type; a value index owned by no leaf fails fast with an `IllegalStateException`. The asymmetry is deliberate: `Id`, `Limit` and `Offset` never carry a Java-model value whose SQL type PgJDBC cannot infer.

### DATABASE-CORE-CRUD-12 — The executor binds exactly the slots the dialect lists and a dialect bug fails fast
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-17

The executor binds exactly the slots the dialect lists. A dialect that lists a slot the call cannot supply fails fast instead of binding a silent `NULL`: an id slot for a statement without an id (such as `count()`), paging slots without a page, where-value slots without a where-filter, or an attribute slot for an attribute missing from the table metadata. A where index out of bounds surfaces as is, with no defensive re-wrapping.

### DATABASE-CORE-CRUD-13 — JDBC failures are wrapped and statements and result sets are closed before the connection is released
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-1

A `SQLException` in an INSERT, UPDATE, DELETE or read becomes `KekropDatabaseException` through `TransactionContext.withConnection`, with the cause retained.

### DATABASE-CORE-CRUD-14 — Calls inside one transaction share a connection and a failure rolls back
- **kind:** req
- **depends:** DATABASE-CORE-TRANSACTION-4

Two executor calls inside `db.transaction(...)` use one physical connection; outside a transaction each borrows its own; an executor fail-fast mid-transaction rolls back the shared connection.

### DATABASE-CORE-CRUD-15 — TableController is the core-side KekropTableController implementation and holds no chain state
- **kind:** req
- **depends:** DATABASE-CONTROLLER-2

`get(id)` and `getByExternalId` are `CrudExecutor`'s select-by-id and external-id lookup; `count`, `sortedBy`, `page`, `where`, `fetch` and `fetchPage` each delegate to a fresh empty query chain, so the unfiltered `db.table(X).count()` keeps its shape. `KekropDatabase.table(Class)` obtains one bound to the shared executor.

### DATABASE-CORE-CRUD-18 — The affected-rows contract belongs to the by-id path only and the raw lane is untouched
- **kind:** info
- **depends:** DATABASE-CORE-RAW-4

A DELETE by id affecting zero rows is `KekropRowNotFoundException` and an UPDATE by id affecting zero rows is `KekropOptimisticLockException`, both `KekropDatabaseException`s. It is not a general mechanism: zero affected rows in user-written raw-lane SQL is a normal outcome, never a framework-level failure (DATABASE-CORE-RAW-4).

### DATABASE-CORE-CRUD-19 — A JSONB value the database rejects surfaces as KekropDatabaseException naming the table and its JSONB columns
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-13, DATABASE-TYPE-15

The framework has no JSON parser: text that is not valid JSON is rejected by PostgreSQL when the statement runs. The failure reaches the caller as `KekropDatabaseException`, never a raw driver exception, for a value being saved and for a `JSONB` value in a condition alike. PostgreSQL does not say which value it refused, so the message names the table and every `JSONB` column of it as candidates: exact when the table has one `JSONB` column, a candidate list when it has several.

### DATABASE-CORE-CRUD-20 — A BYTES value longer than the declared size limit fails before any SQL with KekropConstraintViolationException and writes nothing
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-8, DATABASE-TYPE-22, DATABASE-EXCEPTION-3, DATABASE-CORE-HOOKS-2

On every write path that binds attribute values (insert, update and each upsert terminal), before the SQL is built, every `BYTES` attribute with a declared `length` is read through `EntityAccess.attributeValue`; a non-null array longer than `length` throws `KekropConstraintViolationException` naming the entity class, the attribute, the actual size and the limit, in bytes, with no network round trip and no row written or changed. A value of exactly `length` bytes, an empty array, a `null` and any value of an attribute with no declared limit pass. On the plain insert and update paths the check runs after the lifecycle hook, like the `notNull` check (DATABASE-CORE-CRUD-8), so the hook may shorten or fill the value (DATABASE-CORE-HOOKS-2).

### DATABASE-CORE-CRUD-22 — The size limit of an upsert's insert candidate is checked on every upsert before the transaction opens, so a BeforeInsert hook cannot shorten it
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-20, DATABASE-CORE-UPSERT-1, DATABASE-CORE-UPSERT-2, DATABASE-CORE-HOOKS-2

Every upsert terminal checks the `BYTES` size limits of its candidate as DATABASE-CORE-CRUD-20 states, before its transaction opens and so before any SQL, the lock read of the hook-capable path (DATABASE-CORE-UPSERT-2) included, whether the entity declares a hook or not (DATABASE-CORE-UPSERT-1). The check therefore sees the candidate as the caller passed it: a `@BeforeInsert` hook (DATABASE-CORE-HOOKS-2) cannot shorten an over-limit candidate, which fails with the exception of DATABASE-CORE-CRUD-20; where the path later runs the `notNull` check after the hook, the limit is checked again with it.

### DATABASE-CORE-CRUD-21 — A BYTES value is only ever a bound parameter and appears in no SQL text, log line or exception message as content
- **kind:** req
- **depends:** DATABASE-TYPE-21, DATABASE-CORE-CRUD-1

The SQL text built for any statement carries the placeholder of a `BYTES` value and never its bytes, whatever the length, and the value reaches the driver as the `byte[]` itself. Wherever the framework logs or reports a bound value, a `BYTES` value is shown only as its size in the form `<N bytes>` (for example `<5242880 bytes>`), never as content.
