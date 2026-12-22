### FRAMEWORK-PAIRS-1 — Every boxed feature is a separate pair of modules: a lib and a handler
- **kind:** info

`kekrop-<feature>` (lib) holds the annotation and runtime support; it goes into the user's `<dependencies>`, ships into the app and does not depend on `engine`, `bytecode` or `model`. `kekrop-<feature>-handler` holds the codegen; it goes only into the build, depends on `kekrop-engine` and on its own `kekrop-<feature>` lib (so the annotation it `handles()` is always on its classpath), and never reaches the app runtime.

### FRAMEWORK-PAIRS-2 — Lib and handler are separate modules so the user pulls only what is needed and codegen never leaks into the app
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1

The split is by lifetime: the lightweight lib ships, the heavy handler (with the engine and the bytecode translator) stays at build time. A feature whose annotations and heavy runtime sat in one jar would drag that runtime onto the codegen classpath, or the codegen into the app.

### FRAMEWORK-PAIRS-3 — An annotation belongs to exactly one feature pair: declared in the lib, handled by its sibling handler
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1, ENGINE-CHAIN-4

Other handlers may still name the annotation in `after()`; that is ordering, not ownership. The ownership rule is enforced at run start by the handler chain (ENGINE-CHAIN-4), not by the module layout.

### FRAMEWORK-PAIRS-4 — Boxed handlers are not privileged: the plugin finds them with the same ServiceLoader as user handlers
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1, ENGINE-DISCOVERY-1

A boxed `*-handler` module registers its `Handler` through a normal `META-INF/services` entry, exactly as a user's own handler module does.

### FRAMEWORK-PAIRS-6 — The database feature extends the pair to four modules because a JDBC driver must not ride on the annotation jar
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-2

`kekrop-database` (api: annotations, logical types, entity and repository contracts; depends on `kekrop-api` and `kekrop-paging`) plus `kekrop-database-handler` follow the pair convention. The lib side is split further into `kekrop-database-core` (neutral runtime engine: dialect SPI, CRUD executor, schema diff; never a JDBC driver) and `kekrop-database-postgres` (the first `Dialect`, which owns the JDBC driver dependency). The split is forced by the real SQL engine and the swappable per-database dialect, neither of which can live in the annotation jar.

### FRAMEWORK-PAIRS-7 — The web feature is three modules: api, Jetty and Jackson runtime, and handler
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-2

`kekrop-web` (routing and parameter annotations, contract types; depends on `kekrop-api` only), `kekrop-web-core` (the runtime the generated dispatcher bytecode calls; depends on `kekrop-web`, never the reverse) and `kekrop-web-handler` (codegen; depends on `kekrop-engine`, `kekrop-model` and `kekrop-web`, and has no compile-scope dependency on `kekrop-web-core`, which it sees only at test scope). The handler must see the annotations, so they sit apart from the runtime; otherwise Jetty and Jackson would land on the codegen build classpath like a JDBC driver would.

### FRAMEWORK-PAIRS-8 — The web feature has no fourth, swappable-implementation module
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-7

Unlike the database quad, Jetty is the one server the web feature targets, so there is no backend SPI.

### FRAMEWORK-PAIRS-9 — The scheduler feature is a plain pair: the lib with the runtime, and the handler
- **kind:** info
- **depends:** FRAMEWORK-PAIRS-1, SCHEDULER-STRUCTURE-1, SCHEDULER-HANDLER-STRUCTURE-1

`kekrop-scheduler` holds the annotation, the registrar SPI and the lifecycle module that runs the jobs; `kekrop-scheduler-handler` depends on `kekrop-engine` and `kekrop-scheduler` and generates the registrars. The runtime ships no heavy library that would need a separate core module, so there is no third module.
