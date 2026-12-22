### BYTECODE-OPACITY-1 — An existing method body is an opaque block and the translator has no decompiler
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-1, MODEL-LAMBDA-1

The framework rule (FRAMEWORK-OPACITY-1) applies to the translator as follows. The model is source-level (an AST of Java) while bytecode is JVM-level (stack instructions), so the translator splits in two. Structural nodes (header, modifiers, fields, method signatures, throws, annotations, generic signatures, nesting, modules) are losslessly round-trippable. Behavioural nodes (method bodies, field initializer expressions, initializer blocks) are write-only AST for handler-generated bodies; on read, `kekrop-bytecode` builds no `KekropStatement`/`KekropExpression` tree for an existing body, and it has no lambda emitter (MODEL-LAMBDA-1).

### BYTECODE-OPACITY-2 — The wrapper that delegation needs is generated model AST lowered by the write side
- **kind:** info
- **depends:** BYTECODE-OPACITY-1, FRAMEWORK-OPACITY-4, FRAMEWORK-OPACITY-7, BYTECODE-LOWERING-1, BYTECODE-RELOCATION-1

Why behaviour changes only by delegation, and why wrap-in-try is impossible, is FRAMEWORK-OPACITY-4 (constructors: FRAMEWORK-OPACITY-7). The kekrop-bytecode part: the fresh wrapper is built as model AST and lowered by the write-side compiler (BYTECODE-LOWERING-1), while the moved body reaches its helper through the verbatim copy with a rename (BYTECODE-RELOCATION-1).

### BYTECODE-OPACITY-3 — The opaque body is marked by the UnparsedStatement model node, and the write facade takes the original bytes
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-3, FRAMEWORK-MODULES-1, BYTECODE-FACADE-7

Model and class-file layer stay separate (FRAMEWORK-MODULES-1), so the opaque block lives only inside the translator and engine and the model carries a marker free of class-file types: the node `UnparsedStatement` (`org.kekrop.model.ast.statement.unparsed`). A concrete method whose body is a single `UnparsedStatement` is opaque. A node, rather than a boolean "did-we-parse" flag, keeps the body always in `statementList` as ordinary AST and keeps translation-process concepts out of the model; the node holds no bytecode.
The matching write side is `write(model, WriteOptions)` with the original bytes in the options (BYTECODE-FACADE-7).

### BYTECODE-OPACITY-4 — read maps concrete methods, constructors and static initializers of a plain class or record to opaque bodies
- **kind:** req
- **depends:** BYTECODE-OPACITY-3

The carrier is `KekropPlainClass` and `KekropRecord` (its methods, constructor(s) and static initializer). Concrete members of an enum, an interface (a default method included) and an annotation type stay skipped on read.

### BYTECODE-OPACITY-5 — write passes each opaque method body through from the original bytes and regenerates the rest from the model
- **kind:** req
- **depends:** BYTECODE-OPACITY-3

The class is written in one pass over a constant pool shared with the original bytes (`ConstantPoolBuilder.of(original)`), so the pool indices inside a passed-through body stay valid. The structural parts (header, fields, method signatures, annotations) are regenerated from the model, so a handler's structural edits take effect, while the `Code` attribute of each opaque method, with its `StackMapTable`, exception table and debug attributes, is taken from the original method without re-encoding and is byte-identical to it. Overloaded methods are matched by name and descriptor.

### BYTECODE-OPACITY-6 — Writing a model that has an opaque body without the original bytes fails with BytecodeException
- **kind:** req
- **depends:** BYTECODE-OPACITY-5, BYTECODE-FACADE-2

`write(model)` and `write(model, WriteOptions)` with no original bytes in the options throw `BytecodeException` when the model carries an opaque body, with the message pointing at `write(model, WriteOptions)` with original bytes; there is nothing to copy the body from. The same holds when a relocation remap is supplied.

### BYTECODE-OPACITY-7 — A model without an opaque body writes without original bytes
- **kind:** req
- **depends:** BYTECODE-OPACITY-6

A fully generated class needs no bytes: `originalBytes` may be `null` exactly when the model carries no opaque body.

### BYTECODE-OPACITY-8 — The oracle differs for opaque and generated bodies
- **kind:** info
- **depends:** BYTECODE-OPACITY-1

For an opaque body the check is byte equality of its `Code` attribute between the original and the output of `write(read(bytes))`, the relocated body included, plus the shared verification helper over `ClassFile.verify` and class load and execute, not AST identity: one program has many source forms at one bytecode. For a handler-generated body there is no read side, so the oracle is execution (build the AST, `write`, the helper, load, invoke, assert behaviour), not a round trip. Structural nodes keep model equality.

### BYTECODE-OPACITY-10 — Opaque-body copying is wider than the plain-class-only delegation
- **kind:** info
- **depends:** BYTECODE-OPACITY-4, FRAMEWORK-OPACITY-6

Delegation refuses a non-plain class (FRAMEWORK-OPACITY-6, an engine behaviour). The write side is wider: opaque-body copying covers a record, while an enum or interface has no write-side opaque-body, field or constant emitter.

### BYTECODE-OPACITY-11 — The pass-through never rewrites the body's own calls, so a self-recursive call goes through the wrapper
- **kind:** info
- **depends:** BYTECODE-RELOCATION-1, FRAMEWORK-OPACITY-8

A relocated body keeps its `Code` byte-identical and only the method header is renamed (BYTECODE-RELOCATION-1) and leaves the instructions untouched, so a self-recursive call reaches the wrapper, as FRAMEWORK-OPACITY-8 intends: every call is an execution of the method, and every entry into it is wrapped.

### BYTECODE-OPACITY-12 — A write never drops a member silently
- **kind:** req
- **depends:** BYTECODE-OPACITY-4, BYTECODE-OPACITY-5

When an opaque body of the model matches no method of the original bytes, the write fails with a `BytecodeException` that names the class and the method, instead of writing a class without it. A write with the original bytes also fails, naming the class and the member, when the original interface, enum or annotation type has a concrete member (BYTECODE-OPACITY-4) or a field that the read skipped and the written class would lack it: a default, static or private interface method, an enum's body members, a static initializer, a constant such as `int C = 3`. A class file patched only for its nest is not rewritten and is not concerned.
