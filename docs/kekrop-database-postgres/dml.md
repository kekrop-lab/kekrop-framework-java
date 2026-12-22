### DATABASE-POSTGRES-DML-1 — insertSql lists every attribute column, omits the id and binds one Attribute slot per column in order
- **kind:** req
- **depends:** DATABASE-CORE-CRUD-2

The statement is `INSERT INTO <table> (<columns>) VALUES (?, ...)` over `table.attributes()` in order (which never includes the framework-owned id), with one `BindSlot.Attribute` per column. The generated key is read by `CrudExecutor` through standard JDBC `getGeneratedKeys()`; no `RETURNING` clause is rendered.

### DATABASE-POSTGRES-DML-2 — insertSql for an entity with no attributes renders INSERT INTO table DEFAULT VALUES with no bind slot
- **kind:** req
- **depends:** DATABASE-POSTGRES-DML-1

An id-only entity (a framework-owned surrogate id and zero user `@Attribute` fields, a shape the contract never forbids) has no columns to list. `INSERT INTO t () VALUES ()` is a syntax error in PostgreSQL, so the dialect uses its no-column form and returns an empty `BindSlot` list.

### DATABASE-POSTGRES-DML-3 — updateSql is a full-row UPDATE by id with the id bound last
- **kind:** req

The statement is `UPDATE <table> SET <column> = ?, ... WHERE id = ?`, with one `BindSlot.Attribute` per attribute followed by one `BindSlot.Id`.

### DATABASE-POSTGRES-DML-4 — A version predicate extends the UPDATE where clause with AND, after the id placeholder
- **kind:** req
- **depends:** DATABASE-POSTGRES-DML-3, DATABASE-POSTGRES-WHERE-1

When `updateSql` receives a non-null `versionPredicate` (the optimistic-locking conflict check), it appends ` AND <rendered predicate>` to `WHERE id = ?`, rendered through the same predicate renderer as `countSql` and `pagedSelectSql` (DATABASE-POSTGRES-WHERE-1); the predicate's bind slots come after the id slot. An `IsNull` predicate adds `IS NULL` and no slot.

### DATABASE-POSTGRES-DML-5 — updateSql for an entity with no attributes throws a KekropDatabaseException before any I/O
- **kind:** req
- **depends:** DATABASE-POSTGRES-DML-3, DATABASE-CORE-CRUD-2

A full-row `UPDATE` with zero assignments has no valid SQL shape (`UPDATE t SET  WHERE id = ?` is a syntax error), so the dialect throws a `KekropDatabaseException` naming the table and stating that its `TableMeta` carries no `attributes()`. `CrudExecutor.update()` calls it before preparing any statement. Consequence: `save()` on an id-only entity with a non-null `id()` (the update path) always throws.

### DATABASE-POSTGRES-DML-6 — selectByIdSql selects the full row by id
- **kind:** req

The statement is `SELECT * FROM <table> WHERE id = ?` with a single `BindSlot.Id`.

### DATABASE-POSTGRES-DML-7 — deleteSql deletes by id
- **kind:** req

The statement is `DELETE FROM <table> WHERE id = ?` with a single `BindSlot.Id`.

### DATABASE-POSTGRES-DML-8 — countSql counts the whole table, or the rows matching an optional where predicate
- **kind:** req
- **depends:** DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-9

The statement is `SELECT COUNT(*) FROM <table>`, followed by ` WHERE <predicate>` when a `WherePredicate` is given; the predicate renders as DATABASE-POSTGRES-WHERE-1 to DATABASE-POSTGRES-WHERE-9 describe.

### DATABASE-POSTGRES-DML-9 — pagedSelectSql orders by every sort key and appends LIMIT ? OFFSET ? with the Limit and Offset slots last when paged
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-21, DATABASE-CORE-QUERY-7, DATABASE-QUERY-5

The statement is `SELECT * FROM <table> [WHERE <predicate>] ORDER BY <key> <ASC|DESC> NULLS LAST, ...`. When the `paged` argument is true, ` LIMIT ? OFFSET ?` follows and `BindSlot.Limit` then `BindSlot.Offset` are the last two slots, after any where slots; when false there is no `LIMIT` or `OFFSET`.

### DATABASE-POSTGRES-DML-10 — NULLS LAST is rendered explicitly on every sort key, ascending and descending
- **kind:** req
- **depends:** DATABASE-POSTGRES-DML-9, DATABASE-CORE-DIALECT-21, DATABASE-CORE-QUERY-7, DATABASE-QUERY-5

Every key renders `<column> ASC NULLS LAST` or `<column> DESC NULLS LAST` in `pagedSelectSql` and in `pagedSelectWithTotalSql`.

### DATABASE-POSTGRES-DML-11 — NULLS LAST is explicit because PostgreSQL's default flips to NULLS FIRST on DESC
- **kind:** info
- **depends:** DATABASE-POSTGRES-DML-10, DATABASE-CORE-DIALECT-21, DATABASE-CORE-QUERY-7, DATABASE-QUERY-5

Left implicit, a `DESC` key would sort NULLs first and break the framework-wide rule that NULLs always sort last.

### DATABASE-POSTGRES-DML-12 — pagedSelectWithTotalSql adds a window total column and is always paged
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-21, DATABASE-CORE-QUERY-7, DATABASE-QUERY-5

The statement is `SELECT *, COUNT(*) OVER() AS <alias> FROM <table> [WHERE <predicate>] ORDER BY ... LIMIT ? OFFSET ?`, with the same where, order and `NULLS LAST` rendering as `pagedSelectSql`. The alias is the reserved constant `Dialect.COUNT_TOTAL_COLUMN_ALIAS`; the method has no unpaged shape, so `BindSlot.Limit` and `BindSlot.Offset` always end the slot list.

### DATABASE-POSTGRES-DML-13 — The delete by predicate is DELETE FROM table WHERE predicate with the predicate's own bind slots
- **kind:** req
- **depends:** DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-9, DATABASE-POSTGRES-DML-7

The statement is `DELETE FROM <table> WHERE <predicate>`, the predicate rendered as DATABASE-POSTGRES-WHERE-1 to DATABASE-POSTGRES-WHERE-9 describe, with one bind slot per predicate value and no `BindSlot.Id` (unlike DATABASE-POSTGRES-DML-7).

### DATABASE-POSTGRES-DML-14 — lockedBatchSelectSql is SELECT * FROM table WHERE predicate ORDER BY id LIMIT n FOR UPDATE
- **kind:** req
- **depends:** DATABASE-CORE-DIALECT-28, DATABASE-POSTGRES-WHERE-1, DATABASE-POSTGRES-WHERE-9

The statement is `SELECT * FROM <table> WHERE <predicate> ORDER BY id LIMIT <n> FOR UPDATE`, the predicate rendered as DATABASE-POSTGRES-WHERE-1 to DATABASE-POSTGRES-WHERE-9 describe and `<n>` the requested row limit written into the text. PostgreSQL locks only the rows the limited select returns.
