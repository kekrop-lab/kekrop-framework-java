### WEB-STRUCTURE-1 — kekrop-web must depend on kekrop-api only, plus the provided-scope IntelliJ annotations
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-7

The module's dependencies are `kekrop-api` (the `@KekropTrigger` marker leaf) and `org.jetbrains:annotations` at `provided` scope, plus test-scoped JUnit 5 and AssertJ. It must not depend on Jetty, Jackson or `kekrop-lifecycle`; those live in `kekrop-web-core`. The rule is enforced by review of `kekrop-web/pom.xml`.

### WEB-STRUCTURE-2 — The dependencies are kept this narrow so that codegen never sees the runtime libraries
- **kind:** info
- **depends:** WEB-CORE-SERVER-1

The reason is the api and core split `kekrop-database` and `kekrop-database-core` already use: `kekrop-web-handler` (codegen) must see the annotations to handle them, and if they sat next to Jetty and Jackson those runtime dependencies would be dragged onto the codegen build classpath. Dependency weight is not a constraint on the runtime module; the "no heavy deps" ethos binds keeping codegen off the application runtime (WEB-CORE-SERVER-1).

### WEB-STRUCTURE-3 — Every other module of the web trio depends on kekrop-web, directly or transitively, and never the reverse
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-8

`kekrop-web-core` depends on `kekrop-web`; `kekrop-web-handler` depends on `kekrop-web` and never on `kekrop-web-core`. The trio has no fourth, swappable-implementation module.

### WEB-STRUCTURE-4 — Every annotation of the module is retained at CLASS except @Variants and @Variant, which are retained at RUNTIME
- **kind:** info
- **depends:** FRAMEWORK-MATCHING-1, WEB-ROUTE-1, WEB-GROUP-1, WEB-VARIANTS-1, WEB-VARIANTS-2, ENUM-CODE-ANNOTATION-2

The engine's class-file-based model reads annotations straight from compiled bytecode (FRAMEWORK-MATCHING-1), so `RetentionPolicy.RUNTIME` would keep them live in the shipped application for no reader that ever looks at them there. The runtime reads none of the `CLASS` annotations. The exception is `@Variants` and `@Variant` (WEB-VARIANTS-1, WEB-VARIANTS-2): the JSON mapper of `kekrop-web-core` is Jackson, which reads DTOs reflectively at run time and must see them, the same reason `@Code` is `RUNTIME` (ENUM-CODE-ANNOTATION-2); the build reads them from the class file either way. The per-annotation facts (WEB-ROUTE-1, WEB-GROUP-1 and the others) state the retention as a testable contract.

### WEB-STRUCTURE-6 — kekrop-web is the annotation and contract-type surface of the web feature, with the single production package org.kekrop.web
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-7

`kekrop-web` is the annotation and contract-type surface of the boxed web feature: the route and parameter annotations an application author compiles against, plus the small contract types the generated dispatcher and the runtime both need. Root package `org.kekrop.web` (the only production package). It carries no routing, binding or dispatch logic (only the small validation of its own value types) and ships into the application.
