### ENGINE-STRUCTURE-1 — The engine selects, orders, runs and writes back and knows nothing about Maven
- **kind:** info
- **depends:** FRAMEWORK-MODULES-1, FRAMEWORK-FLOW-3

Role: the "brain" of the framework. It selects the classes that carry a handled annotation, builds one shared model for them, orders the handlers by their declared `after()` conditions, runs them in a single pass, and writes back only what changed. Read together with the framework facts under `docs/framework/` (module map and the cross-cutting design: FRAMEWORK-MODULES-1; the flow: FRAMEWORK-FLOW-3).

### ENGINE-STRUCTURE-2 — Handler and Context are the contract a handler author implements against
- **kind:** info

`Handler` declares which annotation it handles, which it runs after, and the logic; `handles()` is exclusive and `after()` is open. `Context` is the handler's mediator for the class model, a builder, a new class, a neighbor, resources and the build-time log.

### ENGINE-STRUCTURE-3 — KekropEngine and EngineInput are the entry point and its input
- **kind:** info
- **depends:** ENGINE-RUN-1, ENGINE-RUN-10

`KekropEngine` is the entry point and orchestrator (ENGINE-RUN-1). `EngineInput` is the engine input: the `.class` folder plus the project class loader/classpath where handlers and neighbors come from, and an optional write listener (ENGINE-RUN-10).

### ENGINE-STRUCTURE-4 — ClassWorld is the run-scoped Context implementation
- **kind:** info

`ClassWorld` is the engine's run-scoped implementation of `Context`.

### ENGINE-STRUCTURE-5 — The engine finds handlers, orders them, pre-filters classes and warns about unhandled triggers
- **kind:** info
- **depends:** ENGINE-DISCOVERY-1, ENGINE-CHAIN-2, ENGINE-PREFILTER-2, ENGINE-DIAGNOSTIC-2

Handlers are found through `ServiceLoader` (ENGINE-DISCOVERY-1); they are ordered, and a duplicate or a cycle is rejected (ENGINE-CHAIN-2); classes are pre-filtered probe-first (ENGINE-PREFILTER-2); a trigger annotation no handler owns is warned about (ENGINE-DIAGNOSTIC-2).

### ENGINE-STRUCTURE-8 — The release-action extension point sits beside Handler and Context
- **kind:** info
- **depends:** ENGINE-RELEASE-1, FRAMEWORK-RELEASE-1

The release-action extension point is a feature-agnostic SPI in `org.kekrop.engine`; its design is in ENGINE-RELEASE-1, and its framework-level statement is FRAMEWORK-RELEASE-1.

### ENGINE-STRUCTURE-9 — The engine is the Maven-agnostic core of the framework
- **kind:** info

The engine is the third link of the dependency spine `model <- bytecode <- engine <- maven-plugin`: it depends on `kekrop-bytecode` (and transitively `kekrop-model`), and `kekrop-maven-plugin` depends on it. It also holds the public contract for handler authors (`Handler`, `Context`). `org.kekrop.engine.FileReplacement` is not part of it: it is internal and not a stable contract, public only for the engine and `kekrop-maven-plugin`.

### ENGINE-STRUCTURE-10 — The engine is build-time only and reaches the Class-File API only through kekrop-bytecode
- **kind:** info
- **depends:** ENGINE-DIAGNOSTIC-1, API-DEPENDENCY-2, FRAMEWORK-MODULES-1

It never ships into a user's app runtime; it exists only inside the Maven plugin process while a build runs, and a handler module depends on it to reach `Handler` and `Context`. The engine does not read or write class files itself: `DeclaredMethodProbe` is a type of the `kekrop-bytecode` facade, and its only direct use of the Class-File API is the class-hierarchy resolver it hands to the write. `kekrop-api` is on its test scope only (API-DEPENDENCY-2, ENGINE-DIAGNOSTIC-1).
