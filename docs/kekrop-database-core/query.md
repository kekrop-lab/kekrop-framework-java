### DATABASE-CORE-QUERY-1 — ReadQuery is the core-side immutable KekropQuery and TableController starts every chain from it
- **kind:** info
- **depends:** DATABASE-QUERY-1, DATABASE-CORE-WHERE-1

The empty chain (no sort keys, no page, no filter) lists the whole table sorted by `id` only. Every step returns a NEW query. Field-name resolution, duplicate-key and unknown-field validation happen eagerly in `sortedBy`, never in `fetch()`; `where` resolves and validates its whole tree in the same way (DATABASE-CORE-WHERE-1).

### DATABASE-CORE-QUERY-2 — A sort key is resolved to a column and a repeat is detected by that column
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-1, DATABASE-CORE-REGISTRY-6

The key `id` resolves to the surrogate id column without consulting the registry (a user attribute named `id` is a build error, so it cannot collide); every other key is looked up in the entity's field-to-column map. A repeated `sortedBy` is rejected by comparing resolved columns, so a non-adjacent repeat is caught and so is a repeat of `id` (including an explicit ascending `id`); an unknown key's message lists the sorted known keys including `id`.

### DATABASE-CORE-QUERY-3 — CrudExecutor appends id ascending unless any sort key already targets the id column
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-2, DATABASE-QUERY-4

The determinism rule (DATABASE-QUERY-4) is applied once, right before the SQL is built, by `list` and by `fetchPage`; `ReadQuery` exposes exactly the sort keys the caller asked for. An explicit `id` key anywhere in the chain, ascending or descending, is never doubled; a chain with no key sends `id ASC` alone.

### DATABASE-CORE-QUERY-4 — list builds a paged select iff a page was named, binds its limit and offset and materializes the rows
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-3, DATABASE-CORE-WHERE-12

`CrudExecutor.list(entityClass, sortKeys, page, where)` asks `Dialect.pagedSelectSql` with `paged = (page != null)` and the resolved where predicate, binds `Limit` to the page size and `Offset` to `page * size`, materializes each row with `EntityAccess.fromRow` then `refreshSnapshot`, and returns an immutable list (empty past the end). Where values are bound by index (DATABASE-CORE-WHERE-12). The result is a snapshot list, not a lazy view. `BindSlot.Limit` and `Offset` carry no value; the numbers travel from the `page` argument and are bound with `setObject`.

### DATABASE-CORE-QUERY-5 — PageSpec validates through the shared paging rule and computes its offset with long arithmetic
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-15, PAGING-ARGUMENTS-1

`PageSpec(page, size)` calls `PageArguments.require`, so a negative page or a size below 1 throws `KekropPagingException`; boundary values are accepted. `offset()` is `(long) page * (long) size`, so a large combination cannot silently overflow `int`, and is never negative.

### DATABASE-CORE-QUERY-6 — count ignores sorting, applies the filter and fails once a page was named
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-1

`ReadQuery.count()` throws `KekropDatabaseException` if `page(...)` was already called, otherwise routes `CrudExecutor.count(entityClass, where)`: a `Dialect.countSql` with the resolved predicate and no sort keys. The public `count(entityClass)` is its `where = null` case, unchanged in behaviour and signature.

### DATABASE-CORE-QUERY-7 — fetchPage runs one windowed statement and reads the total by name from the first row
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-3, REFERENCE-PAGING-2, REFERENCE-PAGING-4

`ReadQuery.fetchPage` first throws `KekropDatabaseException` when `page(...)` was already called, then builds its `PageSpec`. `CrudExecutor.fetchPage` calls `Dialect.pagedSelectWithTotalSql(physicalTableName, table, sortKeys, where)`, always paged (exactly one `Limit` and one `Offset` slot): `SELECT <cols>, COUNT(*) OVER() AS kekrop_count_total FROM t WHERE ... ORDER BY ... LIMIT ? OFFSET ?`. The window function counts every row matching the WHERE before the LIMIT/OFFSET, on every row alike, so rows and total cannot disagree under a concurrent write. The total is read with `getLong(Dialect.COUNT_TOTAL_COLUMN_ALIAS)` from the first row, by name.

### DATABASE-CORE-QUERY-8 — A page past the end, or an empty table, takes the only two-statement path with the same filter in the same transaction
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-7

When the windowed statement returns zero rows its total is never observed, so a plain `Dialect.countSql` over the IDENTICAL where predicate runs inside the SAME `withConnection` callback (the same connection and transaction) and supplies the total; it cannot disagree with the correctly empty page. An empty table takes the same path and returns `KekropPage([], 0)`; a fallback count returning no row throws `KekropDatabaseException`.

### DATABASE-CORE-QUERY-9 — Known limitation: the reserved total alias is not enforced as an attribute name at build time
- **kind:** info
- **depends:** DATABASE-CORE-QUERY-7, DATABASE-HANDLER-VALIDATION-13

`Dialect.COUNT_TOTAL_COLUMN_ALIAS` is `"kekrop_count_total"`, chosen to be unlikely to collide (`kekrop`-prefixed snake_case). Unlike `id`, `version` and `created_at` it is NOT a reserved `@Attribute` name at build time (`TableHandler.RESERVED_MEMBER_NAMES`). An entity with an attribute named identically would collide in the returned `ResultSet`, where JDBC returns the FIRST column matching a repeated label.

### DATABASE-CORE-QUERY-10 — The total is COUNT(*) over a single windowed statement
- **kind:** info

The total uses `COUNT(*)`, not `COUNT(id)`. PostgreSQL's `count(*)` counts rows without checking any column for `NULL`, so it is not slower than `count(id)` and is usually marginally faster; on the primary key the result is identical.

### DATABASE-CORE-QUERY-13 — NULL values always sort last and the dialect renders it
- **kind:** info
- **depends:** DATABASE-QUERY-5, DATABASE-CORE-DIALECT-21

A framework-wide rule independent of `SortDirection`; `SortKey` carries the direction only, and rendering the guarantee (for example `NULLS LAST` or an equivalent expression) is the implementing dialect's concern (DATABASE-CORE-DIALECT-21).

### DATABASE-CORE-QUERY-14 — A failed or rejected chain step leaves the original chain intact for reuse
- **kind:** req
- **depends:** DATABASE-CORE-QUERY-1

A saved chain prefix can be reused across branches without cross-contamination, and a rejected second `page(...)` or `where(...)` leaves the chain it was called on usable.

### DATABASE-CORE-QUERY-15 — The query chain uses the kekrop-paging page type and its argument rule
- **kind:** info
- **depends:** PAGING-ARGUMENTS-2, PAGING-ARGUMENTS-3, PAGING-EXCEPTION-2

The chain returns `org.kekrop.paging.KekropPage` and applies the shared page/size rule, so a bad `page` or `size` (in both `page(...)` and `fetchPage(...)`) throws `KekropPagingException` with the same messages (PAGING-ARGUMENTS-2, PAGING-ARGUMENTS-3) as every other paged source (PAGING-EXCEPTION-2). One rule, one exception type.
