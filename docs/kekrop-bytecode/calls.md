### BYTECODE-CALLS-1 — An external method invocation is lowered with the opcode supplied by the injected ExternalCallResolver
- **kind:** req
- **depends:** ENGINE-EXTERNAL-1, ENGINE-EXTERNAL-2, BYTECODE-ACCESS-1

`org.kekrop.bytecode.write.ExternalCallResolver` is a `@FunctionalInterface` `ExternalCallKind resolve(ExternalMethodInvocationExpression)` with `enum ExternalCallKind { STATIC, VIRTUAL, INTERFACE }`. `BytecodeMapper.write(model, originalBytes, resolver)` injects it. `ExpressionEmitter.emitExternalInvocation` lowers the receiver (instance kinds) and the arguments left to right, then the opcode from the resolved kind (`isInterface = kind == INTERFACE`); owner via `TypeMapper`, descriptor via `DescriptorErasure`.
A generated call of another class's method, external or modelled, never erases by the generated class's type parameters: a variable takes the bounds the callee's own declarations give it, `java.lang.Object` where none does, as for a field (BYTECODE-ACCESS-1).
It lowers in both positions: as a value or return (the erased return descriptor comes from `ExpressionTypes.descriptorOf`) and as a statement, discarding the produced value by width (`POP`, `POP2`, nothing for `void`).

### BYTECODE-CALLS-2 — Without a resolver an external invocation fails fast
- **kind:** req
- **depends:** BYTECODE-CALLS-1

An external invocation reached without an explicit resolver fails fast rather than inventing a dispatch: the default resolver is `ExternalCallResolver.FAIL_FAST`.

### BYTECODE-CALLS-4 — The engine owns the classpath-backed resolver and kekrop-bytecode never sees a foreign type
- **kind:** info
- **depends:** BYTECODE-CALLS-1, ENGINE-EXTERNAL-1, ENGINE-EXTERNAL-2

A real resolver owns the build classpath and reads the opcode from the foreign `.class` through `DeclaredMethodProbe`; it lives in `kekrop-engine` (`ClasspathExternalCallResolver`, built once per run and passed to write-back). `kekrop-bytecode` provides only the seam and the lowering and never classloads a foreign type.

### BYTECODE-CALLS-5 — An external super.m() call lowers to invokespecial on the declared owner
- **kind:** req
- **depends:** BYTECODE-CALLS-1

Super-ness is carried by the receiver, not by a flag: an `ExternalMethodInvocationExpression` whose `target` is a `SuperExpression` lowers to `invokespecial` on the node's declared `ownerType`, exactly as the modelled path does for a `SuperExpression` receiver. No model change is needed. It is load-bearing because `java.lang.Object` is always external: `super.toString()`, `super.equals(o)` and a correct `clone()`are expressible only through this mapping.

### BYTECODE-CALLS-6 — A resolver answers INTERFACE for a super receiver exactly when the named owner is an interface
- **kind:** req
- **depends:** BYTECODE-CALLS-5

For a `SuperExpression` receiver the opcode comes from the receiver, so the resolver's answer carries only the constant-pool interface flag: `INTERFACE` when the owner is an interface (the qualified `Iface.super.m()` form, where `invokespecial` must reference an interface member, JVMS §4.4.2), `VIRTUAL` otherwise. `STATIC` for a super receiver is a contract violation and the emitter rejects it fail-fast, as it rejects a missing receiver on any instance kind.

### BYTECODE-CALLS-7 — Two invokespecial hierarchy rules and nest membership are the model author's responsibility
- **kind:** info
- **depends:** BYTECODE-CALLS-5, BYTECODE-CALLS-10, BYTECODE-CONSTRUCTORS-10

The emitter sees one node, not the class hierarchy, so these fail far from their cause. Class owner: `ACC_SUPER` semantics are always in force (`ClassEmitter` writes `V25`), so selection re-bases on the direct superclass (JVMS §6.5); `ownerType` fixes the symbolic reference, not the dispatch target, and must be a superclass of the generated class, otherwise `VerifyError`. Interface owner: the named interface must be a direct superinterface (JVMS §5.4.4), otherwise `IncompatibleClassChangeError` at link time. The third precondition (an instance enclosing member) is machine-checked, BYTECODE-CONSTRUCTORS-10. Nest: the emitter does not know a whole nest, so a modelled `private` callee or constructor outside the caller's nest passes the build and fails at run time with `IllegalAccessError`.

### BYTECODE-CALLS-8 — External private and external init calls stay fail-fast by design
- **kind:** info
- **depends:** BYTECODE-CALLS-1, BYTECODE-CALLS-10, BYTECODE-CREATION-1, BYTECODE-CONSTRUCTORS-1, ENGINE-EXTERNAL-6

An external call does not reach a `private` method, a nestmate's included: the resolver refuses it, naming owner and method (ENGINE-EXTERNAL-6); a nestmate's is called as a modelled callee (BYTECODE-CALLS-10). Object creation is `NewExpression` (BYTECODE-CREATION-1) and a class initializer is never explicitly invoked. `super(...)`/`this(...)` with arguments is not one of these: `StatementEmitter` lowers it (BYTECODE-CONSTRUCTORS-1). `ExternalCallKind` deliberately stays at three resolvable kinds; `invokespecial` is selected by the receiver, not by a fourth kind.

### BYTECODE-CALLS-10 — A modelled callee lowers by the kind of its owner, and only a private method of the class itself uses invokespecial
- **kind:** req

An instance callee owned by an interface lowers to `invokeinterface`, one owned by a class to `invokevirtual`, a `private` method of another class of the nest included (JEP 181). A `private` instance method of the generated class or interface itself lowers to `invokespecial`. A static callee lowers to `invokestatic`, inside its own interface too. `itf` is set exactly when the owner is an interface.

### BYTECODE-CALLS-11 — A super.method() call lowers to invokespecial against the modelled superclass
- **kind:** req

A `SuperExpression` receiver lowers to `invokespecial` against the modelled superclass, and `super` itself lowers as `ALOAD 0` (a super call is still an instance call on `this`).
