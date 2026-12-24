### ENGINE-DESUGAR-1 — A generated anonymous class is lowered into a named nested class before write-back
- **kind:** info

`AnonymousClassDesugar` runs once per `run`, after every handler and `runComplete` and before write-back, and rewrites each generated `new T(){body}` in a changed plain class into a named nested class `Outer$anonN` plus a rewritten site `(T) new Outer$anonN(...)`. In bytecode there is no "class inside a method". It reshapes generated model AST only and never inspects an opaque (`UnparsedStatement`) body, so the opacity invariant is untouched.

### ENGINE-DESUGAR-2 — The desugar emits a named synthetic nested class, not true anonymous bytecode
- **kind:** info
- **depends:** ENGINE-DESUGAR-1, ENGINE-CREATION-2, ENGINE-CREATION-3

A behaviourally identical named class is simpler and reuses existing machinery: born-changed multi-class write-back (ENGINE-CREATION-2), the satellite registered through `createClass`, and the `InnerClasses` nesting. No true anonymous `Outer$1` and no `EnclosingMethod` are emitted: it is a member class of the outer class and joins its nest (ENGINE-CREATION-3). The `(T)` upcast lowers to `CHECKCAST T`, pinning the static type so the verifier need not load the not-yet-on-disk satellite.

### ENGINE-DESUGAR-3 — A non-capturing anonymous body is hoisted into an executable nested class
- **kind:** req
- **depends:** ENGINE-DESUGAR-1, ENGINE-CREATION-3

A generated `new T(){...}` that captures nothing becomes an executable nested class for an interface supertype, a class supertype and a JDK boot-classpath interface supertype, at a return, a local-variable initializer and a method-argument position. Each success case goes model, desugar, `write`, the shared verification helper, load, invoke and assert the behaviour.
The class carries `NestHost`, and the host of the outer class's nest lists it in `NestMembers` (ENGINE-CREATION-3).

### ENGINE-DESUGAR-4 — The supertype kind and constructor are read through the Class-File API and never classloaded
- **kind:** info
- **depends:** ENGINE-DESUGAR-1

Whether `T` is a class or an interface is read through the Class-File API from `ACC_INTERFACE` of its `.class`. The satellite is `extends T` with `super(args)` for a class, or `extends Object implements T` with `super()` for an interface. An absent or malformed `T` is a located `EngineException` build failure. The anonymous body's members are hoisted verbatim; its placeholder qualified name is discarded and the engine owns the `Outer$anonN` naming.

### ENGINE-DESUGAR-5 — A desugared body keeps its supertype's type arguments and may use an enclosing local, parameter or type variable
- **kind:** req
- **depends:** ENGINE-DESUGAR-1, BYTECODE-GENERICS-1, BYTECODE-GENERICS-13, BYTECODE-BRIDGES-12

Captured enclosing locals and parameters, one or several in order, also nested in a conditional, `if` branch or binary operation, reach the satellite with their original values.
The satellite's `Signature` keeps the supertype's type arguments, nested ones, wildcards and arrays included, within BYTECODE-GENERICS-1.
A body in a generic class or method may name their type variables: the satellite declares each one its members or supertype arguments name, without bounds, so each erases to `java.lang.Object` there.
With a raw or non-generic supertype and no such variable, the satellite has no `Signature`.
A variable of a declaration around the outer class is written as is, not declared: reflection resolves it through the enclosing declarations of the satellite, a member class.
Type arguments change no descriptor or erased supertype and add no bridge (BYTECODE-BRIDGES-12): with `E extends Number`, a `Supplier<E>` body keeps `get()Ljava/lang/Object;` and is called through the interface.

### ENGINE-DESUGAR-6 — Captures are carried in final fields and a synthetic constructor
- **kind:** info
- **depends:** ENGINE-DESUGAR-5

`CaptureAnalysis` is a sound, fail-closed, scope-threaded walk over the generated body: any unrecognized node is treated as a possible capture and rejected. The satellite gains a `private final val$<name>` field per capture and a synthetic constructor `(captures...) -> super(); this.val$... = param`. `CaptureRewriter` rebuilds the body bottom-up through the model's existing public builders, substituting each captured reference with a field read, and the `new` site passes the original enclosing references in constructor-parameter order.

### ENGINE-DESUGAR-7 — A body referencing the enclosing instance is rejected fail-fast
- **kind:** req
- **depends:** ENGINE-DESUGAR-1

A body using the enclosing `this`, an enclosing instance field, or an unqualified enclosing instance-method call fails the run with a located `EngineException`, not a silent capture. The model cannot denote the enclosing `this` distinct from the satellite's own `this`, and a handler can always pass outer state explicitly as a local or parameter, which captures through the supported path.

### ENGINE-DESUGAR-9 — A write to a captured variable is rejected fail-fast
- **kind:** req
- **depends:** ENGINE-DESUGAR-6

A direct assignment, compound assignment or increment of a captured local or parameter fails the run with an `EngineException`, because a captured value is effectively final and a `putfield` on the `final val$` field outside `<init>` would emit a non-loadable class that `ClassFile.verify` does not catch. An array-element or field write on a captured receiver only reads the captured value and stays supported.

### ENGINE-DESUGAR-10 — A class supertype without an accessible no-argument constructor fails the build
- **kind:** req
- **depends:** ENGINE-DESUGAR-4

A class supertype whose only no-arg constructor is package-private in another package than the outer class fails before write with a located `EngineException`, instead of a load-time `NoSuchMethodError` or `IllegalAccessError`.

### ENGINE-DESUGAR-11 — The no-argument constructor must be reachable from the satellite's package
- **kind:** info
- **depends:** ENGINE-DESUGAR-10

Accessibility is evaluated from the outer class's package, which is the satellite's. `public` and `protected` (the satellite is a subclass, JLS 6.6.2, across packages too) are accessible; package-private only when `T` and the outer class share a package; `private` never. A non-plain-class supertype is left to the write-side and verifier guards. `ClassFile.verify` does not resolve members of other classes and would not catch it.

### ENGINE-DESUGAR-12 — Several shapes of anonymous body are rejected loudly
- **kind:** info
- **depends:** ENGINE-DESUGAR-1

Constructor arguments to the anonymous class itself (`super(args)` on a class supertype; the write side lowers only no-argument `super()`), body-declared constructors or static or instance initializers, a body field with a non-`static final` constant initializer (the write side emits a field initializer only as a `ConstantValue`), and a nested anonymous class inside a body are each a located `EngineException`, never a silent mis-emit.

### ENGINE-DESUGAR-13 — The bytecode emitNew fail-fast is the backstop for an un-desugared body
- **kind:** info
- **depends:** ENGINE-DESUGAR-1, BYTECODE-CREATION-12

A `NewExpression` that still carries a body when it reaches `kekrop-bytecode` is rejected by `emitNew` (BYTECODE-CREATION-12), so a body must be desugared before write. Only changed plain-class entries are walked, from a snapshot of the changed entries because synthesizing a satellite registers a new entry in the same world, and an entry whose walk rewrites nothing is left byte-for-byte as it was.
