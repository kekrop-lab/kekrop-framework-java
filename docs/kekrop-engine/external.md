### ENGINE-EXTERNAL-1 — The engine resolves the opcode of an external call because only it owns the build classpath
- **kind:** info
- **depends:** BYTECODE-CALLS-1

`ExternalMethodInvocationExpression` carries no `static` or "owner is an interface" flag, since the model cannot lie about a method it does not own, so `kekrop-bytecode` cannot lower it alone. The engine reads the real foreign `.class` off the build classpath through `kekrop-bytecode`, never by classloading, and `ClasspathExternalCallResolver` answers which kind (`STATIC`, `VIRTUAL`, `INTERFACE`) the call lowers to.

### ENGINE-EXTERNAL-2 — The resolver derives the call kind from the found method and the call-site owner
- **kind:** req
- **depends:** ENGINE-EXTERNAL-1

A found `static` method resolves to `STATIC`. Otherwise, when the owner named at the call site is an interface the kind is `INTERFACE` (the `invokeinterface` symbolic owner is the call-site owner, not the declaring type), and otherwise `VIRTUAL`.

### ENGINE-EXTERNAL-3 — A method inherited from a supertype is found by walking up the hierarchy
- **kind:** req
- **depends:** ENGINE-EXTERNAL-2

When the owner does not declare the method, the resolver reads each supertype (superclass and interfaces) the same way until it is found: an inherited instance method resolves to `VIRTUAL`, an inherited static method to `STATIC`.

### ENGINE-EXTERNAL-4 — A candidate matches only on name and the exact classfile descriptor
- **kind:** req

A method is matched by name and by the descriptor built from the call's parameter and return types; a name match with a different descriptor is not a match. A genuinely absent method on a found owner raises a located `EngineException` ("no method ... found"), and that holds for a generic-bearing owner as well.

### ENGINE-EXTERNAL-5 — An absent or malformed owner fails with a located EngineException
- **kind:** req
- **depends:** ENGINE-EXTERNAL-2

An owner named at the call site with no `.class` on the build classpath, or one that is malformed, raises an `EngineException` naming the owner.

### ENGINE-EXTERNAL-6 — A constructor invocation and a private method are rejected fail-fast
- **kind:** req
- **depends:** ENGINE-EXTERNAL-2

An external constructor (`<init>`) invocation and an external `private` method are `invokespecial`-style dispatches that are out of scope of the resolver: `resolve` throws `EngineException` for them, the constructor case before any class is read.

### ENGINE-EXTERNAL-7 — Matching a generic method reads the compiler's own descriptor
- **kind:** req
- **depends:** ENGINE-EXTERNAL-2, BYTECODE-PROBES-5

A generic method such as `<E extends Enum<E>> E genericOp(Class<E>, int)` resolves to its real kind. The candidate descriptor and access bits are the compiler's own, read through `DeclaredMethodProbe` (BYTECODE-PROBES-5), because the model overwrites a method's erased types with the decoded generic signature and a descriptor re-derived from the model would not match the method that exists.

### ENGINE-EXTERNAL-13 — A static method declared on an interface is rejected fail-fast
- **kind:** req

When the matched method is `static` and the interface type it was found on declares it, `resolve` throws `EngineException` naming the owner and the method and saying "static" and "interface", never a bare "not found", since the method exists.

### ENGINE-EXTERNAL-14 — The static interface case is rejected because the emitted invoke would be invalid
- **kind:** info
- **depends:** ENGINE-EXTERNAL-13

`kekrop-bytecode`'s `ExpressionEmitter` always emits a `STATIC` kind as `invokestatic` with `itf=false`, a `CONSTANT_Methodref` whose class index names an interface, which violates JVMS 4.4.2 (a static interface method needs the interface-flagged form, JVMS 6.5). Generated code would resolve and then fail verification or throw `IncompatibleClassChangeError` at load. The check is on the declaring node, not only the call-site owner: it also catches a static interface method reached through a superinterface from a class owner, a `Methodref` naming a class that does not declare it (a `NoSuchMethodError` at linkage).

### ENGINE-EXTERNAL-15 — A default interface method resolves to INTERFACE like an abstract one
- **kind:** req
- **depends:** ENGINE-EXTERNAL-13

An external call to an interface `default` method resolves to `INTERFACE` when the call-site owner is an interface. JVM interface method resolution (JVMS 5.4.3.4) does not tell an abstract target from a default one, so `ExpressionEmitter` emits the same opcode and `itf` combination already proven valid for abstract interface methods.

### ENGINE-EXTERNAL-16 — A default method reached through a superinterface from a class owner resolves to VIRTUAL
- **kind:** info
- **depends:** ENGINE-EXTERNAL-15

`invokevirtual` against a class that inherits but does not override a default method is ordinary valid dispatch, as `ArrayList#forEach` inherited from `Iterable` already compiles.

### ENGINE-EXTERNAL-17 — An Object-owned external call resolves for real
- **kind:** req
- **depends:** ENGINE-EXTERNAL-3

On JDK 9+ a `.class` resource is exempt from the resource encapsulation of a named module (JEP 261), so a lookup reaching the bootstrap loader is answered from the `jrt` image: an external call owned by `java.lang.Object` resolves through the real resolver and the generated code executes. The exemption is specific to `.class` and this resolver only asks for `.class`.

### ENGINE-EXTERNAL-18 — The resolver never classloads a foreign owner and reads each owner once per run
- **kind:** req
- **depends:** ENGINE-EXTERNAL-1, ENGINE-CLASSPATH-1

Each owner's `.class` is read as a plain resource through `getResourceAsStream` and parsed through `kekrop-bytecode`; the foreign type is never classloaded. A given owner's bytes are read at most once per run, through the shared classpath cache (ENGINE-CLASSPATH-1), and parsed at most once; only successful reads are memoized.

### ENGINE-EXTERNAL-19 — Handler-generated external calls round-trip to executable bytecode through a run
- **kind:** req
- **depends:** ENGINE-EXTERNAL-2

A handler-generated body that contains external calls is regenerated by `run`, lowered through this resolver, and the result passes bytecode verification and executes correctly after reload.

### ENGINE-EXTERNAL-20 — The supertype walk, its guards and the failure posture of the resolver
- **kind:** info
- **depends:** ENGINE-EXTERNAL-3, ENGINE-CONSTRUCTOR-5

The walk is breadth-first with a visited set keyed by qualified name (diamond and cycle guard); During the walk an absent supertype `.class` merely ends that branch, while a present but unparseable one raises the same `EngineException` as a malformed call-site owner. Unlike the constructor resolver (ENGINE-CONSTRUCTOR-5) this resolver fails fast on an absent owner, because it fills a mandatory seam. It is not thread-safe, because the engine pass is single-threaded.
