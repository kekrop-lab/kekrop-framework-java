### REFERENCE-STRUCTURE-1 — kekrop-reference ships into the app and depends on exactly three framework artifacts
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, FRAMEWORK-PAIRS-2, PAGING-STRUCTURE-3

The framework dependencies are `kekrop-api` (the `@KekropTrigger` marker), `kekrop-paging` (`KekropPage` and the shared page/size rule) and `kekrop-lifecycle` (`KekropModule`); the nullability annotations are `provided`, JUnit 5 and AssertJ test-scoped. The module never depends on `kekrop-bytecode`, `kekrop-engine` or `kekrop-model` (codegen must not leak into the app runtime) and never on `kekrop-database`.

### REFERENCE-STRUCTURE-2 — The resolved classpath of kekrop-reference carries no codegen, ASM or kekrop-database entry
- **kind:** req
- **depends:** REFERENCE-STRUCTURE-1

The real resolved test classpath, transitive entries included, holds no entry containing `kekrop-bytecode`, `kekrop-engine`, `kekrop-model`, `kekrop-database` or `org/ow2/asm`. The guard has the same shape as the one of `kekrop-database`.

### REFERENCE-STRUCTURE-3 — kekrop-database is kept off the module because its api jar would pull the database handler into every build
- **kind:** info
- **depends:** REFERENCE-STRUCTURE-2, PAGING-STRUCTURE-2, FRAMEWORK-DISCOVERY-6

The `kekrop-database` api jar carries the handler descriptor that would pull `kekrop-database-handler` into every build using this module (FRAMEWORK-DISCOVERY-6). Paging therefore comes from the dependency-free `kekrop-paging` (PAGING-STRUCTURE-2).

### REFERENCE-STRUCTURE-6 — The module lives in the single package org.kekrop.reference
- **kind:** info
- **depends:** REFERENCE-LOADING-8

Root package: `org.kekrop.reference`, the only production package. Scope: reference data defined as enums in code and read at runtime. Arbitrary sources (files, database-backed caches) are out of scope (REFERENCE-LOADING-8).
