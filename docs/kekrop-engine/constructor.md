### ENGINE-CONSTRUCTOR-2 — The resolver accepts a descriptor the target declares and rejects one it does not
- **kind:** req

`ClasspathConstructorResolver.exists` returns `true` when the constructed plain class declares a constructor whose `(params)V` descriptor equals the synthesised one, and `false` for a mismatch such as a body handing a `HashMap` to a constructor declaring `java.util.Map`.

### ENGINE-CONSTRUCTOR-3 — An absent owner and a non-plain-class owner are skipped permissively
- **kind:** req
- **depends:** ENGINE-CONSTRUCTOR-5

When the constructed type's `.class` is not served by the class loader, or it reads as something other than a plain class (record, enum, interface, annotation), `exists` returns `true` (the check is skipped), never `false` and never a thrown failure.

### ENGINE-CONSTRUCTOR-4 — A malformed owner class fails fast with a located EngineException
- **kind:** req
- **depends:** ENGINE-CONSTRUCTOR-5

A constructed type whose `.class` is present but malformed or unsupported is a real defect on the classpath, not an absence, and raises an `EngineException` naming the owner, as `ClasspathExternalCallResolver` does for a malformed owner.

### ENGINE-CONSTRUCTOR-5 — The constructor resolver skips what it cannot see because it is additive and opt-in
- **kind:** info

This is a deliberate divergence from the external-call resolver's fail-fast on an absent owner. `ExternalCallResolver` fills a mandatory seam (`FAIL_FAST` is its only alternative), while `ConstructorResolver` is additive and opt-in by contract (`PERMISSIVE` is the default a caller gets for free). A resolver that rejects a legitimate construction because it could not find the type is worse than no resolver, so a case it cannot see falls back to permissive behaviour instead of manufacturing a false build failure.

### ENGINE-CONSTRUCTOR-6 — The constructor resolver mirrors the external-call resolver mechanics on purpose
- **kind:** info

Same package, same no-classload read (`classLoader.getResourceAsStream(ownerInternalName + ".class")`), same per-run memo shape (`Map<String, KekropClass<?>>`, owner key, successful reads only; an absent owner is retried). Mirroring prevents the same class of defect from a second, subtly different resolution path; it is the fix for that pattern, not a style preference.

### ENGINE-CONSTRUCTOR-7 — The resolver never classloads the constructed type
- **kind:** req
- **depends:** ENGINE-CONSTRUCTOR-6

The target type's `.class` is read as a plain resource and turned into the model through `kekrop-bytecode`; the type is never classloaded.

### ENGINE-CONSTRUCTOR-8 — Each owner is read once per run
- **kind:** req
- **depends:** ENGINE-CONSTRUCTOR-6, ENGINE-CLASSPATH-1

A given owner's `.class` is read at most once across a run, through the shared classpath cache (ENGINE-CLASSPATH-1), and parsed at most once.

### ENGINE-CONSTRUCTOR-9 — The constructor resolver matches the erased parameter types of the read model
- **kind:** info
- **depends:** ENGINE-EXTERNAL-7, BYTECODE-GENERICS-12

The read model carries a constructor's generic parameter types (BYTECODE-GENERICS-12), so `ClasspathConstructorResolver` compares descriptors over their erasure, a type variable erased to its bound, and resolves the same constructors as the class file declares. It reads `KekropPlainClass#getConstructorList()` directly: unlike a generic method (ENGINE-EXTERNAL-7), no `DeclaredMethodProbe` peek is needed.

### ENGINE-CONSTRUCTOR-10 — Three cases of the constructed type are covered and one is knowingly skipped
- **kind:** info
- **depends:** ENGINE-CONSTRUCTOR-12

A JDK or dependency type resolves through ordinary class-loader delegation. A neighbour already compiled to `classesDir` before the run and unmodified resolves the same way, since `classesDir` is on the run's compile classpath (`EngineInput#classLoader()`). A freshly generated sibling not yet flushed this run is knowingly skipped: `writeBack` writes changed entries one at a time in registration order, so a sibling registered later has no `.class` yet, and seeing it would need the in-memory `ClassWorld`, which this resolver deliberately does not read, to keep one resolution mechanism.

### ENGINE-CONSTRUCTOR-11 — A target that reads as a non-plain class has no constructor list to check
- **kind:** info
- **depends:** ENGINE-CONSTRUCTOR-10

The resolver checks the constructor list of a plain class only; a target that reads as a record, enum, interface or annotation type is skipped instead of guessed at.

### ENGINE-CONSTRUCTOR-12 — KekropEngine.run wires the resolver unconditionally, so no inert configuration remains
- **kind:** info
- **depends:** ENGINE-CONSTRUCTOR-2, BYTECODE-CREATION-5, BYTECODE-CREATION-6

`KekropEngine.run` is the only production call site that builds a `ConstructorResolver`, and it passes a real `ClasspathConstructorResolver` on every run, from the same `EngineInput#classLoader()` as the external-call resolver. No reachable "no resolver" state is left to guard, so no fail-fast or logged-warning branch exists: a caller would have to bypass `KekropEngine` and call `BytecodeMapper#write` directly, the separately documented opt-in surface of `kekrop-bytecode` (BYTECODE-CREATION-5, BYTECODE-CREATION-6).

### ENGINE-CONSTRUCTOR-13 — A generated new expression with a mismatched constructor fails the build naming the type and descriptor
- **kind:** req
- **depends:** ENGINE-CONSTRUCTOR-2

Through a live `KekropEngine.run` against a real compiled class with one constructor declaring `java.util.Map`, a generated body handing it a `HashMap`-declared local fails the run with an `EngineException` naming the type and the mismatched descriptor.

### ENGINE-CONSTRUCTOR-14 — A generated new expression with an exact constructor match builds and executes
- **kind:** req
- **depends:** ENGINE-CONSTRUCTOR-2

A generated body handing the same fixture a `Map`-declared local builds, and after reload the generated method executes and returns a real `MapConsumer` instance, so the exact-match path is shown to run and not merely to avoid throwing.
