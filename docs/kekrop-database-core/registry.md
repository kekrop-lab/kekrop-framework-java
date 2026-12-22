### DATABASE-CORE-REGISTRY-1 — EntityRegistry holds three independent static maps with separate registration and lookup doors
- **kind:** info

`register`/`metaOf` map an entity class to its `TableMeta`, `registerAccess`/`accessOf` to its `EntityAccess` and `registerFieldNames`/`fieldNamesOf` to its field-to-column map. They are separate calls and independent maps rather than one combined registration. The registry is not instantiable and is process-wide state.

### DATABASE-CORE-REGISTRY-2 — Registering a class twice on any door fails fast naming the class
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-1

`register`, `registerAccess` and `registerFieldNames` throw `KekropDatabaseException` naming the entity class when it is already registered on that door, never silently overwriting; the first registration is kept.

### DATABASE-CORE-REGISTRY-3 — A lookup of an unregistered class fails with an addressed exception and never an NPE
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-1

`metaOf`, `accessOf` and `fieldNamesOf` throw `KekropDatabaseException` naming the class and asking whether it was processed by the kekrop build; a registered lookup returns exactly what was registered (`metaOf` and `accessOf` are never `null`).

### DATABASE-CORE-REGISTRY-4 — all() is an unmodifiable snapshot of every registered TableMeta
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-1

`EntityRegistry.all()` is empty before any registration, returns every registered table's metadata for reconciliation, and is a snapshot (`List.copyOf`): a later registration is not reflected in a list already returned.

### DATABASE-CORE-REGISTRY-5 — Registering one door never registers another
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-1

Registering a `TableMeta` does not register an `EntityAccess` or a field-name map, and the reverse; `reset()` clears all three.

### DATABASE-CORE-REGISTRY-6 — registerFieldNames stores an immutable copy, accepts an empty map and never holds the key id
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-1

The map is stored as an immutable copy; an empty map (an entity with no `@Attribute` field) is legal. The special sort key `id` is never a member of this map: it is resolved to the id column without consulting the registry.

### DATABASE-CORE-REGISTRY-7 — EntityRegistry is thread-safe
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-1

It is backed by `ConcurrentHashMap`s: concurrent registration of distinct classes succeeds, and concurrent registration of the same class has exactly one winner while the others fail fast.

### DATABASE-CORE-REGISTRY-10 — A generated registrar populates the registry eagerly and the runtime never reads annotations
- **kind:** info
- **depends:** DATABASE-ANNOTATION-2

Per the CLASS retention of the annotations (DATABASE-ANNOTATION-2), the registration unit is a dedicated generated registrar class that enumerates all entities eagerly, not a static initializer per entity class, because lazy class loading would leave schema reconciliation blind to entities nobody has touched yet. `EntityRegistry.register` is only the door that registrar walks through; generating the registrar is the handler's work.

### DATABASE-CORE-REGISTRY-11 — KekropEntityRegistrar is the generated-code discovery seam with one public registerAll method
- **kind:** info

A public instance-method SPI, implemented only by build-time-generated classes, one per `@Table` entity (`<Entity>KekropRegistrar` in the entity's own package), each registering that ONE entity's metadata, access and field-name map. It is not an extension point for application code, and core never loads or invokes an implementation the handler did not generate.

### DATABASE-CORE-REGISTRY-12 — A malformed provider fails at the ServiceLoader level and is deliberately not re-wrapped
- **kind:** info
- **depends:** DATABASE-CORE-REGISTRY-11

A provider with no public no-arg constructor or not implementing the interface fails with `ServiceLoader`'s own `ServiceConfigurationError` message, addressed at the layer that detected it.

### DATABASE-CORE-REGISTRY-13 — open invokes every discovered registrar once per JVM through a completion-barrier latch
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-11

Before dialect resolution, `KekropDatabase.open(...)` discovers every `KekropEntityRegistrar` through `ServiceLoader.load` pinned to `KekropDatabase`'s own class loader (never the thread context or system loader) and invokes the `registerAll()` of every provider, not only the first. Only the first `open(...)` in the JVM triggers it, even under a different name. The method is `synchronized`, so a concurrent `open(...)` blocks until the first call has finished and never reaches reconciliation while registration is in flight.

### DATABASE-CORE-REGISTRY-14 — Zero discovered providers is tolerated with a warning for a raw-lane-only application
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-13, DATABASE-CORE-REGISTRY-3

No provider is logged as a WARNING that names the likely cause (no module declares `@Table` entities, or the plugin did not run), never thrown: a raw-lane-only application is a legitimate configuration. Misuse of an unprocessed entity still surfaces lazily through the addressed `metaOf`/`accessOf` failure (DATABASE-CORE-REGISTRY-3).

### DATABASE-CORE-REGISTRY-15 — A failing provider makes the first attempt's failure sticky for the whole batch
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-13

A `RuntimeException` from a provider's `registerAll()` propagates unwrapped on the first attempt and is recorded; every later `open(...)` in the JVM fails fast with a `KekropDatabaseException` that names the original failure as its cause and never reaches schema reconciliation. `ServiceLoader` order is unspecified, so a provider failing after an earlier one registered can leave the registry partially populated.

### DATABASE-CORE-REGISTRY-16 — Sticky failure prevents a partial registry from dropping live tables
- **kind:** info
- **depends:** DATABASE-CORE-REGISTRY-15

Without it a later `open(...)` would see the latch already set, skip registration and reconcile against the partial registry, which under the default `schema-drop-orphans=true` would plan a `DropTable` for every live table the incomplete registration never reached.

### DATABASE-CORE-REGISTRY-17 — Registrar discovery logs the discovered providers at INFO and a duplicate provider class name at ERROR
- **kind:** info
- **depends:** DATABASE-CORE-REGISTRY-13

INFO: how many providers were discovered with each class name, and each provider's registered-entity count measured as the `EntityRegistry.all()` size delta around its `registerAll()`. ERROR (never throws): two providers reporting the same class name, naming both code sources; per-entity naming should make it structurally impossible.
