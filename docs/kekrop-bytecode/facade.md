### BYTECODE-FACADE-1 — BytecodeMapper is the single public translator facade
- **kind:** info
- **depends:** BYTECODE-STRUCTURE-1, BYTECODE-FACADE-7, BYTECODE-MODULES-1

`BytecodeMapper` reads a class into the model, writes a model back to bytes (BYTECODE-FACADE-7) and reads and writes a module descriptor (BYTECODE-MODULES-1); the probes, the `*Probe` classes, each cheaply read one kind of information from class bytes without building the model. The per-node visitors and emitters are internal behind the facade; tests and callers target the facade.

### BYTECODE-FACADE-2 — Every read, write and probe failure surfaces as the unchecked BytecodeException
- **kind:** req
- **depends:** BYTECODE-FACADE-1

`BytecodeException` is the only failure type the facade and every probe (a `*Probe` class) throw. Malformed or unsupported input, which the Class-File API rejects with an unchecked JDK exception, is wrapped with a clear message and the underlying cause; a model that cannot be emitted to valid bytecode also throws it. A `BytecodeException` raised inside is rethrown as is, never double-wrapped.

### BYTECODE-FACADE-3 — A failed read or write yields no partial result
- **kind:** info
- **depends:** BYTECODE-FACADE-2

A failed `read` or `write` returns nothing: no half-built model and no half-written `byte[]`. The invariant follows from construction (the translator is stateless and every failure path throws before any result exists).

### BYTECODE-FACADE-4 — The translator is stateless and per-class
- **kind:** req
- **depends:** BYTECODE-FACADE-1

One call handles one class and the translator keeps no state between calls: two calls never influence each other, so a `BytecodeMapper` instance can be reused for any number of classes of any kind, or created per call.

### BYTECODE-FACADE-5 — The engine is the consumer; handlers never see the Class-File API
- **kind:** info
- **depends:** BYTECODE-FACADE-1, BYTECODE-TYPES-1

The caller is `kekrop-engine`: `read` runs during the scan/load phase, `write` at the very end. Handlers only see the `KekropClass` model, so the translator owes the engine one thing: a faithful model in and faithful bytecode out.
Public model names are dotted (`com.example.Foo`), bytecode uses internal names and descriptors; the boundary conversion is the translator's job, never the caller's (BYTECODE-TYPES-1).

### BYTECODE-FACADE-6 — write regenerates the whole class from the model, and unmodelled attributes are not reconstructed except the carried-over ones
- **kind:** info
- **depends:** BYTECODE-FACADE-1, BYTECODE-GAPS-2, BYTECODE-NESTING-6, FRAMEWORK-TRACKING-7, FRAMEWORK-TRACKING-8, BYTECODE-OPACITY-5, BYTECODE-VERSION-1

`write` is whole-class regeneration in one pass, not a patch: the structure is generated from the model, an opaque body is passed through from the original bytes over a shared constant pool (BYTECODE-OPACITY-5), and the version is the original's or 69 for a created class (BYTECODE-VERSION-1). Identity and overwrite semantics live in the engine; the mapper only turns one model into one `byte[]`. Attributes the model does not capture are not reconstructed, except those a write with original bytes carries over (BYTECODE-GAPS-2, BYTECODE-NESTING-6); the loss of the rest is accepted and is why the engine re-emits only changed classes (FRAMEWORK-TRACKING-7, FRAMEWORK-TRACKING-8).

### BYTECODE-FACADE-7 — The write facade is two overloads: write(model) and write(model, WriteOptions)
- **kind:** info
- **depends:** BYTECODE-FACADE-6, BYTECODE-OPACITY-3, BYTECODE-CALLS-2, BYTECODE-CREATION-6

`write(model)` writes a fully generated class: it has no original bytes and no resolvers. `write(model, WriteOptions)` takes every optional input in the `WriteOptions` record: the original class bytes (absent only where the model carries no opaque body, BYTECODE-OPACITY-3), an opaque-source remap (an empty remap behaves like no remap), an `ExternalCallResolver` (default `ExternalCallResolver.FAIL_FAST`, BYTECODE-CALLS-2), a `ConstructorResolver` (default `ConstructorResolver.PERMISSIVE`, BYTECODE-CREATION-6) and a `java.lang.classfile.ClassHierarchyResolver`. No other `write` overload exists.

### BYTECODE-FACADE-9 — Only the facade, WriteOptions, the probes, the exception, the resolver interfaces and two records are the published API
- **kind:** info
- **depends:** BYTECODE-FACADE-1

The published API is `BytecodeMapper` (but not its `patchNesting` method), `WriteOptions`, `AnnotationProbe`, `DeclaredMethodProbe`, `UnmodelledMemberProbe`, `RepeatableProbe`, `BytecodeException`, the `ConstructorResolver` and `ExternalCallResolver` interfaces, and the `DeclaredMethod` and `UnmodelledMember` records. The other public types, those of the `read`, `write`, `modifier` and `type` packages (the `*ModelVisitor` readers, the emitters, `ModifierMapper`, `TypeMapper`), are public only because `kekrop-engine` uses them across packages. They are internal and not a stable contract, and keep their names. `patchNesting` and the `NestingPatch` record are internal in the same way, public only because `kekrop-engine` uses them.

### BYTECODE-FACADE-10 — WriteOptions holds the original bytes by reference and the caller must not mutate them
- **kind:** info
- **depends:** BYTECODE-FACADE-7

`WriteOptions` stores `originalBytes` as given and returns the same array from its accessor, with no defensive copy. The caller must not mutate the array while the options are in use. Only the relocation remap is copied immutably.

### BYTECODE-FACADE-8 — Emitted classes must pass ClassFile.verify, which emit itself does not run
- **kind:** info
- **depends:** BYTECODE-FACADE-6, BYTECODE-TESTING-1, BYTECODE-BRIDGES-5, BYTECODE-CREATION-4

Every produced `byte[]` must be JVM-valid and pass the shared verification helper over `ClassFile.verify` before any classloading. `ClassEmitter` does not run the verifier itself, because the helper is test-scoped (BYTECODE-TESTING-1). `ClassFile.verify` does not check linkage, so it cannot prove that a forwarded or referenced member exists (BYTECODE-BRIDGES-5, BYTECODE-CREATION-4).
