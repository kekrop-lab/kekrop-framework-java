### BYTECODE-FINALLY-1 — try-finally inlines the finally on every normal path and in a synthetic catch-any
- **kind:** req
- **depends:** BYTECODE-FLOW-9

Finally duplication, javac-style (JSR/RET are obsolete): the finally is inlined on the normal-completion path (after the try body and after each catch, outside every protected range) and once more in a synthetic catch-any (`type=null`) that does `astore exc; <finally>; aload exc; athrow`. The exception table is: specific catches over the try body (priority), then catch-any over the try body, then catch-any over each catch body (an exception in a catch runs the finally and propagates). A normally completing finally is not re-entered.

### BYTECODE-FINALLY-2 — Locals are allocated per block scope and released at the end of that scope
- **kind:** info
- **depends:** BYTECODE-FINALLY-1

Catch parameters, the exception stash and the locals of a block are allocated through the builder's `allocateLocal` and released when the enclosing block ends, so sibling blocks reuse slots and a try-block local is out of scope in the handlers.

### BYTECODE-FINALLY-3 — The exception table lists an inner handler before its enclosers
- **kind:** req
- **depends:** BYTECODE-FINALLY-1

Handlers are registered through `CodeBuilder`, and the written exception table is ordered by range span ascending (ties in registration order), so an inner handler precedes its enclosers and the JVM's first-match lookup is correct; properly nested or disjoint structured ranges make this a valid topological order. Nested `try`s compose, each registering its own entries. The `finally` duplication of BYTECODE-FINALLY-1 and the try-with-resources expansion are done by the emitters, not by the builder's `trying`.

### BYTECODE-FINALLY-4 — A single abrupt exit through a finally inlines a copy at the exit site and carves a gap out of the exception table
- **kind:** req
- **depends:** BYTECODE-FINALLY-3

A `return`, `break` or `continue` that crosses one `finally` inlines a copy after a `gapStart` label, runs the terminal and records the gap; the exception table is registered after the bodies are emitted, splitting each catch and catch-any range around the gaps (specific catches before the catch-any, so a span-equal sub-range keeps "specific before finally"). A `return <value>` evaluates the value inside the protected region and stashes it in an anonymous local whose scope encloses the copy, so the finally's own locals cannot clobber it (JLS §14.20.2), then reloads and returns it. Any zero-width sub-range a split leaves is dropped (`start_pc < end_pc`, JVMS §4.7.3).

### BYTECODE-FINALLY-5 — An abrupt exit crossing several nested finallies inlines them innermost first
- **kind:** req
- **depends:** BYTECODE-FINALLY-4

Innermost-first inlining gives `gapStart_inner < gapStart_outer`, so the inner copy is excluded from the inner `try`'s range (it does not re-enter itself) but stays inside the outer `try`'s range (an exception it throws runs the outer `finally`); the stable inner-first sort preserves that. The return value is stashed once, below every crossed `finally`'s locals, and survives them all.

### BYTECODE-FINALLY-6 — try-with-resources is lowered by the JLS §14.20.3 desugaring over the finally machinery
- **kind:** req
- **depends:** BYTECODE-FINALLY-4

A try with non-empty `resources` reuses the finally machinery instead of a parallel emit path. An explicit `catch` or `finally` peels off to an outer plain `try`, so the resource close composes with it (close runs before the explicit `finally`, on every exit path). Each resource's normal and abrupt-exit close is `if (r != null) r.close();` carried as a synthetic `FinallyScope` (the write-side marker node `ResourceCloseStatement`); only the exceptional path differs: a synthetic catch-any stashes the primary exception and routes any close exception through `Throwable.addSuppressed` before rethrow. Multiple resources nest innermost-first, closing in reverse order. `close()` is `invokeinterface` on `java.lang.AutoCloseable`; the resource type is never classloaded.

### BYTECODE-FINALLY-7 — The three accepted resource forms differ only in how the slot is bound
- **kind:** req
- **depends:** BYTECODE-FINALLY-6

A variable definition (`Type r = init`, emitted in the construct's outer scope), a local-variable reference `try (r) {...}` (JLS 9+) and a method-parameter reference (its slot seeded positionally). A reference form declares nothing: no definition is emitted and no local is allocated for it; the existing slot is bound. Any other form, notably a field-access resource `try (this.res) {...}`, is rejected fail-fast with a message naming the three accepted forms.

### BYTECODE-FINALLY-8 — A referenced resource variable must be effectively final, and this is not checked
- **kind:** info
- **depends:** BYTECODE-FINALLY-7

The lowering binds the variable's slot, not a snapshot of its value, so it matches JLS §14.20.3 exactly as long as the variable is `final` or effectively final (JLS §14.20.3.1). The constraint is not expressible in the model and is not checked by the emitter: `try (r) { r = other; ... }` is illegal Java, is neither rejected nor defended against by copying the resource into a synthetic final slot, and would close whatever the slot holds at the exit. Handlers must keep the referenced variable effectively final.
