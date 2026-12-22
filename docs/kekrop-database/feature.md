### DATABASE-FEATURE-1 — The database-controller feature generates the boring 80% of persistence from annotations
- **kind:** info
- **depends:** DATABASE-ENTITY-13, FRAMEWORK-PAIRS-6

Build-time database tooling: `@Table` and `@Attribute` on a user class drive bytecode codegen of the persistence methods (`save`, get-by-id, `delete`, `count`, and so on) plus the runtime plumbing (connections, schema reconciliation) those methods need. Everything else stays hand-written through an explicit escape hatch (DATABASE-ENTITY-13). The feature is four modules (FRAMEWORK-PAIRS-6): this api module, `kekrop-database-core`, `kekrop-database-postgres` and `kekrop-database-handler`.

### DATABASE-FEATURE-3 — The generated surface is save, get-by-id, delete and count and the schema is reconciled per table
- **kind:** info
- **depends:** DATABASE-FEATURE-1, DATABASE-CONTROLLER-1

The handler generates the overrides of `KekropEntity.save()`, `delete()` and `id()` (and the others that are absent from the user class); `get()` and `count()` of `KekropTableController` are served by core's hand-written `TableController`, never handler-generated (DATABASE-CONTROLLER-1). Schema reconciliation per `@Table(schemaMode)` and `@Index` management complete the surface.

### DATABASE-FEATURE-4 — The user can opt out of generation at three granularities
- **kind:** info
- **depends:** DATABASE-FEATURE-1

The raw lane opts out one query, `MANUAL` schema mode one table's schema, and a hand-written method body one method.

### DATABASE-FEATURE-5 — The available query constructs are the where, sortedBy and page chain and the upsert chain
- **kind:** info
- **depends:** DATABASE-ANNOTATION-13, DATABASE-QUERY-1, DATABASE-QUERY-17, DATABASE-QUERY-20, DATABASE-UPSERT-1

The available constructs are: the immutable `KekropQuery`/`KekropCondition` chain of `where`, `sortedBy` and `page` with the terminals `fetch`, `count`, `fetchPage` and `delete` (DATABASE-QUERY-1, DATABASE-QUERY-17, DATABASE-QUERY-20); `upsert(...).onConflict(...)` ending in `ignore()`, `replace()` or `update(change)` (DATABASE-UPSERT-1); and the partial-index predicate `@Index.where` (DATABASE-ANNOTATION-13). Anything beyond them is written in the raw lane.

### DATABASE-FEATURE-6 — Custom queries are the raw lane and a hand-written static helper on the entity is legal
- **kind:** info

There is no derived-query magic. A static helper such as `findByLogin` on the entity class compiles and is a natural home; only generated statics are impossible, since a user-authored source static is ordinary Java.

### DATABASE-FEATURE-7 — Entity save and delete resolve the default database through the registry
- **kind:** info
- **depends:** DATABASE-CORE-DATABASE-5

`save()` and `delete()` take no parameters, so a static resolution point is structurally required, not a convenience: they resolve the default (or only) open database via the core registry (DATABASE-CORE-DATABASE-5). Per-entity routing to named databases does not exist.
