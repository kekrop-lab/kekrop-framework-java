### LOGGER-HANDLER-WRAPPER-1 — Each @Loggable method is replaced by a wrapper that keeps its public shape and delegates to the relocated original
- **kind:** req
- **depends:** FRAMEWORK-OPACITY-4, ENGINE-RELOCATION-1, LOGGER-HANDLER-FIELD-2, LOGGER-ANNOTATION-4

The original body is first moved verbatim to `<name>$original` by `Context.relocateBodyToHelper`. The wrapper takes the original name, return type, access level, modifiers, parameters, type parameters and throws clause, and a generated body in place of the opaque one. An instance wrapper calls the helper on `this`; a static one calls it with no target.

### LOGGER-HANDLER-WRAPPER-2 — The wrapper does not carry @Loggable and keeps the method's other annotations
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-1

`@Loggable` belongs to the user body, which now lives in the helper (the engine carries the annotations there verbatim). Leaving it on the wrapper would be misleading and would risk re-wrapping if the woven output were ever reprocessed. The wrapper keeps only the method's other annotations.

### LOGGER-HANDLER-WRAPPER-3 — A wrapper without result logging is the entry log, the timer, then try { helper } finally { exit log }
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-1, LOGGER-HANDLER-CALLS-1

A void method gets a bare helper call and then an explicit `return`; a non-void method gets `return helper(...)` inside the `try`. The `finally` fires on both the normal and the exceptional exit and logs the duration on both; it never claims a returned value (`hasResult` is false). This shape is also used for a `result = true` method that returns void.

### LOGGER-HANDLER-WRAPPER-4 — A woven method returns and propagates exactly as the original did, with the original body still running
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-3

A non-void method returns the same value; a void method still performs the relocated body's side effect; a body that throws propagates the same exception unchanged while the entry and the exit log still fire; a static method is forwarded without `this`; a method with `level = SEVERE` and `duration = false` logs every record at that level and no execution time.

### LOGGER-HANDLER-WRAPPER-5 — With result on a non-void method the wrapper uses try/catch-rethrow and logs and returns outside the protected range
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-3, LOGGER-MESSAGE-5

Shape: a local `$kekrop$ret` is declared before the `try`; the `try` holds only `$kekrop$ret = helper(...)`; the `catch (Throwable $kekrop$t)` logs the exit with `hasResult` false and rethrows the same throwable; after the `try`/`catch` the wrapper logs the exit with `hasResult` true and the boxed `$kekrop$ret`, then returns it. The protected range covers exactly the helper call.

### LOGGER-HANDLER-WRAPPER-6 — The result local is seeded with the default value of its type
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-5

`0` for `int`, `byte` and `short`, `0L`, `0.0f`, `0.0d`, `false`, `'\0'` for `char`, and `null` for a reference type. The seed is never observed, because the `catch` always rethrows.

### LOGGER-HANDLER-WRAPPER-7 — The result layout is forced by correctness and by kekrop-bytecode's scoping of try-block locals
- **kind:** info
- **depends:** LOGGER-HANDLER-WRAPPER-5, BYTECODE-FINALLY-2

(1) Correctness: a normal-exit log inside the `try` would sit in the range of its own `catch`; logging the result calls `toString()`, and a throwing one (a lazy proxy, an uninitialized ORM entity) would turn a successful call into an exception for the caller, lose the computed return value and emit a second exit record. (2) Structure: `kekrop-bytecode` closes a try-block local's scope before the handlers, so a local read after the `try`/`catch` must be declared before it. The seed keeps the local definitely assigned at the merge, so the stack-map frame generated for the merge carries its exact type (a bare declaration crossing a merge is not supported).

### LOGGER-HANDLER-WRAPPER-8 — With duration the timer is read after the entry log, immediately before the try, and the exit call receives the elapsed nanoseconds
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-3, LOGGER-MESSAGE-5

The wrapper declares `long $kekrop$startTime = System.nanoTime()` after the `logEntry` call and passes `System.nanoTime() - $kekrop$startTime` to `logExit`. With `duration = false` there is no timer local, `logDuration` is false and the elapsed argument is the literal `0L`. The woven exit record carries `execution time: <n>ms` with the default and none with `duration = false`.

### LOGGER-HANDLER-WRAPPER-9 — The timer starts after the entry log so that it times the call and not the logging
- **kind:** info
- **depends:** LOGGER-HANDLER-WRAPPER-8

Capturing the time before the entry log would fold the logging cost into the figure: with `args = true` an array allocation, the boxing and `toString()` of every argument, and the JUL publish of the entry record, hundreds of microseconds. `KekropLogger.logExit` reports whole milliseconds, so that noise would be visible and would dwarf a fast method.

### LOGGER-HANDLER-WRAPPER-10 — The wrapper's synthetic locals carry the reserved prefix $kekrop$ and never collide with a user parameter
- **kind:** req
- **depends:** LOGGER-HANDLER-WRAPPER-1

The locals are `$kekrop$startTime`, `$kekrop$ret` and `$kekrop$t`.

### LOGGER-HANDLER-WRAPPER-11 — The prefix is defence in depth, because positional parameter names are what prevents a collision today
- **kind:** info
- **depends:** LOGGER-HANDLER-WRAPPER-10, LOGGER-HANDLER-ARGUMENTS-5

`kekrop-bytecode` keys a method's parameters and its body locals in one name-to-slot map, so a body local named like a parameter would silently take the parameter's slot and forward or log the wrong value, with no fail-fast. Positional parameter names (`arg0`, `arg1`) never equal a `$kekrop$` name; if `kekrop-bytecode` ever reads source names, the prefix keeps the wrapper correct. `$` is a legal Java identifier character, so `void foo(long $kekrop$startTime)` compiles: the prefix makes a collision vanishingly unlikely, not impossible.
