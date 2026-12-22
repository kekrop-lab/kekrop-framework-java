### API-DEPENDENCY-1 — kekrop-api must have no main dependencies
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3

The module's only dependencies are test-scoped JUnit 5 and AssertJ. It must not depend on `kekrop-model`, `kekrop-bytecode`, `kekrop-engine` or any class-file library, and it must never gain such a dependency, so that it can ship into a user's application without dragging build-time codegen with it. This zero-dependency invariant is load-bearing; it is enforced by review of `kekrop-api/pom.xml`, not by a test.

### API-DEPENDENCY-2 — kekrop-api must not become a compile dependency of kekrop-engine
- **kind:** info
- **depends:** API-DEPENDENCY-1, FRAMEWORK-MODULES-4, ENGINE-DIAGNOSTIC-1

The engine recognizes a trigger annotation purely by the marker's fully-qualified name read from bytecode through the Class-File API (ENGINE-DIAGNOSTIC-1) and never classloads `@KekropTrigger` (the model-independent-of-bytecode and no-classload-of-user-code invariant). `kekrop-api` stays on the engine's test scope only.

### API-DEPENDENCY-3 — Only the annotation author's feature lib modules depend on kekrop-api
- **kind:** info
- **depends:** API-DEPENDENCY-1, FRAMEWORK-MODULES-3

Every `kekrop-<feature>` lib module (for example `kekrop-logger`, `kekrop-database`, `kekrop-web`) depends on it directly; the dependency spine `model <- bytecode <- engine <- maven-plugin` does not (FRAMEWORK-MODULES-3). Through the feature libs it reaches the application runtime transitively, yet it holds no bytecode, model or engine code and no runtime behaviour of its own.
