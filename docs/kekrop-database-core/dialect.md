### DATABASE-CORE-DIALECT-1 — Dialect is the vendor-owned SPI that keeps core free of if(postgres)
- **kind:** info

It carries every database-specific concern: logical-to-physical type mapping, DDL, upsert-free DML and paging syntax, and schema introspection returning the neutral metadata model, never dialect-flavoured data. Implementations are separate modules (`kekrop-database-postgres` first), discovered through `ServiceLoader` on the application side and selected by configuration, the mechanism the engine uses for handlers applied to a runtime concern. A fork adds, for example, an Oracle sibling module without touching core. The SPI shape is driven by the one real implementation, not by speculative generality.

### DATABASE-CORE-DIALECT-2 — Dialect is one interface and every implementor is in lockstep
- **kind:** info

Dialect is one interface; adding an abstract method, or changing a signature in place, is an accepted in-lockstep change, because the only implementors are in-repo modules versioned by the same `${revision}`. SPI adjustments discovered by the real implementation route back through this contract, never ad hoc.

### DATABASE-CORE-DIALECT-3 — An implementation must be stateless, thread-safe and have a public no-arg constructor and a lowercase name
- **kind:** info
- **depends:** DATABASE-POSTGRES-STRUCTURE-1

`name()` is a lowercase, stable selection key (for example `"postgres"`), also the value a user configures to select it. A dialect is effectively a process-wide singleton, and `ServiceLoader` requires the public no-arg constructor. `PostgresDialect` is stateless and thread-safe in the same way (DATABASE-POSTGRES-STRUCTURE-1).

### DATABASE-CORE-DIALECT-4 — A configured dialect name selects the matching discovered dialect, case-sensitively
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-1

`DialectResolver.resolve(name)` returns the discovered dialect whose `name()` equals the configured name; matching is case-sensitive and a blank name is an unmatched configured name, not an absent one.

### DATABASE-CORE-DIALECT-5 — A configured name that matches no dialect fails listing the available dialects
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-4

`KekropDatabaseException` saying no Dialect with that name was discovered and listing the available names.

### DATABASE-CORE-DIALECT-6 — Two dialects sharing a name fail naming both classes whatever is configured
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-4

A duplicate `name()` is a classpath inconsistency: `KekropDatabaseException` naming both implementation classes, checked independently of what, if anything, is configured (it fires even when another name is requested).

### DATABASE-CORE-DIALECT-7 — With no name configured exactly one dialect is auto-selected and zero or several fail
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-4

A sole discovered dialect is selected, mirroring the `"default"`-database convention (a sole candidate with an empty-string name is accepted); no candidate fails saying so, several fail naming the candidates. All as `KekropDatabaseException`.

### DATABASE-CORE-DIALECT-8 — A broken service registration is wrapped in an addressed exception and never escapes raw
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-4

A provider whose class is missing, is not a `Dialect`, has no public no-arg constructor or throws in its constructor surfaces as a `ServiceConfigurationError`; `resolve` catches it and throws `KekropDatabaseException` that names the `META-INF/services` entry and keeps the error as the cause.

### DATABASE-CORE-DIALECT-10 — Resolution happens once per open at config-application time and the resolver knows no config format
- **kind:** info
- **depends:** DATABASE-CORE-OPEN-1

Never lazily on the first query. `resolve` takes a plain `@Nullable String`; wiring the configured name through is `KekropDatabase.open`'s job (DATABASE-CORE-OPEN-1).

### DATABASE-CORE-DIALECT-11 — The DML methods take the physical table name and the TableMeta and return a statement with its bind slots
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-2, DATABASE-CORE-DIALECT-26, DATABASE-CORE-DIALECT-27, DATABASE-CORE-DIALECT-28

`insertSql`, `updateSql`, `selectByIdSql`, `countSql`, `deleteSql`, `deleteWhereSql`, `upsertSql`, `lockedSelectSql` and `lockedBatchSelectSql` (`upsertSql` and `lockedSelectSql`: DATABASE-CORE-DIALECT-26; `deleteWhereSql`: DATABASE-CORE-DIALECT-27; `lockedBatchSelectSql`: DATABASE-CORE-DIALECT-28) each take the already-prefixed physical table name (the executor's job, never the dialect's) and the entity's `TableMeta`, and return a `DmlStatement`. `insertSql` binds every user attribute and never the id, which the executor obtains through `getGeneratedKeys()`.

### DATABASE-CORE-DIALECT-13 — BindSlot is the sealed family of bind slots a dialect lists
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-11

A bind slot is one of: a user attribute addressed by name, the surrogate id, the page limit, the page offset, one where-clause value addressed by its index, or one array of where-clause values. The limit and the offset are distinct kinds, and the family is sealed.

### DATABASE-CORE-DIALECT-14 — The surrogate id column is named id in every dialect's SQL
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-13, DATABASE-CORE-CRUD-2, DATABASE-POSTGRES-DDL-2

`BindSlot.Id.COLUMN_NAME` is `"id"`. Every implementation's SQL must address the framework-owned id column under exactly this name, because the executor requests it as the sole generated-key column on INSERT and reads it back from `getGeneratedKeys()` by that name (DATABASE-CORE-CRUD-2).

### DATABASE-CORE-DIALECT-15 — The generated key is read by name because a driver may rewrite the result into several columns
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-14

A positional read silently breaks the moment a driver rewrites `RETURN_GENERATED_KEYS` into a multi-column result, as PgJDBC's `RETURNING *` does: column 1 is then whichever column the table declares first, not necessarily the id. A dialect that names the column otherwise breaks `insert()` and `save()`'s write-back; the DDL side must emit the primary key under this name too.

### DATABASE-CORE-DIALECT-16 — A SortKey handed to a dialect is already a resolved physical column with a direction
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-21

The column is a physical column, never a Java field name; resolving the field is core's job in `ReadQuery`.

### DATABASE-CORE-DIALECT-17 — The bind-slot list is the whole bind contract and a repeated value lists its slot twice
- **kind:** info

The executor walks `DmlStatement.bindSlots()` verbatim; there is no implicit "placeholder order equals attribute order" convention. A dialect whose syntax needs a value twice simply lists that slot twice and the executor never special-cases repetition (a repeated attribute or id slot binds to both placeholders).

### DATABASE-CORE-DIALECT-18 — A composite WherePredicate needs at least two operands even against direct construction
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-20, DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-6, DATABASE-POSTGRES-WHERE-7

`WherePredicate.And` and `Or` hold an unmodifiable operand copy and throw `KekropDatabaseException` for fewer than two, the last line of defence against an empty or singleton composite that would render invalid SQL (a nested record's canonical constructor is implicitly public, JLS §9.5). `Not`, `Comparison`, `In`, `IsNull`, `IsNotNull` reject null components.

### DATABASE-CORE-DIALECT-19 — The comparison operators are exactly EQ, NOT_EQ, LT, LTE, GT, GTE, LIKE and ILIKE and an IN may be empty
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-20, DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-6, DATABASE-POSTGRES-WHERE-7

`WherePredicate.Operator` has exactly those eight constants. `In(column, type, valueIndexes)` accepts an empty index list: an empty `IN` matches no row, and the dialect renders it as `FALSE`, never as invalid SQL and never with a bind slot. `All` and `None` carry no state.

### DATABASE-CORE-DIALECT-20 — A resolved predicate carries physical columns, operators and value indexes, never values or SQL
- **kind:** info
- **depends:** DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-6, DATABASE-POSTGRES-WHERE-7

`WherePredicate` is the dialect-facing counterpart of the api-side `KekropCondition`: a sealed tree whose nodes hold physical column names, operator kinds and indexes into the flattened bind-value list (`WhereResolver` flattens the values). A `Dialect` renders the WHERE text by an exhaustive `switch` and emits one `BindSlot.WhereValue` per rendered `?`, in the order the tree is walked, or one `WhereArray` for an array-bound `IN`; core never sees SQL.

### DATABASE-CORE-DIALECT-21 — pagedSelectSql renders resolved non-empty sort keys, a paging clause iff paged, and NULLs last
- **kind:** info
- **depends:** DATABASE-POSTGRES-DML-9, DATABASE-POSTGRES-DML-10

`pagedSelectSql(physicalTableName, table, sortKeys, paged, where)`: `sortKeys` are fully resolved physical columns, never empty (the determinism rule always supplies `id`), rendered directly into the SQL text since identifiers cannot be `?`-bound. When `paged` is false there is no `LIMIT`/`OFFSET` and no `Limit`/`Offset` slot; when true the slots contain exactly one `Limit` and one `Offset`, in whatever order the syntax needs. A `null` `where` renders no `WHERE`. Rendering `NULLs` last is the dialect's job.

### DATABASE-CORE-DIALECT-22 — updateSql takes an optional version predicate that is ANDed onto WHERE id = ?
- **kind:** info
- **depends:** DATABASE-CORE-LOCKING-1

`updateSql(physicalTableName, table, versionPredicate)`: `null` keeps the plain `WHERE id = ?`; non-null is a `WherePredicate` (a `Comparison` with one bind value at index 0, or `IsNull`) rendered like the other `@Nullable` predicates and emitted after the `BindSlot.Id` entry. This grew the SPI in lockstep rather than string-appending onto the dialect's SQL.

### DATABASE-CORE-DIALECT-23 — The reconciliation and change-log SPI methods are plain abstract methods with no default
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-2, DATABASE-CORE-RECONCILE-13, DATABASE-CORE-SEED-6, DATABASE-CORE-SEED-9, DATABASE-CORE-DECLARATIVE-8, DATABASE-CORE-RUNNER-1

`introspect`, `ddl`, `externalIdBackfillDdl`, `timestampBackfillDdl` and `changeLogDdl` render and read neutral models (DATABASE-CORE-RECONCILE-13, DATABASE-CORE-SEED-6, DATABASE-CORE-SEED-9, DATABASE-CORE-DECLARATIVE-8); `lockChangeLog`, `unlockChangeLog`, `ensureChangeLogHistoryTable`, `appliedChangeLogEntries` and `recordChangeLogApplied` are the bookkeeping half of the change-log runtime (DATABASE-CORE-RUNNER-1). Every implementor, production and test double alike, declares them, so a future dialect can never silently skip an operation.

### DATABASE-CORE-DIALECT-24 — supportedServerMajorVersion is abstract and PostgresDialect declares 18
- **kind:** info
- **depends:** DATABASE-CORE-OPEN-4, DATABASE-CORE-OPEN-3, DATABASE-POSTGRES-STRUCTURE-5

Every `Dialect` declares the server major version it was built and tested against, with no opt-out at any layer; the open path compares it with the connected server (DATABASE-CORE-OPEN-3).

### DATABASE-CORE-DIALECT-25 — The physical table name is trusted identifier text, not a value, and gets no format validation
- **kind:** info
- **depends:** DATABASE-ANNOTATION-13

`physicalTableName()` concatenates the table-name prefix and `TableMeta.name()` directly into SQL identifier text with no validation beyond the config's non-blank check. This is not a value-interpolation violation: an identifier is structural syntax, not a value, and JDBC has no bind form for it. The trust boundary matches the `@Index.where` one (DATABASE-ANNOTATION-13): the prefix is build- or deploy-time configuration set by the application's own developer or operator, and `TableMeta.name()` is baked at build time; neither carries adversarial runtime input, so validation would defend against a threat model this executor does not have. The same applies to sort-key and where-clause columns.

### DATABASE-CORE-DIALECT-26 — upsertSql returns the written row with an inserted flag and lockedSelectSql locks the matching rows
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-2, DATABASE-CORE-DIALECT-20, DATABASE-UPSERT-5

`upsertSql` takes the physical table name, the `TableMeta`, the conflict key's physical columns and an overwrite flag, and returns one `INSERT ... ON CONFLICT` on those columns with the bind slots of `insertSql`: it does nothing on a conflict, or with the flag set updates every user attribute as DATABASE-UPSERT-5 requires. It runs as a query and returns the written row plus the reserved column `kekrop_inserted`, `true` for an insert and `false` for an update (meaningful with the flag set), and no row for a do-nothing conflict. `lockedSelectSql` takes the physical table name, the `TableMeta` and a resolved where predicate and returns a select of the matching rows that locks them until the enclosing transaction ends. Both are abstract: every dialect implements them (DATABASE-CORE-DIALECT-2).


### DATABASE-CORE-DIALECT-27 — deleteWhereSql returns one DELETE by predicate with the predicate's own bind slots
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-2, DATABASE-CORE-DIALECT-11, DATABASE-CORE-DELETE-1

`deleteWhereSql` takes the physical table name, the `TableMeta` and a resolved where predicate and returns one `DELETE FROM <table> WHERE <predicate>`. Its bind slots are the predicate's own, in render order, and never a `BindSlot.Id`. It runs as an update whose count is the number of rows deleted. It is abstract: every dialect implements it (DATABASE-CORE-DIALECT-2).

### DATABASE-CORE-DIALECT-28 — lockedBatchSelectSql locks at most the requested number of matching rows with the limit written into the statement
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-2, DATABASE-CORE-DIALECT-26, DATABASE-CORE-DELETE-2

`lockedBatchSelectSql` takes the physical table name, the `TableMeta`, a resolved where predicate and a row limit, and returns a select of the matching rows, ordered by id, that locks them until the enclosing transaction ends. The row limit is part of the statement's own text, so only the rows the statement returns are locked, whatever the driver, its query mode or any intermediary does; the bound is never a setting on the JDBC statement. The bind slots are the predicate's own, in render order. It is abstract: every dialect implements it (DATABASE-CORE-DIALECT-2).

### DATABASE-CORE-DIALECT-29 — trigramSupportDdl renders the statements that make TRGM_OPS indexes usable, and a dialect without trigram support refuses
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-2, DATABASE-CORE-DIALECT-23, DATABASE-CORE-RECONCILE-25, DATABASE-POSTGRES-DDL-24

`trigramSupportDdl()` takes no argument and returns the idempotent statements, in execution order, that a database needs before an index with `TRGM_OPS` can be created; reconciliation executes them (DATABASE-CORE-RECONCILE-25), and PostgreSQL returns the statement of DATABASE-POSTGRES-DDL-24. Unlike the methods of DATABASE-CORE-DIALECT-23 it has a default: a dialect that does not override it throws `UnsupportedOperationException` naming the dialect class, so a model with a `TRGM_OPS` index on such a dialect fails at reconciliation rather than silently skipping the prerequisite.

### DATABASE-CORE-DIALECT-30 — The Dialect SPI has one method per index prerequisite, and no general prerequisite hook exists
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-29

`trigramSupportDdl()` serves exactly one prerequisite, the one behind `TRGM_OPS`. A further prerequisite of another operator class or index kind gets its own method on `Dialect`; the SPI has no general prerequisite hook, and one is introduced only when a second prerequisite exists to shape it.

### DATABASE-CORE-DIALECT-31 — WherePredicate.Operator.ILIKE names the dialect-neutral case-insensitive LIKE, and each dialect renders it as it implements it
- **kind:** info
- **depends:** DATABASE-CORE-DIALECT-19, DATABASE-POSTGRES-WHERE-2

The constant `ILIKE` stands for a `LIKE` that ignores letter case; its name is not a promise of the SQL token. Each dialect renders it in the way its database implements case-insensitive matching, and PostgreSQL renders `ILIKE`. The constant is not renamed to a neutral spelling.
