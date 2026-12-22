### ENGINE-RUN-1 — KekropEngine runs one Maven-agnostic build-time pass over a folder of compiled classes
- **kind:** info

`KekropEngine.run(EngineInput)` discovers handlers, orders them into a validated chain, selects the classes that carry a handled annotation, reads each through `kekrop-bytecode`, runs the matching handlers against one shared world, and writes back only what changed. It is stateless across runs and can run from a plain `main()` given an `EngineInput`.

### ENGINE-RUN-2 — A run proceeds in a fixed sequence of steps
- **kind:** info
- **depends:** ENGINE-RUN-1, ENGINE-RUNCOMPLETE-1, ENGINE-LOGGING-6, ENGINE-DESUGAR-1, ENGINE-MANIFEST-4

1. Build the handler chain, the external-call resolver, the constructor resolver, the pre-filter and the unhandled-trigger diagnostic, all once per run.
2. For each `.class` file: probe, read, match, dispatch handlers in chain order.
3. `runComplete` for every handler (ENGINE-RUNCOMPLETE-1).
4. The operational summary (ENGINE-LOGGING-6), then the anonymous-class desugar (ENGINE-DESUGAR-1).
5. Write back changed classes, then registered resources, then registered build artifacts, with the generated-output manifest persisted ahead of the outputs it names (ENGINE-MANIFEST-4).

### ENGINE-RUN-3 — The handler chain is validated once before any class file is read or written
- **kind:** req
- **depends:** ENGINE-CHAIN-4, ENGINE-CHAIN-5

`run` builds the `HandlerChain` first, so a duplicate `handles()` or an `after()` cycle aborts the whole run with `EngineException` and leaves the compiled classes byte-for-byte untouched (fail-fast, not midway).

### ENGINE-RUN-4 — Every handler whose annotation a class carries runs against one shared builder in chain order
- **kind:** req
- **depends:** ENGINE-CHAIN-2, FRAMEWORK-ORDERING-12

A class carrying several handled annotations matches several handlers, and `run` dispatches all of them in chain order against the same run-scoped world, so their edits accumulate on one builder per class. A class matched by one handler is handled by that handler only.

### ENGINE-RUN-5 — A handler-added method lands in the written class and an unannotated class stays untouched
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-6, FRAMEWORK-MATCHING-5

After `run`, a class carrying a handled annotation contains the method its handler added, executable after reload, and a class carrying no handled annotation is left byte-for-byte as it was on disk.

### ENGINE-RUN-6 — Run writes every changed class back to its source file and nothing else
- **kind:** req
- **depends:** ENGINE-TRACKING-1, FRAMEWORK-TRACKING-3, FRAMEWORK-TRACKING-6

After the pass, `run` regenerates each changed class and overwrites its source file; two edited classes in one run are both rewritten. A class that was selected but whose builder was never mutated is registered in the world but is never rewritten and stays byte-for-byte on disk.

### ENGINE-RUN-7 — Nothing is written during the pass and each changed class is written once
- **kind:** info
- **depends:** ENGINE-RUN-6, FRAMEWORK-TRACKING-3, FRAMEWORK-TRACKING-7, BYTECODE-RELOCATION-1

Write-back is write-once-at-end: after the whole per-class pass the engine walks the changed entries, in registration order, and regenerates each exactly once. Regeneration copies a class's opaque method bodies verbatim from its original bytes and passes the per-class remap of relocated bodies (BYTECODE-RELOCATION-1), the external-call resolver and the constructor resolver to the `kekrop-bytecode` write overload.

### ENGINE-RUN-8 — The engine never classloads a target class under classesDir
- **kind:** req
- **depends:** FRAMEWORK-MATCHING-2

Selection, dispatch and write-back complete for edited and read-only target classes without any attempt to classload either: every class is read as bytes through the Class-File API. This is a framework architecture invariant.

### ENGINE-RUN-9 — module-info.class and package-info.class are not walked as classes
- **kind:** info
- **depends:** BYTECODE-MODULES-1

`run` excludes `module-info.class` and `package-info.class` from the class walk, because their names contain a hyphen and are not valid qualified names, so `KekropClassBuilder` would reject them. The module descriptor travels the separate `readModule`/`writeModule` path of `kekrop-bytecode`; `package-info` carries no class to process.

### ENGINE-RUN-10 — EngineInput carries the classes folder, the handler class loader and an optional write listener
- **kind:** req

`EngineInput` is immutable and carries the compiled-classes folder, the class loader the handlers come from and, optionally, a `WriteListener`. The run calls the listener before each class, resource or build artifact it writes; if the listener fails, the run fails and that file is not written.

### ENGINE-RUN-12 — EngineException is an unchecked build-time failure that can retain a cause
- **kind:** req

`EngineException` is unchecked and can retain a cause. It is unchecked on purpose: these are hard configuration or environment failures none of which a caller can recover from at runtime, so checked signatures would only spread `throws` noise.

### ENGINE-RUN-13 — Every stage that can fail is wrapped into an EngineException naming the class and the stage
- **kind:** info

Walking the folder, scanning a class for annotations, reading a class into the model, regenerating a changed class, and writing a class, resource or artifact each surface as a located `EngineException` that keeps the underlying exception as its cause. Chain, neighbor, resolver and desugar failures name their own subject in the same way.

### ENGINE-RUN-14 — The external-call and constructor resolvers are per-run locals, not fields
- **kind:** info

`run` builds `ClasspathExternalCallResolver` and `ClasspathConstructorResolver` from the run's class loader as locals. Each holds a per-run memo, and the engine is stateless across runs, so a field would leak one run's memo into the next.

### ENGINE-RUN-15 — The end-of-run write-back is not atomic
- **kind:** info
- **depends:** ENGINE-RUN-2, ENGINE-RUN-6, ENGINE-MANIFEST-4

Known limitation: changed classes are written one at a time in registration order, then the registered resources, then the registered build artifacts. A failure part-way (a class that fails to regenerate, an I/O error) fails the run with an `EngineException` and can leave some files written and the rest not; nothing is rolled back. Each class or resource file is replaced in one step, so it holds its former bytes or the complete new ones, never a part; what was written is already recognized by the manifest (ENGINE-MANIFEST-4). A target that is a symbolic link is followed, not replaced by a file. A file is staged outside the output directory, or beside its target where the two are on different file systems (a mounted or relocated output directory), and moved from there.

### ENGINE-RUN-16 — A failure thrown by a handler propagates unwrapped and aborts the run before anything is written
- **kind:** req
- **depends:** ENGINE-RUN-13, ENGINE-RUN-7

A `RuntimeException` thrown by `Handler#handle` or `Handler#runComplete` leaves `KekropEngine.run` as it is, not wrapped into an `EngineException`, and aborts the run before write-back, so no class, resource or build artifact of that run is written. Chain, scan, read, regenerate and write failures are wrapped (ENGINE-RUN-13); handler failures are not.

### ENGINE-RUN-17 — The order in which classes are processed is not deterministic
- **kind:** info
- **depends:** ENGINE-CHAIN-1

The classes under `classesDir` are processed in the order the directory walk lists them, which is not sorted and not guaranteed. The handler order is deterministic (ENGINE-CHAIN-1); the order across classes is not, so a handler's result must not depend on the order in which it is dispatched for different classes.
