### DATABASE-HANDLER-TIMESTAMP-1 — A hidden field and a package-private writer join an entity only for each effective created and updated flag that is on
- **kind:** req
- **depends:** DATABASE-HANDLER-FLAGS-1

For `createdAt`, a `private Instant kekropCreatedAt` and `void kekropWriteCreatedAt(Instant)`; for `updatedAt`, `kekropUpdatedAt` and `kekropWriteUpdatedAt(Instant)`. The effective flag is the entity's own `@Table` flag OR-ed with its donor chain's (DATABASE-HANDLER-FLAGS-1). With both flags off neither member exists and the entity pays nothing beyond what it carried before.

### DATABASE-HANDLER-TIMESTAMP-2 — createdAt() and updatedAt() are generated for every entity: the hidden field when the flag is on, a fail-fast throw when off
- **kind:** req
- **depends:** DATABASE-HANDLER-CONTRACT-1

Flag on: `return this.kekrop<Name>;`, `null` on a fresh instance. Flag off: a `KekropDatabaseException` `Entity class '<qName>' does not opt into the framework-owned <name> column: its @Table annotation does not set <name> = true. Set @Table(<name> = true) on this entity to enable KekropEntity.<name>().` A hand-written accessor is preserved verbatim and the per-method skip is independent for the two.

### DATABASE-HANDLER-TIMESTAMP-3 — kekropFromRow hydrates the timestamp fields from created_at and updated_at through JdbcValues.instant only when the flag is on
- **kind:** req
- **depends:** DATABASE-HANDLER-TIMESTAMP-1

Each arm mirrors the version arm and is absent for a flag that is off.

### DATABASE-HANDLER-TIMESTAMP-4 — kekropAttributeValue answers the created_at and updated_at names only when their flags are on
- **kind:** req
- **depends:** DATABASE-HANDLER-TIMESTAMP-1

Each arm is `GeneratedSupport.stringEquals(attributeName, "<name>")` returning the hidden field.

### DATABASE-HANDLER-TIMESTAMP-5 — The baked TableMeta carries each timestamp attribute only when its flag is on, with a single marker set
- **kind:** req
- **depends:** DATABASE-HANDLER-TIMESTAMP-1

Each attribute is `TIMESTAMP` with no length, precision or scale, `notNull` is `true` (both columns are `NOT NULL` by construction, since `CrudExecutor` always fills them before the statement runs), it is never a reference, and exactly one of the two marker booleans is `true`. They are appended after `version`, `created_at` before `updated_at`; with both flags on, the two carry independent markers.

### DATABASE-HANDLER-TIMESTAMP-6 — The markers, not the column name, are what the write path keys on, because a user attribute may share the name while the flag is off
- **kind:** info
- **depends:** DATABASE-HANDLER-TIMESTAMP-5

An entity may hand-stamp its own `created_at` and `updated_at` attributes while both flags are off, which is legal; the `createdAtColumn` and `updatedAtColumn` markers of the baked attribute are what `CrudExecutor` reads.

### DATABASE-HANDLER-TIMESTAMP-7 — An attribute named created_at or updated_at is a build error only while the matching effective flag is on
- **kind:** req

The check applies to the entity's own attributes and to a donor-contributed one, explicit name or snake_case default alike, against the subject entity's effective flag; with the flag off the name is legal. The message depends on the origin: when the entity's own `@Table(createdAt = true)` set the flag it says so and offers renaming or setting the flag `false`; when the flag is entirely donor-derived it says `reserved by a @TableSuperclass(createdAt = true) donor ... NOT by this entity's own @Table annotation` and only renaming helps, because monotone-OR never lets a subclass turn a donor's flag off.

### DATABASE-HANDLER-TIMESTAMP-8 — No read accessor exists because CrudExecutor only writes these columns and never reads them back
- **kind:** info
- **depends:** DATABASE-HANDLER-TIMESTAMP-1

Unlike `versionValue()`, `EntityAccess` has no `createdAtValue()` or `updatedAtValue()`: `CrudExecutor` reads neither for conflict detection, only writes them, so only the two write accessors are generated.
