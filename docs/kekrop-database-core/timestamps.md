### DATABASE-CORE-TIMESTAMPS-1 — INSERT stamps created_at and updated_at with one identical microsecond-truncated instant and writes both back
- **kind:** req
- **depends:** DATABASE-TIMESTAMPS-2, DATABASE-CORE-TIMESTAMPS-4

For a table whose attributes carry the `createdAtColumn` and/or `updatedAtColumn` marker, `insert()` takes one `Instant.now()` truncated to microseconds (the PostgreSQL `timestamp` resolution), binds it for each marked column through the per-attribute override, and, only after the INSERT is confirmed, writes it back with `EntityAccess.writeCreatedAt` and `writeUpdatedAt`, so the in-memory value equals the value read back.

### DATABASE-CORE-TIMESTAMPS-2 — UPDATE re-stamps only updated_at and created_at round-trips unchanged
- **kind:** req
- **depends:** DATABASE-CORE-TIMESTAMPS-1

`update()` binds a fresh microsecond-truncated instant only for `updated_at` and writes it back after the affected-rows check; `created_at` is an ordinary `TableMeta.attributes()` entry at UPDATE and is bound from whatever the entity already carries, never restamped, and `writeCreatedAt` is never called there.

### DATABASE-CORE-TIMESTAMPS-3 — A failed write leaves the entity's timestamps untouched
- **kind:** req
- **depends:** DATABASE-CORE-TIMESTAMPS-1

When the INSERT or UPDATE fails nothing is written back (same "write back only after confirmed success" discipline as `writeId` and `writeVersion`).

### DATABASE-CORE-TIMESTAMPS-4 — The executor decides on the explicit marker and never on the attribute name
- **kind:** req
- **depends:** DATABASE-CORE-METADATA-8

An attribute merely named `created_at` or `updated_at` but unmarked is not stamped and still goes through the `notNull` pre-check like any ordinary attribute. Name constants are used only to select which bind slot an override applies to.

### DATABASE-CORE-TIMESTAMPS-5 — The notNull pre-check never evaluates a marked framework-owned timestamp column
- **kind:** req
- **depends:** DATABASE-CORE-TIMESTAMPS-4, DATABASE-CORE-CRUD-8

Both columns are `NOT NULL` in the schema by construction but are populated by `CrudExecutor` itself after the pre-check runs, never by application code.

### DATABASE-CORE-TIMESTAMPS-6 — A table without the markers is not stamped and no instant is computed
- **kind:** info
- **depends:** DATABASE-CORE-TIMESTAMPS-1

The instant is computed lazily, so the INSERT of an entity without the markers is unchanged and no `writeCreatedAt` or `writeUpdatedAt` call is made.
