### BYTECODE-LOWERING-1 — Generated bodies are lowered from model AST by a standalone back-end trio
- **kind:** req
- **depends:** BYTECODE-OPACITY-1, BYTECODE-OPACITY-5

Lowering emits a `Code` attribute from the model AST (not the pass-through of BYTECODE-OPACITY-5). The back-end is a standalone trio: `MethodBodyEmitter` opens the method's `CodeBuilder` and lowers the statements through it, delegating to `StatementEmitter` and `ExpressionEmitter`; it is not glued into `MethodEmitter`. Instructions are emitted through `CodeBuilder` with typed `ClassDesc` and `MethodTypeDesc` operands and `loadConstant` for literals; structured flow uses the builder's block, `ifThenElse` and `trying` forms where they fit, and labels only for `&&`/`||` jump code and `switch`. `MethodEmitter` has one branch: an `ABSTRACT`/`NATIVE` method stays body-less, a concrete method must emit `Code` lowered from its `getStatementList()`. `ClassEmitter.emitMethods` also emits the non-opaque `getConstructorList()` as `<init>` and `getStaticInitializerList()` as `<clinit>`.

### BYTECODE-LOWERING-2 — Sizes, local slots and stack-map frames of a generated body are produced by the Class-File API
- **kind:** info
- **depends:** BYTECODE-LOWERING-1, BYTECODE-OPACITY-5

The emitters track no operand-stack height, no `max_stack`/`max_locals` and no frame state, and emit no frame. The `CodeBuilder` computes the sizes and the `StackMapTable` of each generated body, and hands out local slots through `allocateLocal`, released at the end of the enclosing block. An opaque body is not regenerated: its `Code` and `StackMapTable` are passed through unchanged, so the sizes and frames of one class are never mixed between the two sources.

### BYTECODE-LOWERING-3 — A generated body that needs the class hierarchy fails with BytecodeException when no resolver is supplied
- **kind:** req
- **depends:** BYTECODE-LOWERING-2, BYTECODE-FACADE-7, FRAMEWORK-MATCHING-2

Stack-map generation merges types at a branch target, which needs the hierarchy of the classes involved. The hierarchy comes only from the `ClassHierarchyResolver` of `WriteOptions` (BYTECODE-FACADE-7); the writer applies no default resolver, because a default would load the user's classes (FRAMEWORK-MATCHING-2). A generated body that needs a resolver while `WriteOptions` carries none is rejected with `BytecodeException`, never written with a guessed hierarchy.

### BYTECODE-LOWERING-5 — Every literal kind is lowered and returned width-correct
- **kind:** req
- **depends:** BYTECODE-LOWERING-1

The model carries one literal node per kind: `int`, `boolean`, `String`, `null`, `Class` and enum, plus the `long`, `float`, `double` and `char` nodes (one node per package). `ExpressionEmitter` lowers an int through `loadConstant`, which picks the shortest push (`ICONST_*`/`BIPUSH`/`SIPUSH`/`LDC`), the wide and reference kinds accordingly, and returns each with the matching `IRETURN`/`LRETURN`/`FRETURN`/`DRETURN`/`ARETURN`.

### BYTECODE-LOWERING-6 — The generated-body carrier is a plain class or a record
- **kind:** info
- **depends:** BYTECODE-LOWERING-1

Concrete methods, `<init>` and `<clinit>` are lowered for a `KekropPlainClass` and a `KekropRecord`. Other kinds' concrete members stay skipped.

### BYTECODE-LOWERING-7 — The oracle for a generated body is execution
- **kind:** info
- **depends:** BYTECODE-OPACITY-8

Build the model AST, `write`, verify it through the shared helper over `ClassFile.verify`, load the emitted bytes through a class loader that defines them, invoke reflectively and assert behaviour. The loader is an infrastructure boundary (a real `ClassLoader` defining the emitted `byte[]`), so no mocking is involved.

### BYTECODE-LOWERING-9 — The emitters lower a fixed set of statement and expression kinds
- **kind:** req
- **depends:** BYTECODE-LOWERING-1, BYTECODE-OPACITY-5

Statements lowered: `return`, the `super(...)` / `this(...)` invocations, variable definitions and declarations, assignment, `++` / `--` and own or external method invocation as a statement, `if`, `throw`, block, `while`, `do-while`, `for`, `break`, `continue`, `switch` and `try` (with `catch`, `finally` and resources). Expressions lowered: the literal kinds, `this`, `super`, own and external method invocation, local-variable and method-parameter references, field access, binary, unary and cast operations, the conditional, `new`, new array and array access. An opaque existing body is copied, not lowered (BYTECODE-OPACITY-5).

### BYTECODE-LOWERING-10 — Every other statement and expression kind is rejected fail-fast
- **kind:** req
- **depends:** BYTECODE-LOWERING-9, BYTECODE-FACADE-2

The enhanced `for`, `synchronized`, labeled, `assert`, `yield` and empty statements, and the `instanceof`, switch-expression and method-reference expressions have no lowering. A model containing one is rejected instead of being emitted as silently wrong bytecode, and the facade reports the failure as `BytecodeException` (BYTECODE-FACADE-2).
