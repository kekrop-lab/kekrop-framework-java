### ENGINE-RELOCATION-1 — Context.relocateBodyToHelper moves an opaque method body verbatim into a renamed helper
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-4, FRAMEWORK-OPACITY-5, MODEL-BUILDERS-6, BYTECODE-RELOCATION-1, MODEL-BUILDERS-10

The write-side primitive of the method-body-opacity delegation transform: on the class being handled it removes `method` through the neutral structural `withoutMethod` (MODEL-BUILDERS-6), adds a helper under `helperName` with the same signature and modifiers carrying the same opaque body, records `helperKey <- originalKey` (`name + descriptor`) in the run's per-class remap table (BYTECODE-RELOCATION-1), and marks the class changed. The original name is then free, so the handler adds its generated wrapper through the ordinary builder path. The helper is a copy of the original method under the new name (MODEL-BUILDERS-10), so the body stays opaque and the write-side remap treats it as a verbatim copy.

### ENGINE-RELOCATION-2 — A relocated body keeps running under the helper while a generated wrapper delegates to it
- **kind:** req
- **depends:** ENGINE-RELOCATION-1

End to end through `run`, relocating `m`'s opaque body into `m$original` and adding a generated `m` wrapper that delegates to it yields a class that passes the shared verification helper over `ClassFile.verify`, reloads, and whose `m()` returns what the wrapper computes from the relocated body's result: the body is relocated verbatim and the wrapper added. A local or anonymous class declared in the moved body keeps its private access both ways, and its `getEnclosingMethod()` answers the method under its source name, the wrapper, never the helper.

### ENGINE-RELOCATION-3 — Relocating onto a helper name that already exists fails fast
- **kind:** req
- **depends:** ENGINE-RELOCATION-1, FRAMEWORK-OPACITY-6

Before any mutation the operation reads the accumulated model (a pure read, which never marks the class changed) and throws `EngineException` naming the colliding `helperKey` when a plain method with the helper's name and descriptor already exists. It never silently overwrites or shadows a method. Model equality is name plus parameters, so an equal method is exactly a name-and-descriptor collision. Choosing a free helper name (the `$original` scheme) is the caller's job.

### ENGINE-RELOCATION-4 — A method with a parameter or return type that is a type variable or an array of one is refused
- **kind:** req
- **depends:** ENGINE-RELOCATION-8, FRAMEWORK-OPACITY-6

Relocation throws `EngineException` when a parameter type or the return type is itself a type variable or an array of one (`T`, `T[]`), whether the class or the method declares it. A type variable only inside type arguments (`List<T>`, `<U> int count(List<U>)`) is accepted and the method is wrapped.

The message, with no term of the engine's internals, names the class, the method and the refused parameter or return type, says that a type variable (or an array of one) is what is refused while one inside type arguments is fine, and says what to do: give that position a type that is not a type variable, or leave the method unwrapped by removing what asks a handler to wrap it.

### ENGINE-RELOCATION-5 — Relocation on a class that is not a plain class is rejected fail-fast
- **kind:** req
- **depends:** ENGINE-RELOCATION-1, FRAMEWORK-OPACITY-6

`KekropEnum`, `KekropInterface` and `KekropRecord` all extend `KekropClass<KekropPlainMethod>`, so a member-level dispatch can reach the operation on such a class. The operation reads the cursor model (a pure read) and throws `EngineException` naming the class kind, with no `ClassCastException` in the cause chain.

### ENGINE-RELOCATION-8 — The remap key is formed with the public TypeMapper, which rejects a type variable and an array of one
- **kind:** info
- **depends:** ENGINE-RELOCATION-1

The engine derives `name + descriptor` itself with the public `org.kekrop.bytecode.type.TypeMapper`, which maps a parameterised type to its raw type and rejects a type variable, also as an array component. For every signature it accepts, parameterised types included, the key is bit-identical to the bytecode write side's erased key. The private erased-descriptor logic (`DescriptorErasure`) stays internal to `kekrop-bytecode` and is not exposed.

### ENGINE-RELOCATION-9 — Constructors and static initializers are excluded structurally
- **kind:** info
- **depends:** ENGINE-RELOCATION-1

The parameter type is `KekropPlainMethod`; a `KekropConstructor` and a `KekropStaticInitializer` are separate model types that can never be a `KekropPlainMethod`, so they cannot reach the operation by construction: no runtime guard and no wider parameter type. `<init>` and `<clinit>` cannot be renamed and invoked as a normal method, so body wrapping is unsupported on them by design.

### ENGINE-RELOCATION-10 — A self-recursive relocated body goes through the wrapper on every call
- **kind:** info
- **depends:** ENGINE-RELOCATION-1, FRAMEWORK-OPACITY-8, BYTECODE-OPACITY-11

The moved body's self-call targets the original name, which is the wrapper, so each recursive call is wrapped. This is intended: every call is an execution of the method (FRAMEWORK-OPACITY-8, BYTECODE-OPACITY-11), and the engine does not rewrite the moved body's calls.

### ENGINE-RELOCATION-11 — Relocation marks the class changed
- **kind:** req
- **depends:** ENGINE-TRACKING-1

`relocateBodyToHelper` requests the builder and calls real mutators (`withoutMethod`, `withMethod`), so the class is genuinely changed when the call returns, unlike a bare `editClass()` request.
