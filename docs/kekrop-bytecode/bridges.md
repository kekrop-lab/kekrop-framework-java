### BYTECODE-BRIDGES-1 — read skips every ACC_BRIDGE method before any subtype dispatch
- **kind:** req

The read of each `MethodModel` tests `ACC_BRIDGE` first and skips the method when it is set, so the method never reaches a builder. Types that carry a colliding bridge (`java.lang.String`, `java.util.LinkedHashSet`) read without throwing, and `HashSet` and `TreeSet` keep reading. `ACC_SYNTHETIC` is deliberately not the test: every real bridge carries it, but so do lambda-desugared methods, private-access accessors and enum helpers, which are real callable members that stay in the model.

### BYTECODE-BRIDGES-2 — write re-emits every bridge present in the original bytes verbatim, with its source access
- **kind:** req
- **depends:** BYTECODE-BRIDGES-1, BYTECODE-RELOCATION-5, BYTECODE-OPACITY-5

`ClassEmitter#collectBridgeSources` scans the original class bytes for every `ACC_BRIDGE` method and adds it to the `opaqueSources` map, so the pass-through of BYTECODE-OPACITY-5 forwards it with its `Code` unchanged. A bridge has no modelled header, so its target access is the source's own full bitset; the body-coupled flag check agrees trivially (BYTECODE-RELOCATION-5) and the reconstructed header is byte-identical. A bridge is never relocated (the remap is a model-driven transform and a bridge is never modelled), and a newly generated class has no original bytes and no bridges.

### BYTECODE-BRIDGES-3 — A bridge collides with the method it bridges when they differ only in return type
- **kind:** info
- **depends:** BYTECODE-BRIDGES-1, BYTECODE-MODIFIERS-7

A compiler bridge has no home in the model (BYTECODE-MODIFIERS-7). Read as an ordinary `KekropPlainMethod`, it collides with the bridged method whenever both share name and parameter list and differ only in return type (covariant return under a type-variable bound). `KekropClassBuilder#withMethod`'s duplicate check compares name and parameter list only, deliberately ignoring return type (`KekropPlainMethod#equals`), so the class could not be represented and `read` threw.

### BYTECODE-BRIDGES-4 — The bridge collision occurs on String.resolveConstantDesc and LinkedHashSet.reversed
- **kind:** info
- **depends:** BYTECODE-BRIDGES-3

The collision occurs for `java.lang.String#resolveConstantDesc` (`(Lookup)String` against the bridge `(Lookup)Object`) and `java.util.LinkedHashSet#reversed` (`()SequencedSet` against `()SequencedCollection`). `java.util.TreeSet` declares no colliding pair, not because bridges are absent.

### BYTECODE-BRIDGES-5 — A re-emitted bridge's forwarding target is never checked for existence
- **kind:** info
- **depends:** BYTECODE-BRIDGES-2

Known limitation: `collectBridgeSources` copies a bridge verbatim without verifying that the method it forwards to is still present. A handler that removes or renames that target yields a class that passes the shared verification helper over `ClassFile.verify` (which never checks that a referenced member exists) and fails at runtime with `NoSuchMethodError` or `AbstractMethodError` at the first call through the bridge, with no build-time diagnostic. A write-side existence check is not possible at this layer: a bridge target need not be declared on the same class (it can be inherited from a superclass or be an interface default method), and `kekrop-bytecode` is a stateless per-class translator with no view of the type hierarchy.

### BYTECODE-BRIDGES-8 — Delegation adds no risk to the bridge target
- **kind:** info
- **depends:** BYTECODE-BRIDGES-5, ENGINE-RELOCATION-1, FRAMEWORK-OPACITY-5

The relocation of a body into a helper (ENGINE-RELOCATION-1) frees a name by moving the real body to a differently named helper, and its callers always add a freshly generated wrapper under the original name in the same handler invocation (FRAMEWORK-OPACITY-5), so a bridge forwarding to that name still resolves.

### BYTECODE-BRIDGES-9 — A write without original bytes silently drops a bridge
- **kind:** info
- **depends:** BYTECODE-BRIDGES-2

`write(model)` and a `write(model, WriteOptions)` whose options carry no original bytes give `ClassEmitter` no original bytes to reconstruct a bridge from, so they omit any bridge the original had, with no exception; no code guard is possible without the bytes. A model built from scratch may be written without original bytes, while a model that came from `read` must be written through `write(model, WriteOptions)` with the exact bytes it was read from.

### BYTECODE-BRIDGES-10 — The engine write-back always supplies the original bytes, so the silent drop does not reach production
- **kind:** info
- **depends:** BYTECODE-BRIDGES-9, FRAMEWORK-OPACITY-5

`KekropEngine#writeBack` supplies `entry.originalBytes()` for a bytecode-derived entry; only a from-scratch entry, which cannot carry a bridge, has a null one. The risk is reachable only by a direct caller of a bytes-less overload on a model it read itself.

### BYTECODE-BRIDGES-12 — No bridge is ever synthesized
- **kind:** info
- **depends:** BYTECODE-BRIDGES-2

A bridge that ought to exist because a handler added a covariant override does not appear in the output; only a bridge already present in the source survives. So a handler that adds a method implementing or overriding a supertype method of another erasure (for `Supplier<T>`, a `T get()` with `T extends Number`; for `Supplier<String>`, a `String get()`) writes the erased form, `Object get()`, itself; otherwise the class verifies and the call through the supertype fails with `AbstractMethodError`.
