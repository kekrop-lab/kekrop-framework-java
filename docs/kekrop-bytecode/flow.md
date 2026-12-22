### BYTECODE-FLOW-1 — if, if-else and comparisons in condition context lower to negated jumps, and throw to ATHROW
- **kind:** req

Comparisons lower to the negated jump: `IF_ICMP*` for int, `IFNULL`/`IFNONNULL` against `null`, `IF_ACMP*` for two references. A boolean value condition lowers to `IFEQ`. `throw` is `ATHROW`, terminal, with no frame.

### BYTECODE-FLOW-2 — while and do-while resolve break and continue to the innermost loop
- **kind:** req
- **depends:** BYTECODE-FLOW-1

`while` is test-at-top with one back edge (the head is the `continue` target, the exit the `break` target); `do-while` is test-at-bottom. A `break` or `continue` outside a loop throws `BytecodeException`. A body-declared local is out of scope on the back edge and truncated after the body. The conditional-jump helper carries a `jumpWhenTrue` direction (`if` jumps on false, `do-while` jumps to the body on true).

### BYTECODE-FLOW-3 — for is a test-at-top loop whose continue targets the update
- **kind:** req
- **depends:** BYTECODE-FLOW-2

`init`, condition, `if(!cond) goto end`, body, update, `goto cond`. `continue` runs the update before the next test (the for-versus-while difference); the for-scoped init variable lives in the loop's block, visible to the condition, body and update, and its slot is released when the block ends; a null condition is an implicit `true`. The update is an expression statement (value discarded); a simple `=` assignment reuses the shared assignment lowering.

### BYTECODE-FLOW-4 — Boolean values, logical operators and the ternary lower through branches joined at a value merge, only where nothing else is on the operand stack
- **kind:** req
- **depends:** BYTECODE-FLOW-1, BYTECODE-OPERATORS-2

A comparison or `&&`/`||` used as a value is materialised via a branch (`ICONST_1`/`ICONST_0`) joining at a merge whose frame the builder generates. `&&`/`||` short-circuit in condition context and `!` flips the branch direction (`!` as a value is the XOR path of BYTECODE-OPERATORS-2). A ternary takes its result type from the AST (the true arm); both arms share a JVM category and two references must be identical, with no least-upper-bound. A value merge (a comparison or `&&`/`||` as a value, or a ternary) works as a return value, an initializer and the first operand of a construct. Nested under another operand (the right operand of a binary operation, a call or `new` argument after a receiver or an earlier argument, an array index or element, a stored value) it is rejected with `BytecodeException`; lifting that limit is later work. The conditional-jump logic lives in `ExpressionEmitter`.

### BYTECODE-FLOW-5 — An int switch uses tableswitch or lookupswitch and keeps C-style fall-through
- **kind:** req
- **depends:** BYTECODE-FLOW-2

Dense versus sparse keys are chosen by a javac-style space heuristic (`4+(hi-lo+1)` against `3+2n`); keys are int or char constants (a `case 1,2:` shares one body label), sorted by a `TreeMap`. Bodies are emitted in declaration order so fall-through is the natural flow and `break` goes to the exit. `default` may sit anywhere; an absent default routes the switch instruction to the exit. A selector must be int-category here.

### BYTECODE-FLOW-6 — break targets the nearest loop or switch, continue the nearest loop, and a switch exit is emitted only if reachable
- **kind:** req
- **depends:** BYTECODE-FLOW-5

A `BreakableContext` stack (loop or switch) makes `break` target the nearest and `continue` the nearest loop, skipping any switch (JLS §14.16). The exit label is emitted only if reachable (no default, a `break` used, or the last case falling through), otherwise a dead, unreachable tail at end-of-code is a `VerifyError`. Each case body has its own local scope; a local crossing a fall-through into another case is not supported.

### BYTECODE-FLOW-7 — switch on String or enum is a comparison chain, not javac's hashCode and lookupswitch
- **kind:** req
- **depends:** BYTECODE-FLOW-5

The selector is stashed in a synthetic local so it is tested once per case; an enum case label is compared by reference identity (`getstatic <enum>.<const>`, `IF_ACMPEQ`, valid since constants are singletons), a String by value (`String.equals`, `IFNE`), and an unmatched selector falls to the default. Layout, fall-through, multi-label cases, `default` and exit reachability reuse BYTECODE-FLOW-5; a `long`, `float`, `double` or array selector fails fast. Accepted deviation: a null selector throws `NullPointerException` on the String path (via `equals`, matching Java) but falls to the default on the enum path.

### BYTECODE-FLOW-8 — The comparison-chain lowering is used instead of $SwitchMap because the oracle is execution
- **kind:** info
- **depends:** BYTECODE-FLOW-7, FRAMEWORK-MATCHING-2

The oracle for generated bodies is execution, not body round trip, so the simplest valid lowering is taken over javac fidelity. A `$SwitchMap` would need a synthetic `int[]` field, a `<clinit>` augmentation and `ordinal()`, which the model does not carry because it never classloads an enum.

### BYTECODE-FLOW-9 — try and catch, including multi-catch, register a protected region and enter each handler with the exception on the stack
- **kind:** req
- **depends:** BYTECODE-LOWERING-3

The try block is a protected region (one entry per caught type; multi-catch registers several entries onto one handler) and normal completion jumps past the handlers. A handler is entered with the exception on the stack: the caught type; for a multi-catch the stack-map generator types it as the common supertype of the caught types, which needs the `ClassHierarchyResolver` of `WriteOptions` (BYTECODE-LOWERING-3); the catch parameter is then stored into a fresh slot. A local declared in the try block does not leak into a handler.

### BYTECODE-FLOW-10 — ++ and -- on a local use iinc for int and load-op-store otherwise
- **kind:** req
- **depends:** BYTECODE-FLOW-1

An `int` local uses `iinc slot, ±1`; any other numeric local uses the typed `1`, the typed add or sub, then `i2b`/`i2c`/`i2s` for byte, char and short. Prefix yields the new value, postfix the old, duplicated (`dup`/`dup2`) on the correct side of the store when a value is produced. One lowering serves the value form and the statement form (for example a `for` update).

### BYTECODE-FLOW-11 — ++ and -- on a field or array element duplicate the address and weave the result with dup_x
- **kind:** req
- **depends:** BYTECODE-FLOW-10, BYTECODE-ACCESS-1

Read-modify-write keyed by the address width: a static field has none (`getstatic`/`putstatic`), an instance field one slot (the receiver), an array element two (`arrayref` and `index`). The address is duplicated so one copy feeds the read and one the write; when a value is produced the result is woven below the address with the matching `dup_x*` (static `dup`/`dup2`, instance `dup_x1`/`dup2_x1`, array `dup_x2`/`dup2_x2`). Field owner and receiver reuse BYTECODE-ACCESS-1; array load and store reuse the `ArrayAccess` helper.

### BYTECODE-FLOW-12 — Comparisons over long, float and double use a cmp instruction chosen so NaN makes the comparison false
- **kind:** req
- **depends:** BYTECODE-FLOW-1

A cmp instruction (`LCMP`, `FCMPL`/`FCMPG`, `DCMPL`/`DCMPG`) reduces both operands to −1/0/1, then a single-operand branch against zero (`IFEQ`...`IFLE`). The variant is picked from the source operator only, never the branch direction: `<` and `<=` use `*CMPG`, `>` and `>=` use `*CMPL`, `==` and `!=` use `*CMPL`, so a NaN operand gives false (JLS §15.20.1). The stack peak is fixed for category-2 operands. `<` and `>` on references stay fail-fast permanently (invalid per JLS: references admit only `==` and `!=`).
