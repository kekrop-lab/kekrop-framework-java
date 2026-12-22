### LIFECYCLE-ORDERING-1 — Two discovered instances of one module class fail before any ordering work
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-2, ENGINE-CHAIN-4

`KekropModuleChain.of` throws a `KekropLifecycleException` naming the duplicated concrete class and the `id()` of both instances, before the `after()` graph is built. `after()` addresses a module by class, so the graph node a reference resolves to must be unambiguous. Implemented the same way as ENGINE-CHAIN-4 for handlers.

### LIFECYCLE-ORDERING-2 — Ordering identity is the module's concrete class, and id() is only a label
- **kind:** req

`KekropModuleChain` indexes discovered modules by `getClass()`, not by `id()`. `id()` is a human-readable label for log lines and error messages with no uniqueness requirement: neither the `KekropModule` contract nor the chain checks it, so two modules of different classes may share an `id()`.

### LIFECYCLE-ORDERING-3 — The chain is the topological order of the after() graph, tie-broken by concrete class name, independent of discovery order
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-2, ENGINE-CHAIN-2

An edge G to H ("G initializes before H") exists when `H.after()` names the class of a discovered module G. `KekropModuleChain` orders the graph with Kahn's algorithm in a single iterative pass, no recursion; among modules with no relative constraint the one with the smaller concrete class name goes first, so any `ServiceLoader` order yields the same chain. Transitive and diamond-shaped graphs are ordered accordingly. Same as ENGINE-CHAIN-2 for handlers, keyed by concrete class instead of annotation.

### LIFECYCLE-ORDERING-4 — A cycle in the after() graph fails before start and names only the cycle members
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-3, ENGINE-CHAIN-5

`KekropModuleChain.of` throws a `KekropLifecycleException` ("Cycle detected in module after() ordering among [...]") listing the concrete class names on the cycle, sorted ascending, whatever the input order; a self-referential `after()` is a cycle. A module merely blocked downstream by the cycle is not listed.

### LIFECYCLE-ORDERING-5 — An after() target discovered by no module is dropped with a warning, not a failure
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-3, ENGINE-CHAIN-7

The chain is still built, the module survives, and a warning through `KekropLogger` names the dropped target class, so the constraint is never silently lost. Implemented the same way as ENGINE-CHAIN-7 for an unowned `after()` annotation target of a handler.

### LIFECYCLE-ORDERING-6 — A dropped after() target is a valid configuration because after() is relative ordering only
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-5

Because `after()` references a class, that class is necessarily on the classpath, but its module may legitimately not be registered (for example an optional feature module the application chose not to include). The constraint is then vacuously satisfied. It is relative ordering, never a presence requirement.

### LIFECYCLE-ORDERING-7 — A module that breaks the SPI with a null id() or a null after() entry fails ordering, naming the module
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-3, ENGINE-CHAIN-8

`KekropModuleChain.of` throws a `KekropLifecycleException` whose message contains the offending module's class name for a `null` from `id()` or a `null` element inside `after()`. A module arrives through `ServiceLoader` from third-party code, a trust boundary, so a contract-breaking `null` surfaces as a clear pre-start failure rather than a blind `NullPointerException`; `id()` is validated for every module before any ordering work.

### LIFECYCLE-ORDERING-8 — A run-first module is ordered before every non-run-first module
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-3

Every module with `first()` true precedes every module with `first()` false, whatever the class names. Between two run-first modules no edge is added: they order by their own `after()` edges, or by the class-name tie-break when neither names the other.

### LIFECYCLE-ORDERING-9 — A run-first module whose after() names a non-run-first module fails like a cycle, naming both modules
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-8, LIFECYCLE-ORDERING-4

"Before every other module" and "after this specific non-run-first module" cannot both hold. `KekropModuleChain.of` throws the same `KekropLifecycleException` as for an ordinary cycle, naming both modules, through the same cycle detection; there is no second failure path.

### LIFECYCLE-ORDERING-10 — A non-run-first module declaring after() against a run-first module is accepted as redundant
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-8

The constraint is already guaranteed by the run-first placement, so it is never a contradiction and the chain is built as without the declaration.

### LIFECYCLE-ORDERING-11 — Run-first is a synthetic edge added to the same ordering graph
- **kind:** info
- **depends:** LIFECYCLE-ORDERING-8, LIFECYCLE-ORDERING-9, LIFECYCLE-STARTUP-8, LIFECYCLE-STARTUP-12

`KekropModuleChain` adds an edge from every run-first module to every non-run-first module into the same graph the explicit `after()` edges build, before running Kahn's algorithm. The genuine contradiction (LIFECYCLE-ORDERING-9) therefore surfaces through the ordinary cycle detection. "Shuts down after every other module, including on rollback" needs no extra step: shutdown and rollback already walk the startup order in reverse (LIFECYCLE-STARTUP-8, LIFECYCLE-STARTUP-12).

### LIFECYCLE-ORDERING-12 — The returned chain is immutable and an empty module list gives an empty chain
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-3

`KekropModuleChain#modules()` returns an unmodifiable list: adding to it throws an `UnsupportedOperationException`. `of(List.of())` returns a chain with no module and no failure.

### LIFECYCLE-ORDERING-13 — The chain is the runtime twin of HandlerChain
- **kind:** info
- **depends:** LIFECYCLE-ORDERING-3, ENGINE-CHAIN-2

The same rules apply with the module's concrete class in place of the handled annotation: eager validation before anything starts, a duplicate-key guard, a deterministic derived order tie-broken by name, a cycle check that names exactly the members, and a dropped-and-warned unowned `after()` target. A module has no annotation to key on, hence the class name.

### LIFECYCLE-ORDERING-14 — A module whose after() returns null fails ordering, naming the module
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-7

A module whose `after()` returns `null` (not merely a null element) makes `KekropModuleChain.of` throw a `KekropLifecycleException` naming the module's class and stating that `after()` must never be null.

### LIFECYCLE-ORDERING-15 — A module without an id is refused with a message naming its class wherever the id is needed
- **kind:** req
- **depends:** LIFECYCLE-ORDERING-7, LIFECYCLE-STARTUP-5

Beyond the ordering step, a module that supplies no id is refused wherever the id is used (the resolved-set and startup-order lines, the rollback and failure lines, the shutdown and the running-modules view), and the refusal names the module's concrete class, never the text "null".
