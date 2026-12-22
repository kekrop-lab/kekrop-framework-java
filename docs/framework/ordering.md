### FRAMEWORK-ORDERING-1 — A handler declares the annotation it owns, the annotations it runs after, and its work
- **kind:** info

The `Handler` SPI (in `kekrop-engine`) has `handles()` (the owned annotation type), `after()` (annotation types whose handlers run before it; default empty, meaning no constraint), `handle(Context)` (the work) and `runComplete(Context)` (default no-op). Through the `Context` a handler reads the current class as a model, asks for a builder (the model itself is read-only), creates a brand-new class and reaches a neighboring class. Handlers refer to annotations, not to other handlers' classes: an annotation is public and stable, and a handler need not know other people's classes.

### FRAMEWORK-ORDERING-3 — handles() is exclusive while after() is open
- **kind:** info
- **depends:** ENGINE-CHAIN-4, FRAMEWORK-PAIRS-3

An annotation belongs to exactly one handler, its own (FRAMEWORK-PAIRS-3). `after()` lets any handler name another feature's annotation in order to run after it. Ownership and ordering are different relations and are not mixed.

### FRAMEWORK-ORDERING-7 — after() is relative ordering, not a presence requirement
- **kind:** info
- **depends:** ENGINE-CHAIN-7

An unowned target is vacuously satisfied, which keeps partial feature sets working (a handler may order itself after an optional feature), while the WARN still surfaces a real misconfiguration such as a handler accidentally dropped from the plugin dependencies. The asymmetry with ownership is deliberate: a duplicate `handles()` fails (a broken invariant), an unsatisfied `after()` skips (legitimate incompleteness). The system has no hard-dependency mechanism ("I cannot run unless X ran") and `after()` is never overloaded to act as one.

### FRAMEWORK-ORDERING-9 — after() takes annotation types, which makes the handler module compile-depend on the foreign feature's lib
- **kind:** info
- **depends:** FRAMEWORK-ORDERING-1, FRAMEWORK-MATCHING-3

Ordering after a foreign feature adds a build-graph edge from the handler module to that feature's `kekrop-<feature>` lib, with no runtime counterpart. The lib is a leaf, so codegen never leaks through it. `after()` takes the annotation type, never a fully-qualified string name, to keep compiler checking and IDE support. The engine reads only the annotation's name off the `Class` the handler hands it (FRAMEWORK-MATCHING-3).

### FRAMEWORK-ORDERING-12 — Handlers matching one class run in chain order against one shared model, so each sees the previous edits
- **kind:** req
- **depends:** ENGINE-CHAIN-2, FRAMEWORK-TRACKING-1

For a class carrying several handled annotations the engine runs every matching handler in chain order against the single run-scoped `ClassWorld`, so their edits accumulate on one builder per class: a later handler reads an earlier handler's edits through `currentClass()` and does not overwrite them. Reading the accumulated state does not itself add anything to the class.

### FRAMEWORK-ORDERING-13 — runComplete runs once per loaded handler after the single pass and before write-back
- **kind:** req
- **depends:** ENGINE-CHAIN-2

After every class has been dispatched, `KekropEngine.run` calls `Handler.runComplete(Context)` exactly once for every loaded handler, whether or not it matched a class, in chain order. `currentClass()` and `editClass()` fail fast there and `triggeringMethods()` is empty, because no class is current once the pass ended. Anything created or registered there is written at the ordinary end-of-run point; there is no second pass and no recursion.
