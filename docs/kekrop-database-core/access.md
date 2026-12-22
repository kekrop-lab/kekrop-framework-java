### DATABASE-CORE-ACCESS-1 — EntityAccess is the per-entity seam into an entity's private state in both directions
- **kind:** info
- **depends:** DATABASE-CORE-REGISTRY-1

Because the runtime never reads `@Attribute` reflectively (CLASS retention) and `AttributeMeta` carries no Java field name, `CrudExecutor` reaches an entity through `EntityAccess<T extends KekropEntity>`. The write side is `attributeValue(entity, attributeName)`, addressed by the logical or column name; the read side is `fromRow(ResultSet)`. It is registered beside `TableMeta` through `registerAccess` (DATABASE-CORE-REGISTRY-1): a hand-written implementation in tests, a handler-generated one with private-member access at bytecode level in production.

### DATABASE-CORE-ACCESS-2 — writeId writes the database-assigned id into the existing entity in place
- **kind:** req
- **depends:** DATABASE-CORE-ACCESS-1

After an INSERT obtains its key through `getGeneratedKeys()`, `CrudExecutor` calls `writeId(entity, id)` on the caller's own object; the entity instance is never replaced (`saveWithNullIdInsertsAndWritesBackGeneratedId`, including `Long.MAX_VALUE`).

### DATABASE-CORE-ACCESS-3 — fromRow materializes a brand-new entity including its id and implementations read columns by name
- **kind:** info

`fromRow` implementations MUST read columns by name, never by position, because `queryAs` feeds a caller's own `SELECT` result, whose column order the framework never controls, into it. Select-by-id worked either way (core builds that column list), but a positional implementation would silently break the first `queryAs` whose order differs. A column named but absent from the row surfaces as the driver's `SQLException`.

### DATABASE-CORE-ACCESS-4 — versionValue and writeVersion are abstract so that an implementor cannot silently opt out
- **kind:** info

`versionValue(entity)` reads the current `@Nullable Long` version before an UPDATE builds its predicate and `writeVersion(entity, version)` writes the new one after a confirmed write. Neither has a no-op default: a default would compile for every implementor, including one predating the methods, and silently leave every such entity's version unread, defeating the whole feature without a compile error. `writeId` has the same abstract shape.

### DATABASE-CORE-ACCESS-5 — writeCreatedAt, writeUpdatedAt and writeExternalId are no-op defaults for a per-table opt-in
- **kind:** info

They are default no-ops, deliberately not abstract: unlike `version`, which every entity has, they are per-table opt-ins (`createdAt`, `updatedAt`, `externalId` default `false`) with no existing adopter to silently break, and making them abstract would force every hand-written `EntityAccess` across modules to add a throwing stub. Each is called only after the write is confirmed, and never for a table without the matching column.

### DATABASE-CORE-ACCESS-6 — declaresBeforeInsert, declaresBeforeUpdate and declaresBeforeDelete default to true
- **kind:** req
- **depends:** DATABASE-CORE-ACCESS-1

`EntityAccess` answers `declaresBeforeInsert()`, `declaresBeforeUpdate()` and `declaresBeforeDelete()` with `true` unless an implementation overrides them, so a hand-written access that says nothing is treated as declaring every hook and takes the path that runs them. An implementation returns `false` for a kind only when its entity declares no hook of that kind; core reads the signal to choose between a single statement and the hook-aware path of an operation.
