### BYTECODE-RELOCATION-1 — A relocation remap copies a body under a different method name with the descriptor unchanged
- **kind:** req
- **depends:** BYTECODE-OPACITY-5

A relocation remap maps each relocated opaque body's target key (`name + descriptor` as emitted) to the source key it is copied from in the original bytes, so the body is emitted under a different method name. The descriptor is identical on both sides, so the relocated body is the pass-through of BYTECODE-OPACITY-5 under the target name: its `Code` attribute is byte-identical to the source's and only the method header differs. An opaque body absent from the remap keeps its own name, so an empty map behaves like no remap.

### BYTECODE-RELOCATION-2 — Two opaque bodies remapped to the same source key fail fast, and nothing more is validated
- **kind:** req

`ClassEmitter` throws `BytecodeException` ("a relocation remap must map distinct opaque bodies to distinct sources") because a duplicate would silently overwrite an earlier entry and drop a model-declared method. The module validates only source-key distinctness; broader remap correctness is the engine's responsibility.

### BYTECODE-RELOCATION-3 — An opaque method's header access follows the model, except the flags the model cannot express
- **kind:** req

An opaque body is copied verbatim but its header follows the model (the model owns the header, only the body is opaque). `ACC_SYNTHETIC`, `ACC_BRIDGE` and `ACC_VARARGS` are dropped on read, so the model cannot restate them; they are OR-ed back from the copied source (a `public static int sum(int... xs)` keeps its varargs mark), and the source's `Deprecated` attribute travels with the body. A relocated helper declared `private` in the model is emitted `private`, and an unchanged opaque method keeps its exact access flags. A constructor carries the modelled access. `<clinit>` is pinned to `ACC_STATIC` (JVMS §2.9.2). The writer never marks a generated helper `ACC_SYNTHETIC`: `KekropModifier` models Java language keywords, not raw bytecode flags.

### BYTECODE-RELOCATION-5 — A model that disagrees on a body-coupled flag over a copied body is rejected fail-fast
- **kind:** req

`ACC_STATIC`, `ACC_ABSTRACT` and `ACC_NATIVE` must agree between the model's target access and the source's. The writer throws, before the body is passed through, with a diagnostic naming the class, the member and the direction of the clash. The source's value is never taken silently, because the model asked for something the copy channel cannot deliver. `ACC_SYNCHRONIZED` is outside the mask (the JVM does the monitor from the flag), so flipping it over a copied body stays a legitimate model-driven change.

### BYTECODE-RELOCATION-7 — The static initializer is exempt from the body-coupled check
- **kind:** req
- **depends:** BYTECODE-RELOCATION-5

A static initializer's access is never a model claim: `ClassEmitter` pins it to `ACC_STATIC` by JVM rule, ignoring the model, and the read side does not record it. A legal class-file major version 50 or lower `<clinit>` without the flag therefore still round-trips instead of being rejected. `<init>` is unaffected (its masks always agree). Pinning is safe because `ACC_STATIC` on `<clinit>` is required only from class-file major 51 (JVMS §4.6) and a class initializer never has a receiver.

### BYTECODE-RELOCATION-8 — On the relocation path the diagnostic names the model's member and adds the source as provenance
- **kind:** req
- **depends:** BYTECODE-RELOCATION-5

The culprit is always the model's header, so the message names the target member; on the relocation path (`m$original` taken from `m`) it adds the source member.
