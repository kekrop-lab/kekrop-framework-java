### DATABASE-ENTITY-1 — KekropEntity is the single interface a @Table class implements
- **kind:** info

A `@Table` class implements this one interface rather than a split of read-only and writing surfaces. Growth arrives as new `default` methods, which never break an existing implementor.

### DATABASE-ENTITY-2 — KekropEntity is an interface with zero type parameters
- **kind:** req
- **depends:** DATABASE-ENTITY-1

`KekropEntity` is a non-generic interface.

### DATABASE-ENTITY-3 — KekropEntity is non-generic to avoid bridge methods and the engine's refusal to wrap a method typed by a type variable
- **kind:** info
- **depends:** DATABASE-ENTITY-2, ENGINE-RELOCATION-4

A generic entity contract would force bridge methods into every handler-generated override and run into the engine's refusal to wrap a method typed by a type variable (ENGINE-RELOCATION-4). `KekropTableController`, which no handler generates against, may carry a type parameter.

### DATABASE-ENTITY-4 — Every KekropEntity contract method is a default method
- **kind:** req
- **depends:** DATABASE-ENTITY-1

Every contract method of `KekropEntity` (`save`, `delete`, `deleteIfExists`, `id`, `isPersisted`, `requireId`, `createdAt`, `updatedAt`, `externalId`) is a `default` method, so a class implementing the interface compiles without writing any of them; the build generates or the user hand-writes the real behaviour.

### DATABASE-ENTITY-5 — A contract method on a class the build never processed fails with a diagnostic naming that class
- **kind:** req
- **depends:** DATABASE-ENTITY-4, DATABASE-ENTITY-12

`save()`, `delete()`, `deleteIfExists()`, `id()`, `createdAt()`, `updatedAt()` and `externalId()` on a class the build never processed throw `KekropDatabaseException` naming the concrete class, the member and that the class was not processed by the kekrop build. A hand-written override of one member runs instead of the default without affecting the others.

### DATABASE-ENTITY-6 — isPersisted is true exactly when the entity has an id and requireId throws IllegalStateException otherwise
- **kind:** req
- **depends:** DATABASE-ENTITY-4, DATABASE-ENTITY-5

`isPersisted()` is true exactly when the entity has an id. `requireId()` returns the id of a persisted entity and throws `IllegalStateException` (not `KekropDatabaseException`) for one that is not persisted. On a class the build never processed both fail with the diagnostic of DATABASE-ENTITY-5.

### DATABASE-ENTITY-7 — isPersisted and requireId are derived from id and use a domain name
- **kind:** info

Both are `default` methods over `id()`, so there is no second source of truth and no handler change. `IllegalStateException` is used because `KekropDatabaseException` means the framework or database machinery has a problem, which "not yet persisted" is not. The name is `isPersisted()` rather than `hasId()` so the contract carries the domain concept, not the current representation.

### DATABASE-ENTITY-8 — isPersisted stays true after delete because delete never clears the in-memory id
- **kind:** info

`delete()` issues only the DELETE statement and does not clear the in-memory id, so `isPersisted()` stays `true` after a delete.

### DATABASE-ENTITY-9 — id is null until the first save and has no setter
- **kind:** info
- **depends:** DATABASE-ENTITY-4, DATABASE-TYPE-14

`id()` is the implicit surrogate `LONG` id (DATABASE-TYPE-14); `null` means not yet persisted, which is the insert-versus-update discriminator for `save()`. There is deliberately no id setter.

### DATABASE-ENTITY-10 — save inserts when the id is null and updates otherwise
- **kind:** info
- **depends:** DATABASE-ENTITY-9, DATABASE-UPSERT-1

The branch is decided by the id alone. Insert-or-update by a unique key is the `upsert` chain of the table controller (DATABASE-UPSERT-1), never `save()`: the application never chooses an id, so an insert-or-update by id cannot arise.

### DATABASE-ENTITY-11 — deleteIfExists is the idempotent delete that reports a missing row and still fails for a never-persisted entity
- **kind:** info
- **depends:** DATABASE-CORE-CRUD-6

A row that is already gone is an ordinary outcome of `deleteIfExists`, reported to the caller instead of thrown, while deleting an entity that was never persisted is a call-site programming error and fails fast; collapsing the two would hide the first behind the second. The running behaviour is DATABASE-CORE-CRUD-6.

### DATABASE-ENTITY-12 — The default diagnostic makes an unprocessed class fail fast while javac still compiles it
- **kind:** info
- **depends:** DATABASE-FEATURE-6

`javac` compiles a user's entity class with no handler involved, because every member already exists in the declared interface. Each member is a `default` with a diagnostic throw, so invoking it on a class the build never processed fails fast instead of silently succeeding with no-op behaviour. Custom queries are the raw lane; a hand-written static helper such as `findByLogin` on the entity class is legal (DATABASE-FEATURE-6).

### DATABASE-ENTITY-13 — A contract method is either fully generated or fully hand-written
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-1

A method declared with a body in the user class is hand-written and the handler skips it entirely; an undeclared one gets a generated override. The framework never edits inside an existing body, so a half-generated method is structurally impossible, not merely disallowed by convention. This is also the feature's escape hatch: write the body yourself and codegen for that method is skipped.

### DATABASE-ENTITY-14 — A hand-written id() must read the id the framework writes back or save() picks the wrong branch
- **kind:** req
- **depends:** DATABASE-ENTITY-13, DATABASE-ENTITY-9, DATABASE-HANDLER-CONTRACT-3, DATABASE-HANDLER-CONTRACT-6, DATABASE-CORE-ACCESS-2, DATABASE-CORE-CRUD-2

The generated key write-back (`EntityAccess.writeId`, then the `kekropId` field) and the insert-versus-update discriminator of `CrudExecutor.save()` are wired whether `id()` is generated or hand-written, and `save()` calls whatever `id()` the entity declares. An `id()` that reads the user's own never-written field stays `null`, so every `save()` inserts again (duplicate rows); an `id()` returning a fixed non-null sentinel sends every `save()` to `UPDATE ... WHERE id = <sentinel>`, which matches zero rows and throws `KekropOptimisticLockException`. Skipping generation of `id()` does not skip generation of `kekropId` or its write-back, and the handler does not validate this.
