### DATABASE-CORE-HOOKS-1 — The lifecycle hooks of an entity default to no-ops so a hookless entity pays nothing
- **kind:** req
- **depends:** DATABASE-CORE-ACCESS-1

The insert, update and delete hooks and the snapshot refresh are empty by default, and the snapshot defaults to none. `CrudExecutor` calls them unconditionally with no branch of its own: the "pays nothing" case is the inherited empty body, not a conditional in the write path.

### DATABASE-CORE-HOOKS-2 — Each hook runs at its write point and the insert and update hooks run before the notNull pre-check
- **kind:** req
- **depends:** DATABASE-CORE-HOOKS-1, DATABASE-CORE-CRUD-8

`@BeforeInsert` runs in `insert()`, `@BeforeUpdate` in `update()` as `access.beforeUpdate(entity, access.snapshot(entity))` (asking for the snapshot and passing it as the hook's one parameter are one line), and `@BeforeDelete` in the shared delete path of `delete()` and `deleteIfExists()` after the never-persisted fail-fast and before the DELETE. For insert and update the hook runs strictly before the `notNull` pre-check (DATABASE-CORE-CRUD-8), so a hook can fill a `notNull` attribute that the check would otherwise reject, and a hook that clears one fails at the check.

### DATABASE-CORE-HOOKS-3 — Hooks never run on a read
- **kind:** req
- **depends:** DATABASE-CORE-HOOKS-2

`get()`, `list()` and `fetchPage()` call only `refreshSnapshot`, never a `before*` method.

### DATABASE-CORE-HOOKS-4 — A hook that changes the id fails the operation before any SQL is built
- **kind:** req
- **depends:** DATABASE-CORE-HOOKS-2

A lifecycle hook that changes the entity's id fails the operation with `KekropDatabaseException` naming the entity class and both id values, before any SQL is built, for insert, update, delete and `deleteIfExists` alike.

### DATABASE-CORE-HOOKS-5 — The snapshot is refreshed at exactly three points, unconditionally
- **kind:** req
- **depends:** DATABASE-CORE-HOOKS-1

After a read that materializes an entity from a row (`CrudExecutor.get`/`list`/`fetchPage` and, the same way, `RawExecutor.queryAs`, right after `fromRow`), after a successful INSERT (after the generated id is written back, so a second `save()` on the just-inserted entity has a snapshot) and after a successful UPDATE (after the affected-rows check). A failed statement, whether the zero-rows throw or a JDBC failure, returns control before `refreshSnapshot` is reached, so the previous snapshot is untouched by construction.

### DATABASE-CORE-HOOKS-6 — A throwing hook issues no SQL and leaves a failed write's hook mutation in place
- **kind:** req
- **depends:** DATABASE-CORE-HOOKS-2

A hook exception propagates; for `@BeforeDelete` no SQL is issued, and a `@BeforeInsert` hook that throws outside a transaction has opened no connection. Inside `db.transaction(...)` a throwing `@BeforeUpdate` rolls the transaction back and leaves the snapshot untouched. A JDBC failure after a hook ran leaves the hook's mutation on the entity but writes back no id and refreshes no snapshot.

### DATABASE-CORE-HOOKS-7 — A hook runs on the caller's thread in the caller's transaction, if there is one, not in a transaction of its own
- **kind:** info
- **depends:** DATABASE-CORE-HOOKS-6

The hook methods are called on the caller's thread before the executor borrows the statement's connection, and a hook never opens a transaction of its own. Inside the caller's `db.transaction(...)`, when one is bound, the hook and the triggering write run in that transaction and commit or roll back together. Without one, the hook runs outside any transaction, the triggering write is a single auto-committed statement, and a write the hook itself performs is not atomic with it; `db.transaction(...)` is how a caller groups them.

### DATABASE-CORE-HOOKS-8 — The snapshot is the state as of the last synchronisation and core defines only the seam
- **kind:** info
- **depends:** DATABASE-CORE-HOOKS-1, DATABASE-CORE-LOCKING-1, DATABASE-HANDLER-SNAPSHOT-1

`EntityAccess#snapshot` is "the state as of the last synchronisation with the database", never "what is in the row right now"; a concurrent writer is the optimistic-locking question (DATABASE-CORE-LOCKING-1), not this seam's. Core defines and calls the seam; generating the typed snapshot copy is the handler's concern (DATABASE-HANDLER-SNAPSHOT-1).

### DATABASE-CORE-HOOKS-9 — changedAttributes returns the logical names of attributes whose value differs between two states of one entity class
- **kind:** req
- **depends:** DATABASE-CORE-HOOKS-8, DATABASE-HANDLER-SNAPSHOT-11

Comparing two states of one entity compares each persisted attribute for equality and reports the logical (column) names that differ; a `BYTES` value is compared by content (`Arrays.equals` semantics), so an in-place change of the entity's array against a snapshot copy (DATABASE-HANDLER-SNAPSHOT-11) is reported and a new array of equal content is not; a value changing to `null` is reported and a renamed Java field changes nothing (names are logical). Arguments of different concrete classes fail with `KekropDatabaseException` naming both. The implicit `version` column is never reported.

### DATABASE-CORE-HOOKS-10 — The version column is excluded because it changes on every UPDATE and is framework bookkeeping
- **kind:** info
- **depends:** DATABASE-CORE-HOOKS-9

`CrudExecutor.save`'s write-back makes `version` change on every UPDATE, so leaving it in would make every `@BeforeUpdate` hook see it as changed on every save, noise describing the framework's bookkeeping, not the caller's data; the same stance as keeping the surrogate id out of `TableMeta.attributes()`. The helper lives in core, in the root package beside `KekropDatabase`, because only core holds both pieces: `EntityAccess.attributeValue` for values and the registered `TableMeta` for the attribute names; typical caller: a `@BeforeUpdate` body passing its snapshot parameter and `this`.
