### DATABASE-HANDLER-CONTRACT-1 — A public override of each KekropEntity contract method is generated unless the entity declares a method of that name with no parameters
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-1

The seven methods are `id()`, `save()`, `delete()`, `deleteIfExists()`, `createdAt()`, `updatedAt()` and `externalId()`. The per-method skip is mechanical: `KekropClass.getMethod(name, empty parameter list)` finds a plain method of the same name and parameter list, checked independently per method, so any mix of hand-written and generated is legal and a declared method's body is never inspected (FRAMEWORK-OPACITY-1). The override is added through the same `Context.editClass()` builder as the hydration members and is declared on the entity itself, not merely inherited from `KekropEntity`'s defaults.

### DATABASE-HANDLER-CONTRACT-2 — A method of the same name with parameters does not suppress the generated no-argument override
- **kind:** req
- **depends:** DATABASE-HANDLER-CONTRACT-1

An overloaded `save(x)` or `id(x)` is not a declaration of `save()` or `id()`: matching is by name plus parameter list.

### DATABASE-HANDLER-CONTRACT-3 — The generated id() returns the kekropId backing field
- **kind:** req
- **depends:** DATABASE-HANDLER-CONTRACT-1

`return this.kekropId;` is a single `ReturnStatement` over a field access on `this`, targeting the same field object the hydration phase added. It returns `null` on a fresh instance and the value `kekropWriteId(long)` wrote afterwards. A hand-written `save()` on the same entity observes the generated `id()`.

### DATABASE-HANDLER-CONTRACT-4 — The generated save(), delete() and deleteIfExists() delegate to the default database from the registry on every call
- **kind:** req
- **depends:** DATABASE-HANDLER-CONTRACT-1, DATABASE-CORE-DATABASE-5

`save()` is `KekropDatabase.get().save(this);`, `delete()` is `KekropDatabase.get().delete(this);` and `deleteIfExists()` is `return KekropDatabase.get().deleteIfExists(this);` (the first non-`void` generated contract method). Default-database resolution happens per call through the registry, never cached. With no database open each fails with the registry's addressed "database not open" `KekropDatabaseException`, never the "not processed by the kekrop build" diagnostic that `KekropEntity`'s own defaults throw.

### DATABASE-HANDLER-CONTRACT-6 — A hand-written id() must read the same kekropId field the framework writes, or save()'s insert-or-update choice breaks
- **kind:** info
- **depends:** DATABASE-HANDLER-CONTRACT-3, DATABASE-ENTITY-14

A hand-written `id()` inherits the surrogate-id contract regardless; the coupling constraint and its two failure shapes are recorded in DATABASE-ENTITY-14.

### DATABASE-HANDLER-CONTRACT-7 — Generating the three accessors even when a flag is off avoids a misleading default message
- **kind:** info
- **depends:** DATABASE-HANDLER-CONTRACT-1, DATABASE-HANDLER-TIMESTAMP-2, DATABASE-HANDLER-EXTERNALID-2

`createdAt()`, `updatedAt()` and `externalId()` are generated for every `@Table` entity, with a fail-fast body when the flag is off (DATABASE-HANDLER-TIMESTAMP-2, DATABASE-HANDLER-EXTERNALID-2). Generating nothing would leave `KekropEntity`'s own default, whose message claims the class was never processed by the kekrop build, which is false and points at the wrong fix.
