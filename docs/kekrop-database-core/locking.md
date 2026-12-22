### DATABASE-CORE-LOCKING-1 — Optimistic locking folds the conflict check into the same UPDATE with zero extra queries and zero locks
- **kind:** info

A separate read-then-compare would itself race a concurrent writer, and `SELECT ... FOR UPDATE` has no natural release point, since the framework does not control when a caller holds an entity. `CrudExecutor.update()` therefore adds a version predicate to the UPDATE it already issues, and `insert()` seeds the version column.

### DATABASE-CORE-LOCKING-2 — The check applies only to a table that carries an attribute literally named version
- **kind:** req
- **depends:** DATABASE-CORE-LOCKING-1, DATABASE-CORE-METADATA-4

It is opt-in per table, not a structural `TableMeta` guarantee (unlike the id, which `BindSlot.Id` structurally guarantees): `CrudExecutor` checks the attribute name at runtime. A table with no such attribute is untouched: `insert()` and `update()` behave as before and neither `EntityAccess.versionValue` nor `writeVersion` is ever called for it.

### DATABASE-CORE-LOCKING-3 — UPDATE writes the next version, requires the current one in WHERE and throws KekropOptimisticLockException on zero rows
- **kind:** req
- **depends:** DATABASE-CORE-LOCKING-2

For a known current version `v` the SET clause binds `v + 1` and the WHERE clause is `id = ? AND version = ?` bound to `v`; for a `null` current version (a row predating the column) the SET binds `1` and the WHERE clause is `AND version IS NULL` with no extra bind value. Zero affected rows throws `KekropOptimisticLockException` carrying the entity class and id, which also covers a never-synchronised, hand-assembled entity whose fabricated id and version match no real row, with no separate mechanism. On success `EntityAccess.writeVersion` advances the in-memory version, only after the UPDATE is confirmed, so a second `save()` in the same session needs no re-read.

### DATABASE-CORE-LOCKING-4 — INSERT seeds the version column with the literal 1 and writes it back after success
- **kind:** req
- **depends:** DATABASE-CORE-LOCKING-2

`writeVersion(entity, 1)` is called only after the INSERT is confirmed.

### DATABASE-CORE-LOCKING-5 — DELETE deliberately does not check the version
- **kind:** info
- **depends:** DATABASE-CORE-CRUD-5

A DELETE of a row that is already gone affects zero rows anyway (the by-id fail-fast of DATABASE-CORE-CRUD-5 reports it) and there is nothing to compare a version against once the row is gone.

### DATABASE-CORE-LOCKING-7 — The SET slot of version is bound to the new version rather than the entity's field
- **kind:** req
- **depends:** DATABASE-CORE-LOCKING-3

`bindSlots` special-cases exactly the attribute named `version`: the ordinary `SET version = ?` slot, already emitted generically because `version` is an ordinary `TableMeta.attributes()` entry, is bound to the override (the new version), never to the stale value `attributeValue` would read.
