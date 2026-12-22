### FRAMEWORK-TRACKING-1 — One run-scoped ClassWorld holds the original models and on-demand builders for the whole pass
- **kind:** info

The engine builds one `ClassWorld` per `run`: a map from class name to its model and builder, plus the "changed" set. Every selected class is registered into it and all matching handlers work against that shared world. The model is read-only; every edit goes through builders. At the very end the engine walks only the changed set. There is no per-handler class-file round trip in which each handler re-reads the previous one's bytecode: the model is shared, and "what changed" is a mark in it.

### FRAMEWORK-TRACKING-2 — Requesting a builder does not by itself mark a class changed
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-1

A handler that asks the `Context` for a builder, looks at it and returns without calling a mutator leaves the class out of the changed set, and the class file is not rewritten. This applies equally to an entered class and to a lazily loaded neighbor.

### FRAMEWORK-TRACKING-3 — A class is changed once a mutator is called on its builder, and is rewritten exactly once after all handlers finish
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-1

The changed condition is `KekropClassBuilder.isMutated()`. After the per-class pass and the run-complete phase, the engine regenerates each changed class once (`builder.build()`, then the bytecode mapper's `write`) and overwrites its `.class` file. Several classes edited in one run are all rewritten.

### FRAMEWORK-TRACKING-4 — A class created through the context is born changed
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-1, FRAMEWORK-TRACKING-2

`Context.createClass(qName)` registers the new class as changed with no further mutation; the act of creation is the change. The engine writes it at the path derived from the qualified name, creating missing package folders. There is no request-then-mutate step for a from-scratch class, so FRAMEWORK-TRACKING-2 does not apply to it.

### FRAMEWORK-TRACKING-5 — A neighbor class from the classes folder is loaded on demand and changed only when its builder is mutated
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-2, FRAMEWORK-MATCHING-2, FRAMEWORK-TRACKING-12

A handler that needs a neighboring class found in the classes folder (with or without an annotation) asks the context for it by name; the engine reads it through the Class-File API only then, registers it unchanged, and reuses the same entry on a second request. Merely reading such a neighbor never marks it changed; editing it (mutating its builder) does, and the class is then rewritten. Nothing is built ahead of need. A neighbor found only on the compile classpath is read-only (FRAMEWORK-TRACKING-12).

### FRAMEWORK-TRACKING-6 — A class no handler mutated stays byte-for-byte on disk
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-3

A class without a handled annotation, a selected class whose builder was never mutated, and any class outside the changed set are never rewritten. Simple rule: builder mutated, rewrite; nobody touched it (or merely looked), leave the file as it was.

### FRAMEWORK-TRACKING-7 — Write is whole-class regeneration, not a byte patch
- **kind:** info
- **depends:** FRAMEWORK-TRACKING-3

`BytecodeMapper.write` rebuilds the entire `.class` from the model and the engine overwrites the file at the path derived from the qualified name. Existing members survive because the builder starts from the model that `read` already populated, so adding a method yields the existing members plus the new one. Identity is purely by the model: class by qualified name, method by name and parameters, field by name. No model-to-class-file correlation is kept; the Class-File API is used only inside `read` and `write`. Hence there is no "new class written beside the old": same name, same file, overwrite.

### FRAMEWORK-TRACKING-8 — Regenerating a class loses what the model does not capture, which is why untouched classes are never round-tripped
- **kind:** info
- **depends:** FRAMEWORK-TRACKING-7

Attributes the model does not hold (debug information, synthetic and bridge flags, class-file version) are dropped when a changed class is re-emitted. This is the second reason, beyond economy, to rewrite only changed classes: an untouched `.class` keeps its original bytes and never goes through the lossy round trip.

### FRAMEWORK-TRACKING-10 — Change tracking is per whole class, and any mutator call counts even if the value is unchanged
- **kind:** info
- **depends:** FRAMEWORK-TRACKING-3

A class is marked changed once any mutator is called on its builder, even when the value set equals the one it already held. There is no field-level mark: setting a field to the value it already held still counts.

### FRAMEWORK-TRACKING-11 — The engine reports what it does through EngineLog
- **kind:** info
- **depends:** FRAMEWORK-TRACKING-1

During a run the engine logs per handler the number of classes it ran against and the elapsed milliseconds, then one summary line of changed classes out of registered classes (plus a neighbor count when any neighbor was loaded), and warnings such as a dropped `after()` target. Finer method and field counts are what a handler reports through the `Context`, since only it knows what it touched. Under Maven the messages go through `MavenLogBridge`; in tests and `main()` the log is a plain console output.

### FRAMEWORK-TRACKING-12 — A neighbor found only on the compile classpath is read-only and can never be changed
- **kind:** req
- **depends:** FRAMEWORK-TRACKING-5, FRAMEWORK-MATCHING-2

A neighbor absent from the classes folder is read from the compile classpath as a plain resource, through the Class-File API, and registered read-only. `editNeighbor` on it fails fast with an `EngineException`, also after an earlier plain read and on repeated attempts, so the class never enters the changed set and is never written. A neighbor absent from both places fails with a located `EngineException`.
