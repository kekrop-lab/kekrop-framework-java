### PAGING-STRUCTURE-1 — kekrop-paging is a zero-dependency leaf with no handler descriptor
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3

It depends on nothing but the `provided` nullability annotations (JUnit 5 and AssertJ at test scope only) and ships NO `META-INF/kekrop/handler.properties`, so depending on it never pulls a handler into a build. It ships into the app. It is a leaf beside `kekrop-api` (see FRAMEWORK-MODULES-3).

### PAGING-STRUCTURE-2 — kekrop-paging exists so kekrop-reference needs no database handler
- **kind:** info
- **depends:** PAGING-STRUCTURE-1

`kekrop-reference` needs `KekropPage`, but the `kekrop-database` api jar carries `META-INF/kekrop/handler.properties`, through which the maven plugin auto-discovers `kekrop-database-handler`. Paging therefore lives in its own leaf with no handler descriptor, so a build using `kekrop-reference` pulls no database handler into the plugin classpath even with no database.

### PAGING-STRUCTURE-3 — Consumers of kekrop-paging and the exception their page and size errors throw
- **kind:** info
- **depends:** PAGING-STRUCTURE-1

Consumers: `kekrop-database` (and through it `kekrop-database-core`) and `kekrop-reference`; neither depends on the other because of it. `KekropQuery.fetchPage(...)` and `page(...)` throw `KekropPagingException` for a bad page or size; chain-state errors still throw `KekropDatabaseException`.

### PAGING-STRUCTURE-4 — kekrop-web-handler treats KekropPage as an ordinary generic DTO
- **kind:** info
- **depends:** PAGING-STRUCTURE-3, WEB-HANDLER-GENERICS-1, WEB-HANDLER-GENERICS-4

It keys on nothing in this module (see WEB-HANDLER-GENERICS-1 and WEB-HANDLER-GENERICS-4): its generator resolves the schema name from the type's own simple name and type arguments, never from its package.

### PAGING-STRUCTURE-6 — The module lives under the root package org.kekrop.paging
- **kind:** info

Root package: `org.kekrop.paging`. Scope: the paged-result type and the one page/size argument rule that every paged source in the framework shares.
