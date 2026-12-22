### BYTECODE-CONSTRUCTORS-1 — An explicit constructor invocation is two model nodes whose target the emitter derives
- **kind:** req

`SuperConstructorInvocation` and `ThisConstructorInvocation` (`kekrop-model`, separate packages) each carry an argument list only. The emitter derives the target: `super` targets the owner's superclass (or `java/lang/Object`), `this` the owner itself. It lowers to `aload_0`, the arguments left to right, then `invokespecial <target>.<init>(argDescriptors)V`. Max stack is tracked as for `new`, a category-2 argument counting two slots.

### BYTECODE-CONSTRUCTORS-2 — A default constructor is the body of one super invocation with no arguments
- **kind:** req
- **depends:** BYTECODE-CONSTRUCTORS-1

It lowers to `aload_0; invokespecial <super>.<init>()V` followed by `return`. The model also allows an empty constructor body (`KekropConstructorBuilder` defaults `statementList` to empty), so the node is the faithful, not the only, representation.

### BYTECODE-CONSTRUCTORS-3 — The init descriptor of an explicit invocation is synthesised from the argument expression types
- **kind:** req
- **depends:** BYTECODE-CREATION-1, BYTECODE-OPERATORS-1

The descriptor is built from the argument expression types with return `V`, the same rule `new T(args)` follows (BYTECODE-CREATION-1). Under the writer's no-implicit-promotion discipline (BYTECODE-OPERATORS-1) each argument's static type must match the target constructor's formal parameter exactly, no widening and no boxing, or the call resolves to no constructor at link time. An argument whose precise type is not tracked (`null`, `this`, `super`, reported as `Ljava/lang/Object;`) therefore works only against an `Object` formal. Any future fix belongs to `new T(args)` and this path at once.

### BYTECODE-CONSTRUCTORS-5 — Arguments of an explicit invocation must be frame-free, and branching forms are rejected fail-fast
- **kind:** req
- **depends:** BYTECODE-CONSTRUCTORS-3

Until `invokespecial <init>` completes, slot 0 holds an uninitialized `this`, which a stack-map frame must type as `uninitializedThis` (JVMS §4.10.1.4), and the operand stack is not empty. The lowering describes neither, so an argument needing a frame (a ternary, a comparison, `&&`/`||`) throws `BytecodeException` instead of a silently invalid `StackMapTable` (the defect would surface as a verification failure in `ClassFile.verify` or a `VerifyError` at load).

### BYTECODE-CONSTRUCTORS-6 — The frame guard is structural, not a list of expression kinds
- **kind:** info
- **depends:** BYTECODE-CONSTRUCTORS-5

The per-body lowering context carries a "frames blocked" reason, set while the arguments of `super(...)`/`this(...)` and the statements before that invocation are lowered. Every construct that branches calls one guard before it binds its first branch target, and the guard throws `BytecodeException` with the reason while it is set, so no branching form is listed by kind.

### BYTECODE-CONSTRUCTORS-7 — A statement that needs a stack-map frame before an explicit constructor invocation is rejected, a permanent limit
- **kind:** req
- **depends:** BYTECODE-CONSTRUCTORS-5, BYTECODE-CONSTRUCTORS-9

A frame-needing statement placed before `super(...)`/`this(...)`, for example `int x = cond ? 1 : 2; super();`, is rejected with `BytecodeException`, so no constructor is written whose bytecode fails `ClassFile.verify` or fails at load. This is a permanent limit; the workaround is BYTECODE-CONSTRUCTORS-9.

### BYTECODE-CONSTRUCTORS-9 — Handler authors hoist a branching computation into a static helper
- **kind:** info
- **depends:** BYTECODE-CONSTRUCTORS-7

Workaround: call a `static` helper method as the initializer or argument. A local is no escape hatch, because a local cannot be assigned before `super()`/`this()` either.

### BYTECODE-CONSTRUCTORS-10 — A this or super receiver in a static enclosing member is rejected fail-fast
- **kind:** req

In an instance member local slot 0 holds `this`; in a `static` method and in `<clinit>` it holds the first parameter or nothing, so an unguarded `ALOAD 0` for a `this`/`super` receiver loads the wrong value. The build fails with a `BytecodeException` naming the member. This covers the `this`/`super` receiver branches (modelled call, external call and field access alike) and the `aload_0` opening an explicit `super(...)`/`this(...)`. A handler that builds a static method body must not put either in it.

### BYTECODE-CONSTRUCTORS-11 — The static-receiver guard is a method on the shared lowering context, not per call path
- **kind:** info
- **depends:** BYTECODE-CONSTRUCTORS-10

The enclosing member's staticness travels with its human-readable label as one value (`EnclosingMember`) from `MethodEmitter` into `LoweringContext`, and the check is a method on that context. A new emitter that reaches slot 0 must call it too: the context is the single place that knows the answer.
