### BYTECODE-CREATION-1 — new T(args) lowers to NEW, DUP, the arguments and an invokespecial whose descriptor comes from the argument types
- **kind:** req
- **depends:** BYTECODE-OPERATORS-1, BYTECODE-CONSTRUCTORS-3

`NewExpression` names a type and argument expressions, not a resolved constructor, so the `<init>` descriptor is `ExpressionTypes.descriptorOf(argument)` per argument with return `V`, under the exact-match no-promotion rule of BYTECODE-OPERATORS-1. The explicit constructor invocation reuses the same rule (BYTECODE-CONSTRUCTORS-3)instead of a second path for the same shape.

### BYTECODE-CREATION-2 — Sized arrays use NEWARRAY, ANEWARRAY or MULTIANEWARRAY and the initializer form pushes the length first
- **kind:** req
- **depends:** BYTECODE-CREATION-1

One dimension gives `NEWARRAY` (primitive, JVMS `atype`) or `ANEWARRAY` (reference); two or more give `MULTIANEWARRAY`. Every dimension is guarded int-category (JVMS: array size is `int`). The initializer form `new T[]{...}` pushes the literal `length`, allocates the single dimension through the shared `emitArrayAllocation`, then per element `DUP; <index>; <element>; <typed>ASTORE`. Mixing explicit dimensions with an initializer fails fast as ambiguous.

### BYTECODE-CREATION-3 — Array element load and store share one typed ArrayAccess helper
- **kind:** req
- **depends:** BYTECODE-CREATION-2

Load and store both go through the `ArrayAccess` helper (typed `?ALOAD`/`?ASTORE`). The element type is the target's array descriptor minus the leading `[`, and the index is guarded int-category for the same JVMS reason as the allocation dimensions.

### BYTECODE-CREATION-4 — A synthesised descriptor can name a constructor that does not exist and still pass ClassFile.verify
- **kind:** info
- **depends:** BYTECODE-CREATION-1

An argument declared more specifically than the real constructor's formal parameter (a local declared `java.util.HashMap` handed to a constructor declaring `java.util.Map`) synthesises a descriptor naming an absent constructor. The class still emits and passes the shared verification helper over `ClassFile.verify` (it is structurally valid, merely referencing an absent member) and fails at load or execute time with `NoSuchMethodError`.

### BYTECODE-CREATION-5 — A new expression's synthesised descriptor is checked through the ConstructorResolver before anything is emitted
- **kind:** req

`ExpressionEmitter#emitNew` builds the descriptor from the arguments, then asks `LoweringContext#constructorResolver()` whether a constructor with that descriptor exists on the target type. A `false` answer throws `BytecodeException` naming the emitting class, the target type and the descriptor. The check runs before `NEW`, `DUP` and the arguments are lowered, so a rejected `new` leaves the method visitor untouched (no partial output). The resolver is threaded through `BytecodeMapper.write(...)` like `ExternalCallResolver`.

### BYTECODE-CREATION-6 — The default ConstructorResolver is PERMISSIVE and the check is additive and opt-in
- **kind:** req
- **depends:** BYTECODE-CREATION-5

`ConstructorResolver#PERMISSIVE` accepts every descriptor and is what every `write` overload without a `ConstructorResolver` threads. A confirming resolver and no resolver at all produce identical output for the same model, byte for byte; a caller with classpath access supplies a real resolver and gets the build-time gate.

### BYTECODE-CREATION-7 — The two resolver seams default in opposite directions because only one of them is structurally mandatory
- **kind:** info
- **depends:** BYTECODE-CREATION-6, BYTECODE-CALLS-2

An `ExternalMethodInvocationExpression` cannot pick an opcode without a resolver, so `ExternalCallResolver.FAIL_FAST` is the default (BYTECODE-CALLS-2). A `NewExpression` lowers to a complete, self-consistent sequence with no resolver (the opcode is always `invokespecial`, the owner is the modelled type), and forcing every `write(...)` call site through a mandatory resolver would break every caller that builds a hand-written model with no classpath, for a check most of them cannot fail.

### BYTECODE-CREATION-9 — The write side cannot see another type's constructors, so the check needs a resolver
- **kind:** info
- **depends:** BYTECODE-CREATION-5, BYTECODE-CALLS-1, ENGINE-CONSTRUCTOR-12

`BytecodeMapper.write(...)` operates on exactly one `KekropClass` model per call; there is no channel to inspect another type's declared constructors, whether a freshly generated sibling not yet written, a neighbour already compiled in this build's output, or a JDK or dependency type. They are reachable only through the run's classpath or the engine's in-memory `ClassWorld`, which `kekrop-engine` owns (ENGINE-CONSTRUCTOR-12): the same reason `ExternalCallResolver` exists (BYTECODE-CALLS-1).

### BYTECODE-CREATION-10 — The engine builds and passes a ClasspathConstructorResolver on every run, so PERMISSIVE is not reachable in a real build
- **kind:** info
- **depends:** BYTECODE-CREATION-6, ENGINE-CONSTRUCTOR-12, ENGINE-CONSTRUCTOR-9, BYTECODE-GENERICS-12

`KekropEngine.run` builds a `ClasspathConstructorResolver` once per run, as a local, and passes it unconditionally to write-back (ENGINE-CONSTRUCTOR-12); it is the only production call site that builds a `ConstructorResolver`. The read model carries a constructor's generic parameter types (BYTECODE-GENERICS-12); the resolver erases them before it compares descriptors (ENGINE-CONSTRUCTOR-9), so it needs no model-free peek like `DeclaredMethodProbe`.

### BYTECODE-CREATION-11 — array.length has no model node and is deliberately absent
- **kind:** info
- **depends:** BYTECODE-CREATION-3

The model has no node for `array.length`. The system adds no node ahead of a concrete need.

### BYTECODE-CREATION-12 — An anonymous-class body in a new expression fails fast in the emitter
- **kind:** req

`ExpressionEmitter` rejects `new T(){...}` with `BytecodeException` rather than partially lowering it . It is the backstop for an un-desugared body reaching the emitter: the engine-side desugar lowers an anonymous class to a named synthetic nested class, captures included.
