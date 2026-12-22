### DATABASE-HANDLER-TRACKING-1 — On the failure path handle() only reads and never requests a builder
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-2

While validating, `handle()` calls `Context.currentClass()` for the handled class's fields and annotations and the read-only `Context.neighbor(qName)` for a `references` target's `@Table` presence, an `ENUM` field type and the `KekropEntity` hierarchy walk. It never calls `Context.editClass()`, `Context.editNeighbor(String)` or `Context.createClass(String)` before every check has passed, so an invalid entity and every neighbour reached while validating it are left byte-for-byte untouched and unwritten.

### DATABASE-HANDLER-TRACKING-2 — On the success path handle() marks the entity and the generated classes changed so they are rewritten
- **kind:** req
- **depends:** DATABASE-HANDLER-TRACKING-1

With zero violations `handle()` calls `Context.editClass()` (the hydration members on the entity) and `Context.createClass(String)` (the `EntityAccess` shell and the registrar), so the entity and its generated classes are rewritten at the end of the run. A `references` neighbour read during validation stays read-only. The handler never edits a neighbour on any path.

### DATABASE-HANDLER-TRACKING-3 — The no-builder-on-failure guarantee holds because changed means a builder was actually mutated, not requested
- **kind:** info
- **depends:** DATABASE-HANDLER-TRACKING-1, FRAMEWORK-TRACKING-3, FRAMEWORK-TRACKING-4

A class is marked changed when a mutator is called on its builder; a class born through `createClass` is changed on creation (FRAMEWORK-TRACKING-3, FRAMEWORK-TRACKING-4). The guarantee holds precisely because no builder is requested, let alone mutated, before the checks pass.
