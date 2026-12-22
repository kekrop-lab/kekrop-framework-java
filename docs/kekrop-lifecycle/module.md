### LIFECYCLE-MODULE-1 — A module declares itself through KekropModule, the visiting card of the runtime module lifecycle
- **kind:** info

`KekropModule` declares: `id()` (identity), `after()` (modules to come up after), `init(KekropModuleRegistry)`, `started()`, `stopping()`, `shutdown()`, `ready()` and `first()`. Only `id()` and `init` have no default. The interface carries no loader, no discovery and no ordering logic; those live in `KekropModuleLoader` and `KekropModuleChain`. It is for an application that keeps its own `main` and grows without bound: a module's ordering knowledge lives next to the module that owns it, never enumerated by hand in the application.

### LIFECYCLE-MODULE-2 — after() defaults to an empty set, meaning no ordering constraint
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1, LIFECYCLE-ORDERING-3, LIFECYCLE-ORDERING-5, ENGINE-SPI-2

A module that does not override `after()` returns an empty set, so it orders only by the class-name tie-break (LIFECYCLE-ORDERING-3). `after()` is relative ordering only, not a presence requirement: what happens to a named class that no module owns is LIFECYCLE-ORDERING-5. The handler SPI follows the same default (ENGINE-SPI-2).

### LIFECYCLE-MODULE-3 — started(), stopping() and shutdown() default to no-ops so a minimal module needs no change
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1

A module overriding none of `started()`, `stopping()` and `shutdown()` runs through the lifecycle unchanged: all three defaults do nothing and throw nothing, and the module is initialized and shut down like any other.

### LIFECYCLE-MODULE-4 — ready() defaults to true and first() defaults to false
- **kind:** req
- **depends:** LIFECYCLE-MODULE-1

A module with no readiness condition of its own is ready as soon as it exists (`ready()` is `true`), and an ordinary module declares no run-first constraint (`first()` is `false`), so an existing module needs no change.

### LIFECYCLE-MODULE-5 — after() names a module by Class, never by string
- **kind:** info
- **depends:** LIFECYCLE-MODULE-1

`after()` returns `Class<? extends KekropModule>` references: a typo in a string reference would silently reorder startup, while a class reference cannot be mistyped and its usages are navigable. A module can therefore only declare an ordering against a module it actually depends on.

### LIFECYCLE-MODULE-6 — ready() must be cheap, thread-safe and never throw for an ordinary not-ready condition
- **kind:** info
- **depends:** LIFECYCLE-MODULE-4, LIFECYCLE-RUNNING-3

`ready()` is an honesty contract, not a mechanism: it may be called concurrently from another thread at any time between `init` and after `shutdown()` returns, and must report `false` before the module is serving and again from the moment `stopping()` begins. A caller polling it treats a thrown exception as "not ready", never as a fatal error. There is no separate stage flag; `ready()` is the readiness state. This module adds no polling, timeout or aggregation over `ready()`; that is `kekrop-monitor`'s concern.

### LIFECYCLE-MODULE-7 — A run-first module initializes before and shuts down after every other module
- **kind:** info
- **depends:** LIFECYCLE-MODULE-4, LIFECYCLE-ORDERING-8, LIFECYCLE-ORDERING-10, LIFECYCLE-ORDERING-9

`first()` serves a module whose effect must be visible from the very start of startup, for example a health endpoint that must never look like a dead process while a slow `init` elsewhere runs. The placement is derived by the chain (LIFECYCLE-ORDERING-8 to LIFECYCLE-ORDERING-10). Ordering among run-first modules is unaffected: they order by their own `after()` edges or the class-name tie-break. A run-first module's own `after()` must never name a non-run-first module (a contradiction, LIFECYCLE-ORDERING-9); the reverse is always redundant, never an error (LIFECYCLE-ORDERING-10).

### LIFECYCLE-MODULE-8 — init receives the read-only registry and a failure aborts the whole startup
- **kind:** info
- **depends:** LIFECYCLE-MODULE-1, LIFECYCLE-REGISTRY-1, LIFECYCLE-ORDERING-2, LIFECYCLE-STARTUP-7

`init(KekropModuleRegistry)` reads what it needs from the registry the application filled and performs whatever startup work the module owns (opening a connection, validating a secret). `id()` is the module's own identity, used to address it in log lines and in failure messages such as the missing-entry failure of `KekropModuleRegistry#get`; the contract asks only for the string and enforces no uniqueness (LIFECYCLE-ORDERING-2). A failed `init` aborts the startup and rolls back the modules already initialized (LIFECYCLE-STARTUP-7).

### LIFECYCLE-MODULE-9 — stopping() is where a module stops its work and shutdown() is where it releases resources
- **kind:** info
- **depends:** LIFECYCLE-MODULE-3, LIFECYCLE-STARTUP-22

A module stops its work in `stopping()`: it stops accepting work, ends background threads and stops scheduled runs. It releases what it holds (pools, connections, ports) in `shutdown()`. `stopping()` must be safe to call when `started()` never ran or failed. The split lets a module stop without knowing which other module still needs a resource it releases, so no module names another in `after()` for shutdown's sake.
