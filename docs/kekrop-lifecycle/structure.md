### LIFECYCLE-STRUCTURE-1 — The module depends on kekrop-logger and, through it, kekrop-api, and on no other kekrop module
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3, LIFECYCLE-LOGGING-1, FRAMEWORK-LOGGING-3

`kekrop-lifecycle` has one main dependency on a `kekrop-*` module, `kekrop-logger` (LIFECYCLE-LOGGING-1), which brings `kekrop-api` with it; the rest is `org.jetbrains:annotations` at `provided` scope, plus test-scoped JUnit 5 and AssertJ. It must not depend on `kekrop-model`, `kekrop-bytecode`, `kekrop-engine` or any `kekrop-database*` module. Every module that wants to participate in the loader depends on `kekrop-lifecycle`, never the reverse; a dependency the other way would be a cycle.
### LIFECYCLE-STRUCTURE-2 — The module registry is created only through its builder
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1, LIFECYCLE-REGISTRY-1

`KekropModuleRegistry` is `final` with a private constructor; its only public way to a new instance is `builder().build()`. It is the "box" of LIFECYCLE-REGISTRY-1 beside the "visiting card" of LIFECYCLE-MODULE-1.

### LIFECYCLE-STRUCTURE-5 — The loader and the chain are the runtime twin of HandlerLoader and HandlerChain
- **kind:** info
- **depends:** ENGINE-DISCOVERY-1, ENGINE-CHAIN-2, LIFECYCLE-ORDERING-13

Eager `ServiceLoader` materialization, a deterministic derived order and no reliance on discovery order are implemented the same way as in the build-time engine (ENGINE-DISCOVERY-1, LIFECYCLE-ORDERING-13). The two live on different sides of the build: the engine is build-time only, this module ships into the application and runs at its startup.

### LIFECYCLE-STRUCTURE-6 — The module lives under org.kekrop.lifecycle and its rules cover the contract, the config registry, the loader and the config source
- **kind:** info
- **depends:** FRAMEWORK-MODULES-3

Root package: `org.kekrop.lifecycle`; the module has no sub-package in `src/main`. Its scope is the module contract, the type-keyed registry, the loader and chain, the lifecycle entry point and the shared configuration source; where the module sits (off the spine, beside `kekrop-api`) is FRAMEWORK-MODULES-3.
