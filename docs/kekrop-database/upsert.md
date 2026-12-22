### DATABASE-UPSERT-1 — upsert starts an immutable two-step chain whose terminals are reachable only after onConflict
- **kind:** req
- **depends:** DATABASE-CONTROLLER-2, DATABASE-QUERY-1

`KekropTableController.upsert(candidate)` returns an immutable step whose only continuation is `onConflict(fields...)`; the terminals `ignore()`, `replace()` and `update(change)` exist only on the step `onConflict` returns. A `null` candidate, or one that is already persisted (its id is not `null`), fails with `KekropDatabaseException` at the `upsert` call.

### DATABASE-UPSERT-2 — onConflict accepts exactly the column set of one full unique index and rejects any other at the call
- **kind:** req
- **depends:** DATABASE-UPSERT-1, DATABASE-QUERY-3, DATABASE-ANNOTATION-13

`onConflict` takes the same field names as `where` and `sortedBy` (DATABASE-QUERY-3). Their columns must equal, as a set, the columns of one declared `@Index(unique = true)` of the entity with an empty `where`; a partial unique index is never accepted (DATABASE-ANNOTATION-13). Any other set (a non-unique index, a partial unique index, an unknown field, a subset or a superset of the columns) fails with `KekropDatabaseException` at the `onConflict` call, and the message names the entity's eligible unique indexes.

### DATABASE-UPSERT-3 — ignore inserts a new key and returns true, and changes nothing and returns false when the key exists
- **kind:** req
- **depends:** DATABASE-UPSERT-2, DATABASE-CORE-CRUD-2

`ignore()` inserts the candidate when no row with its key exists and returns `true`, filling the candidate's id and framework columns exactly as `save()` does on an insert (DATABASE-CORE-CRUD-2). When a row with the key exists it changes nothing and returns `false`.

### DATABASE-UPSERT-4 — replace inserts a new key and otherwise overwrites every user attribute of the existing row
- **kind:** req
- **depends:** DATABASE-UPSERT-2, DATABASE-CORE-CRUD-2

`replace()` inserts the candidate when no row with its key exists; otherwise it overwrites every user attribute of the existing row with the candidate's values. It returns the entity as written: the filled candidate after an insert, and after an update the existing row's own id, `external_id` and `created_at` carrying the candidate's attribute values.

### DATABASE-UPSERT-5 — The update path never takes a framework column from the caller
- **kind:** req
- **depends:** DATABASE-UPSERT-4, DATABASE-CORE-CRUD-2

An insert stamps `version = 1`, `created_at`, `updated_at` and `external_id` as `save()` does, for the columns the table has. An update sets `version = version + 1` and `updated_at` and leaves `id`, `external_id` and `created_at` of the existing row untouched, whatever values the candidate carries in them.

### DATABASE-UPSERT-6 — The lifecycle hooks run per path and a throwing hook fails the call and issues no further SQL
- **kind:** req
- **depends:** DATABASE-UPSERT-4, DATABASE-CORE-HOOKS-2, DATABASE-CORE-HOOKS-6, DATABASE-UPSERT-12

The insert path runs `@BeforeInsert` on the candidate before its INSERT; the update path of `replace()` runs `@BeforeUpdate` with the row as read as the snapshot (DATABASE-CORE-HOOKS-2); `update(change)` runs it after `change` (DATABASE-UPSERT-12). A hook that throws issues no further SQL and fails the call (DATABASE-CORE-HOOKS-6).

### DATABASE-UPSERT-7 — A concurrent insert of the same key can leave BeforeInsert run on a candidate that is not inserted
- **kind:** info
- **depends:** DATABASE-UPSERT-6

Accepted exception to the per-path hook rule: when a concurrent insert of the same key lands between the existence check and this call's own INSERT, `@BeforeInsert` has already run on a candidate that ends up not inserted, and the call proceeds on the update path.

### DATABASE-UPSERT-8 — An upsert is all or nothing in the caller's transaction and never aborts it on a key conflict
- **kind:** req
- **depends:** DATABASE-UPSERT-2, DATABASE-CORE-TRANSACTION-4

An upsert runs in the caller's transaction, or opens its own when there is none, and is all or nothing. A unique violation on the conflict key never surfaces to the caller and never aborts the caller's transaction, so the caller's later statements in that transaction still run after the call lost a race for the key.

### DATABASE-UPSERT-9 — A lost race is retried inside the framework a bounded number of times and exhausting the bound fails the call
- **kind:** req
- **depends:** DATABASE-UPSERT-8

When a concurrent insert of the same key wins the race, the call is retried inside the framework on the update path. The number of retries is bounded by a fixed constant; exhausting it fails the call with `KekropDatabaseException`.

### DATABASE-UPSERT-10 — An upsert has no expression language and no atomic increment
- **kind:** info
- **depends:** DATABASE-UPSERT-4, DATABASE-UPSERT-11

`replace()` overwrites every user attribute with the candidate's values: never a subset and never a computed value. An atomic single-statement increment is not offered; a change computed from the existing row is plain Java in `update(change)` (DATABASE-UPSERT-11), run on the locked row.

### DATABASE-UPSERT-11 — update inserts the candidate on a new key and otherwise runs change on the locked existing row
- **kind:** req
- **depends:** DATABASE-UPSERT-2, DATABASE-CORE-CRUD-2, DATABASE-UPSERT-5

`update(Consumer<T> change)` returns the written entity. When no row with the candidate's key exists, the candidate is inserted exactly as `ignore()` and `replace()` insert it, `change` is not called, and the filled candidate is returned. When a row exists, the call reads and locks it, materializes it as an entity, runs `change` on that entity, writes the result with an UPDATE and returns that entity. The UPDATE sets `version = version + 1` and `updated_at` and leaves `id`, `external_id` and `created_at` untouched (DATABASE-UPSERT-5).

### DATABASE-UPSERT-12 — On the existing-row path BeforeUpdate runs after change with the row as read as the snapshot
- **kind:** req
- **depends:** DATABASE-UPSERT-11, DATABASE-UPSERT-6, DATABASE-CORE-HOOKS-2

On the existing-row path of `update(change)` the entity's `@BeforeUpdate` hook runs after `change`, on the changed entity, and its snapshot is the row as read, before `change` ran (DATABASE-CORE-HOOKS-2). The insert path runs `@BeforeInsert` on the candidate as DATABASE-UPSERT-6 requires. A hook that throws issues no further SQL and fails the call.

### DATABASE-UPSERT-13 — A lost insert race moves update to the existing-row path and change runs at most once on a locked row
- **kind:** req
- **depends:** DATABASE-UPSERT-11, DATABASE-UPSERT-9

A concurrent insert of the same key that beats this call's INSERT moves `update(change)` to the existing-row path inside the framework; the caller never observes it, and the retries are bounded as DATABASE-UPSERT-9 requires. `change` runs at most once per call, never twice, and only on a row this call has locked; it is never called on the insert path or on a row this call has not locked.

### DATABASE-UPSERT-14 — A change that alters the id or an onConflict field, or that throws, writes nothing
- **kind:** req
- **depends:** DATABASE-UPSERT-11, DATABASE-CORE-HOOKS-4, DATABASE-UPSERT-8

When `change` alters the entity's id or any field named in `onConflict`, `update(change)` fails with `KekropDatabaseException` and writes nothing: the existing row is unchanged. When `change` throws, its exception propagates to the caller unchanged and nothing is written. The caller's transaction semantics are those of DATABASE-UPSERT-8.
