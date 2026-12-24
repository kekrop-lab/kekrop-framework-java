### FRAMEWORK-OPACITY-1 — An existing method body is one opaque block and there is no decompiler
- **kind:** info

The bytecode-to-model direction never reconstructs a statement or expression tree for an existing body; the body is read and re-emitted as a single block. A handler can therefore never edit the inside of an existing body.

### FRAMEWORK-OPACITY-2 — A regenerated class carries its untouched existing bodies verbatim
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-1, FRAMEWORK-TRACKING-7

When a changed class is regenerated whole, its existing method and constructor bodies are copied from the original bytes rather than rebuilt from a model tree, so the regenerated class still runs the original code.

### FRAMEWORK-OPACITY-3 — Only handler-generated bodies are model trees, and the opaque block never enters the model
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-1, FRAMEWORK-MODULES-1

A body a handler generates is built as a model AST and lowered to bytecode by the write side. The opaque block lives in the translator and engine; the model holds a marker for it that carries no class-file notion, which keeps the model independent of the Class-File API (FRAMEWORK-MODULES-1).

### FRAMEWORK-OPACITY-4 — Behaviour of an existing method is changed only by delegation
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-1

The original body is moved verbatim into a helper method under a name the handler chooses, with the same parameters and the same modifiers as the original (`Context.relocateBodyToHelper` enforces no privacy or synthetic flag), and the handler generates a fresh wrapper under the original name that calls it. For example `@Loggable` (`LoggableHandler`, which alone chooses a private helper) produces `try { return helper(); } finally { ... }`. A `finally` placed around an opaque body would not run on a normal `return` without rewriting that body's returns, which is exactly the forbidden in-body edit, so delegation is the only way to wrap behaviour. Delegation adds one helper method to the class.

### FRAMEWORK-OPACITY-5 — Relocating a body into a helper and adding a wrapper yields executable bytecode
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-4

`Context.relocateBodyToHelper(method, helperName)` moves the opaque body of a declared plain method to a helper; the handler then adds the wrapper through the normal builder path, and the engine writes a class that runs. The relocation counts as a mutation of the class.

### FRAMEWORK-OPACITY-6 — Relocation is refused with an EngineException on an existing helper name, a method typed by a type variable, or a non-plain class
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-5

`relocateBodyToHelper` fails fast when a method with the helper name and the same descriptor already exists (it never overwrites or shadows), when a parameter type or the return type is itself a type variable or an array of one (a type variable only inside type arguments, as in `List<T>`, is accepted), and when the class being handled is an enum, interface or record (the write side copies a verbatim opaque body only for a plain class, so relocating elsewhere would silently drop the body).

### FRAMEWORK-OPACITY-7 — Body-wrapping is unsupported on constructors and static initializers
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-4

`relocateBodyToHelper` takes a plain method; constructors and static initializers are separate model types that cannot reach it. `<init>` and `<clinit>` cannot be renamed and invoked like a normal method, so body-wrapping annotations are not supported on them.

### FRAMEWORK-OPACITY-8 — Every call to a wrapped method, a self-recursive one included, goes through the wrapper
- **kind:** info
- **depends:** FRAMEWORK-OPACITY-4

Every call is an execution of the method, so the wrapper runs on every entry into it (execution semantics). A self-recursive original calls its own name, which is the generated wrapper, so each recursion level runs the wrapper (its `finally`, its logging) rather than looping inside the helper. Relocation copies the moved body verbatim and does not rewrite its calls.
