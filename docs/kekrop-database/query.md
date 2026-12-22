### DATABASE-QUERY-1 — KekropQuery is an immutable chain whose every step returns a new spec
- **kind:** info

The listing chain (`sortedBy`, `page`, `where`, terminals `fetch()`, `count()`, `fetchPage` and `delete()`) is started on `KekropTableController`, which extends `KekropQuery`. Every step returns a NEW spec object and never mutates the receiver, so a saved chain prefix can be reused across branches. The core implementation is `ReadQuery`.

### DATABASE-QUERY-2 — sortedBy defaults to ascending, is repeatable and its call order is the sort priority
- **kind:** req
- **depends:** DATABASE-QUERY-1

`sortedBy(fieldName)` equals `sortedBy(fieldName, SortDirection.ASC)`. The first call is the primary key, the next the tiebreaker, and so on; there is deliberately no varargs overload. The receiver is unchanged and a null field name or direction is rejected.

### DATABASE-QUERY-3 — Sort keys are Java field names plus the key id and an unknown key fails at the sortedBy call
- **kind:** req
- **depends:** DATABASE-QUERY-2

The key is the entity's declared Java field name (for example `lastName`), never the column name, or the special key `id` for the framework-owned surrogate id, which is not an `@Attribute`. An unknown field name fails fast with `KekropDatabaseException` naming every known sort key (including `id`), eagerly at the `sortedBy` call and never deferred to `fetch()`. Resolving a field name to its column is core's job through the field-to-column map baked at build time.

### DATABASE-QUERY-4 — The framework appends id ascending as the last sort key unless the caller sorted by id
- **kind:** req
- **depends:** DATABASE-QUERY-2, DATABASE-CORE-QUERY-3

SQL guarantees no row order without an `ORDER BY`, so the final statement always ends with an `id ASC` key, unless the caller already sorted by `id` anywhere in the chain. Pages therefore stay stable even with duplicate sort values, and paging with no `sortedBy` call is correct (it sorts by `id`). The rule is applied once, where the SQL is built (DATABASE-CORE-QUERY-3).

### DATABASE-QUERY-5 — NULLs always sort last whatever the direction
- **kind:** info
- **depends:** DATABASE-QUERY-4

A framework-wide rule independent of the sort direction; rendering it in SQL text is the dialect's concern.

### DATABASE-QUERY-6 — A repeated sort key, a second page and a second where each fail fast and never last-wins
- **kind:** req
- **depends:** DATABASE-QUERY-1

A repeated `sortedBy` on the same resolved key (adjacent or not, and including `id`), a second `page(...)` on an already-paged chain, and a second `where(...)` on a chain that already has one throw `KekropDatabaseException`. A rejected call leaves the original chain usable.

### DATABASE-QUERY-7 — page takes a 0-based page and a size of at least 1 and rejects a bad argument at the call
- **kind:** req
- **depends:** DATABASE-QUERY-6, PAGING-ARGUMENTS-2, PAGING-ARGUMENTS-3

`page(page, size)` needs `page >= 0` and `size >= 1`; otherwise it throws `KekropPagingException` (the shared rule of `kekrop-paging`) at this call, never deferred to the terminal. A page past the end of the matching rows is not an error: `fetch()` returns an empty list. `KekropPage` lives in `kekrop-paging`.

### DATABASE-QUERY-8 — Chain state is checked before the arguments on page and fetchPage
- **kind:** req
- **depends:** DATABASE-QUERY-7

On an already-paged chain a bad `page` or `size` reports the chain-state `KekropDatabaseException` ("`page(...)` was already called"), not `KekropPagingException`: the chain is wrong regardless of the arguments. The same order holds for `fetchPage(...)` on a paged chain. `KekropQuery` states the order in its Javadoc.

### DATABASE-QUERY-9 — The shared paging messages name page(...) also when reached through fetchPage(...)
- **kind:** info
- **depends:** PAGING-ARGUMENTS-5

A bad argument of `fetchPage(...)` reports the identical message of `kekrop-paging`, which names `page(...)`.

### DATABASE-QUERY-10 — fetch returns every matching row fully materialized in the sort order and issues no second count
- **kind:** req
- **depends:** DATABASE-QUERY-4

`fetch()` returns a plain `List` (never `null`) of the matching entities, fully materialized, in the resolved sort order; without a prior `page(...)` it is the whole sorted table. It issues no implicit `COUNT` statement: a total is the caller's choice, via `count()` or together with the page via `fetchPage`.

### DATABASE-QUERY-11 — where composes with sortedBy and page in any order, once per chain
- **kind:** req
- **depends:** DATABASE-QUERY-6, DATABASE-CONDITION-1

`where(condition)` may be combined with `sortedBy` and `page` in any order before the terminal. Several conditions are composed inside the `KekropCondition` tree (`and`/`or`), never by repeated `where(...)` calls.

### DATABASE-QUERY-12 — where validates the whole condition eagerly at the call
- **kind:** req
- **depends:** DATABASE-QUERY-11, DATABASE-CORE-WHERE-1, DATABASE-CORE-WHERE-17

An unknown field (naming every known field, including `id`), a value that does not match its attribute's `ColumnType`, `like` or `likeIgnoreCase` on an attribute that is not `STRING` or `TEXT`, an ordering comparison (`lt`, `lte`, `gt`, `gte`) on a `BOOL` or `JSONB` attribute, and a JSONB operator (DATABASE-CORE-WHERE-17) on an attribute that is not `JSONB` each throw `KekropDatabaseException` at the `where(...)` call, so no such defect survives to `fetch()` or `count()`. The resolution is DATABASE-CORE-WHERE-1 onward.

### DATABASE-QUERY-13 — count counts the where-filtered rows, ignores sortedBy and fails once page was called
- **kind:** req
- **depends:** DATABASE-QUERY-11

`count()` is a terminal on `KekropQuery`: it counts the rows matching the chain's `where(...)`, or every row absent one, and ignores any `sortedBy` (order never affects a count, so one chain can serve both `count()` and `page(...).fetch()`). It throws `KekropDatabaseException` if `page(...)` was already called, because counting one page is meaningless.

### DATABASE-QUERY-15 — fetchPage returns one page and the matching total together and cannot be combined with page
- **kind:** req
- **depends:** DATABASE-QUERY-7, DATABASE-CORE-QUERY-7, REFERENCE-PAGING-2, REFERENCE-PAGING-4

`fetchPage(page, size)` returns a non-null `KekropPage` holding the page's rows (an empty list, never `null`, past the end) and the total number of rows the chain's `where(...)` matches (every row absent one), correct even for that empty page. It takes its own `page` and `size`, throws `KekropDatabaseException` if `page(...)` was already called, and throws `KekropPagingException` for a bad argument. The statement shape is DATABASE-CORE-QUERY-7.

### DATABASE-QUERY-17 — The chain stops at flat attribute predicates and the fixed JSONB operators and anything more goes to the raw lane
- **kind:** info
- **depends:** DATABASE-CONDITION-12, DATABASE-CONDITION-13

The chain has no joins, no subqueries and no free-form SQL fragments. Its predicates are the scalar operators and, on a `JSONB` attribute, the fixed containment, key-existence and path-text operators of DATABASE-CONDITION-12 and DATABASE-CONDITION-13. Anything beyond them, such as a jsonpath predicate, goes to the raw lane, and the two lanes are never mixed. Values travel exclusively as `?` bind parameters.

### DATABASE-QUERY-18 — SortDirection is a top-level enum of exactly ASC and DESC
- **kind:** req
- **depends:** DATABASE-QUERY-2

`SortDirection` is a sibling of `SchemaMode` and `ColumnType` with exactly the constants `ASC` and `DESC`.

### DATABASE-QUERY-19 — KekropPage has no member for the current page row count
- **kind:** info
- **depends:** PAGING-PAGE-1, DATABASE-CORE-QUERY-7, PAGING-PAGE-12

The client reads `items().size()` for the current page's own row count, the common practice; a separate member would only ever restate it. This is the rule PAGING-PAGE-12 states for the record itself. The total keeps `COUNT(*)` rather than `COUNT(id)` (DATABASE-CORE-QUERY-7).

### DATABASE-QUERY-20 — delete is a terminal that removes every row matching the chain's where and returns how many
- **kind:** req
- **depends:** DATABASE-QUERY-1, DATABASE-QUERY-11

`delete()` is a terminal on `KekropQuery`, next to `fetch()` and `count()`: `table.where(condition).delete()` deletes every row the condition matches, by the same resolved predicate `fetch()` and `count()` use, and returns the number of rows deleted. Deleting every row needs an explicit `where(all())`.

### DATABASE-QUERY-21 — delete is refused without where and with page or sortedBy, before any SQL is issued
- **kind:** req
- **depends:** DATABASE-QUERY-20, DATABASE-QUERY-13

`delete()` throws `KekropDatabaseException` and issues no SQL when the chain has no `where(...)`, when `page(...)` was called, or when `sortedBy(...)` was called, so the table's row count is unchanged. Unlike `count()`, which ignores `sortedBy` (DATABASE-QUERY-13), `delete()` refuses it: an order or a page has no meaning for a delete of every match.

### DATABASE-QUERY-22 — delete runs the entity's BeforeDelete hook once for every row it deletes
- **kind:** req
- **depends:** DATABASE-QUERY-20, DATABASE-HANDLER-HOOK-1, DATABASE-CORE-HOOKS-6

An entity with a `@BeforeDelete` hook has the hook called exactly once on each row `delete()` removes, on that row's materialized entity, so every deleted row has passed the hook. An entity without such a hook is deleted without materializing any row.

### DATABASE-QUERY-23 — delete is all or nothing and an exception from it reaches the caller
- **kind:** req
- **depends:** DATABASE-QUERY-20, DATABASE-QUERY-22

If a `@BeforeDelete` hook throws, or the delete fails midway for any other reason, no row is deleted by that `delete()` call: every row already deleted by it is rolled back and the exception propagates to the caller. This holds with and without an enclosing `db.transaction(...)`.

### DATABASE-QUERY-24 — delete does not check the version column
- **kind:** req
- **depends:** DATABASE-QUERY-20, DATABASE-CORE-LOCKING-5

`delete()` removes the matching rows whatever their `version` value, as the delete of one entity does (DATABASE-CORE-LOCKING-5).

### DATABASE-QUERY-25 — sortedBy on a JSONB attribute is refused at the sortedBy call
- **kind:** req
- **depends:** DATABASE-QUERY-3, DATABASE-TYPE-15

A `JSONB` attribute has no meaningful order, so `sortedBy` naming one throws `KekropDatabaseException` addressed by entity class and field, eagerly at the `sortedBy` call and before any SQL, through the channel of DATABASE-QUERY-3.

### DATABASE-QUERY-26 — sortedBy on a BYTES attribute is refused at the sortedBy call
- **kind:** req
- **depends:** DATABASE-QUERY-25, DATABASE-TYPE-21

A `BYTES` attribute has no meaningful order, so `sortedBy` naming one throws `KekropDatabaseException` addressed by entity class and field, eagerly at the `sortedBy` call and before any SQL, exactly as for a `JSONB` attribute (DATABASE-QUERY-25).
