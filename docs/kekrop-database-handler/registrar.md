### DATABASE-HANDLER-REGISTRAR-1 — Each entity gets a public <Entity>KekropRegistrar in its package whose registerAll registers exactly that entity
- **kind:** req
- **depends:** DATABASE-CORE-REGISTRY-11, DATABASE-CORE-REGISTRY-13

For `com.app.user.User` the registrar is `com.app.user.UserKekropRegistrar`, created through `Context.createClass`, implementing `org.kekrop.database.core.metadata.KekropEntityRegistrar` (the runtime SPI `kekrop-database-core` discovers through `ServiceLoader`), with a public no-arg constructor (required, since `ServiceLoader` instantiates through it) and a public instance `registerAll()`. The method performs `EntityRegistry.register(Entity.class, <TableMeta>)`, `EntityRegistry.registerAccess(Entity.class, new <Entity>KekropAccess())` and `EntityRegistry.registerFieldNames(Entity.class, GeneratedSupport.mapOf(...))`.

### DATABASE-HANDLER-REGISTRAR-2 — The field-name map pairs each Java field name of the entity's attributes, including those its @TableSuperclass donor chain contributes, with its baked column name and never holds id
- **kind:** req
- **depends:** DATABASE-HANDLER-REGISTRAR-1

The third independent registry door: `GeneratedSupport.mapOf` over the `@TableSuperclass` donor-chain `@Attribute` declarations followed by the entity's own `@Attribute` declarations (the same order `TableMeta` bakes them in, before the implicit version and timestamp columns), Java field name to logical name. The synthetic `id` is never a member, because it is not a Java field of the entity, and the implicit version and timestamp columns are not members either. The map therefore covers every declared `@Attribute`, own and inherited.

### DATABASE-HANDLER-REGISTRAR-10 — An attribute declared on a @TableSuperclass donor, at any depth of the chain, is in the field-name map under its Java field name
- **kind:** req
- **depends:** DATABASE-HANDLER-REGISTRAR-2

For an entity extending a `@TableSuperclass` donor (including a multi-level donor chain), the registered field-name map contains every donor-declared attribute's Java field name mapped to its column, along with the entity's own attributes, and still no `id`. A `where(...)` condition or a sort on an inherited attribute thus resolves through the registry like one on an own attribute. Only the two plain name strings of a donor's `AttributeInfo` are read for the map; the donor's field is never touched in generated code.

### DATABASE-HANDLER-REGISTRAR-3 — The Class argument is a plain Entity.class literal built in the registrar, which links for a package-private entity
- **kind:** req
- **depends:** DATABASE-HANDLER-REGISTRAR-1

The registrar is co-located in the entity's package, so the literal links for a public and a package-private entity alike. A package-private entity declared in a foreign package completes `registerAll()`.

### DATABASE-HANDLER-REGISTRAR-4 — Registrar names cannot collide because uniqueness is structural
- **kind:** req
- **depends:** DATABASE-HANDLER-REGISTRAR-1

Two entities cannot share a qualified name on one classpath, so two registrars cannot: no prefix computation, no tie-break and no dependence on file-walk order. Every fixture entity of a run is registered by its own registrar, and a second engine run in the same JVM does not leak state from the first.

### DATABASE-HANDLER-REGISTRAR-7 — Calling a generated registerAll twice fails fast on the duplicate registration
- **kind:** req
- **depends:** DATABASE-HANDLER-REGISTRAR-1

The failure comes from the registration of the same entity class a second time in the `kekrop-database-core` registry; it is pinned here through the generated class.

### DATABASE-HANDLER-REGISTRAR-8 — The services file that lists the generated registrars is written by the plugin, not by this module
- **kind:** info
- **depends:** DATABASE-HANDLER-REGISTRAR-1, MAVEN-PLUGIN-REGISTRAR-2, DATABASE-HANDLER-CHANGELOG-12

`kekrop-maven-plugin` scans the output for classes implementing the registrar SPIs and writes the `META-INF/services` files (MAVEN-PLUGIN-REGISTRAR-2). The change-log registrar is the exception that this module registers itself (DATABASE-HANDLER-CHANGELOG-12).

### DATABASE-HANDLER-REGISTRAR-9 — A raw back-to-back engine run revalidates the already-woven entity
- **kind:** info
- **depends:** MAVEN-PLUGIN-PRISTINE-2, ENGINE-MANIFEST-2, ENGINE-MANIFEST-3

A raw pair of `KekropEngine.run()` calls with no restore re-validates the already-hydrated entity and fails on reserved-member-name collisions. In a real build the plugin restores pristine classes before each run (MAVEN-PLUGIN-PRISTINE-2) and the engine recognizes its own earlier output (ENGINE-MANIFEST-2, ENGINE-MANIFEST-3).
