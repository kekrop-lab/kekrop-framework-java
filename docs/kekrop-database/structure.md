### DATABASE-STRUCTURE-1 — kekrop-database is the api half of the database feature and depends on kekrop-api and kekrop-paging only
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-6

Root package: `org.kekrop.database`, a single flat package. The module is the user-facing api half of the `database-controller` feature: the annotations, logical types, entity and controller contracts, the query api, the exception family and the `SchemaChange` hook. It depends on the zero-dependency marker leaf `kekrop-api` (the `@KekropTrigger` meta-marker `@Table` needs) and, at compile scope, on `kekrop-paging`, because `KekropQuery.fetchPage` returns its `KekropPage`. The nullability annotations are `provided`; JUnit 5 and AssertJ are test scope. It has no SQL and no heavy dependencies. It is the user's compile surface and ships into the application; it carries no framework dependency (`engine`, `bytecode`, `model`).

### DATABASE-STRUCTURE-2 — The resolved classpath never carries kekrop-bytecode, kekrop-engine, kekrop-model
- **kind:** req
- **depends:** DATABASE-STRUCTURE-1, DATABASE-CORE-STRUCTURE-2, DATABASE-POSTGRES-STRUCTURE-7

Codegen must never leak into the application runtime. The pom enforces it at compile time (none of those artifacts is a declared dependency), and the requirement covers the resolved classpath, so an accidental, possibly transitive, dependency violates it too. Implemented the same way as DATABASE-CORE-STRUCTURE-2 and DATABASE-POSTGRES-STRUCTURE-7.

### DATABASE-STRUCTURE-3 — The api jar ships a handler descriptor so one dependency suffices
- **kind:** req
- **depends:** FRAMEWORK-DISCOVERY-6, MAVEN-PLUGIN-DISCOVERY-4, MAVEN-PLUGIN-DISCOVERY-21

`META-INF/kekrop/handler.properties` has the single key `handler` with the value `org.kekrop.framework:kekrop-database-handler:` plus the build's `${project.version}`, stamped by Maven resource filtering scoped to `META-INF/kekrop/**` only. The plugin therefore auto-resolves `TableHandler` from this artifact, and the user's build need not declare `kekrop-database-handler` under the plugin's own `<dependencies>`. Listing the handler under the plugin's own `<dependencies>` by hand stays supported (MAVEN-PLUGIN-DISCOVERY-21) and is the way for a user's own feature whose lib ships no descriptor.

### DATABASE-STRUCTURE-4 — The descriptor is also why kekrop-paging exists as a separate leaf
- **kind:** info
- **depends:** DATABASE-STRUCTURE-3, PAGING-STRUCTURE-2, DATABASE-QUERY-7

Any module depending on this api jar pulls `kekrop-database-handler` into the plugin classpath through the descriptor. `KekropPage` therefore lives in the separate leaf `kekrop-paging`: `kekrop-reference` needs the type but must not depend on this jar. `page` and `fetchPage` throw `KekropPagingException` for a bad page or size (DATABASE-QUERY-7).
